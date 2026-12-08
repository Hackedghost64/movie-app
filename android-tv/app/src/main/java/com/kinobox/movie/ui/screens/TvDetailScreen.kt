package com.kinobox.movie.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.kinobox.movie.data.KinoRepository
import com.kinobox.movie.data.api.EpisodeItem
import com.kinobox.movie.data.api.MovieBoxApi
import com.kinobox.movie.data.api.SeasonInfo
import com.kinobox.movie.data.api.SubjectItem
import com.kinobox.movie.data.download.DownloadManager
import com.kinobox.movie.data.download.DownloadRequest
import com.kinobox.movie.data.local.FeedbackEntity
import com.kinobox.movie.data.local.WatchProgressDao
import com.kinobox.movie.data.local.WatchProgressEntity
import com.kinobox.movie.ui.components.TechBadge
import com.kinobox.movie.ui.components.TvFilterPill
import com.kinobox.movie.ui.components.TvFocusContainer
import com.kinobox.movie.ui.components.TvHeroButton
import com.kinobox.movie.ui.components.TvPosterCard
import com.kinobox.movie.ui.theme.KinoGold
import com.kinobox.movie.ui.theme.KinoIvory
import com.kinobox.movie.ui.theme.KinoSignal
import com.kinobox.movie.ui.theme.KinoSlate
import com.kinobox.movie.ui.theme.KinoSuccess
import com.kinobox.movie.ui.theme.KinoSurface
import com.kinobox.movie.ui.theme.KinoTechMono
import com.kinobox.movie.ui.theme.KinoTypography
import com.kinobox.movie.ui.theme.KinoVoid
import kotlinx.coroutines.launch

@Composable
fun TvDetailScreen(
    subjectId: String,
    api: MovieBoxApi,
    repository: KinoRepository,
    downloadManager: DownloadManager,
    watchProgressDao: WatchProgressDao,
    onBack: () -> Unit,
    onOpenDetail: (String) -> Unit,
    onPlay: (subjectId: String, title: String, coverUrl: String, subjectType: Int, season: Int, episode: Int) -> Unit
) {
    val initialPeek = remember(subjectId) { repository.peekSubjectSync(subjectId) }
    var subject by remember(subjectId) { mutableStateOf(initialPeek?.subject) }
    var seasons by remember(subjectId) { mutableStateOf(initialPeek?.seasons.orEmpty()) }
    var selectedSeasonIdx by remember(subjectId) { mutableIntStateOf(0) }
    var isLoading by remember(subjectId) { mutableStateOf(initialPeek == null) }
    var statusNotice by remember(subjectId) { mutableStateOf<String?>(null) }
    var resumeProgress by remember(subjectId) { mutableStateOf<WatchProgressEntity?>(null) }

    val inWatchlist by repository.observeInWatchlist(subjectId).collectAsState(initial = false)
    val feedbackSentiment by repository.observeFeedback(subjectId).collectAsState(initial = null)
    val homeFeed by repository.homeFeed.collectAsState()
    val scope = rememberCoroutineScope()
    val playButtonFocusRequester = remember { FocusRequester() }

    BackHandler(onBack = onBack)

    LaunchedEffect(subjectId) {
        isLoading = true
        resumeProgress = runCatching { watchProgressDao.getLatestForSubject(subjectId) }.getOrNull()
        val bundle = repository.getDetailFast(subjectId)
        subject = bundle.subject
        seasons = bundle.seasons
        if (bundle.seasons.isNotEmpty() && resumeProgress != null) {
            val savedIdx = bundle.seasons.indexOfFirst { it.seasonNumber == resumeProgress!!.season }
            if (savedIdx >= 0) selectedSeasonIdx = savedIdx
        }
        isLoading = false
        runCatching { playButtonFocusRequester.requestFocus() }
    }

    val item = subject
    val currentSeason: SeasonInfo? = seasons.getOrNull(selectedSeasonIdx)
    val relatedItems = remember(homeFeed, item) {
        val all = homeFeed?.sections?.flatMap { it.items }.orEmpty()
            .distinctBy { it.subjectId }
            .filter { it.subjectId != subjectId }
        if (item == null) all.take(12)
        else {
            val sameType = all.filter { it.isSeries == item.isSeries }
            (sameType.filter { candidate ->
                item.genre.split(",", " ").any { g -> g.length > 3 && candidate.genre.contains(g, ignoreCase = true) }
            } + sameType).distinctBy { it.subjectId }.take(12)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(KinoVoid)
    ) {
        // Full-bleed Right Backdrop
        if (item != null) {
            Row(modifier = Modifier.fillMaxSize()) {
                Spacer(modifier = Modifier.weight(0.26f))
                Box(
                    modifier = Modifier
                        .weight(0.74f)
                        .fillMaxHeight()
                ) {
                    AsyncImage(
                        model = item.backdropUrl.ifBlank { item.coverUrl },
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        alignment = Alignment.TopCenter,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }

        // Two-axis cinematic gradient scrim
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0.0f to KinoVoid,
                        0.38f to KinoVoid,
                        0.72f to KinoVoid.copy(alpha = 0.72f),
                        1.0f to KinoVoid.copy(alpha = 0.25f)
                    )
                )
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to KinoVoid.copy(alpha = 0.35f),
                        0.50f to KinoVoid.copy(alpha = 0.15f),
                        0.82f to KinoVoid,
                        1.0f to KinoVoid
                    )
                )
        )

        if (isLoading && item == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = KinoSignal)
            }
        } else if (item != null) {
            val targetSeason = if (item.isSeries) {
                resumeProgress?.season?.takeIf { it > 0 } ?: (currentSeason?.seasonNumber ?: 1)
            } else 0
            val targetEpisode = if (item.isSeries) {
                resumeProgress?.episode?.takeIf { it > 0 } ?: 1
            } else 0

            val playLabel = when {
                item.isSeries && resumeProgress != null && resumeProgress!!.season > 0 ->
                    "Resume S${resumeProgress!!.season} E${resumeProgress!!.episode}"
                item.isSeries -> "Play S${currentSeason?.seasonNumber ?: 1} E1"
                resumeProgress != null && resumeProgress!!.positionMs > 5000L -> "Resume Film"
                else -> "Play Film"
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 26.dp, bottom = 48.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp)
            ) {
                // ── Top Back Bar + Editorial Hero ───────────────────────────
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 42.dp)
                    ) {
                        TvFocusContainer(
                            onClick = onBack,
                            shape = RoundedCornerShape(24.dp),
                            focusedScale = 1.06f
                        ) { isFocused ->
                            Row(
                                modifier = Modifier
                                    .background(if (isFocused) KinoSignal else Color.Black.copy(alpha = 0.55f))
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = "Back",
                                    tint = KinoIvory,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Back",
                                    style = KinoTypography.labelLarge.copy(color = KinoIvory)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(22.dp))

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(28.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            // Crisp Poster Card
                            Box(
                                modifier = Modifier
                                    .width(172.dp)
                                    .height(256.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(12.dp))
                                    .background(KinoSurface)
                            ) {
                                AsyncImage(
                                    model = item.coverUrl.ifBlank { item.backdropUrl },
                                    contentDescription = item.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }

                            // Editorial Metadata & Focusable Actions
                            Column(modifier = Modifier.weight(1f).widthIn(max = 680.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(KinoSignal)
                                            .padding(horizontal = 8.dp, vertical = 3.dp)
                                    ) {
                                        Text(
                                            text = if (item.isSeries) "TV SERIES" else "MOVIE",
                                            style = KinoTechMono.copy(color = KinoIvory, fontWeight = FontWeight.Black)
                                        )
                                    }
                                    if (item.rating.isNotBlank()) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Rounded.Star, null, tint = KinoGold, modifier = Modifier.size(14.dp))
                                            Spacer(modifier = Modifier.width(3.dp))
                                            Text(item.rating, style = KinoTechMono.copy(color = KinoGold, fontSize = 12.sp))
                                        }
                                    }
                                    if (item.releaseYear.isNotBlank()) TechBadge(text = item.releaseYear)
                                    if (item.durationMinutes > 0) TechBadge(text = "${item.durationMinutes}m")
                                    if (seasons.isNotEmpty()) TechBadge(text = "${seasons.size} Seasons")
                                    TechBadge(text = "1080P HD")
                                }

                                Spacer(modifier = Modifier.height(10.dp))

                                Text(
                                    text = item.title,
                                    style = KinoTypography.displaySmall.copy(
                                        color = KinoIvory,
                                        fontWeight = FontWeight.Black,
                                        fontSize = 34.sp,
                                        lineHeight = 38.sp
                                    ),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )

                                if (item.genre.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = item.genre,
                                        style = KinoTypography.labelMedium.copy(color = KinoGold),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                if (item.description.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Text(
                                        text = item.description,
                                        style = KinoTypography.bodyMedium.copy(
                                            color = KinoIvory.copy(alpha = 0.84f),
                                            lineHeight = 20.sp
                                        ),
                                        maxLines = 4,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Spacer(modifier = Modifier.height(20.dp))

                                // Focusable CTA Bar
                                Row(
                                    modifier = Modifier.focusGroup(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    TvHeroButton(
                                        text = playLabel,
                                        icon = Icons.Rounded.PlayArrow,
                                        isPrimary = true,
                                        modifier = Modifier.focusRequester(playButtonFocusRequester),
                                        onClick = {
                                            onPlay(
                                                item.subjectId,
                                                item.title,
                                                item.coverUrl,
                                                item.subjectType,
                                                targetSeason,
                                                targetEpisode
                                            )
                                        }
                                    )
                                    TvHeroButton(
                                        text = if (inWatchlist) "In My List" else "My List",
                                        icon = if (inWatchlist) Icons.Rounded.Check else Icons.Rounded.Add,
                                        accentIconColor = if (inWatchlist) KinoSuccess else KinoIvory,
                                        activeBorderColor = if (inWatchlist) KinoSuccess else null,
                                        onClick = {
                                            scope.launch { repository.toggleWatchlist(item, inWatchlist) }
                                        }
                                    )
                                    TvHeroButton(
                                        text = "Love",
                                        icon = Icons.Rounded.ThumbUp,
                                        accentIconColor = if (feedbackSentiment == FeedbackEntity.SENTIMENT_LOVE) KinoGold else KinoIvory,
                                        activeBorderColor = if (feedbackSentiment == FeedbackEntity.SENTIMENT_LOVE) KinoGold else null,
                                        onClick = {
                                            scope.launch {
                                                repository.setFeedback(item.subjectId, feedbackSentiment, FeedbackEntity.SENTIMENT_LOVE)
                                            }
                                        }
                                    )
                                    TvHeroButton(
                                        text = "Download",
                                        icon = Icons.Rounded.Download,
                                        onClick = {
                                            scope.launch {
                                                statusNotice = "Queueing download..."
                                                runCatching {
                                                    val res = api.getDownloadResources(item.subjectId, targetSeason, targetEpisode)
                                                    val best = res.firstOrNull()
                                                    if (best != null) {
                                                        downloadManager.enqueue(
                                                            DownloadRequest(
                                                                subjectId = item.subjectId,
                                                                title = item.title,
                                                                coverUrl = item.coverUrl,
                                                                season = targetSeason,
                                                                episode = targetEpisode,
                                                                resolution = best.resolution,
                                                                url = best.url,
                                                                cookie = best.cookie
                                                            )
                                                        )
                                                        statusNotice = "Queued ${item.title} (${best.resolution})"
                                                    } else {
                                                        statusNotice = "No downloadable stream found"
                                                    }
                                                }.onFailure {
                                                    statusNotice = "Download failed: ${it.message}"
                                                }
                                            }
                                        }
                                    )
                                }

                                if (statusNotice != null) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Text(
                                        text = statusNotice!!,
                                        style = KinoTechMono.copy(color = KinoGold, fontSize = 12.sp)
                                    )
                                }
                            }
                        }
                    }
                }

                // ── Seasons & Episodes Carousel (Series Only) ───────────────
                if (item.isSeries && seasons.isNotEmpty()) {
                    item {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 42.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    text = "Episodes",
                                    style = KinoTypography.titleLarge.copy(color = KinoIvory, fontWeight = FontWeight.ExtraBold)
                                )
                                LazyRow(
                                    modifier = Modifier.focusGroup(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    itemsIndexed(seasons) { idx, season ->
                                        TvFilterPill(
                                            label = "Season ${season.seasonNumber}",
                                            selected = idx == selectedSeasonIdx,
                                            onClick = { selectedSeasonIdx = idx }
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(12.dp))

                            val eps = currentSeason?.episodes.orEmpty()
                            LazyRow(
                                modifier = Modifier.focusGroup(),
                                contentPadding = PaddingValues(horizontal = 42.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                items(eps, key = { "S${it.season}E${it.episode}" }) { ep ->
                                    TvEpisodeCard(
                                        episode = ep,
                                        backdropUrl = item.backdropUrl.ifBlank { item.coverUrl },
                                        onPlay = {
                                            onPlay(
                                                item.subjectId,
                                                item.title,
                                                item.coverUrl,
                                                item.subjectType,
                                                ep.season,
                                                ep.episode
                                            )
                                        },
                                        onDownload = {
                                            scope.launch {
                                                statusNotice = "Queueing S${ep.season}E${ep.episode}..."
                                                runCatching {
                                                    val res = api.getDownloadResources(item.subjectId, ep.season, ep.episode)
                                                    val best = res.firstOrNull()
                                                    if (best != null) {
                                                        downloadManager.enqueue(
                                                            DownloadRequest(
                                                                subjectId = item.subjectId,
                                                                title = item.title,
                                                                coverUrl = item.coverUrl,
                                                                season = ep.season,
                                                                episode = ep.episode,
                                                                resolution = best.resolution,
                                                                url = best.url,
                                                                cookie = best.cookie
                                                            )
                                                        )
                                                        statusNotice = "Queued S${ep.season}E${ep.episode} (${best.resolution})"
                                                    } else {
                                                        statusNotice = "No downloadable stream found"
                                                    }
                                                }
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                // ── More Like This ──────────────────────────────────────────
                if (relatedItems.isNotEmpty()) {
                    item {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = "More Like This",
                                style = KinoTypography.titleLarge.copy(color = KinoIvory, fontWeight = FontWeight.ExtraBold),
                                modifier = Modifier.padding(horizontal = 42.dp)
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            LazyRow(
                                modifier = Modifier.focusGroup(),
                                contentPadding = PaddingValues(horizontal = 42.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                items(relatedItems, key = { it.subjectId }) { rel ->
                                    TvPosterCard(
                                        item = rel,
                                        onClick = { onOpenDetail(rel.subjectId) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TvEpisodeCard(
    episode: EpisodeItem,
    backdropUrl: String,
    onPlay: () -> Unit,
    onDownload: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(264.dp)
            .focusGroup(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        TvFocusContainer(
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp),
            onClick = onPlay,
            onMenuOrLongClick = onDownload,
            shape = RoundedCornerShape(10.dp),
            focusedScale = 1.05f
        ) { isFocused ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(KinoSurface)
            ) {
                AsyncImage(
                    model = backdropUrl,
                    contentDescription = episode.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.0f to Color.Black.copy(alpha = 0.25f),
                                1.0f to Color(0xF00D0D0F)
                            )
                        )
                )

                // Top-left Episode Badge
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(if (isFocused) KinoSignal else Color.Black.copy(alpha = 0.7f))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = "E${episode.episode}",
                        style = KinoTechMono.copy(color = KinoIvory, fontWeight = FontWeight.Black, fontSize = 11.sp)
                    )
                }

                // Center Play Pill
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(if (isFocused) KinoSignal else Color.Black.copy(alpha = 0.65f))
                        .border(1.2.dp, KinoIvory.copy(alpha = 0.7f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.PlayArrow, null, tint = KinoIvory, modifier = Modifier.size(24.dp))
                }

                // Title & Duration
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(10.dp)
                ) {
                    Text(
                        text = episode.title.ifBlank { "Episode ${episode.episode}" },
                        style = KinoTypography.titleSmall.copy(color = KinoIvory, fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (episode.durationMinutes > 0) {
                        Text(
                            text = "${episode.durationMinutes} min",
                            style = KinoTechMono.copy(color = KinoSlate, fontSize = 10.sp)
                        )
                    }
                }
            }
        }
    }
}
