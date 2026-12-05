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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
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
    var isSelectionMode by remember(subjectId) { mutableStateOf(false) }
    var isLoading by remember(subjectId) { mutableStateOf(initialPeek == null) }
    var isQueueing by remember(subjectId) { mutableStateOf(false) }
    var actionError by remember(subjectId) { mutableStateOf<String?>(null) }
    val inWatchlist by repository.observeInWatchlist(subjectId).collectAsState(initial = false)
    val feedbackSentiment by repository.observeFeedback(subjectId).collectAsState(initial = null)
    val homeFeed by repository.homeFeed.collectAsState()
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
                            .height(230.dp)
                            .clickable(enabled = item != null) {
                                item?.let {
                                    val s = if (it.isSeries) (currentSeason?.seasonNumber ?: 1) else 0
                                    val e = if (it.isSeries) 1 else 0
                                    onPlay(it.subjectId, it.title, it.coverUrl, it.subjectType, s, e)
                                }
                            }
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
                                        0.0f to KinoVoid.copy(alpha = 0.35f),
                                        0.45f to Color.Transparent,
                                        0.85f to KinoVoid.copy(alpha = 0.65f),
                                        1.0f to KinoVoid
                                    )
                                )
                        )
                        if (item != null) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .size(54.dp)
                                    .clip(androidx.compose.foundation.shape.CircleShape)
                                    .background(KinoVoid.copy(alpha = 0.72f))
                                    .border(1.2.dp, Color.White.copy(alpha = 0.85f), androidx.compose.foundation.shape.CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = "Play", tint = KinoIvory, modifier = Modifier.size(32.dp))
                            }
                        }
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(12.dp)
                                .size(36.dp)
                                .clip(androidx.compose.foundation.shape.CircleShape)
                                .background(KinoVoid.copy(alpha = 0.72f))
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Close", tint = KinoIvory, modifier = Modifier.size(20.dp))
                        }
                    }
                }

                if (item != null) {
                    item {
                        Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                            Text(text = item.title, style = KinoTypography.headlineMedium, color = KinoIvory)
                            val commitment = when {
                                item.isSeries && seasons.isNotEmpty() -> "${seasons.size} ${if (seasons.size == 1) "Season" else "Seasons"}"
                                !item.isSeries && item.durationMinutes > 0 -> {
                                    val h = item.durationMinutes / 60
                                    val m = item.durationMinutes % 60
                                    if (h > 0) "${h}h ${m}m" else "${m}m"
                                }
                                else -> if (item.isSeries) "Series" else "Movie"
                            }
                            val inlineMeta = listOfNotNull(
                                item.releaseYear.takeIf { it.isNotBlank() },
                                commitment,
                                item.genre.split(",").firstOrNull()?.trim()?.takeIf { it.isNotBlank() },
                                item.rating.takeIf { it.isNotBlank() }?.let { "★ $it" }
                            ).joinToString("  ·  ")
                            if (inlineMeta.isNotBlank()) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(text = inlineMeta, style = KinoTypography.bodySmall, color = KinoIvory.copy(alpha = 0.78f))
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

                            // Netflix 1:1 stacked full-width Play + Download buttons
                            Button(
                                onClick = {
                                    val s = if (item.isSeries) (currentSeason?.seasonNumber ?: 1) else 0
                                    val e = if (item.isSeries) 1 else 0
                                    onPlay(item.subjectId, item.title, item.coverUrl, item.subjectType, s, e)
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = KinoIvory, contentColor = KinoVoid),
                                shape = KinoSquircleShape(6.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(42.dp)
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Play", style = KinoTypography.labelLarge.copy(color = KinoVoid))
                            }

                            if (!item.isSeries) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Button(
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
                                    shape = KinoSquircleShape(6.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = KinoElevated,
                                        contentColor = KinoIvory
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(42.dp)
                                ) {
                                    Icon(Icons.Default.Download, contentDescription = "Download", modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (isQueueing) "Preparing Download…" else "Download", style = KinoTypography.labelLarge)
                                }
                            }

                            if (item.description.isNotBlank()) {
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(text = item.description, style = KinoTypography.bodyMedium, color = KinoIvory.copy(alpha = 0.85f))
                            } else if (isLoading) {
                                Spacer(modifier = Modifier.height(10.dp))
                                val shimmer = KinoShimmerBrush()
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(44.dp)
                                        .clip(KinoSquircleShape(8.dp))
                                        .background(shimmer)
                                )
                            }

                            Spacer(modifier = Modifier.height(16.dp))
                            // Netflix icon-above-label action strip: My List · Love · Like · Dislike
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly
                            ) {
                                val isLoved = feedbackSentiment == FeedbackEntity.SENTIMENT_LOVE
                                val isLiked = feedbackSentiment == FeedbackEntity.SENTIMENT_LIKE
                                val isDisliked = feedbackSentiment == FeedbackEntity.SENTIMENT_DISLIKE
                                FeedbackPill(
                                    icon = if (inWatchlist) Icons.Default.Check else Icons.Default.Add,
                                    label = if (inWatchlist) "Saved" else "My List",
                                    selected = inWatchlist,
                                    accent = KinoIvory,
                                    onClick = {
                                        scope.launch { repository.toggleWatchlist(item, inWatchlist) }
                                    },
                                    modifier = Modifier.weight(1f)
                                )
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
                                        .padding(horizontal = 16.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${season.episodes.size} Episodes",
                                        style = KinoTypography.titleSmall,
                                        color = KinoIvory
                                    )
                                    Row {
                                        if (isSelectionMode) {
                                            TextButton(onClick = {
                                                selectedEpisodeNumbers.clear()
                                                selectedEpisodeNumbers.addAll(season.episodes.map { it.episode })
                                            }) {
                                                Text("Select All", style = KinoTypography.labelLarge, color = KinoGold)
                                            }
                                            TextButton(onClick = {
                                                selectedEpisodeNumbers.clear()
                                                isSelectionMode = false
                                            }) {
                                                Text("Done", style = KinoTypography.labelLarge, color = KinoSlate)
                                            }
                                        } else {
                                            TextButton(onClick = { isSelectionMode = true }) {
                                                Text("Download Episodes", style = KinoTypography.labelLarge, color = KinoIvory.copy(alpha = 0.8f))
                                            }
                                        }
                                    }
                                }
                            }

                            items(season.episodes, key = { "${it.season}_${it.episode}" }) { ep ->
                                EpisodeChecklistRow(
                                    episode = ep,
                                    selectionMode = isSelectionMode,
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

                    // Netflix "More Like This" poster row
                    item(key = "more_like_this") {
                        val similar = remember(homeFeed, item.subjectId) {
                            val firstGenre = item.genre.split(",").firstOrNull()?.trim().orEmpty()
                            val pool = homeFeed?.sections?.flatMap { it.items }?.distinctBy { it.subjectId }.orEmpty()
                                .filter { it.subjectId != item.subjectId }
                            val matched = if (firstGenre.isNotBlank()) {
                                pool.filter { it.genre.contains(firstGenre, ignoreCase = true) }
                            } else emptyList()
                            (if (matched.size >= 3) matched else pool).take(6)
                        }
                        if (similar.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(18.dp))
                            Text(
                                text = "More Like This",
                                style = KinoTypography.titleMedium,
                                color = KinoIvory,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                            )
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(similar, key = { "sim_${it.subjectId}" }) { rec ->
                                    com.kinobox.movie.ui.components.CinemaPosterCard(
                                        item = rec,
                                        cardWidth = 108.dp,
                                        showTitle = false,
                                        onClick = {
                                            onPlay(rec.subjectId, rec.title, rec.coverUrl, rec.subjectType, if (rec.isSeries) 1 else 0, if (rec.isSeries) 1 else 0)
                                        }
                                    )
                                }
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
    Column(
        modifier = modifier
            .clip(KinoSquircleShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (selected) accent else KinoIvory.copy(alpha = 0.85f),
            modifier = Modifier.size(22.dp)
        )
        Text(
            text = label,
            style = KinoTypography.labelSmall,
            color = if (selected) accent else KinoSlate,
            maxLines = 1
        )
    }
}

@Composable
private fun EpisodeChecklistRow(
    episode: EpisodeItem,
    selectionMode: Boolean,
    checked: Boolean,
    onToggle: () -> Unit,
    onPlay: () -> Unit
) {
    val shape = KinoSquircleShape(8.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(shape)
            .background(if (checked) KinoGold.copy(alpha = 0.12f) else KinoSurface)
            .clickable(onClick = if (selectionMode) onToggle else onPlay)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selectionMode) {
            Checkbox(
                checked = checked,
                onCheckedChange = { onToggle() },
                colors = CheckboxDefaults.colors(
                    checkedColor = KinoGold,
                    uncheckedColor = KinoSlate,
                    checkmarkColor = KinoVoid
                )
            )
            Spacer(modifier = Modifier.width(6.dp))
        }
        Text(
            text = "${episode.episode}.",
            style = KinoTypography.titleSmall,
            color = KinoSlate,
            modifier = Modifier.width(28.dp)
        )
        Text(
            text = episode.title,
            style = KinoTypography.bodyMedium,
            color = KinoIvory,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (!selectionMode) {
            IconButton(onClick = onPlay, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Default.PlayArrow, contentDescription = "Play", tint = KinoIvory, modifier = Modifier.size(20.dp))
            }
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
