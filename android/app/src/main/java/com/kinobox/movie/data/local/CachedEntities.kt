package com.kinobox.movie.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.kinobox.movie.data.api.EpisodeItem
import com.kinobox.movie.data.api.HomeFeed
import com.kinobox.movie.data.api.HomeSection
import com.kinobox.movie.data.api.SeasonInfo
import com.kinobox.movie.data.api.SubjectItem
import org.json.JSONArray
import org.json.JSONObject

@Entity(tableName = "cached_feeds")
data class CachedFeedEntity(
    @PrimaryKey val cacheKey: String,
    val payloadJson: String,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "cached_subjects")
data class CachedSubjectEntity(
    @PrimaryKey val subjectId: String,
    val title: String,
    val coverUrl: String,
    val backdropUrl: String,
    val subjectType: Int,
    val releaseYear: String,
    val rating: String,
    val genre: String,
    val description: String,
    val durationMinutes: Int,
    val seasonsJson: String = "",
    val updatedAt: Long = System.currentTimeMillis()
) {
    fun toSubjectItem(): SubjectItem = SubjectItem(
        subjectId = subjectId,
        title = title,
        coverUrl = coverUrl,
        backdropUrl = backdropUrl,
        subjectType = subjectType,
        releaseYear = releaseYear,
        rating = rating,
        genre = genre,
        description = description,
        durationMinutes = durationMinutes
    )

    fun toSeasons(): List<SeasonInfo> {
        if (seasonsJson.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(seasonsJson)
            (0 until arr.length()).mapNotNull { i ->
                val obj = arr.optJSONObject(i) ?: return@mapNotNull null
                val seNum = obj.optInt("se", 1)
                val epArr = obj.optJSONArray("eps") ?: JSONArray()
                val eps = (0 until epArr.length()).mapNotNull { j ->
                    val eObj = epArr.optJSONObject(j) ?: return@mapNotNull null
                    EpisodeItem(
                        season = seNum,
                        episode = eObj.optInt("ep", j + 1),
                        title = eObj.optString("title", "Episode ${j + 1}"),
                        durationMinutes = eObj.optInt("dur", 0)
                    )
                }
                SeasonInfo(seasonNumber = seNum, episodeCount = eps.size, episodes = eps)
            }
        }.getOrDefault(emptyList())
    }

    companion object {
        fun from(item: SubjectItem, seasons: List<SeasonInfo> = emptyList()): CachedSubjectEntity {
            val seasonsArr = JSONArray()
            seasons.forEach { s ->
                val epArr = JSONArray()
                s.episodes.forEach { e ->
                    epArr.put(
                        JSONObject()
                            .put("ep", e.episode)
                            .put("title", e.title)
                            .put("dur", e.durationMinutes)
                    )
                }
                seasonsArr.put(
                    JSONObject()
                        .put("se", s.seasonNumber)
                        .put("eps", epArr)
                )
            }
            return CachedSubjectEntity(
                subjectId = item.subjectId,
                title = item.title,
                coverUrl = item.coverUrl,
                backdropUrl = item.backdropUrl,
                subjectType = item.subjectType,
                releaseYear = item.releaseYear,
                rating = item.rating,
                genre = item.genre,
                description = item.description,
                durationMinutes = item.durationMinutes,
                seasonsJson = if (seasons.isNotEmpty()) seasonsArr.toString() else ""
            )
        }
    }
}

@Entity(tableName = "watchlist")
data class WatchlistEntity(
    @PrimaryKey val subjectId: String,
    val title: String,
    val coverUrl: String,
    val backdropUrl: String,
    val subjectType: Int,
    val releaseYear: String,
    val rating: String,
    val addedAt: Long = System.currentTimeMillis()
) {
    fun toSubjectItem(): SubjectItem = SubjectItem(
        subjectId = subjectId,
        title = title,
        coverUrl = coverUrl,
        backdropUrl = backdropUrl,
        subjectType = subjectType,
        releaseYear = releaseYear,
        rating = rating
    )
}

object FeedCacheSerializer {
    fun toJson(feed: HomeFeed): String {
        val root = JSONObject()
        feed.hero?.let { root.put("hero", subjectToJson(it)) }
        val secs = JSONArray()
        feed.sections.forEach { sec ->
            val itemsArr = JSONArray()
            sec.items.forEach { itemsArr.put(subjectToJson(it)) }
            secs.put(JSONObject().put("title", sec.title).put("items", itemsArr))
        }
        root.put("sections", secs)
        return root.toString()
    }

    fun fromJson(raw: String): HomeFeed? = runCatching {
        val root = JSONObject(raw)
        val hero = root.optJSONObject("hero")?.let { jsonToSubject(it) }
        val secsArr = root.optJSONArray("sections") ?: JSONArray()
        val sections = (0 until secsArr.length()).mapNotNull { i ->
            val sObj = secsArr.optJSONObject(i) ?: return@mapNotNull null
            val itemsArr = sObj.optJSONArray("items") ?: JSONArray()
            val items = (0 until itemsArr.length()).mapNotNull { j ->
                itemsArr.optJSONObject(j)?.let { jsonToSubject(it) }
            }
            if (items.isEmpty()) null else HomeSection(sObj.optString("title", "Featured"), items)
        }
        HomeFeed(hero = hero, sections = sections)
    }.getOrNull()

    private fun subjectToJson(s: SubjectItem): JSONObject = JSONObject()
        .put("subjectId", s.subjectId)
        .put("title", s.title)
        .put("coverUrl", s.coverUrl)
        .put("backdropUrl", s.backdropUrl)
        .put("subjectType", s.subjectType)
        .put("releaseYear", s.releaseYear)
        .put("rating", s.rating)
        .put("genre", s.genre)
        .put("description", s.description)
        .put("durationMinutes", s.durationMinutes)

    private fun jsonToSubject(o: JSONObject): SubjectItem = SubjectItem(
        subjectId = o.optString("subjectId"),
        title = o.optString("title"),
        coverUrl = o.optString("coverUrl"),
        backdropUrl = o.optString("backdropUrl"),
        subjectType = o.optInt("subjectType", 1),
        releaseYear = o.optString("releaseYear"),
        rating = o.optString("rating"),
        genre = o.optString("genre"),
        description = o.optString("description"),
        durationMinutes = o.optInt("durationMinutes", 0)
    )
}
