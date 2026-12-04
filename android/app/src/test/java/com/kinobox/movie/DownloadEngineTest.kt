package com.kinobox.movie.data.download

import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.random.Random

class DownloadEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun sha256(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun readHttpHeaders(reader: BufferedReader): Map<String, String> {
        val headers = mutableMapOf<String, String>()
        while (true) {
            val line = reader.readLine() ?: break
            if (line.isEmpty()) break
            val idx = line.indexOf(':')
            if (idx > 0) {
                headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
            }
        }
        return headers
    }

    @Test
    fun midTransferSocketDrop_preservesPartAndResumesWithExactSha256() {
        val totalSize = 256 * 1024
        val dropAt = 98_304
        val payload = Random(42).nextBytes(totalSize)
        val expectedHash = sha256(payload)

        val server = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
        val port = server.localPort
        val observedRanges = mutableListOf<String?>()

        val serverThread = thread {
            // Connection 1: send 200 OK with Content-Length, write only dropAt bytes, then drop socket
            server.accept().use { sock ->
                val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                val headers = readHttpHeaders(reader)
                observedRanges.add(headers["range"])
                val out = sock.getOutputStream()
                val respHeader = "HTTP/1.1 200 OK\r\nContent-Length: $totalSize\r\nConnection: close\r\n\r\n"
                out.write(respHeader.toByteArray())
                out.write(payload, 0, dropAt)
                out.flush()
            }

            // Connection 2: expect Range: bytes=98304-, send 206 Partial Content with remainder
            server.accept().use { sock ->
                val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                val headers = readHttpHeaders(reader)
                observedRanges.add(headers["range"])
                val out = sock.getOutputStream()
                val remaining = totalSize - dropAt
                val respHeader = (
                    "HTTP/1.1 206 Partial Content\r\n" +
                        "Content-Range: bytes $dropAt-${totalSize - 1}/$totalSize\r\n" +
                        "Content-Length: $remaining\r\n" +
                        "Connection: close\r\n\r\n"
                    )
                out.write(respHeader.toByteArray())
                out.write(payload, dropAt, remaining)
                out.flush()
            }
        }

        try {
            val engine = DownloadEngine(
                client = OkHttpClient.Builder()
                    .connectTimeout(5, TimeUnit.SECONDS)
                    .readTimeout(5, TimeUnit.SECONDS)
                    .retryOnConnectionFailure(false)
                    .build(),
                chunkSize = 16 * 1024
            )
            val partFile = File(tempFolder.root, "movie.mp4.part")
            val destFile = File(tempFolder.root, "movie.mp4")
            val url = "http://127.0.0.1:$port/video.mp4"

            // First attempt: mid-transfer drop
            val firstResult = engine.downloadFile(url = url, partFile = partFile, destFile = destFile)
            assertTrue("Expected PausedNetwork, got $firstResult", firstResult is DownloadResult.PausedNetwork)
            assertTrue(".part file MUST be preserved after network drop", partFile.exists())
            assertEquals(dropAt.toLong(), partFile.length())
            assertFalse("destFile must not exist while paused", destFile.exists())

            // Second attempt: resume from .part
            val secondResult = engine.downloadFile(url = url, partFile = partFile, destFile = destFile)
            assertTrue("Expected Completed, got $secondResult", secondResult is DownloadResult.Completed)
            assertTrue(destFile.exists())
            assertFalse(".part should be moved to destFile", partFile.exists())
            assertEquals(totalSize.toLong(), destFile.length())
            assertEquals(expectedHash, sha256(destFile.readBytes()))

            assertEquals(listOf(null, "bytes=$dropAt-"), observedRanges)
        } finally {
            server.close()
            serverThread.join(3000)
        }
    }

    @Test
    fun serverReturns200InsteadOf206_overwritesFromZeroWithoutCorruptingFile() {
        val totalSize = 16_384
        val payload = Random(99).nextBytes(totalSize)
        val expectedHash = sha256(payload)

        val server = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
        val port = server.localPort

        val serverThread = thread {
            server.accept().use { sock ->
                val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                readHttpHeaders(reader)
                val out = sock.getOutputStream()
                val respHeader = "HTTP/1.1 200 OK\r\nContent-Length: $totalSize\r\nConnection: close\r\n\r\n"
                out.write(respHeader.toByteArray())
                out.write(payload)
                out.flush()
            }
        }

        try {
            val engine = DownloadEngine()
            val partFile = File(tempFolder.root, "fallback.mp4.part")
            partFile.writeBytes(ByteArray(1000) { 0x7F }) // pre-existing partial bytes
            val destFile = File(tempFolder.root, "fallback.mp4")

            val result = engine.downloadFile(
                url = "http://127.0.0.1:$port/fallback.mp4",
                partFile = partFile,
                destFile = destFile
            )
            assertTrue(result is DownloadResult.Completed)
            assertEquals(totalSize.toLong(), destFile.length())
            assertEquals(expectedHash, sha256(destFile.readBytes()))
        } finally {
            server.close()
            serverThread.join(3000)
        }
    }

    @Test
    fun http416WhenPartAlreadyComplete_finalizesFile() {
        val payload = Random(7).nextBytes(4096)
        val server = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
        val port = server.localPort

        val serverThread = thread {
            server.accept().use { sock ->
                val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                readHttpHeaders(reader)
                val out = sock.getOutputStream()
                val respHeader = (
                    "HTTP/1.1 416 Range Not Satisfiable\r\n" +
                        "Content-Range: bytes */${payload.size}\r\n" +
                        "Content-Length: 0\r\n" +
                        "Connection: close\r\n\r\n"
                    )
                out.write(respHeader.toByteArray())
                out.flush()
            }
        }

        try {
            val engine = DownloadEngine()
            val partFile = File(tempFolder.root, "done.mp4.part")
            partFile.writeBytes(payload)
            val destFile = File(tempFolder.root, "done.mp4")

            val result = engine.downloadFile(
                url = "http://127.0.0.1:$port/done.mp4",
                partFile = partFile,
                destFile = destFile
            )
            assertTrue(result is DownloadResult.Completed)
            assertTrue(destFile.exists())
            assertEquals(sha256(payload), sha256(destFile.readBytes()))
        } finally {
            server.close()
            serverThread.join(3000)
        }
    }

    @Test
    fun illegalFilenameSanitization_andOutputPaths() {
        assertEquals(
            "Dune Part Two",
            DownloadEngine.sanitizeFilename("..Dune: Part/Two?*<>|\u0001..")
        )
        assertEquals("Untitled", DownloadEngine.sanitizeFilename("///:::**"))

        val moviePath = DownloadEngine.buildOutputPath(
            baseDir = tempFolder.root,
            title = "Blade Runner: 2049",
            season = 0,
            episode = 0,
            resolution = "1080"
        )
        assertEquals("Blade Runner 2049 [1080p].mp4", moviePath.name)

        val epPath = DownloadEngine.buildOutputPath(
            baseDir = tempFolder.root,
            title = "Severance?",
            season = 1,
            episode = 4,
            resolution = "720p"
        )
        assertEquals("Severance.S01E04.720p.mp4", epPath.name)
        assertEquals("S01", epPath.parentFile?.name)
    }

    @Test
    fun http429_returnsTypedErrCdn429_andDoesNotSendRefererHeader() {
        val server = ServerSocket(0)
        val port = server.localPort
        var seenReferer: String? = null
        val serverThread = thread {
            server.accept().use { sock ->
                val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                val headers = readHttpHeaders(reader)
                seenReferer = headers["referer"]
                val out = sock.getOutputStream()
                out.write("HTTP/1.1 429 Too Many Requests\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                out.flush()
            }
        }

        try {
            val engine = DownloadEngine()
            val partFile = File(tempFolder.root, "rate.mp4.part")
            val destFile = File(tempFolder.root, "rate.mp4")

            val result = engine.downloadFile(
                url = "http://127.0.0.1:$port/rate.mp4",
                partFile = partFile,
                destFile = destFile
            )
            assertTrue(result is DownloadResult.Failed)
            assertTrue((result as DownloadResult.Failed).reason.startsWith("ERR_CDN_429"))
            assertEquals(null, seenReferer)
        } finally {
            server.close()
            serverThread.join(3000)
        }
    }
}
