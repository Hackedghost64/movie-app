package com.kinobox.movie.data.api

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Encrypted Web/H5 playback resolver (`/wefeed-h5api-bff/play/crypto/session` +
 * `/wefeed-h5api-bff/subject/play/v2` + `/wefeed-h5api-bff/subject/download`).
 */
internal class H5PlayClient(
    private val client: OkHttpClient,
    private val baseUrl: String = "https://officialmoviebox.com"
) {
    private data class CryptoSession(
        val mode: String,
        val kid: String,
        val site: String,
        val aesKey: ByteArray,
        val signKey: ByteArray,
        val expiresAtSec: Long,
        val offsetMs: Long
    )

    private val lock = Any()
    private val random = SecureRandom()

    @Volatile
    private var session: CryptoSession? = null

    private fun b64uEnc(bytes: ByteArray): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    private fun b64uDec(str: String): ByteArray {
        val rem = str.length % 4
        val padded = if (rem == 0) str else str + "=".repeat(4 - rem)
        return Base64.getUrlDecoder().decode(padded)
    }

    private fun toFixed32(v: BigInteger): ByteArray {
        val raw = v.toByteArray()
        val out = ByteArray(32)
        if (raw.size >= 32) {
            System.arraycopy(raw, raw.size - 32, out, 0, 32)
        } else {
            System.arraycopy(raw, 0, out, 32 - raw.size, raw.size)
        }
        return out
    }

    private fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: ByteArray): ByteArray {
        val macExtract = Mac.getInstance("HmacSHA256")
        macExtract.init(SecretKeySpec(salt, "HmacSHA256"))
        val prk = macExtract.doFinal(ikm)

        val macExpand = Mac.getInstance("HmacSHA256")
        macExpand.init(SecretKeySpec(prk, "HmacSHA256"))
        macExpand.update(info)
        macExpand.update(1.toByte())
        return macExpand.doFinal().copyOf(32)
    }

    private fun sessionUsable(s: CryptoSession?): Boolean {
        if (s == null) return false
        if (s.mode == "plaintext") return true
        val nowMs = System.currentTimeMillis() + s.offsetMs
        return s.expiresAtSec * 1000L > nowMs + 15_000L
    }

    private fun ensureSession(force: Boolean = false): CryptoSession {
        synchronized(lock) {
            val current = session
            if (!force && sessionUsable(current)) {
                return current!!
            }

            val kpg = KeyPairGenerator.getInstance("EC")
            kpg.initialize(ECGenParameterSpec("secp256r1"))
            val kp = kpg.generateKeyPair()
            val ecPub = kp.public as ECPublicKey
            val ecPriv = kp.private as ECPrivateKey

            val pubUncompressed = ByteArray(65)
            pubUncompressed[0] = 0x04
            System.arraycopy(toFixed32(ecPub.w.affineX), 0, pubUncompressed, 1, 32)
            System.arraycopy(toFixed32(ecPub.w.affineY), 0, pubUncompressed, 33, 32)

            val bodyJson = JSONObject()
                .put("v", 1)
                .put("client_public_key", b64uEnc(pubUncompressed))
                .toString()
            val req = Request.Builder()
                .url("${baseUrl.trimEnd('/')}/wefeed-h5api-bff/play/crypto/session")
                .header("Accept", "application/json")
                .header("Origin", baseUrl.trimEnd('/'))
                .header("Referer", "${baseUrl.trimEnd('/')}/")
                .header("User-Agent", DESKTOP_UA)
                .post(bodyJson.toRequestBody("application/json".toMediaType()))
                .build()

            val respJson = client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw IllegalStateException("crypto/session HTTP ${resp.code}: $raw")
                JSONObject(raw)
            }
            if (respJson.optInt("code", -1) != 0) {
                throw IllegalStateException("crypto/session error: ${respJson.optString("reason")}")
            }

            val localMs = System.currentTimeMillis()
            if (respJson.optString("mode") == "plaintext") {
                val srvTime = respJson.optLong("server_time", localMs / 1000L)
                return CryptoSession(
                    mode = "plaintext",
                    kid = "",
                    site = "",
                    aesKey = ByteArray(0),
                    signKey = ByteArray(0),
                    expiresAtSec = Long.MAX_VALUE / 1000L,
                    offsetMs = srvTime * 1000L - localMs
                ).also { session = it }
            }

            val c = respJson.getJSONObject("crypto")
            val kid = c.getString("kid")
            val site = c.getString("site")
            val salt = b64uDec(c.getString("salt"))
            val srvPubBytes = b64uDec(c.getString("server_public_key"))
            require(srvPubBytes.size == 65 && srvPubBytes[0].toInt() == 0x04) { "Invalid server ECDH key" }

            val x = BigInteger(1, srvPubBytes.copyOfRange(1, 33))
            val y = BigInteger(1, srvPubBytes.copyOfRange(33, 65))
            val srvPub = KeyFactory.getInstance("EC")
                .generatePublic(ECPublicKeySpec(ECPoint(x, y), ecPriv.params))

            val ka = KeyAgreement.getInstance("ECDH")
            ka.init(ecPriv)
            ka.doPhase(srvPub, true)
            val sharedSecret = ka.generateSecret()

            val aesInfo = JSONArray().put("wefeed-play").put(1).put(kid).put(site)
                .toString().toByteArray(StandardCharsets.UTF_8)
            val signInfo = JSONArray().put("wefeed-play-sign").put(1).put(kid).put(site)
                .toString().toByteArray(StandardCharsets.UTF_8)

            val aesKey = hkdfSha256(sharedSecret, salt, aesInfo)
            val signKey = hkdfSha256(sharedSecret, salt, signInfo)
            val srvTime = c.optLong("server_time", respJson.optLong("server_time", localMs / 1000L))
            val expiresAt = c.optString("expires_at").toLongOrNull() ?: (srvTime + 1800L)

            return CryptoSession(
                mode = "encrypted",
                kid = kid,
                site = site,
                aesKey = aesKey,
                signKey = signKey,
                expiresAtSec = expiresAt,
                offsetMs = srvTime * 1000L - localMs
            ).also { session = it }
        }
    }

    fun buildFingerprint(detailPath: String): String {
        val canvasHash = b64uEnc(
            MessageDigest.getInstance("SHA-256")
                .digest("Screenplay-Fingerprint-2026".toByteArray(StandardCharsets.UTF_8))
        )
        val pageUrl = if (detailPath.isNotBlank()) "${baseUrl.trimEnd('/')}/detail/$detailPath" else "${baseUrl.trimEnd('/')}/"
        val json = JSONObject()
            .put("v", 1)
            .put(
                "d",
                JSONObject()
                    .put("c", JSONArray().put(canvasHash).put(true))
                    .put("g", JSONArray().put("Google Inc. (NVIDIA)").put("ANGLE (NVIDIA, NVIDIA GeForce GTX 1080 Direct3D11 vs_5_0 ps_5_0)"))
                    .put("h", 8)
                    .put("m", 8)
                    .put("s", JSONArray().put(1920).put(1080))
                    .put("t", "America/New_York")
                    .put("l", JSONArray().put("en-US").put("en"))
                    .put(
                        "a",
                        JSONObject()
                            .put("b", JSONArray().put(JSONArray().put("Chromium").put("126")).put(JSONArray().put("Google Chrome").put("126")))
                            .put("m", false)
                            .put("p", "Linux")
                    )
                    .put("p", "Linux x86_64")
                    .put("w", false)
            )
            .put("url", pageUrl)
            .put("pId", "ssr-movieboxId")
        return b64uEnc(json.toString().toByteArray(StandardCharsets.UTF_8))
    }

    private fun writeLengthPrefixed(out: ByteArrayOutputStream, text: String) {
        val b = text.toByteArray(StandardCharsets.UTF_8)
        writeUInt32BE(out, b.size)
        out.write(b)
    }

    private fun writeUInt32BE(out: ByteArrayOutputStream, value: Int) {
        out.write((value ushr 24) and 0xFF)
        out.write((value ushr 16) and 0xFF)
        out.write((value ushr 8) and 0xFF)
        out.write(value and 0xFF)
    }

    private fun buildPlaySignMessage(
        params: Map<String, String>,
        kid: String,
        requestId: String,
        timestampSec: String
    ): ByteArray {
        val sorted = params.entries.sortedBy { it.key }
        val out = ByteArrayOutputStream()
        out.write("wefeed-play-sign-v1".toByteArray(StandardCharsets.UTF_8))
        writeUInt32BE(out, sorted.size)
        for ((k, v) in sorted) {
            writeLengthPrefixed(out, k)
            writeLengthPrefixed(out, v)
        }
        writeLengthPrefixed(out, kid)
        writeLengthPrefixed(out, requestId)
        writeLengthPrefixed(out, "1")
        writeLengthPrefixed(out, timestampSec)
        return out.toByteArray()
    }

    fun getPlayV2(subjectId: String, season: Int, episode: Int, detailPath: String): JSONObject {
        if (detailPath.isBlank()) return JSONObject()
        val params = linkedMapOf(
            "subjectId" to subjectId,
            "se" to season.toString(),
            "ep" to episode.toString(),
            "detailPath" to detailPath,
            "streamSignType" to "1"
        )
        val query = params.entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }
        val url = "${baseUrl.trimEnd('/')}/wefeed-h5api-bff/subject/play/v2?$query"
        val fp = buildFingerprint(detailPath)
        val referer = "${baseUrl.trimEnd('/')}/detail/$detailPath"

        for (attempt in 0..1) {
            val s = ensureSession(force = attempt > 0)
            val reqBuilder = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("Origin", baseUrl.trimEnd('/'))
                .header("Referer", referer)
                .header("User-Agent", DESKTOP_UA)
                .header("X-Client-Info", "{\"timezone\":\"America/New_York\"}")
                .header("X-Request-Lang", "en")
                .header("X-No-High-Risk-Restrict", "0")
                .header("X-Play-Fingerprint", fp)
                .get()

            var reqId = ""
            if (s.mode == "encrypted") {
                val randBytes = ByteArray(16).also { random.nextBytes(it) }
                reqId = b64uEnc(randBytes)
                val tsSec = ((System.currentTimeMillis() + s.offsetMs) / 1000L).toString()
                val signMsg = buildPlaySignMessage(params, s.kid, reqId, tsSec)
                val mac = Mac.getInstance("HmacSHA256")
                mac.init(SecretKeySpec(s.signKey, "HmacSHA256"))
                val sig = b64uEnc(mac.doFinal(signMsg))

                reqBuilder
                    .header("X-Play-Key-Id", s.kid)
                    .header("X-Play-Request-Id", reqId)
                    .header("X-Play-Sign-Version", "1")
                    .header("X-Play-Timestamp", tsSec)
                    .header("X-Play-Signature", sig)
            }

            val respJson = client.newCall(reqBuilder.build()).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (raw.isBlank()) JSONObject() else JSONObject(raw)
            }
            val code = respJson.optInt("code", -1)
            if (code != 0) {
                val reason = respJson.optString("reason")
                if (attempt == 0 && reason in setOf("KEY_MISSING", "KEY_EXPIRED_OR_NOT_FOUND", "IP_MISMATCH")) {
                    session = null
                    continue
                }
                return JSONObject()
            }
            if (s.mode == "plaintext") {
                return respJson
            }

            val data = respJson.optJSONObject("data") ?: return JSONObject()
            val iv = b64uDec(data.getString("iv"))
            val ciphertext = b64uDec(data.getString("ciphertext"))
            val aad = JSONArray().put(1).put(s.kid).put(s.site).put(reqId)
                .toString().toByteArray(StandardCharsets.UTF_8)

            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(s.aesKey, "AES"), GCMParameterSpec(128, iv))
            cipher.updateAAD(aad)
            val plain = cipher.doFinal(ciphertext)
            return JSONObject().put("code", 0).put("data", JSONObject(String(plain, StandardCharsets.UTF_8)))
        }
        return JSONObject()
    }

    fun getDetailPath(subjectId: String): String {
        val sid = subjectId.trim()
        if (sid.isBlank()) return ""
        val encoded = URLEncoder.encode(sid, "UTF-8")
        val req = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/wefeed-h5api-bff/detail?subjectId=$encoded")
            .header("Accept", "application/json")
            .header("Origin", baseUrl.trimEnd('/'))
            .header("Referer", "${baseUrl.trimEnd('/')}/")
            .header("User-Agent", DESKTOP_UA)
            .header("X-Client-Info", "{\"timezone\":\"America/New_York\"}")
            .header("X-Request-Lang", "en")
            .get()
            .build()
        return client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful || raw.isBlank()) return@use ""
            val root = JSONObject(raw)
            val data = root.optJSONObject("data") ?: root
            val subject = data.optJSONObject("subject") ?: data
            val dp = subject.optString("detailPath").ifBlank { data.optString("detailPath") }
            if (dp.isNotBlank()) return@use dp.trim()
            val detailUrl = subject.optString("detailUrl").ifBlank { data.optString("detailUrl") }
            if (detailUrl.contains("/detail/")) {
                detailUrl.substringAfter("/detail/").substringBefore("?").trim('/')
            } else {
                ""
            }
        }
    }

    fun getDownload(subjectId: String, season: Int, episode: Int, detailPath: String): JSONObject {
        if (detailPath.isBlank()) return JSONObject()
        val params = linkedMapOf(
            "subjectId" to subjectId,
            "se" to season.toString(),
            "ep" to episode.toString(),
            "detailPath" to detailPath
        )
        val query = params.entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }
        val req = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/wefeed-h5api-bff/subject/download?$query")
            .header("Accept", "application/json")
            .header("Origin", baseUrl.trimEnd('/'))
            .header("Referer", "${baseUrl.trimEnd('/')}/detail/$detailPath")
            .header("User-Agent", DESKTOP_UA)
            .header("X-Client-Info", "{\"timezone\":\"America/New_York\"}")
            .header("X-Request-Lang", "en")
            .header("X-No-High-Risk-Restrict", "0")
            .header("X-Play-Fingerprint", buildFingerprint(detailPath))
            .get()
            .build()
        return client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful || raw.isBlank()) JSONObject() else JSONObject(raw)
        }
    }

    companion object {
        const val DESKTOP_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/126.0.0.0 Safari/537.36"
    }
}
