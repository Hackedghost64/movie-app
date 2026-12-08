package com.kinobox.movie.data.api

data class SubjectItem(
    val subjectId: String,
    val title: String,
    val coverUrl: String,
    val backdropUrl: String = "",
    val subjectType: Int = 1, // 1 = Movie, 2 = Series
    val releaseYear: String = "",
    val rating: String = "",
    val genre: String = "",
    val description: String = "",
    val durationMinutes: Int = 0,
    val detailPath: String = "",
    val hasResource: Boolean = true,
    val isRelatedSuggestion: Boolean = false
) {
    val isSeries: Boolean get() = subjectType == 2 || subjectType == 7
}

data class HomeSection(
    val title: String,
    val items: List<SubjectItem>
)

data class HomeFeed(
    val hero: SubjectItem?,
    val sections: List<HomeSection>
)

data class SeasonInfo(
    val seasonNumber: Int,
    val episodeCount: Int,
    val episodes: List<EpisodeItem>
)

data class EpisodeItem(
    val season: Int,
    val episode: Int,
    val title: String,
    val durationMinutes: Int = 0
)

data class StreamSource(
    val url: String,
    val format: String, // MP4, HLS, DASH
    val resolution: String,
    val sizeBytes: Long = 0L,
    val cookie: String? = null
)

data class SubtitleTrack(
    val language: String,
    val url: String
)

data class PlayInfoResult(
    val streams: List<StreamSource>,
    val subtitles: List<SubtitleTrack>
)

data class DownloadResource(
    val url: String,
    val resolution: String,
    val sizeBytes: Long = 0L,
    val season: Int = 0,
    val episode: Int = 0,
    val cookie: String? = null
)
