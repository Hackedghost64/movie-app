package com.kinobox.movie.ui.screens

import android.app.Activity
import android.content.pm.ActivityInfo
import android.net.Uri
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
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
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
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
import com.kinobox.movie.ui.components.formatDurationMs
import com.kinobox.movie.ui.theme.KinoBorder
import com.kinobox.movie.ui.theme.KinoIvory
import com.kinobox.movie.ui.theme.KinoSignal
import com.kinobox.movie.ui.theme.KinoSquircleShape
import com.kinobox.movie.ui.theme.KinoSurface
import com.kinobox.movie.ui.theme.KinoTimerMono
import com.kinobox.movie.ui.theme.KinoTypography
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

private val NetflixRed = Color(0xFFE50914)
private val PlayerPersistScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

private data class DoubleTapFeedback(
    val isForward: Boolean,
    val key: Long = System.currentTimeMillis()
)

@kotlin.OptIn(ExperimentalMaterial3Api::class)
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
    val activity = context as? Activity
    val scope = rememberCoroutineScope()
    var activeSeason by remember(subjectId, season) { mutableIntStateOf(season) }
    var activeEpisode by remember(subjectId, episode) { mutableIntStateOf(episode) }
    var activeDownloadId by remember(subjectId, downloadId) { mutableStateOf(downloadId) }
    var seasons by remember(subjectId) { mutableStateOf<List<SeasonInfo>>(emptyList()) }
    var autoAdvanceCountdown by remember { mutableStateOf<Int?>(null) }

    val isSeries = subjectType == 2 || subjectType == 7 || activeSeason > 0 || activeEpisode > 0
    val progressKey = remember(subjectId, activeSeason, activeEpisode) {
        WatchProgressEntity.makeKey(subjectId, activeSeason, activeEpisode)
    }

    val nextEpisodeTarget: Pair<Int, Int>? = remember(seasons, activeSeason, activeEpisode, isSeries) {
        if (!isSeries) {
            null
        } else if (seasons.isNotEmpty()) {
            val sIdx = seasons.indexOfFirst { it.seasonNumber == activeSeason.coerceAtLeast(1) }
            if (sIdx >= 0) {
                val curSeason = seasons[sIdx]
                val nextInSeason = curSeason.episodes.firstOrNull { it.episode > activeEpisode }
                if (nextInSeason != null) {
                    curSeason.seasonNumber to nextInSeason.episode
                } else {
                    val nextSeason = seasons.getOrNull(sIdx + 1)
                    val firstNextEp = nextSeason?.episodes?.firstOrNull()
                    if (nextSeason != null && firstNextEp != null) {
                        nextSeason.seasonNumber to firstNextEp.episode
                    } else null
                }
            } else {
                activeSeason.coerceAtLeast(1) to (activeEpisode + 1)
            }
        } else if (activeEpisode > 0) {
            activeSeason.coerceAtLeast(1) to (activeEpisode + 1)
        } else null
    }

    var streamUrl by remember { mutableStateOf<String?>(null) }
    var availableStreams by remember { mutableStateOf<List<StreamSource>>(emptyList()) }
    var selectedStream by remember { mutableStateOf<StreamSource?>(null) }
    var failedStreamUrls by remember { mutableStateOf<Set<String>>(emptySet()) }
    var reloadNonce by remember { mutableIntStateOf(0) }
    var resolutionLabel by remember { mutableStateOf(if (!downloadId.isNullOrBlank()) "OFFLINE" else "AUTO") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    var showControls by remember { mutableStateOf(true) }
    var isPlaying by remember { mutableStateOf(true) }
    var isBuffering by remember { mutableStateOf(true) }
    var isLocked by remember { mutableStateOf(false) }
    var showUnlockPill by remember { mutableStateOf(false) }

    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var isDraggingSlider by remember { mutableStateOf(false) }
    var sliderDragPos by remember { mutableFloatStateOf(0f) }

    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var brightness by remember { mutableFloatStateOf(0.75f) }
    var resizeMode by remember { mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT) }
    var doubleTapFeedback by remember { mutableStateOf<DoubleTapFeedback?>(null) }
    var showSettingsSheet by remember { mutableStateOf(false) }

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
            if (keepAwake) {
                activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    // Enter immersive landscape like Shinsei Anime & Netflix mobile, force portrait on exit
    DisposableEffect(activity) {
        if (activity != null) {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            if (activity != null) {
                activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                val lp = activity.window.attributes
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                activity.window.attributes = lp
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
                val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    BackHandler(enabled = isLocked || showSettingsSheet) {
        if (showSettingsSheet) {
            showSettingsSheet = false
        } else if (isLocked) {
            showUnlockPill = true
        }
    }

    fun applyBrightness(level: Float) {
        val clamped = level.coerceIn(0.05f, 1.0f)
        brightness = clamped
        activity?.window?.let { win ->
            val lp = win.attributes
            lp.screenBrightness = clamped
            win.attributes = lp
        }
    }

    fun persistProgress(pos: Long, dur: Long) {
        if (pos <= 0L || (dur in 1_000L..45_000L)) return
        PlayerPersistScope.launch {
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
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    fun buildMediaItem(uri: Uri): MediaItem {
        val displayTitle = if (activeSeason > 0 && activeEpisode > 0) "$title • S${activeSeason}E${activeEpisode}" else title
        val meta = MediaMetadata.Builder()
            .setTitle(displayTitle)
            .apply {
                if (coverUrl.isNotBlank()) {
                    setArtworkUri(Uri.parse(coverUrl))
                }
            }
            .build()
        return MediaItem.Builder()
            .setUri(uri)
            .setMediaMetadata(meta)
            .build()
    }

    fun loadOnlineStream(source: StreamSource, seekPositionMs: Long) {
        streamUrl = source.url
        selectedStream = source
        resolutionLabel = source.resolution.ifBlank { "AUTO" }
        errorMsg = null
        isBuffering = true
        val headers = mutableMapOf(
            "User-Agent" to MovieBoxConstants.USER_AGENT,
            "Referer" to "${MovieBoxConstants.H5_BASE_URL}/"
        )
        if (!source.cookie.isNullOrBlank()) {
            headers["Cookie"] = source.cookie
        }
        val httpFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15000)
            .setReadTimeoutMs(20000)
            .setDefaultRequestProperties(headers)
        val dataSourceFactory = DefaultDataSource.Factory(context, httpFactory)
        val mediaSource = DefaultMediaSourceFactory(dataSourceFactory)
            .createMediaSource(buildMediaItem(Uri.parse(source.url)))
        exoPlayer.playWhenReady = true
        exoPlayer.setMediaSource(mediaSource)
        exoPlayer.prepare()
        if (seekPositionMs > 0L) {
            exoPlayer.seekTo(seekPositionMs)
        }
    }

    fun switchToEpisode(nextSe: Int, nextEp: Int) {
        autoAdvanceCountdown = null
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
        val target = nextEpisodeTarget
        if (target == null) {
            autoAdvanceCountdown = null
            return@LaunchedEffect
        }
        if (count <= 0) {
            switchToEpisode(target.first, target.second)
        } else {
            delay(1000L)
            autoAdvanceCountdown = count - 1
        }
    }

    LaunchedEffect(subjectId, activeSeason, activeEpisode, activeDownloadId, reloadNonce) {
        autoAdvanceCountdown = null
        failedStreamUrls = emptySet()
        errorMsg = null
        isBuffering = true
        val saved = watchProgressDao.getByKey(progressKey)
        val resumeMs = saved?.positionMs ?: 0L
        var offlineFile: File? = null

        val lookupId = activeDownloadId?.takeIf { it.isNotBlank() } ?: DownloadEntity.makeId(subjectId, activeSeason, activeEpisode)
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
            if (resumeMs > 0L) {
                exoPlayer.seekTo(resumeMs)
            }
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

    // Auto-hide controls after 4s while playing (Shinsei Anime behavior)
    LaunchedEffect(showControls, isPlaying, showSettingsSheet, isDraggingSlider, isLocked) {
        if (showControls && isPlaying && !showSettingsSheet && !isDraggingSlider && !isLocked) {
            delay(4000L)
            showControls = false
        }
    }

    LaunchedEffect(showUnlockPill) {
        if (showUnlockPill) {
            delay(2500L)
            showUnlockPill = false
        }
    }

    LaunchedEffect(doubleTapFeedback?.key) {
        if (doubleTapFeedback != null) {
            delay(550L)
            doubleTapFeedback = null
        }
    }

    LaunchedEffect(exoPlayer) {
        while (true) {
            if (!isDraggingSlider) {
                positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            }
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
                if (playbackState == Player.STATE_ENDED && nextEpisodeTarget != null && errorMsg == null) {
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
            mediaSession.release()
            exoPlayer.release()
        }
    }

    val curPos = if (isDraggingSlider) sliderDragPos.toLong() else positionMs
    val maxDur = durationMs.coerceAtLeast(1L)
    val remainingMs = (durationMs - curPos).coerceAtLeast(0L)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(isLocked) {
                detectTapGestures(
                    onTap = {
                        if (isLocked) {
                            showUnlockPill = !showUnlockPill
                        } else {
                            showControls = !showControls
                        }
                    },
                    onDoubleTap = { offset ->
                        if (isLocked) {
                            showUnlockPill = true
                            return@detectTapGestures
                        }
                        val isForward = offset.x > size.width / 2f
                        val delta = if (isForward) 10_000L else -10_000L
                        val rawDur = exoPlayer.duration
                        val rawTarget = (exoPlayer.currentPosition + delta).coerceAtLeast(0L)
                        val target = if (rawDur > 0L && rawDur != C.TIME_UNSET) rawTarget.coerceAtMost(rawDur) else rawTarget
                        exoPlayer.seekTo(target)
                        positionMs = target
                        doubleTapFeedback = DoubleTapFeedback(isForward = isForward)
                    }
                )
            }
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = false
                    this.keepScreenOn = keepAwake
                    this.resizeMode = resizeMode
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                }
            },
            update = { view ->
                if (view.keepScreenOn != keepAwake) {
                    view.keepScreenOn = keepAwake
                }
                if (view.resizeMode != resizeMode) {
                    view.resizeMode = resizeMode
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        // Shinsei Anime radial double-tap ripple feedback
        doubleTapFeedback?.let { feedback ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .align(if (feedback.isForward) Alignment.CenterEnd else Alignment.CenterStart),
                contentAlignment = if (feedback.isForward) Alignment.CenterEnd else Alignment.CenterStart
            ) {
                DoubleTapRippleIndicator(isForward = feedback.isForward)
            }
        }

        errorMsg?.let { msg ->
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(text = msg, style = KinoTypography.bodyMedium, color = KinoSignal)
                Surface(
                    onClick = { reloadNonce++ },
                    shape = KinoSquircleShape(8.dp),
                    color = KinoIvory
                ) {
                    Text(
                        text = "Retry",
                        style = KinoTypography.labelLarge.copy(color = Color.Black),
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                    )
                }
            }
        }

        // Screen Lock Unlock Pill
        AnimatedVisibility(
            visible = isLocked && showUnlockPill,
            enter = fadeIn(tween(200)),
            exit = fadeOut(tween(200)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 28.dp)
        ) {
            Surface(
                onClick = {
                    isLocked = false
                    showUnlockPill = false
                    showControls = true
                },
                shape = RoundedCornerShape(24.dp),
                color = Color.Black.copy(alpha = 0.82f),
                border = BorderStroke(1.dp, KinoBorder)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.LockOpen, contentDescription = "Unlock", tint = KinoIvory, modifier = Modifier.size(18.dp))
                    Text("Screen Locked · Tap to Unlock", color = KinoIvory, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // Netflix + Shinsei Anime Controls Overlay
        AnimatedVisibility(
            visible = showControls && !isLocked,
            enter = fadeIn(tween(220)),
            exit = fadeOut(tween(220))
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Top & bottom gradient scrims
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(100.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.78f), Color.Transparent)
                            )
                        )
                        .align(Alignment.TopCenter)
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(145.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f))
                            )
                        )
                        .align(Alignment.BottomCenter)
                )

                // TOP BAR: [Quality Pill]    Centered Title / Ep    [×]
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 14.dp)
                        .align(Alignment.TopCenter)
                ) {
                    Surface(
                        onClick = { if (availableStreams.isNotEmpty()) showSettingsSheet = true },
                        shape = RoundedCornerShape(8.dp),
                        color = Color.White.copy(alpha = 0.14f),
                        modifier = Modifier.align(Alignment.CenterStart)
                    ) {
                        Text(
                            text = resolutionLabel,
                            color = KinoIvory,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }

                    val headerTitle = if (activeSeason > 0 || activeEpisode > 0) {
                        "S%d: E%d \"%s\"".format(activeSeason, activeEpisode, title)
                    } else {
                        title
                    }
                    Text(
                        text = headerTitle,
                        color = KinoIvory,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 88.dp)
                    )

                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.align(Alignment.CenterEnd)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = KinoIvory,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }

                // LEFT BRIGHTNESS SLIDER (Netflix reference)
                Column(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 22.dp)
                        .pointerInput(Unit) {
                            detectVerticalDragGestures { _, dragAmount ->
                                applyBrightness(brightness - (dragAmount / 320f))
                            }
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.BrightnessHigh,
                        contentDescription = "Brightness",
                        tint = KinoIvory,
                        modifier = Modifier.size(18.dp)
                    )
                    Box(
                        modifier = Modifier
                            .width(4.dp)
                            .height(110.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color.White.copy(alpha = 0.28f)),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .fillMaxHeight(brightness)
                                .clip(RoundedCornerShape(4.dp))
                                .background(KinoIvory)
                        )
                    }
                }

                // CENTER TRANSPORT: [-10]  [▶ / ⏸ / Spinner]  [+10]
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(42.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            val target = (exoPlayer.currentPosition - 10_000L).coerceAtLeast(0L)
                            exoPlayer.seekTo(target)
                            positionMs = target
                        },
                        modifier = Modifier.size(56.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Replay10,
                            contentDescription = "Rewind 10s",
                            tint = KinoIvory,
                            modifier = Modifier.size(38.dp)
                        )
                    }

                    if (streamUrl == null && errorMsg == null) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(
                                color = NetflixRed,
                                strokeWidth = 3.dp,
                                modifier = Modifier.size(52.dp)
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Loading stream...",
                                color = KinoIvory,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    } else if (isBuffering) {
                        CircularProgressIndicator(
                            color = NetflixRed,
                            strokeWidth = 3.dp,
                            modifier = Modifier.size(58.dp)
                        )
                    } else {
                        IconButton(
                            onClick = {
                                if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                            },
                            modifier = Modifier.size(68.dp)
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (isPlaying) "Pause" else "Play",
                                tint = KinoIvory,
                                modifier = Modifier.size(48.dp)
                            )
                        }
                    }

                    IconButton(
                        onClick = {
                            val rawDur = exoPlayer.duration
                            val rawTarget = (exoPlayer.currentPosition + 10_000L).coerceAtLeast(0L)
                            val target = if (rawDur > 0L && rawDur != C.TIME_UNSET) rawTarget.coerceAtMost(rawDur) else rawTarget
                            exoPlayer.seekTo(target)
                            positionMs = target
                        },
                        modifier = Modifier.size(56.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Forward10,
                            contentDescription = "Forward 10s",
                            tint = KinoIvory,
                            modifier = Modifier.size(38.dp)
                        )
                    }
                }

                // BOTTOM BAR: Netflix red scrubber + remaining time + action bar (no dub/sub)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 10.dp)
                        .align(Alignment.BottomCenter)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Slider(
                            value = curPos.toFloat().coerceIn(0f, maxDur.toFloat()),
                            onValueChange = {
                                isDraggingSlider = true
                                sliderDragPos = it
                            },
                            onValueChangeFinished = {
                                isDraggingSlider = false
                                val target = sliderDragPos.toLong()
                                positionMs = target
                                exoPlayer.seekTo(target)
                            },
                            valueRange = 0f..maxDur.toFloat(),
                            colors = SliderDefaults.colors(
                                thumbColor = NetflixRed,
                                activeTrackColor = NetflixRed,
                                inactiveTrackColor = Color.White.copy(alpha = 0.28f)
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = if (durationMs > 0L) formatDurationMs(remainingMs) else formatDurationMs(curPos),
                            style = KinoTimerMono,
                            color = KinoIvory
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp, bottom = 4.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        NetflixActionItem(
                            icon = Icons.Default.Speed,
                            label = "Speed (${playbackSpeed}x)",
                            onClick = { showSettingsSheet = true }
                        )
                        NetflixActionItem(
                            icon = Icons.Default.Lock,
                            label = "Lock",
                            onClick = {
                                isLocked = true
                                showControls = false
                                showUnlockPill = true
                            }
                        )
                        NetflixActionItem(
                            icon = Icons.Default.HighQuality,
                            label = resolutionLabel,
                            onClick = { showSettingsSheet = true }
                        )
                        NetflixActionItem(
                            icon = Icons.Default.AspectRatio,
                            label = if (resizeMode == AspectRatioFrameLayout.RESIZE_MODE_ZOOM) "Fill" else "Fit",
                            onClick = {
                                resizeMode = if (resizeMode == AspectRatioFrameLayout.RESIZE_MODE_FIT) {
                                    AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                } else {
                                    AspectRatioFrameLayout.RESIZE_MODE_FIT
                                }
                            }
                        )
                        if (nextEpisodeTarget != null) {
                            NetflixActionItem(
                                icon = Icons.Default.SkipNext,
                                label = "Next Ep",
                                onClick = { switchToEpisode(nextEpisodeTarget.first, nextEpisodeTarget.second) }
                            )
                        }
                        NetflixActionItem(
                            icon = Icons.Default.Info,
                            label = "Details",
                            onClick = onBack
                        )
                    }
                }
            }
        }

        // Next-episode countdown prompt on playback completion
        val countdown = autoAdvanceCountdown
        val nextTarget = nextEpisodeTarget
        if (countdown != null && nextTarget != null && errorMsg == null) {
            Surface(
                shape = KinoSquircleShape(14.dp),
                color = KinoSurface.copy(alpha = 0.94f),
                border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 24.dp, bottom = 78.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column {
                        Text(
                            text = "Up Next · S${nextTarget.first} E${nextTarget.second}",
                            color = KinoIvory,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Playing in ${countdown}s",
                            color = KinoIvory.copy(alpha = 0.72f),
                            fontSize = 11.sp
                        )
                    }
                    Surface(
                        onClick = { switchToEpisode(nextTarget.first, nextTarget.second) },
                        shape = KinoSquircleShape(8.dp),
                        color = NetflixRed
                    ) {
                        Text(
                            text = "Play Now",
                            color = KinoIvory,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                    Surface(
                        onClick = { autoAdvanceCountdown = null },
                        shape = KinoSquircleShape(8.dp),
                        color = Color.White.copy(alpha = 0.12f)
                    ) {
                        Text(
                            text = "Cancel",
                            color = KinoIvory,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }
    }

    // Shinsei Anime-style Speed & Quality ModalBottomSheet
    if (showSettingsSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showSettingsSheet = false },
            sheetState = sheetState,
            containerColor = KinoSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 14.dp)
            ) {
                if (availableStreams.isNotEmpty()) {
                    Text(
                        text = "Video Quality",
                        color = KinoIvory,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        modifier = Modifier.padding(bottom = 10.dp)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 18.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        for (stream in availableStreams.distinctBy { it.resolution }.take(4)) {
                            val selected = selectedStream?.url == stream.url
                            Surface(
                                onClick = {
                                    val resumeAt = exoPlayer.currentPosition.coerceAtLeast(0L)
                                    loadOnlineStream(stream, resumeAt)
                                    showSettingsSheet = false
                                },
                                shape = KinoSquircleShape(10.dp),
                                color = if (selected) NetflixRed else Color.White.copy(alpha = 0.1f)
                            ) {
                                Text(
                                    text = stream.resolution.ifBlank { "Stream" },
                                    color = KinoIvory,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }

                Text(
                    text = "Playback Speed",
                    color = KinoIvory,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    modifier = Modifier.padding(bottom = 10.dp)
                )
                val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 22.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for (s in speeds) {
                        val selected = playbackSpeed == s
                        Surface(
                            onClick = {
                                playbackSpeed = s
                                exoPlayer.setPlaybackSpeed(s)
                                showSettingsSheet = false
                            },
                            shape = KinoSquircleShape(10.dp),
                            color = if (selected) NetflixRed else Color.White.copy(alpha = 0.1f)
                        ) {
                            Text(
                                text = "${s}x",
                                color = KinoIvory,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NetflixActionItem(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = Color.Transparent
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = KinoIvory,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = label,
                color = KinoIvory,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun DoubleTapRippleIndicator(isForward: Boolean) {
    val animAlpha = remember { Animatable(0.7f) }
    LaunchedEffect(Unit) {
        animAlpha.animateTo(0f, animationSpec = tween(500, easing = FastOutSlowInEasing))
    }

    Box(
        modifier = Modifier
            .size(160.dp)
            .clip(CircleShape)
            .background(
                Brush.radialGradient(
                    colors = listOf(
                        NetflixRed.copy(alpha = animAlpha.value),
                        Color.Transparent
                    )
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = if (isForward) "+10s" else "-10s",
            color = KinoIvory.copy(alpha = animAlpha.value),
            fontWeight = FontWeight.Bold,
            fontSize = 18.sp
        )
    }
}
