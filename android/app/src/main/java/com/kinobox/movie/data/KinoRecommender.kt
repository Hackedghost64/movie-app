package com.kinobox.movie.data

import com.kinobox.movie.data.api.SubjectItem
import com.kinobox.movie.data.local.FeedbackEntity
import com.kinobox.movie.data.local.WatchProgressEntity
import com.kinobox.movie.data.local.WatchlistEntity

data class RecommendationResult(
    val sectionTitle: String,
    val items: List<SubjectItem>
)

/**
 * Lightweight on-device recommendation engine powered strictly by in-app signals:
 * - Completed watches (>= 85% duration) -> strong positive genre & format affinity (+3.0)
 * - In-progress watches (15%..85%) -> moderate positive affinity (+1.2)
 * - Early abandons (< 10% after 15s) -> mild negative signal (-0.8)
 * - Watchlist saves -> positive intent signal (+1.8)
 */
object KinoRecommender {

    private const val COMPLETED_THRESHOLD = 0.85f
    private const val CONTINUE_HIDE_THRESHOLD = 0.92f
    private const val ABANDON_MAX_RATIO = 0.10f
    private const val ABANDON_MIN_MS = 15_000L

    fun isCompleted(progress: WatchProgressEntity): Boolean {
        if (progress.durationMs <= 0L) return false
        return (progress.positionMs.toFloat() / progress.durationMs.toFloat()) >= COMPLETED_THRESHOLD
    }

    fun shouldShowInContinueWatching(progress: WatchProgressEntity): Boolean {
        if (progress.positionMs <= 0L) return false
        if (progress.durationMs <= 0L) return true
        val ratio = progress.positionMs.toFloat() / progress.durationMs.toFloat()
        return ratio < CONTINUE_HIDE_THRESHOLD
    }

    fun recommend(
        candidates: List<SubjectItem>,
        watchHistory: List<WatchProgressEntity>,
        watchlist: List<WatchlistEntity>,
        feedback: List<FeedbackEntity> = emptyList(),
        excludeIds: Set<String> = emptySet(),
        limit: Int = 14
    ): RecommendationResult? {
        if (candidates.isEmpty()) return null
        if (watchHistory.isEmpty() && watchlist.isEmpty() && feedback.isEmpty()) return null

        val catalogById = candidates.associateBy { it.subjectId }
        val genreScores = HashMap<String, Float>()
        var movieAffinity = 0f
        var seriesAffinity = 0f
        val completedIds = HashSet<String>()
        val dislikedIds = HashSet<String>()

        var latestCompleted: WatchProgressEntity? = null
        var latestLovedTitle: String? = null

        for (entry in watchHistory) {
            val ratio = if (entry.durationMs > 0L) {
                (entry.positionMs.toFloat() / entry.durationMs.toFloat()).coerceIn(0f, 1f)
            } else 0f

            val weight = when {
                ratio >= COMPLETED_THRESHOLD -> {
                    completedIds.add(entry.subjectId)
                    if (latestCompleted == null || entry.updatedAt > latestCompleted.updatedAt) {
                        latestCompleted = entry
                    }
                    3.0f
                }
                ratio >= 0.15f -> 1.2f
                entry.durationMs > 0L && ratio < ABANDON_MAX_RATIO && entry.positionMs >= ABANDON_MIN_MS -> -0.8f
                else -> 0.4f
            }

            val isSeriesEntry = entry.subjectType == 2 || entry.subjectType == 7 ||
                entry.season > 0 || entry.episode > 0
            if (isSeriesEntry) seriesAffinity += weight else movieAffinity += weight

            val subject = catalogById[entry.subjectId]
            subject?.genre
                ?.split(",")
                ?.map { it.trim().lowercase() }
                ?.filter { it.isNotBlank() }
                ?.forEach { g ->
                    genreScores[g] = (genreScores[g] ?: 0f) + weight
                }
        }

        for (wl in watchlist) {
            val subject = catalogById[wl.subjectId]
            if (wl.subjectType == 2 || wl.subjectType == 7) seriesAffinity += 1.5f else movieAffinity += 1.5f
            subject?.genre
                ?.split(",")
                ?.map { it.trim().lowercase() }
                ?.filter { it.isNotBlank() }
                ?.forEach { g ->
                    genreScores[g] = (genreScores[g] ?: 0f) + 1.8f
                }
        }

        for (fb in feedback) {
            val subject = catalogById[fb.subjectId]
            val fbWeight = when (fb.sentiment) {
                FeedbackEntity.SENTIMENT_LOVE -> {
                    if (latestLovedTitle == null && subject != null) latestLovedTitle = subject.title
                    dislikedIds.add(fb.subjectId) // already seen & loved; don't recommend itself back
                    4.0f
                }
                FeedbackEntity.SENTIMENT_LIKE -> 2.0f
                FeedbackEntity.SENTIMENT_DISLIKE -> {
                    dislikedIds.add(fb.subjectId)
                    -3.5f
                }
                else -> 0f
            }
            if (fbWeight != 0f && subject != null) {
                if (subject.isSeries) seriesAffinity += fbWeight * 0.5f else movieAffinity += fbWeight * 0.5f
                subject.genre
                    .split(",")
                    .map { it.trim().lowercase() }
                    .filter { it.isNotBlank() }
                    .forEach { g ->
                        genreScores[g] = (genreScores[g] ?: 0f) + fbWeight
                    }
            }
        }

        if (genreScores.isEmpty() && movieAffinity == 0f && seriesAffinity == 0f) return null

        val ranked = candidates
            .asSequence()
            .distinctBy { it.subjectId }
            .filter { it.subjectId !in excludeIds && it.subjectId !in completedIds && it.subjectId !in dislikedIds }
            .map { item ->
                val itemGenres = item.genre
                    .split(",")
                    .map { it.trim().lowercase() }
                    .filter { it.isNotBlank() }
                val genreScore = itemGenres.sumOf { (genreScores[it] ?: 0f).toDouble() }.toFloat()
                val formatBonus = when {
                    !item.isSeries && movieAffinity > seriesAffinity -> 0.8f
                    item.isSeries && seriesAffinity > movieAffinity -> 0.8f
                    else -> 0f
                }
                val ratingScore = ((item.rating.toDoubleOrNull() ?: 6.0) * 0.35).toFloat()
                item to (genreScore + formatBonus + ratingScore)
            }
            .sortedByDescending { it.second }
            .map { it.first }
            .take(limit)
            .toList()

        if (ranked.isEmpty()) return null

        val header = latestLovedTitle?.let { "Because You Loved $it" }
            ?: latestCompleted?.let { "Because You Finished ${it.title}" }
            ?: "Picked For You"
        return RecommendationResult(sectionTitle = header, items = ranked)
    }
}
