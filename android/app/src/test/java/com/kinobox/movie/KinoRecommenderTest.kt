package com.kinobox.movie

import com.kinobox.movie.data.KinoRecommender
import com.kinobox.movie.data.api.SubjectItem
import com.kinobox.movie.data.local.FeedbackEntity
import com.kinobox.movie.data.local.WatchProgressEntity
import com.kinobox.movie.data.local.WatchlistEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KinoRecommenderTest {

    private val catalog = listOf(
        SubjectItem("m1", "John Wick", "", subjectType = 1, rating = "7.8", genre = "Action, Thriller"),
        SubjectItem("m2", "Nobody", "", subjectType = 1, rating = "7.4", genre = "Action, Thriller"),
        SubjectItem("m3", "The Notebook", "", subjectType = 1, rating = "7.9", genre = "Romance, Drama"),
        SubjectItem("m4", "Extraction", "", subjectType = 1, rating = "7.1", genre = "Action, Crime")
    )

    @Test
    fun completedMovieDrivesBecauseYouFinishedAndExcludesCompletedTitle() {
        val history = listOf(
            WatchProgressEntity(
                key = "m1_movie",
                subjectId = "m1",
                title = "John Wick",
                coverUrl = "",
                subjectType = 1,
                season = 0,
                episode = 0,
                positionMs = 5_600_000L,
                durationMs = 6_000_000L, // 93% completed
                updatedAt = 1000L
            )
        )

        val result = KinoRecommender.recommend(
            candidates = catalog,
            watchHistory = history,
            watchlist = emptyList<WatchlistEntity>()
        )

        assertNotNull(result)
        assertEquals("Because You Finished John Wick", result!!.sectionTitle)
        assertFalse(result.items.any { it.subjectId == "m1" })
        assertEquals("m2", result.items.first().subjectId)
    }

    @Test
    fun completedMovieHidesFromContinueWatching() {
        val finished = WatchProgressEntity(
            key = "m1_movie",
            subjectId = "m1",
            title = "John Wick",
            coverUrl = "",
            subjectType = 1,
            season = 0,
            episode = 0,
            positionMs = 5_700_000L,
            durationMs = 6_000_000L // 95%
        )
        val inProgress = finished.copy(positionMs = 1_500_000L) // 25%

        assertFalse(KinoRecommender.shouldShowInContinueWatching(finished))
        assertTrue(KinoRecommender.shouldShowInContinueWatching(inProgress))
    }

    @Test
    fun feedbackLoveBoostsAndDislikeExcludes() {
        val feedback = listOf(
            FeedbackEntity("m1", FeedbackEntity.SENTIMENT_LOVE),
            FeedbackEntity("m3", FeedbackEntity.SENTIMENT_DISLIKE)
        )
        val result = KinoRecommender.recommend(
            candidates = catalog,
            watchHistory = emptyList(),
            watchlist = emptyList(),
            feedback = feedback
        )
        assertNotNull(result)
        assertEquals("Because You Loved John Wick", result!!.sectionTitle)
        assertFalse(result.items.any { it.subjectId == "m3" })
        assertEquals("m2", result.items.first().subjectId)
    }
}
