package com.kinobox.movie.data.api

import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

object MovieBoxConstants {
    const val GATEWAY_SECRET_ONLINE = "76iRl07s0xSN9jqmEWAt79EBJZulIQIsV64FZr2O"
    const val DEFAULT_API_HOST = "https://api6.aoneroom.com"
    const val APP_PACKAGE = "com.community.oneroom"
    const val APP_VERSION = "4.0.04.1127.03"
    const val APP_VERSION_CODE = 50020139
    const val H5_BASE_URL = "https://officialmoviebox.com"
    val USER_AGENT = "MovieBox/$APP_VERSION (Android 14; Pixel 8 Pro)"
}

/**
 * Pure Kotlin/JVM port of MovieBoxSigner, generate_client_token, and generate_client_info
 * from moviebox_client.py. Zero Android framework dependencies for fast JVM testing.
 */
class MovieBoxSigner(secret: String = MovieBoxConstants.GATEWAY_SECRET_ONLINE) {
    private val secretBytes: ByteArray = Base64.getDecoder().decode(secret)

    fun canonicalQuery(queryString: String): String {
        if (queryString.isBlank()) return ""
        val pairs = queryString.split("&")
            .filter { it.isNotEmpty() }
            .map { part ->
                val idx = part.indexOf('=')
                if (idx >= 0) {
                    val key = URLDecoder.decode(part.substring(0, idx), StandardCharsets.UTF_8.name())
                    val value = URLDecoder.decode(part.substring(idx + 1), StandardCharsets.UTF_8.name())
                    key to value
                } else {
                    val key = URLDecoder.decode(part, StandardCharsets.UTF_8.name())
                    key to ""
                }
            }
            .sortedBy { it.first }

        return pairs.joinToString("&") { (k, v) ->
            "${encodeComponent(k)}=${encodeComponent(v)}"
        }
    }

    fun sign(
        method: String,
        path: String,
        query: String = "",
        headers: Map<String, String> = emptyMap(),
        body: ByteArray? = null,
        timestampMs: Long = System.currentTimeMillis()
    ): String {
        val methodStr = method.uppercase()
        val acceptStr = headers["accept"] ?: headers["Accept"] ?: "*/*"
        val contentTypeStr = headers["content-type"] ?: headers["Content-Type"] ?: ""
        val contentLengthStr = if (body != null && body.isNotEmpty()) body.size.toString() else ""

        val bodyMd5 = if (body != null && body.isNotEmpty()) {
            val slice = if (body.size > 102400) body.copyOfRange(0, 102400) else body
            md5Hex(slice)
        } else {
            ""
        }

        val canonicalQ = canonicalQuery(query)
        val fullPath = if (canonicalQ.isNotEmpty()) "$path?$canonicalQ" else path

        val canonicalString = buildString {
            append(methodStr).append('\n')
            append(acceptStr).append('\n')
            append(contentTypeStr).append('\n')
            append(contentLengthStr).append('\n')
            append(timestampMs).append('\n')
            append(bodyMd5).append('\n')
            append(fullPath)
        }

        val mac = Mac.getInstance("HmacMD5")
        mac.init(SecretKeySpec(secretBytes, "HmacMD5"))
        val hmacDigest = mac.doFinal(canonicalString.toByteArray(StandardCharsets.UTF_8))
        val sigBase64 = Base64.getEncoder().encodeToString(hmacDigest)

        return "$timestampMs|2|$sigBase64"
    }

    companion object {
        fun generateDeviceId(): String = UUID.randomUUID().toString().replace("-", "")

        fun generateClientToken(timestampMs: Long = System.currentTimeMillis()): String {
            val tsStr = timestampMs.toString()
            val reversedTs = tsStr.reversed()
            val md5Hash = md5Hex(reversedTs.toByteArray(StandardCharsets.UTF_8))
            return "$tsStr,$md5Hash"
        }

        fun generateClientInfo(deviceId: String): String {
            return buildString {
                append("{")
                append("\"package_name\":\"${MovieBoxConstants.APP_PACKAGE}\",")
                append("\"version_name\":\"${MovieBoxConstants.APP_VERSION}\",")
                append("\"version_code\":${MovieBoxConstants.APP_VERSION_CODE},")
                append("\"os\":\"android\",")
                append("\"os_version\":\"14\",")
                append("\"device_id\":\"${escapeJson(deviceId)}\",")
                append("\"install_store\":\"google_play\",")
                append("\"brand\":\"Google\",")
                append("\"model\":\"Pixel 8 Pro\",")
                append("\"system_language\":\"en\",")
                append("\"net\":\"WIFI\",")
                append("\"region\":\"US\",")
                append("\"timezone\":\"America/New_York\",")
                append("\"sp_code\":\"0\"")
                append("}")
            }
        }

        fun md5Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("MD5").digest(bytes)
            return digest.joinToString("") { "%02x".format(it) }
        }

        private fun encodeComponent(value: String): String {
            return URLEncoder.encode(value, StandardCharsets.UTF_8.name())
                .replace("*", "%2A")
        }

        private fun escapeJson(value: String): String {
            return value.replace("\\", "\\\\").replace("\"", "\\\"")
        }
    }
}
