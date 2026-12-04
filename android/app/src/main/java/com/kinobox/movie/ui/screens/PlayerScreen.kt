package com.kinobox.movie.ui.screens

import android.net.Uri
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.kinobox.movie.data.api.KinoErrorCode
import com.kinobox.movie.data.api.KinoException
import com.kinobox.movie.data.api.MovieBoxApi
import com.kinobox.movie.data.api.MovieBoxConstants
import com.kinobox.movie.data.local.DownloadDao
import com.kinobox.movie.data.local.DownloadEntity
import com.kinobox.movie.data.local.WatchProgressDao
import com.kinobox.movie.data.local.WatchProgressEntity
import com.kinobox.movie.ui.components.TechBadge
import com.kinobox.movie.ui.components.formatDurationMs
import com.kinobox.movie.ui.theme.KinoElevated
import com.kinobox.movie.ui.theme.KinoGold
import com.kinobox.movie.ui.theme.KinoIvory
import com.kinobox.movie.ui.theme.KinoScrim
import com.kinobox.movie.ui.theme.KinoSignal
import com.kinobox.movie.ui.theme.KinoSquircleShape
import com.kinobox.movie.ui.theme.KinoTechMono
import com.kinobox.movie.ui.theme.KinoTimerMono
import com.kinobox.movie.ui.theme.KinoTypography
import com.kinobox.movie.ui.theme.KinoVoid
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    subjectId: String,
    title: String,
    coverUrl: String,
    subjectType: Int,
    season: Int,
    episode: Int,
    downloadId: String? = null,
    api: MovieBoxApi,
    watchProgressDao: WatchProgressDao,
    downloadDao: DownloadDao,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val progressKey = remember(subjectId, season, episode) {
        WatchProgressEntity.makeKey(subjectId, season, episode)
    }

    var streamUrl by remember { mutableStateOf<String?>(null) }
    var resolutionLabel by remember { mutableStateOf(if (!downloadId.isNullOrBlank()) "OFFLINE" else "STREAM") }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var showControls by remember { mutableStateOf(true) }
    var isPlaying by remember { mutableStateOf(true) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var seekHint by remember { mutableStateOf<String?>(null) }

    val exoPlayer = remember {
        ExoPlayer.Builder(context).build().apply {
            playWhenReady = true
        }
    }

    fun persistProgress(pos: Long, dur: Long) {
        if (pos <= 0L) return
        CoroutineScope(Dispatchers.IO).launch {
            watchProgressDao.upsert(
                WatchProgressEntity(
                    key = progressKey,
                    subjectId = subjectId,
                    title = title,
                    coverUrl = coverUrl,
                    subjectType = subjectType,
                    season = season,
                    episode = episode,
                    positionMs = pos,
                    durationMs = dur.coerceAtLeast(pos)
                )
            )
        }
    }

    LaunchedEffect(subjectId, season, episode, downloadId) {
        val saved = watchProgressDao.getByKey(progressKey)
        val resumeMs = saved?.positionMs ?: 0L
        var streamCookie: String? = null
        var offlineFile: File? = null

        val lookupId = downloadId?.takeIf { it.isNotBlank() } ?: DownloadEntity.makeId(subjectId, season, episode)
        val dlEntity = downloadDao.getById(lookupId)
        if (dlEntity != null && dlEntity.status == DownloadEntity.STATUS_COMPLETED) {
            val candidate = File(dlEntity.localPath)
            if (candidate.exists() && candidate.length() > 0L) {
                offlineFile = candidate
                resolutionLabel = dlEntity.resolution.ifBlank { "OFFLINE" }
            }
        }

        if (offlineFile != null) {
            val fileUri = Uri.fromFile(offlineFile)
            streamUrl = fileUri.toString()
            exoPlayer.setMediaItem(MediaItem.fromUri(fileUri))
            exoPlayer.prepare()
            if (resumeMs > 0L) {
                exoPlayer.seekTo(resumeMs)
            }
        } else if (!downloadId.isNullOrBlank()) {
            errorMsg = "${KinoErrorCode.ERR_STORAGE_IO.code}: Offline file not found on disk"
        } else {
            val resolvedUrl = try {
                val playInfo = api.getPlayInfo(subjectId, season, episode)
                val best = playInfo.streams.firstOrNull()
                if (best != null) {
                    resolutionLabel = best.resolution
                    streamCookie = best.cookie
                    best.url
                } else {
                    errorMsg = "${KinoErrorCode.ERR_STREAM_NOT_FOUND.code}: No playable stream returned"
                    null
                }
            } catch (e: KinoException) {
                errorMsg = e.displayMessage
                null
            } catch (e: Exception) {
                errorMsg = "${KinoErrorCode.ERR_API_HTTP.code}: ${e.message ?: "Failed to load stream"}"
                null
            }

            if (resolvedUrl != null) {
                streamUrl = resolvedUrl
                val headers = mutableMapOf(
                    "User-Agent" to MovieBoxConstants.USER_AGENT
                )
                if (!streamCookie.isNullOrBlank()) {
                    headers["Cookie"] = streamCookie
                }
                val httpFactory = DefaultHttpDataSource.Factory()
                    .setAllowCrossProtocolRedirects(true)
                    .setConnectTimeoutMs(15000)
                    .setReadTimeoutMs(20000)
                    .setDefaultRequestProperties(headers)
                val dataSourceFactory = DefaultDataSource.Factory(context, httpFactory)
                val mediaSource = DefaultMediaSourceFactory(dataSourceFactory)
                    .createMediaSource(MediaItem.fromUri(resolvedUrl))
                exoPlayer.setMediaSource(mediaSource)
                exoPlayer.prepare()
                if (resumeMs > 0L) {
                    exoPlayer.seekTo(resumeMs)
                }
            }
        }
    }

    LaunchedEffect(exoPlayer) {
        while (true) {
            positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            durationMs = exoPlayer.duration.coerceAtLeast(0L)
            isPlaying = exoPlayer.isPlaying
            if (positionMs > 0L) {
                persistProgress(positionMs, durationMs)
            }
            delay(2000L)
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (!playing) {
                    persistProgress(
                        exoPlayer.currentPosition.coerceAtLeast(0L),
                        exoPlayer.duration.coerceAtLeast(0L)
                    )
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val typedCode = when (error.errorCode) {
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED -> KinoErrorCode.ERR_NET_OFFLINE
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> KinoErrorCode.ERR_NET_TIMEOUT
                    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> {
                        val cause = error.cause
                        val httpCode = (cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
                        when (httpCode) {
                            429 -> KinoErrorCode.ERR_CDN_429
                            403 -> KinoErrorCode.ERR_CDN_403
                            else -> KinoErrorCode.ERR_API_HTTP
                        }
                    }
                    PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
                    PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
                    PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
                    PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED -> KinoErrorCode.ERR_MANIFEST_PARSE
                    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                    PlaybackException.ERROR_CODE_DECODING_FAILED -> KinoErrorCode.ERR_PLAYER_CODEC
                    else -> KinoErrorCode.ERR_MANIFEST_PARSE
                }
                errorMsg = "${typedCode.code}: ${error.localizedMessage ?: "Playback failed"}"
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
            val dur = exoPlayer.duration.coerceAtLeast(0L)
            persistProgress(pos, dur)
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { showControls = !showControls },
                    onDoubleTap = { offset ->
                        val width = size.width
                        val delta = if (offset.x < width / 2f) -10_000L else 10_000L
                        val target = (exoPlayer.currentPosition + delta).coerceIn(0L, exoPlayer.duration.coerceAtLeast(0L))
                        exoPlayer.seekTo(target)
                        positionMs = target
                        seekHint = if (delta < 0) "-10s" else "+10s"
                        scope.launch {
                            delay(700L)
                            seekHint = null
                        }
                    }
                )
            }
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = false
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        if (streamUrl == null && errorMsg == null) {
            CircularProgressIndicator(color = KinoGold, modifier = Modifier.align(Alignment.Center))
        }

        errorMsg?.let { msg ->
            Text(
                text = msg,
                style = KinoTypography.bodyMedium,
                color = KinoSignal,
                modifier = Modifier.align(Alignment.Center)
            )
        }

        seekHint?.let { hint ->
            TechBadge(
                text = hint,
                accent = KinoGold,
                background = KinoScrim,
                modifier = Modifier.align(Alignment.Center)
            )
        }

        if (showControls) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(KinoScrim.copy(alpha = 0.55f))
                    .padding(16.dp)
            ) {
                // Top Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = KinoIvory)
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = title,
                        style = KinoTypography.titleMedium,
                        color = KinoIvory,
                        modifier = Modifier.weight(1f)
                    )
                    if (season > 0 || episode > 0) {
                        TechBadge(text = "S%02d·E%02d".format(season, episode), accent = KinoGold)
                        Spacer(modifier = Modifier.width(6.dp))
                    }
                    TechBadge(text = resolutionLabel, accent = KinoIvory)
                }

                // Center Transport Controls
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(28.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            val target = (exoPlayer.currentPosition - 10_000L).coerceAtLeast(0L)
                            exoPlayer.seekTo(target)
                            positionMs = target
                        }
                    ) {
                        Icon(Icons.Default.Replay10, contentDescription = "Rewind 10s", tint = KinoIvory, modifier = Modifier.size(36.dp))
                    }

                    IconButton(
                        onClick = {
                            if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                        },
                        modifier = Modifier
                            .size(64.dp)
                            .clip(KinoSquircleShape(18.dp))
                            .background(KinoGold)
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = KinoVoid,
                            modifier = Modifier.size(36.dp)
                        )
                    }

                    IconButton(
                        onClick = {
                            val maxDur = exoPlayer.duration.coerceAtLeast(0L)
                            val target = (exoPlayer.currentPosition + 10_000L).coerceAtMost(maxDur)
                            exoPlayer.seekTo(target)
                            positionMs = target
                        }
                    ) {
                        Icon(Icons.Default.Forward10, contentDescription = "Forward 10s", tint = KinoIvory, modifier = Modifier.size(36.dp))
                    }
                }

                // Bottom Seekbar
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                ) {
                    val sliderMax = durationMs.coerceAtLeast(1L).toFloat()
                    Slider(
                        value = positionMs.toFloat().coerceIn(0f, sliderMax),
                        onValueChange = { newVal ->
                            positionMs = newVal.toLong()
                            exoPlayer.seekTo(positionMs)
                        },
                        valueRange = 0f..sliderMax,
                        colors = SliderDefaults.colors(
                            thumbColor = KinoGold,
                            activeTrackColor = KinoGold,
                            inactiveTrackColor = KinoElevated
                        )
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(text = formatDurationMs(positionMs), style = KinoTimerMono, color = KinoIvory)
                        Text(text = formatDurationMs(durationMs), style = KinoTimerMono, color = KinoGold)
                    }
                }
            }
        }
    }
}
