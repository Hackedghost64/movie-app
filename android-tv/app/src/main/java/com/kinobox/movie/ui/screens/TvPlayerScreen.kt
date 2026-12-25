package com.kinobox.movie.ui.screens

import android.app.Activity
import android.net.Uri
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.kinobox.movie.data.api.KinoErrorCode
import com.kinobox.movie.data.api.KinoException
import com.kinobox.movie.data.api.MovieBoxApi
import com.kinobox.movie.data.api.MovieBoxConstants
import com.kinobox.movie.data.api.SeasonInfo
import com.kinobox.movie.data.api.StreamSource
import com.kinobox.movie.data.local.DownloadDao
import com.kinobox.movie.data.local.DownloadEntity
import com.kinobox.movie.data.local.WatchProgressDao
import com.kinobox.movie.data.local.WatchProgressEntity
import com.kinobox.movie.ui.components.TechBadge
import com.kinobox.movie.ui.components.TvFilterPill
import com.kinobox.movie.ui.components.TvFocusContainer
import com.kinobox.movie.ui.components.TvHeroButton
import com.kinobox.movie.ui.components.formatDurationMs
import com.kinobox.movie.ui.theme.KinoElevated
import com.kinobox.movie.ui.theme.KinoGold
import com.kinobox.movie.ui.theme.KinoIvory
import com.kinobox.movie.ui.theme.KinoSignal
import com.kinobox.movie.ui.theme.KinoSlate
import com.kinobox.movie.ui.theme.KinoSurface
import com.kinobox.movie.ui.theme.KinoTechMono
import com.kinobox.movie.ui.theme.KinoTimerMono
import com.kinobox.movie.ui.theme.KinoTypography
import com.kinobox.movie.ui.theme.KinoVoid
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val TvPlayerPersistScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

private enum class PlayerSidePanel {
    NONE,
    EPISODES,
    QUALITY,
    SPEED
}

@OptIn(UnstableApi::class)
@Composable
fun TvPlayerScreen(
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
    val activity = context as? Activity
    val scope = rememberCoroutineScope()

    var activeSeason by remember(subjectId, season) { mutableIntStateOf(season) }
    var activeEpisode by remember(subjectId, episode) { mutableIntStateOf(episode) }
    var activeDownloadId by remember(subjectId, downloadId) { mutableStateOf(downloadId) }
    var seasons by remember(subjectId) { mutableStateOf<List<SeasonInfo>>(emptyList()) }
    var autoAdvanceCountdown by remember { mutableStateOf<Int?>(null) }
    var autoAdvanceDismissed by remember { mutableStateOf(false) }

    val isSeries = subjectType == 2 || subjectType == 7 || activeSeason > 0 || activeEpisode > 0
    val progressKey = remember(subjectId, activeSeason, activeEpisode) {
        WatchProgressEntity.makeKey(subjectId, activeSeason, activeEpisode)
    }

    val nextEpisodeTarget: Pair<Int, Int>? = remember(seasons, activeSeason, activeEpisode, isSeries) {
        if (!isSeries) null
        else if (seasons.isNotEmpty()) {
            val sIdx = seasons.indexOfFirst { it.seasonNumber == activeSeason.coerceAtLeast(1) }
            if (sIdx >= 0) {
                val curSeason = seasons[sIdx]
                val nextInSeason = curSeason.episodes.firstOrNull { it.episode > activeEpisode }
                if (nextInSeason != null) curSeason.seasonNumber to nextInSeason.episode
                else {
                    val nextSeason = seasons.getOrNull(sIdx + 1)
                    val firstNextEp = nextSeason?.episodes?.firstOrNull()
                    if (nextSeason != null && firstNextEp != null) nextSeason.seasonNumber to firstNextEp.episode
                    else null
                }
            } else activeSeason.coerceAtLeast(1) to (activeEpisode + 1)
        } else if (activeEpisode > 0) activeSeason.coerceAtLeast(1) to (activeEpisode + 1)
        else null
    }

    val prevEpisodeTarget: Pair<Int, Int>? = remember(seasons, activeSeason, activeEpisode, isSeries) {
        if (!isSeries) null
        else if (seasons.isNotEmpty()) {
            val sIdx = seasons.indexOfFirst { it.seasonNumber == activeSeason.coerceAtLeast(1) }
            if (sIdx >= 0) {
                val curSeason = seasons[sIdx]
                val prevInSeason = curSeason.episodes.lastOrNull { it.episode < activeEpisode }
                if (prevInSeason != null) curSeason.seasonNumber to prevInSeason.episode
                else {
                    val prevSeason = seasons.getOrNull(sIdx - 1)
                    val lastPrevEp = prevSeason?.episodes?.lastOrNull()
                    if (prevSeason != null && lastPrevEp != null) prevSeason.seasonNumber to lastPrevEp.episode
                    else null
                }
            } else if (activeEpisode > 1) activeSeason.coerceAtLeast(1) to (activeEpisode - 1) else null
        } else if (activeEpisode > 1) activeSeason.coerceAtLeast(1) to (activeEpisode - 1)
        else null
    }

    var streamUrl by remember { mutableStateOf<String?>(null) }
    var availableStreams by remember { mutableStateOf<List<StreamSource>>(emptyList()) }
    var selectedStream by remember { mutableStateOf<StreamSource?>(null) }
    var failedStreamUrls by remember { mutableStateOf<Set<String>>(emptySet()) }
    var resolutionLabel by remember { mutableStateOf(if (!downloadId.isNullOrBlank()) "OFFLINE" else "AUTO") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    var showControls by remember { mutableStateOf(true) }
    var sidePanel by remember { mutableStateOf(PlayerSidePanel.NONE) }
    var isPlaying by remember { mutableStateOf(true) }
    var isBuffering by remember { mutableStateOf(true) }

    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var resizeMode by remember { mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT) }

    // Coalescing Netflix Seek Badge State
    var seekBadgeVisible by remember { mutableStateOf(false) }
    var seekBadgeForward by remember { mutableStateOf(true) }
    var seekAccumSeconds by remember { mutableIntStateOf(0) }
    var seekTargetMs by remember { mutableLongStateOf(0L) }
    var seekBadgeGeneration by remember { mutableIntStateOf(0) }

    // Interactive TV Scrubber State
    var isScrubberFocused by remember { mutableStateOf(false) }
    var scrubberPreviewMs by remember { mutableStateOf<Long?>(null) }
    var scrubberSeekJob by remember { mutableStateOf<Job?>(null) }

    // Focus Requesters
    val rootFocusRequester = remember { FocusRequester() }
    val playPauseFocusRequester = remember { FocusRequester() }
    val scrubberFocusRequester = remember { FocusRequester() }
    val panelFocusRequester = remember { FocusRequester() }

    val exoPlayer = remember {
        val audioAttributes = AudioAttributes.Builder()
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .setUsage(C.USAGE_MEDIA)
            .build()
        val loadControl = DefaultLoadControl.Builder()
            .setBackBuffer(60_000, true)
            .build()
        ExoPlayer.Builder(context)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
            .apply {
                setSeekParameters(SeekParameters.CLOSEST_SYNC)
                playWhenReady = true
            }
    }
    val mediaSession = remember(exoPlayer) {
        MediaSession.Builder(context, exoPlayer).build()
    }

    val keepAwake = (isPlaying || isBuffering) && errorMsg == null
    LaunchedEffect(keepAwake, activity) {
        if (activity != null) {
            if (keepAwake) activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    DisposableEffect(activity) {
        if (activity != null) {
            val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            if (activity != null) {
                activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    fun persistProgress(pos: Long, dur: Long) {
        if (pos <= 0L || (dur in 1_000L..45_000L)) return
        TvPlayerPersistScope.launch {
            watchProgressDao.upsert(
                WatchProgressEntity(
                    key = progressKey,
                    subjectId = subjectId,
                    title = title,
                    coverUrl = coverUrl,
                    subjectType = subjectType,
                    season = activeSeason,
                    episode = activeEpisode,
                    positionMs = pos,
                    durationMs = dur.coerceAtLeast(pos)
                )
            )
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, exoPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                exoPlayer.pause()
                persistProgress(
                    exoPlayer.currentPosition.coerceAtLeast(0L),
                    exoPlayer.duration.coerceAtLeast(0L)
                )
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun buildMediaItem(uri: Uri): MediaItem {
        val displayTitle = if (activeSeason > 0 && activeEpisode > 0) "$title • S${activeSeason}E${activeEpisode}" else title
        val meta = MediaMetadata.Builder()
            .setTitle(displayTitle)
            .apply { if (coverUrl.isNotBlank()) setArtworkUri(Uri.parse(coverUrl)) }
            .build()
        return MediaItem.Builder().setUri(uri).setMediaMetadata(meta).build()
    }

    fun loadOnlineStream(source: StreamSource, seekPositionMs: Long) {
        streamUrl = source.url
        selectedStream = source
        resolutionLabel = source.resolution.ifBlank { "AUTO" }
        errorMsg = null
        val headers = mutableMapOf(
            "User-Agent" to MovieBoxConstants.USER_AGENT,
            "Referer" to "${MovieBoxConstants.H5_BASE_URL}/"
        )
        if (!source.cookie.isNullOrBlank()) headers["Cookie"] = source.cookie
        val httpFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15000)
            .setReadTimeoutMs(20000)
            .setDefaultRequestProperties(headers)
        val dataSourceFactory = DefaultDataSource.Factory(context, httpFactory)
        val mediaSource = DefaultMediaSourceFactory(dataSourceFactory)
            .createMediaSource(buildMediaItem(Uri.parse(source.url)))
        isBuffering = true
        exoPlayer.playWhenReady = true
        exoPlayer.setMediaSource(mediaSource)
        exoPlayer.prepare()
        if (seekPositionMs > 0L) exoPlayer.seekTo(seekPositionMs)
    }

    fun switchToEpisode(nextSe: Int, nextEp: Int) {
        autoAdvanceCountdown = null
        autoAdvanceDismissed = false
        sidePanel = PlayerSidePanel.NONE
        persistProgress(
            exoPlayer.currentPosition.coerceAtLeast(0L),
            exoPlayer.duration.coerceAtLeast(0L)
        )
        exoPlayer.stop()
        streamUrl = null
        availableStreams = emptyList()
        selectedStream = null
        errorMsg = null
        isBuffering = true
        positionMs = 0L
        durationMs = 0L
        activeDownloadId = null
        activeSeason = nextSe
        activeEpisode = nextEp
    }

    fun seekBy(deltaMs: Long) {
        val dur = exoPlayer.duration.coerceAtLeast(0L)
        val cur = exoPlayer.currentPosition.coerceAtLeast(0L)
        val target = (cur + deltaMs).coerceIn(0L, if (dur > 0L) dur else Long.MAX_VALUE)
        exoPlayer.seekTo(target)
        positionMs = target
        val forward = deltaMs >= 0L
        val deltaSec = (deltaMs / 1000L).toInt()
        seekAccumSeconds = if (seekBadgeVisible && seekBadgeForward == forward) {
            seekAccumSeconds + deltaSec
        } else deltaSec
        seekBadgeForward = forward
        seekTargetMs = target
        seekBadgeVisible = true
        seekBadgeGeneration++
    }

    fun scrubPreviewBy(deltaMs: Long) {
        val dur = exoPlayer.duration.coerceAtLeast(1L)
        val base = scrubberPreviewMs ?: exoPlayer.currentPosition.coerceAtLeast(0L)
        val target = (base + deltaMs).coerceIn(0L, dur)
        scrubberPreviewMs = target
        scrubberSeekJob?.cancel()
        scrubberSeekJob = scope.launch {
            delay(110L)
            exoPlayer.seekTo(target)
            positionMs = target
        }
    }

    fun openHud(focusScrubber: Boolean = false) {
        showControls = true
        sidePanel = PlayerSidePanel.NONE
        scope.launch {
            delay(40L)
            runCatching {
                if (focusScrubber) scrubberFocusRequester.requestFocus()
                else playPauseFocusRequester.requestFocus()
            }
        }
    }

    fun hideHud() {
        showControls = false
        sidePanel = PlayerSidePanel.NONE
        scrubberPreviewMs = null
        runCatching { rootFocusRequester.requestFocus() }
    }

    fun openSidePanel(panel: PlayerSidePanel) {
        showControls = true
        sidePanel = panel
        scope.launch {
            delay(60L)
            runCatching { panelFocusRequester.requestFocus() }
        }
    }

    LaunchedEffect(subjectId, isSeries) {
        if (isSeries) {
            runCatching { api.getSeasonInfo(subjectId) }
                .getOrNull()
                ?.takeIf { it.isNotEmpty() }
                ?.let { seasons = it }
        }
    }

    LaunchedEffect(autoAdvanceCountdown, nextEpisodeTarget) {
        val count = autoAdvanceCountdown ?: return@LaunchedEffect
        val target = nextEpisodeTarget ?: run {
            autoAdvanceCountdown = null
            return@LaunchedEffect
        }
        if (count <= 0) switchToEpisode(target.first, target.second)
        else {
            delay(1000L)
            autoAdvanceCountdown = count - 1
        }
    }

    LaunchedEffect(subjectId, activeSeason, activeEpisode, activeDownloadId) {
        autoAdvanceCountdown = null
        autoAdvanceDismissed = false
        failedStreamUrls = emptySet()
        errorMsg = null
        isBuffering = true
        val saved = watchProgressDao.getByKey(progressKey)
        val resumeMs = saved?.positionMs ?: 0L
        var offlineFile: File? = null

        val lookupId = activeDownloadId?.takeIf { it.isNotBlank() }
            ?: DownloadEntity.makeId(subjectId, activeSeason, activeEpisode)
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
            exoPlayer.setMediaItem(buildMediaItem(fileUri))
            exoPlayer.prepare()
            if (resumeMs > 0L) exoPlayer.seekTo(resumeMs)
        } else if (!activeDownloadId.isNullOrBlank()) {
            isBuffering = false
            errorMsg = "${KinoErrorCode.ERR_STORAGE_IO.code}: Offline file not found on disk"
        } else {
            try {
                val playInfo = api.getPlayInfo(subjectId, activeSeason, activeEpisode)
                availableStreams = playInfo.streams
                val best = playInfo.streams.firstOrNull()
                if (best != null) {
                    loadOnlineStream(best, resumeMs)
                } else {
                    isBuffering = false
                    errorMsg = "${KinoErrorCode.ERR_STREAM_NOT_FOUND.code}: No playable stream returned"
                }
            } catch (e: KinoException) {
                isBuffering = false
                errorMsg = e.displayMessage
            } catch (e: Exception) {
                isBuffering = false
                errorMsg = "${KinoErrorCode.ERR_API_HTTP.code}: ${e.message ?: "Failed to load stream"}"
            }
        }
    }

    // Auto-hide HUD after 5s while playing (never while side panel open)
    LaunchedEffect(showControls, isPlaying, sidePanel, isScrubberFocused) {
        if (showControls && isPlaying && sidePanel == PlayerSidePanel.NONE && !isScrubberFocused) {
            delay(5000L)
            hideHud()
        }
    }

    LaunchedEffect(seekBadgeGeneration) {
        if (seekBadgeVisible) {
            delay(950L)
            seekBadgeVisible = false
            seekAccumSeconds = 0
        }
    }

    // Position ticker + 12s Up Next trigger
    LaunchedEffect(exoPlayer) {
        while (true) {
            positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            durationMs = exoPlayer.duration.coerceAtLeast(0L)
            isPlaying = exoPlayer.isPlaying
            if (positionMs > 0L) persistProgress(positionMs, durationMs)
            if (isSeries && nextEpisodeTarget != null && !autoAdvanceDismissed &&
                autoAdvanceCountdown == null && durationMs > 60_000L &&
                positionMs >= durationMs - 12_000L && errorMsg == null
            ) {
                autoAdvanceCountdown = 10
            }
            delay(1000L)
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY && activeDownloadId.isNullOrBlank()) {
                    val dur = exoPlayer.duration
                    if (dur in 1_000L..45_000L) {
                        val cur = selectedStream
                        exoPlayer.stop()
                        if (cur != null) {
                            val updatedFailed = failedStreamUrls + cur.url
                            failedStreamUrls = updatedFailed
                            val fallback = availableStreams.firstOrNull { it.url !in updatedFailed }
                            if (fallback != null) {
                                loadOnlineStream(fallback, 0L)
                                return
                            }
                        }
                        isBuffering = false
                        errorMsg = "${KinoErrorCode.ERR_DECOY_ONLY.code}: Stream not available yet for this title"
                        return
                    }
                }
                isBuffering = playbackState == Player.STATE_BUFFERING ||
                    (playbackState == Player.STATE_IDLE && streamUrl == null && errorMsg == null)
                if (playbackState == Player.STATE_ENDED && nextEpisodeTarget != null &&
                    errorMsg == null && autoAdvanceCountdown == null && !autoAdvanceDismissed
                ) {
                    autoAdvanceCountdown = 5
                }
            }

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
                val cur = selectedStream
                if (cur != null) {
                    val updatedFailed = failedStreamUrls + cur.url
                    failedStreamUrls = updatedFailed
                    val fallback = availableStreams.firstOrNull { it.url !in updatedFailed }
                    if (fallback != null) {
                        val resumeAt = exoPlayer.currentPosition.coerceAtLeast(positionMs)
                        loadOnlineStream(fallback, resumeAt)
                        return
                    }
                }
                isBuffering = false
                val typedCode = when (error.errorCode) {
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED -> KinoErrorCode.ERR_NET_OFFLINE
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> KinoErrorCode.ERR_NET_TIMEOUT
                    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> {
                        val httpCode = (error.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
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
            persistProgress(
                exoPlayer.currentPosition.coerceAtLeast(0L),
                exoPlayer.duration.coerceAtLeast(0L)
            )
            exoPlayer.removeListener(listener)
            mediaSession.release()
            exoPlayer.release()
        }
    }

    LaunchedEffect(Unit) {
        delay(60L)
        runCatching { playPauseFocusRequester.requestFocus() }
    }

    BackHandler(enabled = sidePanel != PlayerSidePanel.NONE || showControls) {
        when {
            sidePanel != PlayerSidePanel.NONE -> {
                sidePanel = PlayerSidePanel.NONE
                runCatching { playPauseFocusRequester.requestFocus() }
            }
            showControls -> hideHud()
        }
    }

    val displayPosMs = scrubberPreviewMs ?: positionMs
    val maxDurMs = durationMs.coerceAtLeast(1L)
    val remainingMs = (durationMs - displayPosMs).coerceAtLeast(0L)
    val endsAtStr = remember(remainingMs, durationMs) {
        if (durationMs <= 0L || remainingMs <= 0L) null
        else {
            val endDate = Date(System.currentTimeMillis() + remainingMs)
            "Ends at ${SimpleDateFormat("h:mm a", Locale.getDefault()).format(endDate)}"
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocusRequester)
            .focusable()
            .pointerInput(Unit) {
                detectTapGestures(onTap = { if (showControls) hideHud() else openHud() })
            }
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val k = keyEvent.key
                val isRepeat = keyEvent.nativeKeyEvent.repeatCount > 0

                // 1. Hardware media keys always work
                when (k) {
                    Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause -> {
                        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                        openHud()
                        return@onPreviewKeyEvent true
                    }
                    Key.MediaStop -> {
                        onBack()
                        return@onPreviewKeyEvent true
                    }
                    Key.MediaFastForward -> {
                        seekBy(10_000L)
                        return@onPreviewKeyEvent true
                    }
                    Key.MediaRewind -> {
                        seekBy(-10_000L)
                        return@onPreviewKeyEvent true
                    }
                    Key.MediaNext -> {
                        if (nextEpisodeTarget != null) {
                            switchToEpisode(nextEpisodeTarget.first, nextEpisodeTarget.second)
                            return@onPreviewKeyEvent true
                        }
                    }
                    Key.MediaPrevious -> {
                        if (prevEpisodeTarget != null) {
                            switchToEpisode(prevEpisodeTarget.first, prevEpisodeTarget.second)
                            return@onPreviewKeyEvent true
                        }
                    }
                    Key.Menu, Key.Info -> {
                        if (isSeries) openSidePanel(PlayerSidePanel.EPISODES)
                        else openHud()
                        return@onPreviewKeyEvent true
                    }
                    else -> {}
                }

                // 2. When side drawer is open, Back closes it; everything else navigates inside drawer
                if (sidePanel != PlayerSidePanel.NONE) {
                    if (k == Key.Back || k == Key.Escape || k == Key.ButtonB) {
                        sidePanel = PlayerSidePanel.NONE
                        runCatching { playPauseFocusRequester.requestFocus() }
                        return@onPreviewKeyEvent true
                    }
                    return@onPreviewKeyEvent false
                }

                // 3. When HUD is hidden: Netflix instant D-pad behavior
                if (!showControls) {
                    return@onPreviewKeyEvent when (k) {
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.ButtonA -> {
                            openHud(focusScrubber = false)
                            true
                        }
                        Key.Spacebar -> {
                            if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                            openHud(focusScrubber = false)
                            true
                        }
                        Key.DirectionLeft -> {
                            seekBy(if (isRepeat) -30_000L else -10_000L)
                            true
                        }
                        Key.DirectionRight -> {
                            seekBy(if (isRepeat) 30_000L else 10_000L)
                            true
                        }
                        Key.DirectionUp -> {
                            openHud(focusScrubber = true)
                            true
                        }
                        Key.DirectionDown -> {
                            openHud(focusScrubber = false)
                            true
                        }
                        Key.Back, Key.Escape, Key.ButtonB -> {
                            onBack()
                            true
                        }
                        else -> false
                    }
                }

                // 4. When HUD is visible & Scrubber is focused
                if (isScrubberFocused) {
                    when (k) {
                        Key.DirectionLeft -> {
                            scrubPreviewBy(if (isRepeat) -30_000L else -10_000L)
                            return@onPreviewKeyEvent true
                        }
                        Key.DirectionRight -> {
                            scrubPreviewBy(if (isRepeat) 30_000L else 10_000L)
                            return@onPreviewKeyEvent true
                        }
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.Spacebar, Key.ButtonA -> {
                            if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                            return@onPreviewKeyEvent true
                        }
                        Key.DirectionDown -> {
                            runCatching { playPauseFocusRequester.requestFocus() }
                            return@onPreviewKeyEvent true
                        }
                        else -> {}
                    }
                }

                if (k == Key.Back || k == Key.Escape || k == Key.ButtonB) {
                    hideHud()
                    return@onPreviewKeyEvent true
                }
                false
            }
    ) {
        // ── 1. Video Surface ────────────────────────────────────────────────
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    player = exoPlayer
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                }
            },
            update = { pv ->
                pv.player = exoPlayer
                pv.resizeMode = resizeMode
            },
            modifier = Modifier.fillMaxSize()
        )

        // ── 2. Buffering / Paused Center Indicator ──────────────────────────
        if (isBuffering && errorMsg == null) {
            CircularProgressIndicator(
                color = KinoSignal,
                modifier = Modifier.align(Alignment.Center)
            )
        } else if (!isPlaying && !showControls && errorMsg == null) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.65f))
                    .border(1.5.dp, Color.White.copy(alpha = 0.35f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Pause, null, tint = KinoIvory, modifier = Modifier.size(40.dp))
            }
        }

        // ── 3. Top-Center Seek Accumulator HUD ──────────────────────────────
        AnimatedVisibility(
            visible = seekBadgeVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 28.dp)
        ) {
            val fraction = (seekTargetMs.toFloat() / maxDurMs.toFloat()).coerceIn(0f, 1f)
            Column(
                modifier = Modifier
                    .width(260.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xEE141418))
                    .border(1.2.dp, KinoSignal.copy(alpha = 0.85f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = if (seekBadgeForward) Icons.Rounded.FastForward else Icons.Rounded.FastRewind,
                        contentDescription = null,
                        tint = KinoSignal,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "${if (seekAccumSeconds >= 0) "+" else ""}${seekAccumSeconds}s  ·  ${formatDurationMs(seekTargetMs)}",
                        style = KinoTimerMono.copy(color = KinoIvory, fontWeight = FontWeight.Bold)
                    )
                }
                if (!showControls && durationMs > 0L) {
                    Spacer(modifier = Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier.fillMaxWidth().height(4.dp),
                        color = KinoSignal,
                        trackColor = Color.White.copy(alpha = 0.22f)
                    )
                }
            }
        }

        // ── 4. Error Recovery Overlay ───────────────────────────────────────
        if (errorMsg != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xE60D0D0F)),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 520.dp)
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Icon(Icons.Rounded.ErrorOutline, null, tint = KinoSignal, modifier = Modifier.size(54.dp))
                    Text(
                        text = errorMsg ?: "Playback error",
                        style = KinoTypography.bodyMedium.copy(color = KinoIvory)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TvHeroButton(
                            text = "Retry",
                            icon = Icons.Rounded.Refresh,
                            isPrimary = true,
                            onClick = {
                                errorMsg = null
                                isBuffering = true
                                selectedStream?.let { loadOnlineStream(it, positionMs) }
                                    ?: switchToEpisode(activeSeason, activeEpisode)
                            }
                        )
                        TvHeroButton(
                            text = "Go Back",
                            icon = Icons.AutoMirrored.Rounded.ArrowBack,
                            onClick = onBack
                        )
                    }
                }
            }
        }

        // ── 5. Netflix TV HUD Overlay (Top Bar + Scrubber + Transport Bar) ─
        AnimatedVisibility(
            visible = showControls && errorMsg == null,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Top Bar
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                0.0f to Color.Black.copy(alpha = 0.88f),
                                1.0f to Color.Transparent
                            )
                        )
                        .padding(horizontal = 36.dp, vertical = 22.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TvFocusContainer(
                        onClick = onBack,
                        shape = CircleShape,
                        focusedScale = 1.1f
                    ) { isFocused ->
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .background(if (isFocused) KinoSignal else Color.White.copy(alpha = 0.12f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = KinoIvory)
                        }
                    }

                    Spacer(modifier = Modifier.width(16.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            style = KinoTypography.titleLarge.copy(color = KinoIvory, fontWeight = FontWeight.Black),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (isSeries && activeSeason > 0) {
                            Text(
                                text = "Season $activeSeason · Episode $activeEpisode",
                                style = KinoTypography.bodySmall.copy(color = KinoIvory.copy(alpha = 0.78f))
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        TechBadge(text = resolutionLabel, accent = KinoSignal)
                        if (endsAtStr != null) TechBadge(text = endsAtStr)
                    }
                }

                // Bottom Bar: Interactive Focusable Scrubber + Controls
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                0.0f to Color.Transparent,
                                0.35f to Color.Black.copy(alpha = 0.78f),
                                1.0f to Color.Black.copy(alpha = 0.96f)
                            )
                        )
                        .padding(horizontal = 36.dp, vertical = 22.dp)
                ) {
                    // Focusable Scrubber Bar
                    val fraction = (displayPosMs.toFloat() / maxDurMs.toFloat()).coerceIn(0f, 1f)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Text(
                            text = formatDurationMs(displayPosMs),
                            style = KinoTimerMono.copy(color = if (isScrubberFocused) KinoSignal else KinoIvory)
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(scrubberFocusRequester)
                                .focusProperties { down = playPauseFocusRequester }
                                .onFocusChanged { state ->
                                    isScrubberFocused = state.isFocused
                                    if (!state.isFocused) scrubberPreviewMs = null
                                }
                                .focusable(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            if (isScrubberFocused) {
                                Box(
                                    modifier = Modifier
                                        .padding(bottom = 6.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(KinoSignal)
                                        .padding(horizontal = 12.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = "◀  ${formatDurationMs(displayPosMs)}  ▶",
                                        style = KinoTechMono.copy(color = KinoIvory, fontWeight = FontWeight.Black)
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(if (isScrubberFocused) 8.dp else 4.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(if (isScrubberFocused) Color.White.copy(alpha = 0.38f) else Color.White.copy(alpha = 0.24f))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(fraction)
                                        .fillMaxHeight()
                                        .background(KinoSignal)
                                )
                            }
                        }
                        Text(
                            text = "-${formatDurationMs(remainingMs)}",
                            style = KinoTimerMono.copy(color = KinoSlate)
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // Transport & Settings Row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusGroup(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Play/Pause (Primary Focus Anchor)
                            TvFocusContainer(
                                modifier = Modifier
                                    .size(50.dp)
                                    .focusRequester(playPauseFocusRequester)
                                    .focusProperties { up = scrubberFocusRequester },
                                onClick = { if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play() },
                                shape = CircleShape,
                                focusedScale = 1.12f
                            ) { isFocused ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(if (isFocused) KinoIvory else KinoSignal),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = if (isPlaying) "Pause" else "Play",
                                        tint = if (isFocused) KinoVoid else KinoIvory,
                                        modifier = Modifier.size(30.dp)
                                    )
                                }
                            }

                            TvPlayerPill(
                                icon = Icons.Rounded.Replay10,
                                label = "-10s",
                                upTarget = scrubberFocusRequester,
                                onClick = { seekBy(-10_000L) }
                            )
                            TvPlayerPill(
                                icon = Icons.Rounded.Forward10,
                                label = "+10s",
                                upTarget = scrubberFocusRequester,
                                onClick = { seekBy(10_000L) }
                            )
                            if (prevEpisodeTarget != null) {
                                TvPlayerPill(
                                    icon = Icons.Rounded.SkipPrevious,
                                    label = "Prev Ep",
                                    upTarget = scrubberFocusRequester,
                                    onClick = { switchToEpisode(prevEpisodeTarget.first, prevEpisodeTarget.second) }
                                )
                            }
                            if (nextEpisodeTarget != null) {
                                TvPlayerPill(
                                    icon = Icons.Rounded.SkipNext,
                                    label = "Next Ep",
                                    accent = true,
                                    upTarget = scrubberFocusRequester,
                                    onClick = { switchToEpisode(nextEpisodeTarget.first, nextEpisodeTarget.second) }
                                )
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (isSeries) {
                                TvPlayerPill(
                                    icon = Icons.Rounded.VideoLibrary,
                                    label = "Episodes",
                                    upTarget = scrubberFocusRequester,
                                    onClick = { openSidePanel(PlayerSidePanel.EPISODES) }
                                )
                            }
                            if (availableStreams.isNotEmpty()) {
                                TvPlayerPill(
                                    icon = Icons.Rounded.HighQuality,
                                    label = resolutionLabel,
                                    upTarget = scrubberFocusRequester,
                                    onClick = { openSidePanel(PlayerSidePanel.QUALITY) }
                                )
                            }
                            TvPlayerPill(
                                icon = Icons.Rounded.Speed,
                                label = "${playbackSpeed}x",
                                upTarget = scrubberFocusRequester,
                                onClick = { openSidePanel(PlayerSidePanel.SPEED) }
                            )
                            TvPlayerPill(
                                icon = Icons.Rounded.AspectRatio,
                                label = when (resizeMode) {
                                    AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> "Crop"
                                    AspectRatioFrameLayout.RESIZE_MODE_FILL -> "Fill"
                                    else -> "Fit"
                                },
                                upTarget = scrubberFocusRequester,
                                onClick = {
                                    resizeMode = when (resizeMode) {
                                        AspectRatioFrameLayout.RESIZE_MODE_FIT -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                        AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                                        else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }

        // ── 6. Netflix TV "Up Next" Auto-Advance Card ───────────────────────
        AnimatedVisibility(
            visible = autoAdvanceCountdown != null && nextEpisodeTarget != null && sidePanel == PlayerSidePanel.NONE,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 36.dp, bottom = 112.dp)
        ) {
            val target = nextEpisodeTarget
            Column(
                modifier = Modifier
                    .width(340.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xF518181D))
                    .border(1.5.dp, KinoSignal.copy(alpha = 0.85f), RoundedCornerShape(14.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "UP NEXT IN ${autoAdvanceCountdown ?: 0}S",
                    style = KinoTechMono.copy(color = KinoSignal, fontWeight = FontWeight.Black, fontSize = 11.sp)
                )
                if (target != null) {
                    Text(
                        text = "$title · S${target.first} E${target.second}",
                        style = KinoTypography.titleMedium.copy(color = KinoIvory, fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvHeroButton(
                        text = "Play Now",
                        icon = Icons.Rounded.PlayArrow,
                        isPrimary = true,
                        onClick = { if (target != null) switchToEpisode(target.first, target.second) }
                    )
                    TvHeroButton(
                        text = "Cancel",
                        icon = Icons.Rounded.Close,
                        onClick = {
                            autoAdvanceCountdown = null
                            autoAdvanceDismissed = true
                        }
                    )
                }
            }
        }

        // ── 7. Right-Side Netflix Drawer (Episodes / Quality / Speed) ───────
        AnimatedVisibility(
            visible = sidePanel != PlayerSidePanel.NONE,
            enter = slideInHorizontally(initialOffsetX = { it }),
            exit = slideOutHorizontally(targetOffsetX = { it }),
            modifier = Modifier.align(Alignment.CenterEnd)
        ) {
            TvPlayerSideDrawer(
                panel = sidePanel,
                title = title,
                seasons = seasons,
                activeSeason = activeSeason,
                activeEpisode = activeEpisode,
                streams = availableStreams,
                selectedStream = selectedStream,
                playbackSpeed = playbackSpeed,
                panelFocusRequester = panelFocusRequester,
                onClose = {
                    sidePanel = PlayerSidePanel.NONE
                    runCatching { playPauseFocusRequester.requestFocus() }
                },
                onSelectEpisode = { s, e -> switchToEpisode(s, e) },
                onSelectStream = { src ->
                    val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                    sidePanel = PlayerSidePanel.NONE
                    loadOnlineStream(src, pos)
                },
                onSelectSpeed = { spd ->
                    playbackSpeed = spd
                    exoPlayer.setPlaybackSpeed(spd)
                    sidePanel = PlayerSidePanel.NONE
                }
            )
        }
    }
}

@Composable
private fun TvPlayerPill(
    icon: ImageVector,
    label: String,
    accent: Boolean = false,
    upTarget: FocusRequester,
    onClick: () -> Unit
) {
    TvFocusContainer(
        modifier = Modifier.focusProperties { up = upTarget },
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        focusedScale = 1.06f
    ) { isFocused ->
        Row(
            modifier = Modifier
                .background(
                    when {
                        isFocused -> KinoIvory
                        accent -> KinoSignal.copy(alpha = 0.85f)
                        else -> Color.White.copy(alpha = 0.14f)
                    }
                )
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (isFocused) KinoVoid else KinoIvory,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = label,
                style = KinoTypography.labelLarge.copy(
                    color = if (isFocused) KinoVoid else KinoIvory,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            )
        }
    }
}

@Composable
private fun TvPlayerSideDrawer(
    panel: PlayerSidePanel,
    title: String,
    seasons: List<SeasonInfo>,
    activeSeason: Int,
    activeEpisode: Int,
    streams: List<StreamSource>,
    selectedStream: StreamSource?,
    playbackSpeed: Float,
    panelFocusRequester: FocusRequester,
    onClose: () -> Unit,
    onSelectEpisode: (Int, Int) -> Unit,
    onSelectStream: (StreamSource) -> Unit,
    onSelectSpeed: (Float) -> Unit
) {
    var seasonTab by remember(activeSeason) {
        mutableIntStateOf(
            seasons.indexOfFirst { it.seasonNumber == activeSeason }.coerceAtLeast(0)
        )
    }

    Column(
        modifier = Modifier
            .width(420.dp)
            .fillMaxHeight()
            .background(Color(0xF7111115))
            .border(1.dp, Color.White.copy(alpha = 0.12f))
            .padding(24.dp)
            .focusGroup()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = when (panel) {
                    PlayerSidePanel.EPISODES -> "Episodes · $title"
                    PlayerSidePanel.QUALITY -> "Stream Quality"
                    PlayerSidePanel.SPEED -> "Playback Speed"
                    PlayerSidePanel.NONE -> ""
                },
                style = KinoTypography.titleLarge.copy(color = KinoIvory, fontWeight = FontWeight.Black),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            TvFocusContainer(
                modifier = Modifier.size(36.dp),
                onClick = onClose,
                shape = CircleShape,
                focusedScale = 1.08f
            ) { isFocused ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(if (isFocused) KinoSignal else KinoSurface),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Close, "Close", tint = KinoIvory, modifier = Modifier.size(18.dp))
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        when (panel) {
            PlayerSidePanel.EPISODES -> {
                if (seasons.size > 1) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(bottom = 14.dp)
                    ) {
                        itemsIndexed(seasons) { idx, s ->
                            TvFilterPill(
                                label = "Season ${s.seasonNumber}",
                                selected = idx == seasonTab,
                                onClick = { seasonTab = idx }
                            )
                        }
                    }
                }
                val eps = seasons.getOrNull(seasonTab)?.episodes.orEmpty()
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    itemsIndexed(eps, key = { _, e -> "ep_${e.season}_${e.episode}" }) { idx, ep ->
                        val isCurrent = ep.season == activeSeason && ep.episode == activeEpisode
                        val mod = if (isCurrent || (idx == 0 && eps.none { it.season == activeSeason && it.episode == activeEpisode })) {
                            Modifier.focusRequester(panelFocusRequester)
                        } else Modifier

                        TvFocusContainer(
                            modifier = mod.fillMaxWidth(),
                            onClick = { onSelectEpisode(ep.season, ep.episode) },
                            shape = RoundedCornerShape(10.dp),
                            focusedScale = 1.03f
                        ) { isFocused ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        when {
                                            isCurrent -> KinoSignal.copy(alpha = 0.24f)
                                            isFocused -> KinoElevated
                                            else -> KinoSurface
                                        }
                                    )
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(if (isCurrent) KinoSignal else Color.White.copy(alpha = 0.1f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isCurrent) {
                                        Icon(Icons.Rounded.PlayArrow, null, tint = KinoIvory, modifier = Modifier.size(20.dp))
                                    } else {
                                        Text("${ep.episode}", style = KinoTechMono.copy(color = KinoIvory))
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = ep.title.ifBlank { "Episode ${ep.episode}" },
                                        style = KinoTypography.titleSmall.copy(
                                            color = if (isCurrent) KinoGold else KinoIvory,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (ep.durationMinutes > 0) {
                                        Text("${ep.durationMinutes} min", style = KinoTechMono.copy(color = KinoSlate))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            PlayerSidePanel.QUALITY -> {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(streams) { idx, src ->
                        val isCurrent = src.url == selectedStream?.url
                        val mod = if (isCurrent || idx == 0) Modifier.focusRequester(panelFocusRequester) else Modifier
                        TvFocusContainer(
                            modifier = mod.fillMaxWidth(),
                            onClick = { onSelectStream(src) },
                            shape = RoundedCornerShape(10.dp),
                            focusedScale = 1.03f
                        ) { _ ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(if (isCurrent) KinoSignal.copy(alpha = 0.24f) else KinoSurface)
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = src.resolution.ifBlank { "Auto" },
                                        style = KinoTypography.titleMedium.copy(color = KinoIvory, fontWeight = FontWeight.Bold)
                                    )
                                    Text(src.format, style = KinoTechMono.copy(color = KinoSlate))
                                }
                                if (isCurrent) Icon(Icons.Rounded.CheckCircle, null, tint = KinoSignal)
                            }
                        }
                    }
                }
            }

            PlayerSidePanel.SPEED -> {
                val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(speeds) { _, spd ->
                        val isCurrent = kotlin.math.abs(spd - playbackSpeed) < 0.01f
                        val mod = if (isCurrent) Modifier.focusRequester(panelFocusRequester) else Modifier
                        TvFocusContainer(
                            modifier = mod.fillMaxWidth(),
                            onClick = { onSelectSpeed(spd) },
                            shape = RoundedCornerShape(10.dp),
                            focusedScale = 1.03f
                        ) { _ ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(if (isCurrent) KinoSignal.copy(alpha = 0.24f) else KinoSurface)
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (spd == 1.0f) "1.0x (Normal)" else "${spd}x",
                                    style = KinoTypography.titleMedium.copy(color = KinoIvory, fontWeight = FontWeight.Bold),
                                    modifier = Modifier.weight(1f)
                                )
                                if (isCurrent) Icon(Icons.Rounded.CheckCircle, null, tint = KinoSignal)
                            }
                        }
                    }
                }
            }

            PlayerSidePanel.NONE -> {}
        }
    }
}
