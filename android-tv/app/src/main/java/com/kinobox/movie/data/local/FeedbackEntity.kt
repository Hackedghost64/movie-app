package com.kinobox.movie.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "user_feedback")
data class FeedbackEntity(
    @PrimaryKey val subjectId: String,
    val sentiment: Int, // 2 = LOVE, 1 = LIKE, -1 = DISLIKE
    val updatedAt: Long = System.currentTimeMillis()
) {
    companion object {
        const val SENTIMENT_LOVE = 2
        const val SENTIMENT_LIKE = 1
        const val SENTIMENT_DISLIKE = -1
    }
}
