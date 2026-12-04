package com.kinobox.movie.ui.screens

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.kinobox.movie.data.api.EpisodeItem
import com.kinobox.movie.data.api.MovieBoxApi
import com.kinobox.movie.data.api.SeasonInfo
import com.kinobox.movie.data.api.SubjectItem
import com.kinobox.movie.data.download.DownloadManager
import com.kinobox.movie.data.download.DownloadRequest
import com.kinobox.movie.ui.components.TechBadge
import com.kinobox.movie.ui.theme.KinoBorder
import com.kinobox.movie.ui.theme.KinoElevated
import com.kinobox.movie.ui.theme.KinoGold
import com.kinobox.movie.ui.theme.KinoIvory
import com.kinobox.movie.ui.theme.KinoSlate
import com.kinobox.movie.ui.theme.KinoSurface
import com.kinobox.movie.ui.theme.KinoTechMono
import com.kinobox.movie.ui.theme.KinoTypography
import com.kinobox.movie.ui.theme.KinoVoid
import kotlinx.coroutines.launch

@Composable
fun DetailScreen(
    subjectId: String,
    api: MovieBoxApi,
    downloadManager: DownloadManager,
    onBack: () -> Unit,
    onPlay: (subjectId: String, title: String, coverUrl: String, subjectType: Int, season: Int, episode: Int) -> Unit,
    onOpenDownloads: () -> Unit
) {
    var subject by remember { mutableStateOf<SubjectItem?>(null) }
    var seasons by remember { mutableStateOf<List<SeasonInfo>>(emptyList()) }
    var selectedSeasonIdx by remember { mutableIntStateOf(0) }
    val selectedEpisodeNumbers = remember { mutableStateListOf<Int>() }
    var isLoading by remember { mutableStateOf(true) }
    var isQueueing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(subjectId) {
        isLoading = true
        try {
            val detail = api.getSubjectDetail(subjectId)
            subject = detail
            if (detail?.isSeries == true) {
                seasons = api.getSeasonInfo(subjectId)
            }
        } catch (_: Exception) {
        } finally {
            isLoading = false
        }
    }

    val currentSeason = seasons.getOrNull(selectedSeasonIdx)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(KinoVoid)
    ) {
        if (isLoading) {
            CircularProgressIndicator(color = KinoGold, modifier = Modifier.align(Alignment.Center))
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
                            .height(280.dp)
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
                                        listOf(KinoVoid.copy(alpha = 0.4f), KinoVoid)
                                    )
                                )
                        )
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(12.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(KinoVoid.copy(alpha = 0.7f))
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = KinoIvory)
                        }
                    }
                }

                if (item != null) {
                    item {
                        Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TechBadge(text = if (item.isSeries) "SERIES" else "FILM", accent = KinoGold)
                                if (item.releaseYear.isNotBlank()) TechBadge(text = item.releaseYear, accent = KinoIvory)
                                if (item.rating.isNotBlank()) TechBadge(text = "★ ${item.rating}", accent = KinoGold)
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(text = item.title, style = KinoTypography.headlineMedium, color = KinoIvory)
                            if (item.description.isNotBlank()) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(text = item.description, style = KinoTypography.bodyMedium, color = KinoSlate)
                            }
                            Spacer(modifier = Modifier.height(16.dp))

                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = {
                                        val s = if (item.isSeries) (currentSeason?.seasonNumber ?: 1) else 0
                                        val e = if (item.isSeries) 1 else 0
                                        onPlay(item.subjectId, item.title, item.coverUrl, item.subjectType, s, e)
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = KinoGold, contentColor = KinoVoid),
                                    shape = RoundedCornerShape(6.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("PLAY", style = KinoTechMono.copy(color = KinoVoid))
                                }

                                if (!item.isSeries) {
                                    OutlinedButton(
                                        onClick = {
                                            scope.launch {
                                                isQueueing = true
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
                                                    }
                                                } finally {
                                                    isQueueing = false
                                                }
                                            }
                                        },
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Icon(Icons.Default.Download, contentDescription = null, tint = KinoGold)
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("VAULT", style = KinoTechMono.copy(color = KinoGold))
                                    }
                                }
                            }
                        }
                    }

                    if (seasons.isNotEmpty()) {
                        item {
                            Spacer(modifier = Modifier.height(20.dp))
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
                                        label = { Text("S%02d".format(season.seasonNumber), style = KinoTechMono) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = KinoGold,
                                            selectedLabelColor = KinoVoid,
                                            containerColor = KinoElevated,
                                            labelColor = KinoSlate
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
                            try {
                                val requests = epsToQueue.mapNotNull { epNum ->
                                    val playInfo = api.getPlayInfo(item.subjectId, seasonNum, epNum)
                                    val stream = playInfo.streams.firstOrNull()
                                    stream?.let {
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
                                }
                                if (requests.isNotEmpty()) {
                                    downloadManager.enqueueBatch(requests)
                                    onOpenDownloads()
                                }
                            } finally {
                                isQueueing = false
                            }
                        }
                    },
                    enabled = !isQueueing,
                    colors = ButtonDefaults.buttonColors(containerColor = KinoGold, contentColor = KinoVoid),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(16.dp)
                        .height(50.dp)
                ) {
                    Icon(Icons.Default.Download, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isQueueing) "QUEUEING BATCH…" else "DOWNLOAD SELECTED (${selectedEpisodeNumbers.size})",
                        style = KinoTechMono.copy(color = KinoVoid)
                    )
                }
            }
        }
    }
}

@Composable
private fun EpisodeChecklistRow(
    episode: EpisodeItem,
    checked: Boolean,
    onToggle: () -> Unit,
    onPlay: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(KinoSurface)
            .border(1.dp, if (checked) KinoGold else KinoBorder, RoundedCornerShape(8.dp))
            .clickable(onClick = onPlay)
            .padding(horizontal = 10.dp, vertical = 8.dp),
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
