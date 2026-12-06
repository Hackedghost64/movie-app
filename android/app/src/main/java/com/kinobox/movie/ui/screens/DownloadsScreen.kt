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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.kinobox.movie.data.KinoRepository
import com.kinobox.movie.data.download.DownloadManager
import com.kinobox.movie.data.local.DownloadEntity
import com.kinobox.movie.ui.components.CinemaPosterCard
import com.kinobox.movie.ui.components.TechBadge
import com.kinobox.movie.ui.theme.KinoBorder
import com.kinobox.movie.ui.theme.KinoElevated
import com.kinobox.movie.ui.theme.KinoGold
import com.kinobox.movie.ui.theme.KinoIvory
import com.kinobox.movie.ui.theme.KinoSignal
import com.kinobox.movie.ui.theme.KinoSlate
import com.kinobox.movie.ui.theme.KinoSquircleShape
import com.kinobox.movie.ui.theme.KinoSuccess
import com.kinobox.movie.ui.theme.KinoSurface
import com.kinobox.movie.ui.theme.KinoTechMono
import com.kinobox.movie.ui.theme.KinoTypography
import com.kinobox.movie.ui.theme.KinoVoid

@Composable
fun DownloadsScreen(
    downloadManager: DownloadManager,
    repository: KinoRepository,
    onPlayOffline: (DownloadEntity) -> Unit,
    onOpenDetail: (String) -> Unit,
    onBrowseMovies: () -> Unit
) {
    val downloads by downloadManager.downloadsFlow.collectAsState(initial = emptyList())
    val watchlist by repository.watchlistFlow.collectAsState(initial = emptyList())

    val active = downloads.filter { it.status != DownloadEntity.STATUS_COMPLETED }
    val completed = downloads.filter { it.status == DownloadEntity.STATUS_COMPLETED }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(KinoVoid)
            .padding(top = 14.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = "Downloads", style = KinoTypography.headlineMedium, color = KinoIvory)
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (downloads.isEmpty() && watchlist.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(KinoSquircleShape(18.dp))
                        .background(KinoSurface)
                        .border(0.8.dp, KinoBorder, KinoSquircleShape(18.dp))
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Download,
                        contentDescription = null,
                        tint = KinoGold,
                        modifier = Modifier.size(40.dp)
                    )
                    Text(
                        text = "No Downloads or Saved Titles",
                        style = KinoTypography.titleMedium,
                        color = KinoIvory
                    )
                    Text(
                        text = "Download films or episodes for offline viewing, or add titles to My List.",
                        style = KinoTypography.bodySmall,
                        color = KinoSlate
                    )
                    Button(
                        onClick = onBrowseMovies,
                        shape = KinoSquircleShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = KinoGold, contentColor = KinoVoid)
                    ) {
                        Text("Browse Trending", style = KinoTypography.labelLarge.copy(color = KinoVoid))
                    }
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    Text(text = "My List", style = KinoTypography.titleMedium, color = KinoIvory)
                    Spacer(modifier = Modifier.height(8.dp))
                    if (watchlist.isEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(KinoSquircleShape(12.dp))
                                .background(KinoSurface)
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "No saved titles in My List yet.",
                                style = KinoTypography.bodySmall,
                                color = KinoSlate,
                                maxLines = 2,
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = onBrowseMovies,
                                shape = KinoSquircleShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = KinoGold, contentColor = KinoVoid)
                            ) {
                                Text(
                                    text = "Browse",
                                    style = KinoTypography.labelSmall.copy(color = KinoVoid),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    } else {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(watchlist, key = { "dl_wl_${it.subjectId}" }) { wl ->
                                CinemaPosterCard(
                                    item = wl.toSubjectItem(),
                                    onClick = { onOpenDetail(wl.subjectId) }
                                )
                            }
                        }
                    }
                }

                if (active.isNotEmpty()) {
                    item {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(text = "Downloading", style = KinoTypography.titleMedium, color = KinoIvory)
                    }
                    items(active, key = { it.id }) { item ->
                        ActiveDownloadCard(
                            item = item,
                            onPause = { downloadManager.pause(item.id) },
                            onResume = { downloadManager.resume(item.id) },
                            onCancel = { downloadManager.cancel(item.id) }
                        )
                    }
                }

                if (completed.isNotEmpty()) {
                    item {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(text = "Ready to Watch", style = KinoTypography.titleMedium, color = KinoIvory)
                    }
                    items(completed, key = { it.id }) { item ->
                        CompletedDownloadCard(
                            item = item,
                            onPlay = { onPlayOffline(item) },
                            onOpenDetail = { onOpenDetail(item.subjectId) },
                            onDelete = { downloadManager.cancel(item.id) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ActiveDownloadCard(
    item: DownloadEntity,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit
) {
    val progress = if (item.totalBytes > 0L) {
        (item.downloadedBytes.toFloat() / item.totalBytes.toFloat()).coerceIn(0f, 1f)
    } else 0f

    val statusText = when (item.status) {
        DownloadEntity.STATUS_DOWNLOADING -> {
            val mb = item.speedBps / (1024.0 * 1024.0)
            String.format("%.1f MB/s", mb)
        }
        DownloadEntity.STATUS_PAUSED_NETWORK -> item.errorMessage?.takeIf { it.isNotBlank() } ?: "ERR_NET_OFFLINE: Paused · Waiting for network"
        DownloadEntity.STATUS_PAUSED_USER -> "PAUSED"
        DownloadEntity.STATUS_QUEUED -> "QUEUED"
        DownloadEntity.STATUS_FAILED -> item.errorMessage?.takeIf { it.isNotBlank() } ?: "ERR_API_HTTP: Download failed"
        else -> item.status
    }

    val statusColor = when (item.status) {
        DownloadEntity.STATUS_PAUSED_NETWORK, DownloadEntity.STATUS_FAILED -> KinoSignal
        DownloadEntity.STATUS_DOWNLOADING -> KinoGold
        else -> KinoSlate
    }

    val shape = KinoSquircleShape(14.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(KinoSurface)
            .border(0.8.dp, KinoBorder, shape)
            .padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (item.season > 0 || item.episode > 0) {
                        TechBadge(text = "S%02d·E%02d".format(item.season, item.episode), accent = KinoGold)
                    }
                    if (item.resolution.isNotBlank()) {
                        TechBadge(text = item.resolution, accent = KinoIvory)
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = item.title,
                    style = KinoTypography.titleMedium,
                    color = KinoIvory,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (item.status == DownloadEntity.STATUS_DOWNLOADING || item.status == DownloadEntity.STATUS_QUEUED) {
                IconButton(onClick = onPause) {
                    Icon(Icons.Default.Pause, contentDescription = "Pause", tint = KinoGold)
                }
            } else {
                IconButton(onClick = onResume) {
                    Icon(Icons.Default.PlayArrow, contentDescription = "Resume", tint = KinoGold)
                }
            }
            IconButton(onClick = onCancel) {
                Icon(Icons.Default.Close, contentDescription = "Cancel", tint = KinoSlate)
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(KinoSquircleShape(2.dp)),
            color = statusColor,
            trackColor = KinoElevated
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = statusText,
                style = KinoTechMono,
                color = statusColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            val mbDone = item.downloadedBytes / (1024.0 * 1024.0)
            val sizeText = if (item.totalBytes > 0L) {
                String.format("%.1f / %.1f MB", mbDone, item.totalBytes / (1024.0 * 1024.0))
            } else {
                String.format("%.1f MB", mbDone)
            }
            Text(text = sizeText, style = KinoTechMono, color = KinoSlate)
        }
    }
}

@Composable
private fun CompletedDownloadCard(
    item: DownloadEntity,
    onPlay: () -> Unit,
    onOpenDetail: () -> Unit,
    onDelete: () -> Unit
) {
    val shape = KinoSquircleShape(14.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(KinoSurface)
            .border(0.8.dp, KinoBorder, shape)
            .clickable(onClick = onPlay)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(
            model = item.coverUrl,
            contentDescription = item.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(54.dp, 74.dp)
                .clip(KinoSquircleShape(8.dp))
                .background(KinoElevated)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (item.season > 0 || item.episode > 0) {
                    TechBadge(text = "S%02d·E%02d".format(item.season, item.episode), accent = KinoGold)
                }
                TechBadge(text = "OFFLINE", accent = KinoSuccess)
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = item.title,
                style = KinoTypography.titleMedium,
                color = KinoIvory,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val mb = item.totalBytes / (1024.0 * 1024.0)
            Text(text = String.format("%.1f MB", mb), style = KinoTechMono, color = KinoSlate)
        }
        IconButton(onClick = onOpenDetail) {
            Icon(Icons.Default.Info, contentDescription = "Details", tint = KinoIvory.copy(alpha = 0.8f))
        }
        IconButton(onClick = onPlay) {
            Icon(Icons.Default.PlayArrow, contentDescription = "Play Offline", tint = KinoGold)
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Default.Close, contentDescription = "Delete", tint = KinoSlate)
        }
    }
}
