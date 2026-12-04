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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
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
import com.kinobox.movie.data.download.DownloadManager
import com.kinobox.movie.data.local.DownloadEntity
import com.kinobox.movie.ui.components.TechBadge
import com.kinobox.movie.ui.theme.KinoBorder
import com.kinobox.movie.ui.theme.KinoElevated
import com.kinobox.movie.ui.theme.KinoGold
import com.kinobox.movie.ui.theme.KinoIvory
import com.kinobox.movie.ui.theme.KinoSignal
import com.kinobox.movie.ui.theme.KinoSlate
import com.kinobox.movie.ui.theme.KinoSuccess
import com.kinobox.movie.ui.theme.KinoSurface
import com.kinobox.movie.ui.theme.KinoTechMono
import com.kinobox.movie.ui.theme.KinoTypography
import com.kinobox.movie.ui.theme.KinoVoid

@Composable
fun DownloadsScreen(
    downloadManager: DownloadManager,
    onPlayOffline: (DownloadEntity) -> Unit
) {
    val downloads by downloadManager.downloadsFlow.collectAsState(initial = emptyList())
    val isOnline by downloadManager.networkMonitor.isOnline.collectAsState()

    val active = downloads.filter { it.status != DownloadEntity.STATUS_COMPLETED }
    val completed = downloads.filter { it.status == DownloadEntity.STATUS_COMPLETED }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(KinoVoid)
            .padding(top = 16.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = "PROJECTION VAULT", style = KinoTechMono, color = KinoGold)
            TechBadge(
                text = if (isOnline) "ONLINE" else "OFFLINE · PAUSED",
                accent = if (isOnline) KinoSuccess else KinoSignal
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (downloads.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize()) {
                Text(
                    text = "Vault is empty. Queue films or episodes from any title.",
                    style = KinoTypography.bodyMedium,
                    color = KinoSlate,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (active.isNotEmpty()) {
                    item {
                        Text(text = "ACTIVE TRANSFERS", style = KinoTechMono, color = KinoSlate)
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
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(text = "OFFLINE REELS", style = KinoTechMono, color = KinoSlate)
                    }
                    items(completed, key = { it.id }) { item ->
                        CompletedDownloadCard(
                            item = item,
                            onPlay = { onPlayOffline(item) },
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
        DownloadEntity.STATUS_PAUSED_NETWORK -> "PAUSED · WAITING FOR NETWORK"
        DownloadEntity.STATUS_PAUSED_USER -> "PAUSED"
        DownloadEntity.STATUS_QUEUED -> "QUEUED"
        DownloadEntity.STATUS_FAILED -> "FAILED"
        else -> item.status
    }

    val statusColor = when (item.status) {
        DownloadEntity.STATUS_PAUSED_NETWORK, DownloadEntity.STATUS_FAILED -> KinoSignal
        DownloadEntity.STATUS_DOWNLOADING -> KinoGold
        else -> KinoSlate
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(KinoSurface)
            .border(1.dp, KinoBorder, RoundedCornerShape(8.dp))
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
                .clip(RoundedCornerShape(2.dp)),
            color = statusColor,
            trackColor = KinoElevated
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = statusText, style = KinoTechMono, color = statusColor)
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
    onDelete: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(KinoSurface)
            .border(1.dp, KinoBorder, RoundedCornerShape(8.dp))
            .clickable(onClick = onPlay)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(
            model = item.coverUrl,
            contentDescription = item.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(56.dp, 76.dp)
                .clip(RoundedCornerShape(4.dp))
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
        IconButton(onClick = onPlay) {
            Icon(Icons.Default.PlayArrow, contentDescription = "Play Offline", tint = KinoGold)
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Default.Close, contentDescription = "Delete", tint = KinoSlate)
        }
    }
}
