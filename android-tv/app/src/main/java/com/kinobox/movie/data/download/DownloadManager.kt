package com.kinobox.movie.data.download

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.kinobox.movie.data.local.DownloadDao
import com.kinobox.movie.data.local.DownloadEntity
import com.kinobox.movie.data.local.KinoDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.ConcurrentHashMap

data class DownloadRequest(
    val subjectId: String,
    val title: String,
    val coverUrl: String,
    val season: Int,
    val episode: Int,
    val resolution: String,
    val url: String,
    val cookie: String? = null
)

data class DownloadNotificationState(
    val activeTitle: String = "",
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = -1L,
    val speedBps: Long = 0L,
    val isPausedForNetwork: Boolean = false,
    val isActive: Boolean = false
)

class DownloadManager(
    private val context: Context,
    private val db: KinoDatabase = KinoDatabase.getInstance(context),
    val networkMonitor: NetworkMonitor = NetworkMonitor(context),
    private val engine: DownloadEngine = DownloadEngine()
) {
    private val dao: DownloadDao = db.downloadDao()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pausedByUserIds = ConcurrentHashMap.newKeySet<String>()
    private val cancelledIds = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var workerJob: Job? = null

    private val _notificationState = MutableStateFlow(DownloadNotificationState())
    val notificationState: StateFlow<DownloadNotificationState> = _notificationState.asStateFlow()

    val downloadsFlow: Flow<List<DownloadEntity>> = dao.observeAll()

    private val downloadRoot: File by lazy {
        File(context.getExternalFilesDir(null) ?: context.filesDir, "KinoVault")
    }

    init {
        scope.launch {
            // Reconcile any finished files whose DB status was reverted by the old onProgress race
            val all = dao.getAll()
            for (row in all) {
                if (row.status != DownloadEntity.STATUS_COMPLETED) {
                    val dest = File(row.localPath)
                    val part = File(row.partPath)
                    if (dest.exists() && dest.length() > 0L && !part.exists()) {
                        dao.updateState(
                            id = row.id,
                            status = DownloadEntity.STATUS_COMPLETED,
                            downloadedBytes = dest.length(),
                            totalBytes = dest.length(),
                            speedBps = 0L
                        )
                    }
                }
            }
            val resetCount = dao.resetDownloadingToQueued()
            if (resetCount > 0) {
                startWorkerIfNeeded()
            }

            networkMonitor.isOnline
                .collect { online ->
                    if (online) {
                        val requeued = dao.requeueNetworkPaused()
                        if (requeued > 0) {
                            startWorkerIfNeeded()
                        }
                    }
                }
        }
    }

    fun enqueue(request: DownloadRequest) {
        enqueueBatch(listOf(request))
    }

    fun enqueueBatch(requests: List<DownloadRequest>) {
        if (requests.isEmpty()) return
        scope.launch {
            val now = System.currentTimeMillis()
            val entities = mutableListOf<DownloadEntity>()
            requests.forEachIndexed { index, req ->
                val id = DownloadEntity.makeId(req.subjectId, req.season, req.episode)
                val existing = dao.getById(id)
                if (existing != null && existing.status == DownloadEntity.STATUS_COMPLETED && File(existing.localPath).exists()) {
                    return@forEachIndexed
                }
                if (existing != null && existing.status == DownloadEntity.STATUS_DOWNLOADING) {
                    return@forEachIndexed
                }
                pausedByUserIds.remove(id)
                cancelledIds.remove(id)
                val destFile = DownloadEngine.buildOutputPath(
                    baseDir = downloadRoot,
                    title = req.title,
                    season = req.season,
                    episode = req.episode,
                    resolution = req.resolution
                )
                val partFile = File("${destFile.absolutePath}.part")
                val existingBytes = if (partFile.exists()) partFile.length() else 0L
                entities += DownloadEntity(
                    id = id,
                    subjectId = req.subjectId,
                    title = req.title,
                    coverUrl = req.coverUrl,
                    season = req.season,
                    episode = req.episode,
                    resolution = req.resolution,
                    url = req.url,
                    cookie = req.cookie,
                    status = DownloadEntity.STATUS_QUEUED,
                    downloadedBytes = existingBytes,
                    totalBytes = -1L,
                    partPath = partFile.absolutePath,
                    localPath = destFile.absolutePath,
                    createdAt = now + index,
                    updatedAt = now
                )
            }
            if (entities.isNotEmpty()) {
                dao.upsertAll(entities)
                startWorkerIfNeeded()
            }
        }
    }

    fun pause(id: String) {
        pausedByUserIds.add(id)
        scope.launch {
            val existing = dao.getById(id) ?: return@launch
            if (existing.status == DownloadEntity.STATUS_QUEUED ||
                existing.status == DownloadEntity.STATUS_DOWNLOADING ||
                existing.status == DownloadEntity.STATUS_PAUSED_NETWORK
            ) {
                dao.updateState(
                    id = id,
                    status = DownloadEntity.STATUS_PAUSED_USER,
                    downloadedBytes = existing.downloadedBytes,
                    totalBytes = existing.totalBytes,
                    speedBps = 0L
                )
            }
        }
    }

    fun resume(id: String) {
        pausedByUserIds.remove(id)
        cancelledIds.remove(id)
        scope.launch {
            val existing = dao.getById(id) ?: return@launch
            dao.updateState(
                id = id,
                status = DownloadEntity.STATUS_QUEUED,
                downloadedBytes = existing.downloadedBytes,
                totalBytes = existing.totalBytes,
                speedBps = 0L,
                errorMessage = null
            )
            startWorkerIfNeeded()
        }
    }

    fun cancel(id: String) {
        cancelledIds.add(id)
        pausedByUserIds.add(id)
        scope.launch {
            val existing = dao.getById(id)
            if (existing != null) {
                runCatching { File(existing.partPath).delete() }
                runCatching { File(existing.localPath).delete() }
                dao.deleteById(id)
            }
        }
    }

    @Synchronized
    private fun startWorkerIfNeeded() {
        if (!_notificationState.value.isActive) {
            _notificationState.value = DownloadNotificationState(
                activeTitle = "Preparing download…",
                isActive = true
            )
        }
        ensureServiceStarted()
        if (workerJob?.isActive == true) return
        workerJob = scope.launch {
            try {
                processQueue()
            } finally {
                val hasNetworkPaused = dao.getByStatus(DownloadEntity.STATUS_PAUSED_NETWORK).isNotEmpty()
                if (hasNetworkPaused && !networkMonitor.isOnline.value) {
                    _notificationState.value = DownloadNotificationState(
                        activeTitle = "Waiting for network",
                        isPausedForNetwork = true,
                        isActive = true
                    )
                } else {
                    _notificationState.value = DownloadNotificationState(isActive = false)
                    stopService()
                }
            }
        }
    }

    private suspend fun processQueue() {
        while (true) {
            val next = dao.getNextQueued() ?: break
            if (cancelledIds.remove(next.id)) continue
            if (pausedByUserIds.contains(next.id)) {
                dao.updateState(
                    id = next.id,
                    status = DownloadEntity.STATUS_PAUSED_USER,
                    downloadedBytes = next.downloadedBytes,
                    totalBytes = next.totalBytes,
                    speedBps = 0L
                )
                continue
            }

            val label = if (next.season > 0 || next.episode > 0) {
                "${next.title} · S%02dE%02d".format(next.season, next.episode)
            } else {
                next.title
            }

            dao.updateState(
                id = next.id,
                status = DownloadEntity.STATUS_DOWNLOADING,
                downloadedBytes = next.downloadedBytes,
                totalBytes = next.totalBytes,
                speedBps = 0L
            )

            _notificationState.value = DownloadNotificationState(
                activeTitle = label,
                downloadedBytes = next.downloadedBytes,
                totalBytes = next.totalBytes,
                isActive = true
            )

            val partFile = File(next.partPath)
            val destFile = File(next.localPath)

            val result = engine.downloadFile(
                url = next.url,
                partFile = partFile,
                destFile = destFile,
                cookie = next.cookie,
                isPausedByUser = { pausedByUserIds.contains(next.id) || cancelledIds.contains(next.id) },
                isOnline = { networkMonitor.isOnline.value },
                onProgress = { downloaded, total, speed ->
                    _notificationState.value = DownloadNotificationState(
                        activeTitle = label,
                        downloadedBytes = downloaded,
                        totalBytes = total,
                        speedBps = speed,
                        isPausedForNetwork = false,
                        isActive = true
                    )
                    scope.launch {
                        dao.updateProgress(
                            id = next.id,
                            downloadedBytes = downloaded,
                            totalBytes = total,
                            speedBps = speed
                        )
                    }
                }
            )

            if (cancelledIds.remove(next.id)) {
                runCatching { partFile.delete() }
                runCatching { destFile.delete() }
                dao.deleteById(next.id)
                continue
            }

            when (result) {
                is DownloadResult.Completed -> {
                    dao.updateState(
                        id = next.id,
                        status = DownloadEntity.STATUS_COMPLETED,
                        downloadedBytes = result.totalBytes,
                        totalBytes = result.totalBytes,
                        speedBps = 0L
                    )
                }
                is DownloadResult.PausedNetwork -> {
                    // Hard rule: .part is preserved, status transitions to STATUS_PAUSED_NETWORK
                    dao.updateState(
                        id = next.id,
                        status = DownloadEntity.STATUS_PAUSED_NETWORK,
                        downloadedBytes = result.downloadedBytes,
                        totalBytes = result.totalBytes,
                        speedBps = 0L,
                        errorMessage = result.reason
                    )
                    _notificationState.value = DownloadNotificationState(
                        activeTitle = label,
                        downloadedBytes = result.downloadedBytes,
                        totalBytes = result.totalBytes,
                        isPausedForNetwork = true,
                        isActive = true
                    )
                }
                is DownloadResult.PausedUser -> {
                    dao.updateState(
                        id = next.id,
                        status = DownloadEntity.STATUS_PAUSED_USER,
                        downloadedBytes = result.downloadedBytes,
                        totalBytes = result.totalBytes,
                        speedBps = 0L
                    )
                }
                is DownloadResult.Failed -> {
                    dao.updateState(
                        id = next.id,
                        status = DownloadEntity.STATUS_FAILED,
                        downloadedBytes = result.downloadedBytes,
                        totalBytes = result.totalBytes,
                        speedBps = 0L,
                        errorMessage = result.reason
                    )
                }
            }
        }
    }

    private fun ensureServiceStarted() {
        runCatching {
            val intent = Intent(context, DownloadService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }
    }

    private fun stopService() {
        runCatching {
            context.stopService(Intent(context, DownloadService::class.java))
        }
    }
}
