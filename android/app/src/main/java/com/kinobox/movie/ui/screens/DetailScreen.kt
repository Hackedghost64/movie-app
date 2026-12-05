package com.kinobox.movie.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.kinobox.movie.data.KinoRepository
import com.kinobox.movie.data.api.EpisodeItem
import com.kinobox.movie.data.api.KinoErrorCode
import com.kinobox.movie.data.api.KinoException
import com.kinobox.movie.data.api.MovieBoxApi
import com.kinobox.movie.data.api.SeasonInfo
import com.kinobox.movie.data.api.SubjectItem
import com.kinobox.movie.data.download.DownloadManager
import com.kinobox.movie.data.download.DownloadRequest
import com.kinobox.movie.data.local.FeedbackEntity
import com.kinobox.movie.ui.components.KinoShimmerBrush
import com.kinobox.movie.ui.components.TechBadge
import com.kinobox.movie.ui.theme.KinoBorder
import com.kinobox.movie.ui.theme.KinoElevated
import com.kinobox.movie.ui.theme.KinoGold
import com.kinobox.movie.ui.theme.KinoIvory
import com.kinobox.movie.ui.theme.KinoSignal
import com.kinobox.movie.ui.theme.KinoSlate
import com.kinobox.movie.ui.theme.KinoSquircleShape
import com.kinobox.movie.ui.theme.KinoSurface
import com.kinobox.movie.ui.theme.KinoTechMono
import com.kinobox.movie.ui.theme.KinoTypography
import com.kinobox.movie.ui.theme.KinoVoid
import kotlinx.coroutines.launch

@Composable
fun DetailScreen(
    subjectId: String,
    api: MovieBoxApi,
    repository: KinoRepository,
    downloadManager: DownloadManager,
    onBack: () -> Unit,
    onPlay: (subjectId: String, title: String, coverUrl: String, subjectType: Int, season: Int, episode: Int) -> Unit,
    onOpenDownloads: () -> Unit
) {
    val initialPeek = remember(subjectId) { repository.peekSubjectSync(subjectId) }
    var subject by remember(subjectId) { mutableStateOf(initialPeek?.subject) }
    var seasons by remember(subjectId) { mutableStateOf(initialPeek?.seasons.orEmpty()) }
    var selectedSeasonIdx by remember(subjectId) { mutableIntStateOf(0) }
    val selectedEpisodeNumbers = remember(subjectId) { mutableStateListOf<Int>() }
    var isLoading by remember(subjectId) { mutableStateOf(initialPeek == null) }
    var isQueueing by remember(subjectId) { mutableStateOf(false) }
    var actionError by remember(subjectId) { mutableStateOf<String?>(null) }
    val inWatchlist by repository.observeInWatchlist(subjectId).collectAsState(initial = false)
    val feedbackSentiment by repository.observeFeedback(subjectId).collectAsState(initial = null)
    val scope = rememberCoroutineScope()

    LaunchedEffect(subjectId) {
        isLoading = true
        actionError = null
        val bundle = repository.getDetailFast(subjectId)
        subject = bundle.subject
        seasons = bundle.seasons
        if (bundle.subject == null && bundle.error != null) {
            actionError = bundle.error
        }
        isLoading = false
    }

    val currentSeason = seasons.getOrNull(selectedSeasonIdx)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(KinoVoid)
    ) {
        if (isLoading && subject == null) {
            DetailSkeleton()
        } else {
            val item = subject
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 96.dp)
            ) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(300.dp)
                    ) {
                        AsyncImage(
                            model = item?.backdropUrl?.ifBlank { item.coverUrl },
                            contentDescription = item?.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        0.0f to KinoVoid.copy(alpha = 0.45f),
                                        0.35f to Color.Transparent,
                                        0.75f to KinoVoid.copy(alpha = 0.55f),
                                        1.0f to KinoVoid
                                    )
                                )
                        )
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(12.dp)
                                .clip(KinoSquircleShape(12.dp))
                                .background(KinoVoid.copy(alpha = 0.72f))
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = KinoIvory)
                        }
                    }
                }

                if (item != null) {
                    item {
                        Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                            Text(text = item.title, style = KinoTypography.headlineMedium, color = KinoIvory)
                            val inlineMeta = listOfNotNull(
                                item.releaseYear.takeIf { it.isNotBlank() },
                                if (item.isSeries) "Series" else "Movie",
                                item.genre.split(",").firstOrNull()?.trim()?.takeIf { it.isNotBlank() },
                                item.rating.takeIf { it.isNotBlank() }?.let { "★ $it" }
                            ).joinToString("  ·  ")
                            if (inlineMeta.isNotBlank()) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(text = inlineMeta, style = KinoTypography.bodySmall, color = KinoIvory.copy(alpha = 0.78f))
                            }
                            if (item.description.isNotBlank()) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(text = item.description, style = KinoTypography.bodyMedium, color = KinoSlate)
                            } else if (isLoading) {
                                Spacer(modifier = Modifier.height(8.dp))
                                val shimmer = KinoShimmerBrush()
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(44.dp)
                                        .clip(KinoSquircleShape(10.dp))
                                        .background(shimmer)
                                )
                            }
                            if (actionError != null) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = actionError!!,
                                    style = KinoTechMono,
                                    color = KinoSignal
                                )
                            }
                            Spacer(modifier = Modifier.height(14.dp))

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        val s = if (item.isSeries) (currentSeason?.seasonNumber ?: 1) else 0
                                        val e = if (item.isSeries) 1 else 0
                                        onPlay(item.subjectId, item.title, item.coverUrl, item.subjectType, s, e)
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = KinoIvory, contentColor = KinoVoid),
                                    shape = KinoSquircleShape(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Play", style = KinoTypography.labelLarge.copy(color = KinoVoid))
                                }

                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            repository.toggleWatchlist(item, inWatchlist)
                                        }
                                    },
                                    shape = KinoSquircleShape(10.dp),
                                    border = BorderStroke(1.dp, KinoBorder),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = KinoElevated,
                                        contentColor = KinoIvory
                                    )
                                ) {
                                    Icon(
                                        if (inWatchlist) Icons.Default.Check else Icons.Default.Add,
                                        contentDescription = "My List",
                                        tint = if (inWatchlist) KinoGold else KinoIvory,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(if (inWatchlist) "Saved" else "My List", style = KinoTypography.labelLarge)
                                }

                                if (!item.isSeries) {
                                    OutlinedButton(
                                        enabled = !isQueueing,
                                        onClick = {
                                            scope.launch {
                                                isQueueing = true
                                                actionError = null
                                                try {
                                                    val res = api.getDownloadResources(item.subjectId, season = 0, epFrom = 1, epTo = 1)
                                                    val bestRes = res.firstOrNull()
                                                    val bestPlay = if (bestRes == null) api.getPlayInfo(item.subjectId, 0, 0).streams.firstOrNull() else null
                                                    val url = bestRes?.url ?: bestPlay?.url
                                                    val cookie = bestRes?.cookie ?: bestPlay?.cookie
                                                    if (!url.isNullOrBlank()) {
                                                        downloadManager.enqueue(
                                                            DownloadRequest(
                                                                subjectId = item.subjectId,
                                                                title = item.title,
                                                                coverUrl = item.coverUrl,
                                                                season = 0,
                                                                episode = 0,
                                                                resolution = bestRes?.resolution ?: bestPlay?.resolution ?: "1080p",
                                                                url = url,
                                                                cookie = cookie
                                                            )
                                                        )
                                                        onOpenDownloads()
                                                    } else {
                                                        actionError = "${KinoErrorCode.ERR_STREAM_NOT_FOUND.code}: No downloadable stream found"
                                                    }
                                                } catch (e: KinoException) {
                                                    actionError = e.displayMessage
                                                } catch (e: Exception) {
                                                    actionError = "${KinoErrorCode.ERR_API_HTTP.code}: ${e.message ?: "Download lookup failed"}"
                                                } finally {
                                                    isQueueing = false
                                                }
                                            }
                                        },
                                        shape = KinoSquircleShape(10.dp),
                                        border = BorderStroke(1.dp, KinoGold.copy(alpha = 0.6f))
                                    ) {
                                        Icon(Icons.Default.Download, contentDescription = "Download", tint = KinoGold, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val isLoved = feedbackSentiment == FeedbackEntity.SENTIMENT_LOVE
                                val isLiked = feedbackSentiment == FeedbackEntity.SENTIMENT_LIKE
                                val isDisliked = feedbackSentiment == FeedbackEntity.SENTIMENT_DISLIKE
                                FeedbackPill(
                                    icon = if (isLoved) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                    label = "Love this",
                                    selected = isLoved,
                                    accent = KinoGold,
                                    onClick = {
                                        scope.launch {
                                            repository.setFeedback(item.subjectId, feedbackSentiment, FeedbackEntity.SENTIMENT_LOVE)
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                                FeedbackPill(
                                    icon = Icons.Default.ThumbUp,
                                    label = "Like",
                                    selected = isLiked,
                                    accent = KinoIvory,
                                    onClick = {
                                        scope.launch {
                                            repository.setFeedback(item.subjectId, feedbackSentiment, FeedbackEntity.SENTIMENT_LIKE)
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                                FeedbackPill(
                                    icon = Icons.Default.ThumbDown,
                                    label = "Dislike",
                                    selected = isDisliked,
                                    accent = KinoSignal,
                                    onClick = {
                                        scope.launch {
                                            repository.setFeedback(item.subjectId, feedbackSentiment, FeedbackEntity.SENTIMENT_DISLIKE)
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    if (seasons.isNotEmpty()) {
                        item {
                            Spacer(modifier = Modifier.height(14.dp))
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(seasons.indices.toList()) { idx ->
                                    val season = seasons[idx]
                                    val selected = idx == selectedSeasonIdx
                                    FilterChip(
                                        selected = selected,
                                        onClick = {
                                            selectedSeasonIdx = idx
                                            selectedEpisodeNumbers.clear()
                                        },
                                        shape = KinoSquircleShape(18.dp),
                                        label = { Text("Season ${season.seasonNumber}", style = KinoTypography.labelLarge) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = Color.White.copy(alpha = 0.14f),
                                            selectedLabelColor = KinoIvory,
                                            containerColor = Color.Transparent,
                                            labelColor = KinoIvory.copy(alpha = 0.72f)
                                        ),
                                        border = FilterChipDefaults.filterChipBorder(
                                            enabled = true,
                                            selected = selected,
                                            borderColor = Color.White.copy(alpha = 0.16f),
                                            selectedBorderColor = Color.White.copy(alpha = 0.45f)
                                        )
                                    )
                                }
                            }
                        }

                        currentSeason?.let { season ->
                            item {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${season.episodes.size} EPISODES",
                                        style = KinoTechMono,
                                        color = KinoSlate
                                    )
                                    Row {
                                        TextButton(onClick = {
                                            selectedEpisodeNumbers.clear()
                                            selectedEpisodeNumbers.addAll(season.episodes.map { it.episode })
                                        }) {
                                            Text("SELECT ALL", style = KinoTechMono, color = KinoGold)
                                        }
                                        if (selectedEpisodeNumbers.isNotEmpty()) {
                                            TextButton(onClick = { selectedEpisodeNumbers.clear() }) {
                                                Text("CLEAR", style = KinoTechMono, color = KinoSlate)
                                            }
                                        }
                                    }
                                }
                            }

                            items(season.episodes, key = { "${it.season}_${it.episode}" }) { ep ->
                                EpisodeChecklistRow(
                                    episode = ep,
                                    checked = selectedEpisodeNumbers.contains(ep.episode),
                                    onToggle = {
                                        if (selectedEpisodeNumbers.contains(ep.episode)) {
                                            selectedEpisodeNumbers.remove(ep.episode)
                                        } else {
                                            selectedEpisodeNumbers.add(ep.episode)
                                        }
                                    },
                                    onPlay = {
                                        onPlay(
                                            item.subjectId,
                                            item.title,
                                            item.coverUrl,
                                            item.subjectType,
                                            ep.season,
                                            ep.episode
                                        )
                                    }
                                )
                            }
                        }
                    }
                } else if (actionError != null) {
                    item {
                        Text(
                            text = actionError!!,
                            style = KinoTechMono,
                            color = KinoSignal,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            }

            if (selectedEpisodeNumbers.isNotEmpty() && subject != null && currentSeason != null) {
                val item = subject!!
                val seasonNum = currentSeason.seasonNumber
                Button(
                    onClick = {
                        val epsToQueue = selectedEpisodeNumbers.sorted()
                        selectedEpisodeNumbers.clear()
                        scope.launch {
                            isQueueing = true
                            actionError = null
                            try {
                                val requests = epsToQueue.mapNotNull { epNum ->
                                    runCatching {
                                        val playInfo = api.getPlayInfo(item.subjectId, seasonNum, epNum)
                                        playInfo.streams.firstOrNull()?.let {
                                            DownloadRequest(
                                                subjectId = item.subjectId,
                                                title = item.title,
                                                coverUrl = item.coverUrl,
                                                season = seasonNum,
                                                episode = epNum,
                                                resolution = it.resolution,
                                                url = it.url,
                                                cookie = it.cookie
                                            )
                                        }
                                    }.getOrNull()
                                }
                                if (requests.isNotEmpty()) {
                                    downloadManager.enqueueBatch(requests)
                                    onOpenDownloads()
                                } else {
                                    actionError = "${KinoErrorCode.ERR_DECOY_ONLY.code}: No unlocked episode streams available"
                                }
                            } finally {
                                isQueueing = false
                            }
                        }
                    },
                    enabled = !isQueueing,
                    colors = ButtonDefaults.buttonColors(containerColor = KinoGold, contentColor = KinoVoid),
                    shape = KinoSquircleShape(12.dp),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(16.dp)
                        .height(48.dp)
                ) {
                    Icon(Icons.Default.Download, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isQueueing) "Queueing…" else "Download Selected (${selectedEpisodeNumbers.size})",
                        style = KinoTypography.labelLarge.copy(color = KinoVoid)
                    )
                }
            }
        }
    }
}

@Composable
private fun FeedbackPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = KinoSquircleShape(10.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(if (selected) accent.copy(alpha = 0.16f) else KinoSurface)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (selected) accent else KinoSlate,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = KinoTypography.labelLarge,
            color = if (selected) accent else KinoIvory.copy(alpha = 0.85f),
            maxLines = 1
        )
    }
}

@Composable
private fun EpisodeChecklistRow(
    episode: EpisodeItem,
    checked: Boolean,
    onToggle: () -> Unit,
    onPlay: () -> Unit
) {
    val shape = KinoSquircleShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 3.dp)
            .clip(shape)
            .background(KinoSurface)
            .border(0.8.dp, if (checked) KinoGold else KinoBorder, shape)
            .clickable(onClick = onPlay)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = { onToggle() },
            colors = CheckboxDefaults.colors(
                checkedColor = KinoGold,
                uncheckedColor = KinoSlate,
                checkmarkColor = KinoVoid
            )
        )
        TechBadge(
            text = "S%02d·E%02d".format(episode.season, episode.episode),
            accent = KinoGold
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = episode.title,
            style = KinoTypography.bodyMedium,
            color = KinoIvory,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        IconButton(onClick = onPlay) {
            Icon(Icons.Default.PlayArrow, contentDescription = "Play", tint = KinoIvory)
        }
    }
}

@Composable
private fun DetailSkeleton() {
    val brush = KinoShimmerBrush()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(KinoVoid)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(250.dp)
                .background(brush)
        )
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(200.dp)
                    .height(24.dp)
                    .clip(KinoSquircleShape(8.dp))
                    .background(brush)
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .clip(KinoSquircleShape(10.dp))
                    .background(brush)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                        .clip(KinoSquircleShape(10.dp))
                        .background(brush)
                )
                Box(
                    modifier = Modifier
                        .width(100.dp)
                        .height(42.dp)
                        .clip(KinoSquircleShape(10.dp))
                        .background(brush)
                )
            }
        }
    }
}
