package com.kinobox.movie.data.api

import java.text.Normalizer
import kotlin.math.ceil
import kotlin.math.min

/**
 * Pure Kotlin typo-tolerant fuzzy matcher for <50ms instant local search,
 * Netflix-style multi-word tolerance, and playability/relevance ranking.
 */
object FuzzySearch {

    private val combiningMarksRegex = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val camTagRegex = Regex("(\\[|\\()\\s*(hd)?cam(\\s*|\\]|\\))|\\bhdcam\\b", RegexOption.IGNORE_CASE)

    fun filterAndRank(pool: List<SubjectItem>, query: String): List<SubjectItem> {
        val tokens = tokenize(query)
        if (tokens.isEmpty()) return pool
        val normalizedQuery = normalizeText(query)

        return pool.mapNotNull { item ->
            val score = scoreItem(item, tokens, normalizedQuery)
            if (score > 0) item to score else null
        }
            .sortedWith(
                compareByDescending<Pair<SubjectItem, Int>> { it.second }
                    .thenBy { it.first.title }
            )
            .map { it.first }
    }

    /**
     * Ranks a search pool:
     * - Hides unplayable (`hasResource == false`) stubs when any playable items exist;
     *   if nothing playable exists, keeps them pushed to the bottom.
     * - Places strong query matches first (HD before [CAM], direct before related cards),
     *   followed by weaker/similar-name and related ("Also Watched" / "Same Actor") items at the bottom.
     */
    fun rankSearchCatalog(pool: List<SubjectItem>, query: String): List<SubjectItem> {
        if (pool.isEmpty()) return emptyList()
        val hasPlayable = pool.any { it.hasResource }
        val eligible = if (hasPlayable) pool.filter { it.hasResource } else pool
        val tokens = tokenize(query)
        if (tokens.isEmpty()) {
            return eligible.sortedWith(
                compareByDescending<SubjectItem> { it.hasResource }
                    .thenBy { it.isRelatedSuggestion }
                    .thenBy { camTagRegex.containsMatchIn(it.title) }
            )
        }

        val normalizedQuery = normalizeText(query)
        val matched = mutableListOf<Pair<SubjectItem, Int>>()
        val remainder = mutableListOf<SubjectItem>()

        for (item in eligible) {
            val score = scoreItem(item, tokens, normalizedQuery)
            if (score > 0) {
                matched.add(item to score)
            } else {
                remainder.add(item)
            }
        }

        val rankedMatches = matched
            .sortedWith(
                compareByDescending<Pair<SubjectItem, Int>> { it.second }
                    .thenByDescending { it.first.hasResource }
                    .thenBy { it.first.isRelatedSuggestion }
                    .thenBy { it.first.title }
            )
            .map { it.first }

        val sortedRemainder = remainder.sortedWith(
            compareByDescending<SubjectItem> { it.hasResource }
                .thenBy { it.isRelatedSuggestion }
                .thenBy { camTagRegex.containsMatchIn(it.title) }
        )

        return rankedMatches + sortedRemainder
    }

    fun scoreItem(item: SubjectItem, tokens: List<String>, rawLowerQuery: String): Int {
        val titleLower = normalizeText(item.title)
        val normalizedQuery = normalizeText(rawLowerQuery)
        val haystackWords = tokenize("$titleLower ${normalizeText(item.genre)} ${item.releaseYear}")
        if (haystackWords.isEmpty()) return 0

        var total = 0
        if (titleLower == normalizedQuery) total += 220
        else if (titleLower.startsWith(normalizedQuery)) total += 135
        else if (titleLower.contains(normalizedQuery)) total += 90

        val compactTitle = titleLower.replace(Regex("[^a-z0-9]"), "")
        val compactQuery = normalizedQuery.replace(Regex("[^a-z0-9]"), "")
        if (compactQuery.length >= 3) {
            when {
                compactTitle == compactQuery -> total += 190
                compactTitle.startsWith(compactQuery) -> total += 135
                compactTitle.contains(compactQuery) -> total += 95
            }
        }

        var matchedTokens = 0
        var strongTokenMatches = 0
        var tokenScoreSum = 0

        for (token in tokens) {
            var bestTokenScore = 0
            for (word in haystackWords) {
                val s = when {
                    word == token -> 65
                    word.startsWith(token) -> 48
                    word.contains(token) -> 35
                    else -> {
                        val maxDist = when {
                            token.length >= 6 -> 2
                            token.length >= 3 -> 1
                            else -> 0
                        }
                        if (maxDist > 0 && kotlin.math.abs(word.length - token.length) <= maxDist) {
                            val d = levenshtein(token, word, maxDist)
                            if (d <= maxDist) 30 - d * 10 else 0
                        } else if (token.length >= 4 && isSubsequence(token, word)) {
                            18
                        } else {
                            0
                        }
                    }
                }
                if (s > bestTokenScore) bestTokenScore = s
            }
            // Also check subsequence across full title (e.g. "spdrmn" -> "spider-man")
            if (bestTokenScore == 0 && token.length >= 4 && isSubsequence(token, compactTitle)) {
                bestTokenScore = 15
            }
            if (bestTokenScore > 0) {
                matchedTokens++
                if (token.length >= 3 || bestTokenScore >= 45) {
                    strongTokenMatches++
                }
                tokenScoreSum += bestTokenScore
            }
        }

        val requiredMatches = if (tokens.size == 1) 1 else ceil(tokens.size * 0.6).toInt()
        if (matchedTokens < requiredMatches || strongTokenMatches == 0) {
            return 0
        }

        total += tokenScoreSum
        if (matchedTokens == tokens.size && tokens.size > 1) {
            total += 55
        }
        if (item.hasResource) total += 25 else total -= 80
        if (item.isRelatedSuggestion) total -= 45
        if (camTagRegex.containsMatchIn(item.title)) total -= 25

        return total.coerceAtLeast(1)
    }

    private fun normalizeText(text: String): String {
        val decomposed = Normalizer.normalize(text.trim(), Normalizer.Form.NFD)
        return combiningMarksRegex.replace(decomposed, "").lowercase()
    }

    private fun tokenize(text: String): List<String> =
        normalizeText(text)
            .split(Regex("[^a-z0-9]+"))
            .filter { it.isNotBlank() }

    private fun isSubsequence(needle: String, haystack: String): Boolean {
        var i = 0
        var j = 0
        while (i < needle.length && j < haystack.length) {
            if (needle[i] == haystack[j]) i++
            j++
        }
        return i == needle.length
    }

    fun levenshtein(a: String, b: String, maxLimit: Int = Int.MAX_VALUE): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        if (kotlin.math.abs(a.length - b.length) > maxLimit) return maxLimit + 1

        var prev = IntArray(b.length + 1) { it }
        var curr = IntArray(b.length + 1)

        for (i in 1..a.length) {
            curr[0] = i
            var rowMin = curr[0]
            val ca = a[i - 1]
            for (j in 1..b.length) {
                val cost = if (ca == b[j - 1]) 0 else 1
                curr[j] = min(min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
                if (curr[j] < rowMin) rowMin = curr[j]
            }
            if (rowMin > maxLimit) return maxLimit + 1
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[b.length]
    }
}
