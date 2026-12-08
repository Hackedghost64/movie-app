package com.kinobox.movie.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.kinobox.movie.data.KinoRecommender
import com.kinobox.movie.data.KinoRepository
import com.kinobox.movie.data.download.DownloadManager
import com.kinobox.movie.data.local.DownloadEntity
import com.kinobox.movie.data.local.WatchProgressDao
import com.kinobox.movie.data.local.WatchProgressEntity
import com.kinobox.movie.ui.components.TechBadge
import com.kinobox.movie.ui.components.TvContinueWatchingCard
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

@Composable
fun TvLibraryScreen(
    repository: KinoRepository,
    downloadManager: DownloadManager,
    watchProgressDao: WatchProgressDao,
    contentFocusRequester: FocusRequester,
    onOpenDetail: (String) -> Unit,
    onResumePlayback: (WatchProgressEntity) -> Unit,
    onPlayOffline: (DownloadEntity) -> Unit,
    onBrowseHome: () -> Unit
) {
    val watchlist by repository.watchlistFlow.collectAsState(initial = emptyList())
    val downloads by downloadManager.downloadsFlow.collectAsState(initial = emptyList())
    val watchHistory by watchProgressDao.observeRecent().collectAsState(initial = emptyList())
    val continueItems = watchHistory.filter { KinoRecommender.shouldShowInContinueWatching(it) }

    if (watchlist.isEmpty() && downloads.isEmpty() && continueItems.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(KinoVoid),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(Icons.Rounded.Download, null, tint = KinoGold, modifier = Modifier.size(48.dp))
                Text(
                    text = "Your TV Vault is Empty",
                    style = KinoTypography.headlineMedium.copy(color = KinoIvory, fontWeight = FontWeight.Bold)
                )
                Text(
                    text = "Add films to My List, start watching, or download titles for offline playback.",
                    style = KinoTypography.bodyMedium.copy(color = KinoSlate)
                )
                Spacer(modifier = Modifier.height(6.dp))
                TvHeroButton(
                    text = "Browse Catalog",
                    icon = Icons.Rounded.PlayArrow,
                    isPrimary = true,
                    onClick = onBrowseHome,
                    modifier = Modifier.focusRequester(contentFocusRequester)
                )
            }
        }
        return
    }

    var attachedInitialFocus = false

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(KinoVoid),
        contentPadding = PaddingValues(top = 28.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(26.dp)
    ) {
        if (continueItems.isNotEmpty()) {
            val useFocusHere = !attachedInitialFocus
            attachedInitialFocus = true
            item {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Continue Watching",
                        style = KinoTypography.titleLarge.copy(color = KinoIvory, fontWeight = FontWeight.ExtraBold),
                        modifier = Modifier.padding(horizontal = 36.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    LazyRow(
                        modifier = Modifier.focusGroup(),
                        contentPadding = PaddingValues(horizontal = 36.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        itemsIndexed(continueItems, key = { _, it -> it.key }) { idx, prog ->
                            val mod = if (useFocusHere && idx == 0) Modifier.focusRequester(contentFocusRequester) else Modifier
                            TvContinueWatchingCard(
                                progress = prog,
                                modifier = mod,
                                onClick = { onResumePlayback(prog) },
                                onMenuOrLongClick = { onOpenDetail(prog.subjectId) }
                            )
                        }
                    }
                }
            }
        }

        if (watchlist.isNotEmpty()) {
            val useFocusHere = !attachedInitialFocus
            attachedInitialFocus = true
            item {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "My List (${watchlist.size})",
                        style = KinoTypography.titleLarge.copy(color = KinoIvory, fontWeight = FontWeight.ExtraBold),
                        modifier = Modifier.padding(horizontal = 36.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    LazyRow(
                        modifier = Modifier.focusGroup(),
                        contentPadding = PaddingValues(horizontal = 36.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        itemsIndexed(watchlist, key = { _, it -> it.subjectId }) { idx, entity ->
                            val mod = if (useFocusHere && idx == 0) Modifier.focusRequester(contentFocusRequester) else Modifier
                            TvPosterCard(
                                item = entity.toSubjectItem(),
                                modifier = mod,
                                onClick = { onOpenDetail(entity.subjectId) }
                            )
                        }
                    }
                }
            }
        }

        if (downloads.isNotEmpty()) {
            val useFocusHere = !attachedInitialFocus
            attachedInitialFocus = true
            item {
                Text(
                    text = "Offline Downloads (${downloads.size})",
                    style = KinoTypography.titleLarge.copy(color = KinoIvory, fontWeight = FontWeight.ExtraBold),
                    modifier = Modifier.padding(horizontal = 36.dp)
                )
            }
            itemsIndexed(downloads, key = { _, dl -> dl.id }) { idx, dl ->
                val mod = if (useFocusHere && idx == 0) Modifier.focusRequester(contentFocusRequester) else Modifier
                TvDownloadRow(
                    entity = dl,
                    cardModifier = mod,
                    onOpen = {
                        if (dl.status == DownloadEntity.STATUS_COMPLETED) onPlayOffline(dl)
                        else onOpenDetail(dl.subjectId)
                    },
                    onTogglePause = {
                        if (dl.status == DownloadEntity.STATUS_DOWNLOADING || dl.status == DownloadEntity.STATUS_QUEUED) {
                            downloadManager.pause(dl.id)
                        } else {
                            downloadManager.resume(dl.id)
                        }
                    },
                    onDelete = { downloadManager.cancel(dl.id) }
                )
            }
        }
    }
}

@Composable
private fun TvDownloadRow(
    entity: DownloadEntity,
    cardModifier: Modifier = Modifier,
    onOpen: () -> Unit,
    onTogglePause: () -> Unit,
    onDelete: () -> Unit
) {
    val isDone = entity.status == DownloadEntity.STATUS_COMPLETED
    val isDownloading = entity.status == DownloadEntity.STATUS_DOWNLOADING || entity.status == DownloadEntity.STATUS_QUEUED
    val progress = if (entity.totalBytes > 0L) {
        (entity.downloadedBytes.toFloat() / entity.totalBytes.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 36.dp)
            .focusGroup(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TvFocusContainer(
            modifier = cardModifier.weight(1f),
            onClick = onOpen,
            shape = RoundedCornerShape(12.dp),
            focusedScale = 1.02f
        ) { _ ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(KinoSurface)
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                AsyncImage(
                    model = entity.coverUrl,
                    contentDescription = entity.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(width = 64.dp, height = 88.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = buildString {
                            append(entity.title)
                            if (entity.season > 0 || entity.episode > 0) {
                                append(" · S${entity.season}E${entity.episode}")
                            }
                        },
                        style = KinoTypography.titleMedium.copy(color = KinoIvory, fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TechBadge(text = entity.resolution.ifBlank { "HD" })
                        Text(
                            text = if (isDone) "READY OFFLINE" else entity.status.removePrefix("STATUS_").replace("_", " "),
                            style = KinoTechMono.copy(
                                color = if (isDone) KinoSuccess else KinoGold,
                                fontSize = 11.sp
                            )
                        )
                    }
                    if (!isDone) {
                        Spacer(modifier = Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth().height(4.dp),
                            color = KinoSignal,
                            trackColor = Color.White.copy(alpha = 0.14f)
                        )
                    }
                }
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = if (isDone) KinoSignal else KinoSlate,
                    modifier = Modifier.size(32.dp)
                )
            }
        }

        if (!isDone) {
            TvFocusContainer(
                modifier = Modifier.size(56.dp),
                onClick = onTogglePause,
                shape = RoundedCornerShape(12.dp),
                focusedScale = 1.08f
            ) { isFocused ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(if (isFocused) KinoSignal else KinoSurface),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isDownloading) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isDownloading) "Pause" else "Resume",
                        tint = KinoIvory
                    )
                }
            }
        }

        TvFocusContainer(
            modifier = Modifier.size(56.dp),
            onClick = onDelete,
            shape = RoundedCornerShape(12.dp),
            focusedScale = 1.08f
        ) { isFocused ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(if (isFocused) KinoSignal else KinoSurface),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = KinoIvory)
            }
        }
    }
}
