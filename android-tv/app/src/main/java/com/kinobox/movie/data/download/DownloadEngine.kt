package com.kinobox.movie.data.download

import com.kinobox.movie.data.api.MovieBoxConstants
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.TimeUnit

sealed class DownloadResult {
    data class Completed(val file: File, val totalBytes: Long) : DownloadResult()
    data class PausedNetwork(val downloadedBytes: Long, val totalBytes: Long, val reason: String) : DownloadResult()
    data class PausedUser(val downloadedBytes: Long, val totalBytes: Long) : DownloadResult()
    data class Failed(val downloadedBytes: Long, val totalBytes: Long, val reason: String) : DownloadResult()
}

/**
 * Pure Kotlin/JVM resumable HTTP downloader with .part staging, Range resume,
 * 200-instead-of-206 fallback, 416 handling, and network-drop preservation.
 */
class DownloadEngine(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build(),
    private val chunkSize: Int = 64 * 1024
) {

    fun downloadFile(
        url: String,
        partFile: File,
        destFile: File,
        cookie: String? = null,
        isPausedByUser: () -> Boolean = { false },
        isOnline: () -> Boolean = { true },
        onProgress: (downloadedBytes: Long, totalBytes: Long, speedBps: Long) -> Unit = { _, _, _ -> }
    ): DownloadResult {
        partFile.parentFile?.mkdirs()
        destFile.parentFile?.mkdirs()

        var offset = if (partFile.exists()) partFile.length() else 0L

        if (!isOnline()) {
            return PausedNetworkPreservingPart(offset, -1L, "Offline before request")
        }

        val requestBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", MovieBoxConstants.USER_AGENT)
        if (url.contains("hakunaymatata.com", ignoreCase = true)) {
            requestBuilder.header("Referer", "${MovieBoxConstants.H5_BASE_URL}/")
        }
        if (!cookie.isNullOrBlank()) {
            requestBuilder.header("Cookie", cookie)
        }
        if (offset > 0L) {
            requestBuilder.header("Range", "bytes=$offset-")
        }

        val response = try {
            client.newCall(requestBuilder.build()).execute()
        } catch (e: IOException) {
            // Hard rule: NEVER delete .part on network loss!
            val codeTag = if (e is java.net.SocketTimeoutException) "ERR_NET_TIMEOUT" else "ERR_NET_OFFLINE"
            return PausedNetworkPreservingPart(offset, -1L, "$codeTag: ${e.message ?: "Network error"}")
        }

        response.use { resp ->
            val code = resp.code
            val contentRange = resp.header("Content-Range")
            val contentLength = resp.header("Content-Length")?.toLongOrNull() ?: -1L

            if (code == 416) {
                val rangeTotal = parseContentRangeTotal(contentRange)
                if (rangeTotal != null && offset >= rangeTotal && offset > 0L) {
                    movePartToDest(partFile, destFile)
                    onProgress(offset, rangeTotal, 0L)
                    return DownloadResult.Completed(destFile, offset)
                }
                return DownloadResult.Failed(offset, rangeTotal ?: -1L, "ERR_API_HTTP: HTTP 416 Range Not Satisfiable")
            }

            if (code !in 200..299) {
                return when (code) {
                    429 -> DownloadResult.Failed(offset, -1L, "ERR_CDN_429: CDN rate limit (HTTP 429)")
                    403 -> DownloadResult.Failed(offset, -1L, "ERR_CDN_403: Signed link expired or blocked (HTTP 403)")
                    in 500..599 -> PausedNetworkPreservingPart(offset, -1L, "ERR_API_HTTP: Upstream HTTP $code")
                    else -> DownloadResult.Failed(offset, -1L, "ERR_API_HTTP: HTTP $code")
                }
            }

            val appendMode: Boolean
            val totalBytes: Long
            if (code == 206) {
                appendMode = true
                val rangeTotal = parseContentRangeTotal(contentRange)
                totalBytes = when {
                    rangeTotal != null -> rangeTotal
                    contentLength > 0L -> offset + contentLength
                    else -> -1L
                }
            } else {
                // 200 OK: Server ignored Range header; restart cleanly from byte 0
                appendMode = false
                offset = 0L
                totalBytes = contentLength
            }

            val body = resp.body
                ?: return PausedNetworkPreservingPart(offset, totalBytes, "Empty response body")

            var currentBytes = offset
            val buffer = ByteArray(chunkSize)
            var lastSpeedTickNs = System.nanoTime()
            var bytesSinceTick = 0L
            var currentSpeedBps = 0L

            try {
                FileOutputStream(partFile, appendMode).use { fos ->
                    body.byteStream().use { input ->
                        while (true) {
                            if (isPausedByUser()) {
                                fos.flush()
                                return DownloadResult.PausedUser(currentBytes, totalBytes)
                            }
                            if (!isOnline()) {
                                fos.flush()
                                return PausedNetworkPreservingPart(
                                    currentBytes,
                                    totalBytes,
                                    "Network lost during transfer"
                                )
                            }

                            val read = input.read(buffer)
                            if (read == -1) break

                            fos.write(buffer, 0, read)
                            currentBytes += read
                            bytesSinceTick += read

                            val nowNs = System.nanoTime()
                            val elapsedNs = nowNs - lastSpeedTickNs
                            if (elapsedNs >= 300_000_000L) {
                                currentSpeedBps = (bytesSinceTick * 1_000_000_000L) / elapsedNs
                                lastSpeedTickNs = nowNs
                                bytesSinceTick = 0L
                                onProgress(currentBytes, totalBytes, currentSpeedBps)
                            }
                        }
                        fos.flush()
                    }
                }
            } catch (e: IOException) {
                // Hard rule: NEVER delete .part on IOException!
                return PausedNetworkPreservingPart(currentBytes, totalBytes, e.message ?: "Stream interrupted")
            }

            if (totalBytes > 0L && currentBytes < totalBytes) {
                // Premature EOF (connection dropped mid-transfer without IOException)
                return PausedNetworkPreservingPart(
                    currentBytes,
                    totalBytes,
                    "Truncated transfer ($currentBytes / $totalBytes bytes)"
                )
            }

            movePartToDest(partFile, destFile)
            onProgress(currentBytes, if (totalBytes > 0L) totalBytes else currentBytes, currentSpeedBps)
            return DownloadResult.Completed(destFile, currentBytes)
        }
    }

    private fun PausedNetworkPreservingPart(
        downloadedBytes: Long,
        totalBytes: Long,
        reason: String
    ): DownloadResult.PausedNetwork = DownloadResult.PausedNetwork(downloadedBytes, totalBytes, reason)

    private fun movePartToDest(partFile: File, destFile: File) {
        destFile.parentFile?.mkdirs()
        try {
            Files.move(partFile.toPath(), destFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } catch (_: Exception) {
            if (destFile.exists()) destFile.delete()
            if (!partFile.renameTo(destFile)) {
                partFile.copyTo(destFile, overwrite = true)
                partFile.delete()
            }
        }
    }

    companion object {
        private val ILLEGAL_CHARS_REGEX = Regex("""[/:*?"<>|\x00-\x1f]""")
        private val WHITESPACE_REGEX = Regex("""\s+""")
        private val CONTENT_RANGE_TOTAL_REGEX = Regex("""/(\d+)$""")

        fun sanitizeFilename(name: String, fallback: String = "Untitled"): String {
            val cleaned = ILLEGAL_CHARS_REGEX.replace(name, " ")
            val collapsed = WHITESPACE_REGEX.replace(cleaned, " ").trim(' ', '.')
            return collapsed.ifEmpty { fallback }
        }

        fun buildOutputPath(
            baseDir: File,
            title: String,
            season: Int = 0,
            episode: Int = 0,
            resolution: String = ""
        ): File {
            val safeTitle = sanitizeFilename(title)
            val resTag = resolution.trim().let {
                when {
                    it.isEmpty() -> ""
                    it.all(Char::isDigit) -> "${it}p"
                    else -> sanitizeFilename(it, "")
                }
            }
            return if (season == 0 && episode == 0) {
                val parts = mutableListOf(safeTitle)
                if (resTag.isNotEmpty()) parts.add("[$resTag]")
                File(baseDir, "${parts.joinToString(" ")}.mp4")
            } else {
                val sTag = "S%02d".format(season.coerceAtLeast(0))
                val epTag = "S%02dE%02d".format(season.coerceAtLeast(0), episode.coerceAtLeast(0))
                val nameParts = mutableListOf(safeTitle, epTag)
                if (resTag.isNotEmpty()) nameParts.add(resTag)
                val filename = "${nameParts.joinToString(".")}.mp4"
                File(File(File(baseDir, safeTitle), sTag), filename)
            }
        }

        fun parseContentRangeTotal(headerValue: String?): Long? {
            if (headerValue.isNullOrBlank()) return null
            val match = CONTENT_RANGE_TOTAL_REGEX.find(headerValue.trim()) ?: return null
            return match.groupValues[1].toLongOrNull()
        }
    }
}
