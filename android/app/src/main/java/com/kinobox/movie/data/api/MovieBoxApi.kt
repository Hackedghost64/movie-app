package com.kinobox.movie.data.api

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.math.BigInteger
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URLEncoder
import java.net.UnknownHostException
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class MovieBoxApi(
    private val baseUrl: String = MovieBoxConstants.DEFAULT_API_HOST,
    private val signer: MovieBoxSigner = MovieBoxSigner(),
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
) {
    private val deviceId: String = MovieBoxSigner.generateDeviceId()
    private val apiHostParam: String = baseUrl.removePrefix("https://").removePrefix("http://").trimEnd('/')
    private val detailPathCache = ConcurrentHashMap<String, String>()
    private val h5Play = H5PlayClient(client)
    private val h5PlayMirror = H5PlayClient(client, baseUrl = "https://h5-api.aoneroom.com")

    @Volatile
    var userToken: String? = null
        private set

    @Volatile
    var userId: String? = null
        private set

    @Synchronized
    private fun bootstrapSession(force: Boolean = false) {
        if (!force && !userToken.isNullOrBlank()) return
        if (force) userToken = null

        try {
            val body = JSONObject().put("deviceModel", "Pixel 8 Pro")
            val resp = executeRequestRaw(
                method = "POST",
                path = "/wefeed-mobile-bff/user-api/visitor-login",
                params = mapOf("host" to apiHostParam),
                jsonBody = body
            )
            val data = resp.optJSONObject("data")
            val token = data?.optString("token").orEmpty()
            if (token.isNotEmpty()) {
                userToken = token
                val uid = data?.optString("userId").orEmpty()
                if (uid.isNotEmpty()) userId = uid
                return
            }
        } catch (_: Exception) {
        }

        try {
            executeRequestRaw(
                method = "GET",
                path = "/wefeed-mobile-bff/subject-api/search-suggest",
                params = mapOf("host" to apiHostParam, "q" to "a")
            )
        } catch (_: Exception) {
        }
    }

    private fun buildDefaultHeaders(): MutableMap<String, String> {
        val clientToken = MovieBoxSigner.generateClientToken()
        val clientInfo = MovieBoxSigner.generateClientInfo(deviceId)
        val headers = linkedMapOf(
            "accept" to "application/json, text/plain, */*",
            "User-Agent" to MovieBoxConstants.USER_AGENT,
            "X-Client-Info" to clientInfo,
            "X-Client-Status" to "1",
            "X-Play-Mode" to "2",
            "X-M-Version" to MovieBoxConstants.APP_VERSION,
            "Referer" to "${baseUrl.trimEnd('/')}/",
            "X-Client-Token" to clientToken,
            "x-client-token" to clientToken,
            "token" to clientToken,
            "x-tr-app" to MovieBoxConstants.APP_PACKAGE,
            "x-tr-version" to MovieBoxConstants.APP_VERSION,
            "x-tr-device" to deviceId,
            "x-tr-region" to "US"
        )
        userToken?.takeIf { it.isNotBlank() }?.let { token ->
            headers.remove("x-client-token")
            headers.remove("token")
            headers["Authorization"] = "Bearer $token"
        }
        return headers
    }

    private fun executeRequestRaw(
        method: String,
        path: String,
        params: Map<String, Any> = emptyMap(),
        jsonBody: JSONObject? = null
    ): JSONObject {
        val reqHeaders = buildDefaultHeaders()
        val bodyBytes = jsonBody?.toString()?.toByteArray(StandardCharsets.UTF_8)
        if (bodyBytes != null) {
            reqHeaders["content-type"] = "application/json"
            reqHeaders["content-length"] = bodyBytes.size.toString()
        }

        val mergedParams = LinkedHashMap<String, Any>(params.size + 1)
        mergedParams.putAll(params)
        if (!mergedParams.containsKey("host")) {
            mergedParams["host"] = apiHostParam
        }

        val queryStr = mergedParams.entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v.toString(), "UTF-8")}"
        }

        reqHeaders["x-tr-signature"] = signer.sign(
            method = method,
            path = path,
            query = queryStr,
            headers = reqHeaders,
            body = bodyBytes
        )

        val fullUrl = buildString {
            append(baseUrl.trimEnd('/'))
            append(path)
            if (queryStr.isNotEmpty()) {
                append('?').append(queryStr)
            }
        }

        val requestBuilder = Request.Builder().url(fullUrl)
        reqHeaders.forEach { (k, v) -> requestBuilder.header(k, v) }

        val reqBody = bodyBytes?.toRequestBody("application/json".toMediaType())
        when (method.uppercase()) {
            "POST" -> requestBuilder.post(reqBody ?: ByteArray(0).toRequestBody(null))
            "GET" -> requestBuilder.get()
            else -> requestBuilder.method(method.uppercase(), reqBody)
        }

        try {
            client.newCall(requestBuilder.build()).execute().use { resp ->
                resp.header("x-user")?.let { xUser ->
                    runCatching {
                        val obj = JSONObject(xUser)
                        obj.optString("token").takeIf { it.isNotEmpty() }?.let { userToken = it }
                        obj.optString("userId").takeIf { it.isNotEmpty() }?.let { userId = it }
                    }
                }
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw ApiHttpException(resp.code, raw)
                }
                return try {
                    if (raw.isBlank()) JSONObject() else JSONObject(raw)
                } catch (e: JSONException) {
                    throw KinoException(KinoErrorCode.ERR_JSON_PARSE, "Invalid JSON payload from $path", e)
                }
            }
        } catch (e: KinoException) {
            throw e
        } catch (e: ApiHttpException) {
            throw e
        } catch (e: SocketTimeoutException) {
            throw KinoException(KinoErrorCode.ERR_NET_TIMEOUT, "Request timed out for $path", e)
        } catch (e: UnknownHostException) {
            throw KinoException(KinoErrorCode.ERR_NET_OFFLINE, "No DNS / offline for $path", e)
        } catch (e: ConnectException) {
            throw KinoException(KinoErrorCode.ERR_NET_OFFLINE, "Connection refused or offline for $path", e)
        } catch (e: IOException) {
            throw KinoException(KinoErrorCode.ERR_NET_OFFLINE, e.message ?: "Network I/O error for $path", e)
        }
    }

    private fun executeRequest(
        method: String,
        path: String,
        params: Map<String, Any> = emptyMap(),
        jsonBody: JSONObject? = null
    ): JSONObject {
        if (method.equals("POST", ignoreCase = true) && userToken.isNullOrBlank()) {
            bootstrapSession(force = false)
        }
        return try {
            val res = executeRequestRaw(method, path, params, jsonBody)
            val code = res.optInt("code", 0)
            val msg = res.optString("message").lowercase()
            if (code == 401 || code == 441 || msg.contains("miss token") || msg.contains("unauthorized")) {
                bootstrapSession(force = true)
                val retryRes = executeRequestRaw(method, path, params, jsonBody)
                val retryCode = retryRes.optInt("code", 0)
                if (retryCode == 401 || retryCode == 441) {
                    throw KinoException(KinoErrorCode.ERR_AUTH_401, "Session rejected ($retryCode)")
                }
                retryRes
            } else {
                res
            }
        } catch (e: ApiHttpException) {
            if (e.code == 401 || e.code == 441 || e.body.contains("miss token", ignoreCase = true)) {
                bootstrapSession(force = true)
                try {
                    executeRequestRaw(method, path, params, jsonBody)
                } catch (retryErr: ApiHttpException) {
                    throw KinoException(
                        if (retryErr.code == 401 || retryErr.code == 441) KinoErrorCode.ERR_AUTH_401 else KinoErrorCode.ERR_API_HTTP,
                        "HTTP ${retryErr.code} on $path"
                    )
                }
            } else {
                throw KinoException(KinoErrorCode.ERR_API_HTTP, "HTTP ${e.code} on $path")
            }
        }
    }

    suspend fun getHomeTab(tabId: Int = 1, version: String = "0"): HomeFeed = withContext(Dispatchers.IO) {
        val tabFeed = runCatching {
            val json = executeRequest(
                method = "GET",
                path = "/wefeed-mobile-bff/tab-operating",
                params = mapOf("tabId" to tabId, "version" to version)
            )
            parseHomeFeed(json)
        }.getOrNull()

        if (tabFeed != null && (tabFeed.sections.isNotEmpty() || tabFeed.hero != null)) {
            return@withContext tabFeed
        }

        // Fallback to search-rank/v2 hot sections if tab-operating failed or returned empty
        val rankJson = executeRequest(
            method = "GET",
            path = "/wefeed-mobile-bff/subject-api/search-rank/v2"
        )
        parseSearchRankFeed(rankJson)
    }

    suspend fun getTrendingSuggestions(): List<SubjectItem> = withContext(Dispatchers.IO) {
        val rankJson = executeRequest(
            method = "GET",
            path = "/wefeed-mobile-bff/subject-api/search-rank/v2"
        )
        val feed = parseSearchRankFeed(rankJson)
        val seen = HashSet<String>()
        feed.sections.flatMap { it.items }.filter { seen.add(it.subjectId) }
    }

    suspend fun search(
        keyword: String,
        page: Int = 1,
        perPage: Int = 20,
        subjectType: Int? = null
    ): List<SubjectItem> = withContext(Dispatchers.IO) {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()

        val spaced = trimmed.replace(Regex("[-_]+"), " ").replace(Regex("\\s+"), " ").trim()
        val collapsed = trimmed.replace(Regex("[-_\\s]+"), "").trim()
        val variants = buildList {
            if (spaced.isNotEmpty()) add(spaced)
            if (collapsed.isNotEmpty() && !collapsed.equals(spaced, ignoreCase = true)) add(collapsed)
            if (isEmpty()) add(trimmed)
        }.take(2)

        val (merged, suggestWords) = coroutineScope {
            val variantDeferreds = variants.map { variant ->
                async {
                    runCatching { searchSingle(variant, page, perPage, subjectType) }
                }
            }
            val suggestDeferred = async {
                if (page == 1 && trimmed.length >= 2) {
                    runCatching { fetchH5SearchSuggestions(trimmed, 6) }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }
            }

            val outcomes = variantDeferreds.awaitAll()
            val successes = outcomes.mapNotNull { it.getOrNull() }
            val suggestions = suggestDeferred.await()
            if (successes.isEmpty() && suggestions.isEmpty()) {
                outcomes.firstNotNullOfOrNull { it.exceptionOrNull() }?.let { throw it }
            }
            successes.flatten().distinctBy { it.subjectId } to suggestions
        }

        // Netflix-style typo recovery & similar-title expansion via H5 search-suggest every time
        val existingVariantKeys = variants.map { it.lowercase() }.toSet()
        val extraQueries = suggestWords
            .map { cleanSuggestionQuery(it) }
            .filter { it.length >= 2 && it.lowercase() !in existingVariantKeys }
            .distinctBy { it.lowercase() }
            .take(2)

        val withTypoRecovery = if (extraQueries.isNotEmpty()) {
            coroutineScope {
                val extraResults = extraQueries.map { q ->
                    async { runCatching { searchSingle(q, 1, perPage.coerceAtMost(15), subjectType) }.getOrDefault(emptyList()) }
                }.awaitAll().flatten()
                (merged + extraResults).distinctBy { it.subjectId }
            }
        } else merged

        val withPage2 = if (page == 1 && withTypoRecovery.size < 12 && variants.isNotEmpty()) {
            val extra = runCatching { searchSingle(variants.first(), 2, perPage, subjectType) }.getOrDefault(emptyList())
            (withTypoRecovery + extra).distinctBy { it.subjectId }
        } else withTypoRecovery

        FuzzySearch.rankSearchCatalog(withPage2, trimmed)
    }

    private fun cleanSuggestionQuery(raw: String): String {
        return raw
            .replace(Regex("\\[[^\\]]*\\]"), " ")
            .replace(Regex("\\([^)]*\\)"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun fetchH5SearchSuggestions(keyword: String, perPage: Int = 6): List<String> {
        val bodyJson = JSONObject()
            .put("keyword", keyword)
            .put("perPage", perPage)
            .toString()
        val req = Request.Builder()
            .url("${MovieBoxConstants.H5_BASE_URL}/wefeed-h5api-bff/subject/search-suggest")
            .post(bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .header("User-Agent", MovieBoxConstants.USER_AGENT)
            .header("Referer", "${MovieBoxConstants.H5_BASE_URL}/")
            .header("Accept", "application/json")
            .header("X-Client-Info", """{"timezone":"Asia/Calcutta"}""")
            .build()
        val suggestClient = client.newBuilder()
            .callTimeout(5, TimeUnit.SECONDS)
            .build()
        return suggestClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val raw = resp.body?.string().orEmpty()
            val root = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyList()
            val items = root.optJSONObject("data")?.optJSONArray("items") ?: return emptyList()
            buildList {
                for (i in 0 until items.length()) {
                    val word = items.optJSONObject(i)?.optString("word")?.trim().orEmpty()
                    if (word.isNotBlank()) add(word)
                }
            }
        }
    }

    private suspend fun searchSingle(
        keyword: String,
        page: Int,
        perPage: Int,
        subjectType: Int?
    ): List<SubjectItem> {
        val tabId = when (subjectType) {
            1 -> "Movie"
            2 -> "TV"
            else -> "MovieTV"
        }
        val body = JSONObject()
            .put("page", page)
            .put("perPage", perPage.coerceAtMost(20))
            .put("keyword", keyword)
            .put("tabId", tabId)
        if (subjectType != null) {
            body.put("subjectType", subjectType)
        }
        val json = executeRequest(
            method = "POST",
            path = "/wefeed-mobile-bff/subject-api/search/v2",
            jsonBody = body
        )
        return parseSearchResults(json)
    }

    suspend fun getSubjectDetail(subjectId: String): SubjectItem? = withContext(Dispatchers.IO) {
        val json = executeRequest(
            method = "GET",
            path = "/wefeed-mobile-bff/subject-api/get",
            params = mapOf("subjectId" to subjectId)
        )
        val data = json.optJSONObject("data") ?: json
        val subjectObj = data.optJSONObject("subject") ?: data
        parseSubject(subjectObj)
    }

    suspend fun getSeasonInfo(subjectId: String): List<SeasonInfo> = withContext(Dispatchers.IO) {
        val json = executeRequest(
            method = "GET",
            path = "/wefeed-mobile-bff/subject-api/season-info",
            params = mapOf("subjectId" to subjectId)
        )
        val seasons = parseSeasonInfo(json)
        if (seasons.isEmpty()) return@withContext seasons

        // Fetch actual episode titles for the first season if missing from summary
        seasons.mapIndexed { idx, s ->
            if (idx == 0 && s.episodes.isNotEmpty() && s.episodes.all { it.title == "Episode ${it.episode}" }) {
                val epList = runCatching {
                    val seJson = executeRequest(
                        method = "GET",
                        path = "/wefeed-mobile-bff/subject-api/season-info",
                        params = mapOf(
                            "subjectId" to subjectId,
                            "se" to s.seasonNumber,
                            "startPosition" to 1,
                            "endPosition" to 100,
                            "pagerMode" to 1
                        )
                    )
                    parseEpisodeArray(seJson.optJSONObject("data")?.optJSONArray("episodes"), s.seasonNumber)
                }.getOrNull()
                if (!epList.isNullOrEmpty()) s.copy(episodes = epList, episodeCount = epList.size) else s
            } else {
                s
            }
        }
    }

    private fun resolveDetailPath(subjectId: String): String {
        detailPathCache[subjectId]?.takeIf { it.isNotBlank() }?.let { return it }
        // Primary: deterministic offline little-endian Base62 synthesis (0 ms, immune to H5 /detail 404s on vip/regional titles)
        val synthetic = encodeSubjectIdToDetailPath(subjectId)
        if (synthetic.isNotBlank()) {
            detailPathCache[subjectId] = synthetic
            return synthetic
        }
        // Secondary: H5 /wefeed-h5api-bff/detail
        for (h5 in listOf(h5Play, h5PlayMirror)) {
            val h5Dp = runCatching { h5.getDetailPath(subjectId) }.getOrNull().orEmpty()
            if (h5Dp.isNotBlank()) {
                detailPathCache[subjectId] = h5Dp
                return h5Dp
            }
        }
        // Fallback: mobile /subject-api/get
        runCatching {
            val json = executeRequest(
                method = "GET",
                path = "/wefeed-mobile-bff/subject-api/get",
                params = mapOf("subjectId" to subjectId)
            )
            val data = json.optJSONObject("data") ?: json
            val subjectObj = data.optJSONObject("subject") ?: data
            parseSubject(subjectObj)
        }
        return detailPathCache[subjectId].orEmpty()
    }

    private fun parseSubtitleTracks(arr: JSONArray?): List<SubtitleTrack> {
        if (arr == null || arr.length() == 0) return emptyList()
        val subs = mutableListOf<SubtitleTrack>()
        for (i in 0 until arr.length()) {
            val sub = arr.optJSONObject(i) ?: continue
            val url = sub.optString("url")
            val lang = sub.optString("lanName").ifBlank { sub.optString("language", "English") }
            if (url.isNotBlank()) {
                subs.add(SubtitleTrack(language = lang, url = url))
            }
        }
        return subs
    }

    private fun tryH5PlayInfo(subjectId: String, season: Int, episode: Int, detailPath: String): PlayInfoResult? {
        if (detailPath.isBlank()) return null
        for (h5 in listOf(h5Play, h5PlayMirror)) {
            val h5Json = runCatching { h5.getPlayV2(subjectId, season, episode, detailPath) }.getOrNull()
            var parsed = if (h5Json != null) parsePlayInfo(h5Json) else PlayInfoResult(emptyList(), emptyList())

            val dlJson by lazy {
                runCatching { h5.getDownload(subjectId, season, episode, detailPath) }.getOrNull()
            }
            if (parsed.streams.isEmpty()) {
                val dlStreams = dlJson?.let { parseDownloadResources(it, season) }.orEmpty().map {
                    StreamSource(
                        url = it.url,
                        format = guessMediaKind(it.url),
                        resolution = it.resolution,
                        sizeBytes = it.sizeBytes,
                        cookie = it.cookie
                    )
                }
                if (dlStreams.isNotEmpty()) {
                    parsed = parsed.copy(streams = dlStreams)
                }
            }
            if (parsed.streams.isEmpty()) continue

            if (parsed.subtitles.isEmpty()) {
                val captionsArr = dlJson?.optJSONObject("data")?.optJSONArray("captions")
                val subs = parseSubtitleTracks(captionsArr)
                if (subs.isNotEmpty()) {
                    parsed = parsed.copy(subtitles = subs)
                }
            }
            return parsed
        }
        return null
    }

    suspend fun getPlayInfo(subjectId: String, season: Int = 1, episode: Int = 1): PlayInfoResult =
        withContext(Dispatchers.IO) {
            var sawDecoy = false
            val detailPath = resolveDetailPath(subjectId)

            // Primary: H5 encrypted /subject/play/v2 (returns real high-res streams cleanly)
            tryH5PlayInfo(subjectId, season, episode, detailPath)?.let { return@withContext it }
            if (season == 0) {
                val epRetry = if (episode == 0) 1 else episode
                tryH5PlayInfo(subjectId, 1, epRetry, detailPath)?.let { return@withContext it }
            } else if (episode == 0) {
                tryH5PlayInfo(subjectId, season, 1, detailPath)?.let { return@withContext it }
            } else if (season == 1 && episode == 1) {
                tryH5PlayInfo(subjectId, 0, 0, detailPath)?.let { return@withContext it }
                // Long-running series whose first available season is > 1 (e.g. S14..S20)
                val seasons = runCatching { getSeasonInfo(subjectId) }.getOrNull().orEmpty()
                for (sInfo in seasons) {
                    if (sInfo.seasonNumber <= 1) continue
                    val firstEp = sInfo.episodes.firstOrNull()?.episode ?: 1
                    tryH5PlayInfo(subjectId, sInfo.seasonNumber, firstEp, detailPath)?.let { return@withContext it }
                }
            }

            // Secondary: mobile /play-info (filtered strictly against update-decoy MP4s)
            val json = executeRequest(
                method = "GET",
                path = "/wefeed-mobile-bff/subject-api/play-info",
                params = mapOf("subjectId" to subjectId, "se" to season, "ep" to episode)
            )
            if (payloadHasDecoy(json)) sawDecoy = true
            var result = parsePlayInfo(json)

            // Fallback 1: If movie season=0 returned no valid streams, try se=1, ep=1
            if (result.streams.isEmpty() && season == 0) {
                runCatching {
                    val fb = executeRequest(
                        method = "GET",
                        path = "/wefeed-mobile-bff/subject-api/play-info",
                        params = mapOf(
                            "subjectId" to subjectId,
                            "se" to 1,
                            "ep" to if (episode == 0) 1 else episode
                        )
                    )
                    if (payloadHasDecoy(fb)) sawDecoy = true
                    val fbParsed = parsePlayInfo(fb)
                    if (fbParsed.streams.isNotEmpty()) result = fbParsed
                }
            }

            // Fallback 2: If season > 0 and episode == 0 returned empty, try ep=1
            if (result.streams.isEmpty() && season > 0 && episode == 0) {
                runCatching {
                    val fb = executeRequest(
                        method = "GET",
                        path = "/wefeed-mobile-bff/subject-api/play-info",
                        params = mapOf("subjectId" to subjectId, "se" to season, "ep" to 1)
                    )
                    if (payloadHasDecoy(fb)) sawDecoy = true
                    val fbParsed = parsePlayInfo(fb)
                    if (fbParsed.streams.isNotEmpty()) result = fbParsed
                }
            }

            // Fallback 3: /resource direct links
            if (result.streams.isEmpty()) {
                val dlRes = runCatching {
                    fetchRawDownloadResources(
                        subjectId = subjectId,
                        season = season,
                        epFrom = if (episode == 0) 1 else episode,
                        epTo = if (episode == 0) 1 else episode,
                        resolution = 0
                    )
                }.getOrNull().orEmpty()
                if (dlRes.isNotEmpty()) {
                    val mapped = dlRes.map {
                        StreamSource(
                            url = it.url,
                            format = guessMediaKind(it.url),
                            resolution = it.resolution,
                            sizeBytes = it.sizeBytes,
                            cookie = it.cookie
                        )
                    }
                    result = result.copy(streams = mapped)
                }
            }

            // Fallback 4: /subject-api/get resourceDetectors
            if (result.streams.isEmpty()) {
                val detStreams = runCatching { fetchResourceDetectorsAsStreams(subjectId) }.getOrNull().orEmpty()
                if (detStreams.isNotEmpty()) {
                    result = result.copy(streams = detStreams)
                }
            }

            if (result.streams.isEmpty()) {
                if (sawDecoy) {
                    throw KinoException(
                        KinoErrorCode.ERR_DECOY_ONLY,
                        "Upstream returned only update-decoy streams for S$season·E$episode"
                    )
                }
                throw KinoException(
                    KinoErrorCode.ERR_STREAM_NOT_FOUND,
                    "No playable streams available for S$season·E$episode"
                )
            }

            result
        }

    private fun fetchRawDownloadResources(
        subjectId: String,
        season: Int,
        epFrom: Int,
        epTo: Int,
        resolution: Int
    ): List<DownloadResource> {
        val json = executeRequest(
            method = "GET",
            path = "/wefeed-mobile-bff/subject-api/resource",
            params = mapOf(
                "subjectId" to subjectId,
                "page" to "1",
                "perPage" to epTo,
                "all" to 0,
                "startPosition" to epFrom,
                "endPosition" to epTo,
                "pagerMode" to 0,
                "resolution" to resolution,
                "se" to season,
                "epFrom" to epFrom,
                "epTo" to epTo
            )
        )
        return parseDownloadResources(json, season)
    }

    suspend fun getDownloadResources(
        subjectId: String,
        season: Int = 1,
        epFrom: Int = 1,
        epTo: Int = 10,
        resolution: Int = 0
    ): List<DownloadResource> = withContext(Dispatchers.IO) {
        val parsed = runCatching {
            fetchRawDownloadResources(subjectId, season, epFrom, epTo, resolution)
        }.getOrNull().orEmpty()
        if (parsed.isNotEmpty()) return@withContext parsed

        // Fallback to play-info streams (direct MP4 / decrypted cookie URLs)
        val playInfo = runCatching { getPlayInfo(subjectId, season, epFrom) }.getOrNull()
        val streams = playInfo?.streams.orEmpty()
        if (streams.isNotEmpty()) {
            return@withContext streams.map {
                DownloadResource(
                    url = it.url,
                    resolution = it.resolution,
                    sizeBytes = it.sizeBytes,
                    season = season,
                    episode = epFrom,
                    cookie = it.cookie
                )
            }
        }

        // Final fallback: /subject-api/get resourceDetectors
        fetchResourceDetectorsAsStreams(subjectId).map {
            DownloadResource(
                url = it.url,
                resolution = it.resolution,
                sizeBytes = it.sizeBytes,
                season = season,
                episode = epFrom,
                cookie = it.cookie
            )
        }
    }

    private fun payloadHasDecoy(root: JSONObject): Boolean {
        val data = root.optJSONObject("data") ?: root
        val arr = data.optJSONArray("streams") ?: return false
        for (i in 0 until arr.length()) {
            val url = arr.optJSONObject(i)?.optString("url")
            if (isDecoyUrl(url)) return true
        }
        return false
    }

    private fun fetchResourceDetectorsAsStreams(subjectId: String): List<StreamSource> {
        val json = executeRequest(
            method = "GET",
            path = "/wefeed-mobile-bff/subject-api/get",
            params = mapOf("subjectId" to subjectId)
        )
        val data = json.optJSONObject("data") ?: return emptyList()
        val detectors = data.optJSONArray("resourceDetectors") ?: return emptyList()
        val out = mutableListOf<StreamSource>()
        val seen = HashSet<String>()

        for (i in 0 until detectors.length()) {
            val det = detectors.optJSONObject(i) ?: continue
            val resList = det.optJSONArray("resolutionList")
            if (resList != null) {
                for (j in 0 until resList.length()) {
                    val item = resList.optJSONObject(j) ?: continue
                    val link = item.optString("resourceLink").ifBlank { item.optString("downloadUrl") }
                    val sizeBytes = item.optLong("size", 0L)
                    val durationSec = item.optInt("duration", 0)
                    if (isValidMediaUrl(link) && !isShortDecoyClip(link, durationSec, sizeBytes) && seen.add(link)) {
                        val res = normalizeResolution(item.optString("resolution", "720"))
                        out.add(
                            StreamSource(
                                url = link,
                                format = guessMediaKind(link),
                                resolution = res,
                                sizeBytes = sizeBytes
                            )
                        )
                    }
                }
            }
            val detLink = det.optString("downloadUrl").ifBlank { det.optString("resourceLink") }
            val detSize = det.optLong("firstSize", det.optLong("totalSize", 0L))
            if (isValidMediaUrl(detLink) && !isShortDecoyClip(detLink, 0, detSize) && seen.add(detLink)) {
                out.add(
                    StreamSource(
                        url = detLink,
                        format = guessMediaKind(detLink),
                        resolution = "720p",
                        sizeBytes = detSize
                    )
                )
            }
        }
        return sortStreamsByResolution(out)
    }

    private fun parseHomeFeed(root: JSONObject): HomeFeed {
        val data = root.optJSONObject("data") ?: root
        val sections = mutableListOf<HomeSection>()
        var hero: SubjectItem? = null

        val containerList = data.optJSONArray("items")
            ?: data.optJSONArray("operatingList")
            ?: JSONArray()

        for (i in 0 until containerList.length()) {
            val op = containerList.optJSONObject(i) ?: continue
            val sectionTitle = op.optString("title").ifBlank { "Featured" }
            if (sectionTitle.contains("Coming Soon", ignoreCase = true) ||
                sectionTitle.contains("Upcoming", ignoreCase = true)
            ) {
                continue
            }
            val sectionItems = mutableListOf<SubjectItem>()
            val seenSectionIds = HashSet<String>()

            fun addUnique(item: SubjectItem) {
                if (!item.hasResource) return
                if (seenSectionIds.add(item.subjectId)) {
                    sectionItems.add(item)
                }
            }

            // 1. BANNER: data.items[].banner.banners[] (or legacy banner.items[])
            val banner = op.optJSONObject("banner")
            if (banner != null) {
                val bannerItems = banner.optJSONArray("banners")
                    ?: banner.optJSONArray("items")
                    ?: JSONArray()
                for (j in 0 until bannerItems.length()) {
                    val b = bannerItems.optJSONObject(j) ?: continue
                    val subjectObj = b.optJSONObject("subject") ?: b
                    val parsed = parseSubject(subjectObj)
                    val bannerBackdrop = b.optJSONObject("image")?.optString("url").orEmpty()
                    val enriched = if (parsed != null && bannerBackdrop.isNotBlank()) {
                        parsed.copy(backdropUrl = bannerBackdrop)
                    } else {
                        parsed
                    }
                    if (enriched != null && enriched.hasResource) {
                        if (hero == null) hero = enriched
                        addUnique(enriched)
                    }
                }
            }

            // 2. SUBJECTS_MOVIE: subjects[]
            val subjects = op.optJSONArray("subjects") ?: JSONArray()
            for (j in 0 until subjects.length()) {
                val sObj = subjects.optJSONObject(j) ?: continue
                parseSubject(sObj)?.takeIf { it.hasResource }?.let { item ->
                    if (hero == null) hero = item
                    addUnique(item)
                }
            }

            // 3. RANKING_LIST_MULTI_TAB: rankingListData.items[].subjects[]
            val rankingData = op.optJSONObject("rankingListData")
            val rankingTabs = rankingData?.optJSONArray("items") ?: JSONArray()
            for (j in 0 until rankingTabs.length()) {
                val tabObj = rankingTabs.optJSONObject(j) ?: continue
                val tabSubjects = tabObj.optJSONArray("subjects") ?: JSONArray()
                for (k in 0 until tabSubjects.length()) {
                    val sObj = tabSubjects.optJSONObject(k) ?: continue
                    parseSubject(sObj)?.let { item ->
                        if (hero == null) hero = item
                        addUnique(item)
                    }
                }
            }

            // Skip banner-only section from duplicating below hero if we already used it as hero
            if (sectionItems.isNotEmpty()) {
                val finalTitle = if (op.optString("type") == "BANNER") "SPOTLIGHT REEL" else sectionTitle
                sections.add(HomeSection(title = finalTitle, items = sectionItems))
            }
        }
        return HomeFeed(hero = hero, sections = sections)
    }

    private fun parseSearchRankFeed(root: JSONObject): HomeFeed {
        val data = root.optJSONObject("data") ?: root
        val sections = mutableListOf<HomeSection>()
        var hero: SubjectItem? = null
        val hotArr = data.optJSONArray("hot") ?: JSONArray()
        for (i in 0 until hotArr.length()) {
            val cat = hotArr.optJSONObject(i) ?: continue
            val name = cat.optString("name").ifBlank { "Trending" }
            val arr = cat.optJSONArray("items") ?: JSONArray()
            val list = mutableListOf<SubjectItem>()
            for (j in 0 until arr.length()) {
                val obj = arr.optJSONObject(j) ?: continue
                parseSubject(obj)?.let { item ->
                    if (hero == null) hero = item
                    list.add(item)
                }
            }
            if (list.isNotEmpty()) {
                sections.add(HomeSection(title = name, items = list))
            }
        }
        return HomeFeed(hero = hero, sections = sections)
    }

    private fun parseSearchResults(root: JSONObject): List<SubjectItem> {
        val data = root.optJSONObject("data") ?: root
        val arr = data.optJSONArray("results")
            ?: data.optJSONArray("items")
            ?: data.optJSONArray("subjects")
            ?: JSONArray()
        val out = mutableListOf<SubjectItem>()
        val seen = HashSet<String>()

        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val nestedSubjects = obj.optJSONArray("subjects")
            if (nestedSubjects != null && nestedSubjects.length() > 0) {
                for (j in 0 until nestedSubjects.length()) {
                    val sObj = nestedSubjects.optJSONObject(j) ?: continue
                    parseSubject(sObj)?.let { item ->
                        if ((item.subjectType == 1 || item.subjectType == 2) && seen.add(item.subjectId)) {
                            out.add(item)
                        }
                    }
                }
            } else {
                val subjectObj = obj.optJSONObject("subject") ?: obj
                parseSubject(subjectObj)?.let { item ->
                    if ((item.subjectType == 1 || item.subjectType == 2) && seen.add(item.subjectId)) {
                        out.add(item)
                    }
                }
            }
        }
        return out
    }

    private fun parseSubject(obj: JSONObject): SubjectItem? {
        val id = obj.optString("subjectId").ifBlank { obj.optString("id") }
        val title = obj.optString("title").ifBlank { obj.optString("name") }
        if (id.isBlank() || title.isBlank()) return null

        val subjectType = obj.optInt("subjectType", 1)
        val genre = obj.optString("genre")
        val description = obj.optString("description").ifBlank { obj.optString("desc") }
        val corner = obj.optString("corner")
        if (isBlockedAdultOrSpam(obj, title, genre, description, corner, subjectType)) {
            return null
        }

        val coverObj = obj.optJSONObject("cover")
        val coverUrl = coverObj?.optString("url")
            ?.ifBlank { obj.optString("coverUrl") }
            ?: obj.optString("cover").takeIf { it.startsWith("http") }
            ?: ""

        val stillsObj = obj.optJSONObject("stills")
        val backdropUrl = stillsObj?.optString("url")
            ?.ifBlank { coverUrl }
            ?: coverUrl

        val releaseDate = obj.optString("releaseDate")
        val year = if (releaseDate.length >= 4) releaseDate.substring(0, 4) else ""
        val rating = obj.optString("imdbRate")
            .ifBlank { obj.optString("imdbRatingValue") }
            .ifBlank {
                val score = obj.optDouble("score", 0.0)
                if (score > 0.0) String.format("%.1f", score) else ""
            }

        val durationSec = obj.optInt("durationSeconds", obj.optInt("duration", 0))
        val rawDetailUrl = obj.optString("detailUrl")
        val parsedDetailPath = obj.optString("detailPath").ifBlank {
            if (rawDetailUrl.contains("/detail/")) {
                rawDetailUrl.substringAfter("/detail/").substringBefore("?").trim('/')
            } else {
                encodeSubjectIdToDetailPath(id)
            }
        }
        if (parsedDetailPath.isNotBlank()) {
            detailPathCache[id] = parsedDetailPath
        }

        val hasResource = obj.optBoolean("hasResource", true)
        val countryName = obj.optString("countryName").trim()
        val isRelatedSuggestion = countryName.startsWith("Also Watched", ignoreCase = true) ||
            countryName.startsWith("Same Actor", ignoreCase = true) ||
            countryName.startsWith("Similar Genre", ignoreCase = true)

        return SubjectItem(
            subjectId = id,
            title = title,
            coverUrl = coverUrl,
            backdropUrl = backdropUrl,
            subjectType = subjectType,
            releaseYear = year,
            rating = rating,
            genre = genre,
            description = description,
            durationMinutes = durationSec / 60,
            detailPath = parsedDetailPath,
            hasResource = hasResource,
            isRelatedSuggestion = isRelatedSuggestion
        )
    }

    private fun isBlockedAdultOrSpam(
        obj: JSONObject,
        title: String,
        genre: String,
        description: String,
        corner: String,
        subjectType: Int
    ): Boolean {
        if (subjectType in listOf(5, 6, 7, 9)) return true // Short-TV / non-cinema vertical drama / music spam
        val restrictKid = obj.opt("restrictKid")
        if (restrictKid == 1 || restrictKid == true || restrictKid?.toString() == "1") return true
        if (obj.optInt("isAdult", 0) == 1 || obj.optBoolean("adult", false)) return true
        val restrictLevel = obj.optString("restrictLevel").lowercase()
        if (listOf("18", "adult", "nsfw", "r18").any { restrictLevel.contains(it) }) return true

        val metaText = "$title $genre $corner".lowercase()
        val descText = description.lowercase()
        val combinedText = "$metaText $descText"
        val explicitSubstrings = listOf(
            "erotic", "aiadult", "18+", "hentai", "porn", "nsfw", "onlyfans", "softcore",
            "creampie", "bareback", "pegging", "femdom", "futa", "nudist",
            "brazzers", "pornhub", "xvideos", "xnxx",
            "سكس", "نيك", "محارم", "طيز", "ميلف", "母狗", "调教", "无码"
        )
        if (explicitSubstrings.any { combinedText.contains(it) }) return true

        val blockedWordRegex = Regex(
            "\\b(sex|xxx|xx|nude|ecchi|uncensored|adult|erotic|milf|anal|orgy|" +
                "sluts?|pussy|cock|dick|fuck(?:ed|ing)?|bbc)\\b"
        )
        return blockedWordRegex.containsMatchIn(combinedText)
    }

    private fun parseSeasonInfo(root: JSONObject): List<SeasonInfo> {
        val data = root.optJSONObject("data") ?: root
        val seasonsArr = data.optJSONArray("seasons") ?: JSONArray()
        val result = mutableListOf<SeasonInfo>()
        for (i in 0 until seasonsArr.length()) {
            val sObj = seasonsArr.optJSONObject(i) ?: continue
            val seNum = sObj.optInt("se", sObj.optInt("season", i + 1))
            val maxEp = sObj.optInt("maxEp", sObj.optInt("maxEpisode", sObj.optInt("episodeCount", 0)))
            val epArr = sObj.optJSONArray("episodes")
            val parsedEps = parseEpisodeArray(epArr, seNum)
            val episodes = if (parsedEps.isNotEmpty()) {
                parsedEps
            } else {
                (1..maxEp).map { epNum ->
                    EpisodeItem(season = seNum, episode = epNum, title = "Episode $epNum")
                }
            }
            if (seNum > 0 && episodes.isNotEmpty()) {
                result.add(SeasonInfo(seasonNumber = seNum, episodeCount = episodes.size, episodes = episodes))
            }
        }
        return result.sortedBy { it.seasonNumber }
    }

    private fun parseEpisodeArray(epArr: JSONArray?, seNum: Int): List<EpisodeItem> {
        if (epArr == null || epArr.length() == 0) return emptyList()
        val episodes = mutableListOf<EpisodeItem>()
        for (j in 0 until epArr.length()) {
            val eObj = epArr.optJSONObject(j) ?: continue
            val epNum = eObj.optInt("ep", eObj.optInt("episode", j + 1))
            val epTitle = eObj.optString("title").ifBlank { "Episode $epNum" }
            episodes.add(
                EpisodeItem(
                    season = seNum,
                    episode = epNum,
                    title = epTitle,
                    durationMinutes = eObj.optInt("duration", 0) / 60
                )
            )
        }
        return episodes.sortedBy { it.episode }
    }

    private fun parsePlayInfo(root: JSONObject): PlayInfoResult {
        val data = root.optJSONObject("data") ?: root
        val streams = mutableListOf<StreamSource>()
        val seenUrls = HashSet<String>()
        val streamsArr = data.optJSONArray("streams") ?: JSONArray()

        for (i in 0 until streamsArr.length()) {
            val s = streamsArr.optJSONObject(i) ?: continue
            val rawUrl = s.optString("url")
            val signCookie = s.optString("signCookie").takeIf { it.isNotBlank() }
            val cookieTuple = extractRealStreamFromCookie(signCookie)
            val durationSec = s.optInt("duration", 0)
            val sizeBytes = s.optLong("size", 0L)
            val isDecoy = isDecoyUrl(rawUrl) || isShortDecoyClip(rawUrl, durationSec, sizeBytes)

            val effectiveUrl: String
            val effectiveKind: String
            var bypassedDecoy = false

            if (cookieTuple != null && (isDecoy || rawUrl.isBlank() || rawUrl.contains("aoneroom.com/other"))) {
                effectiveUrl = cookieTuple.first
                effectiveKind = cookieTuple.second.uppercase()
                bypassedDecoy = true
            } else if (isDecoy) {
                continue
            } else {
                effectiveUrl = rawUrl
                effectiveKind = s.optString("format").ifBlank { guessMediaKind(effectiveUrl) }.uppercase()
            }

            if (effectiveUrl.isBlank() || (!isValidMediaUrl(effectiveUrl) && !bypassedDecoy)) continue
            if (!seenUrls.add(effectiveUrl)) continue

            val rawRes = s.optString("resolutions").ifBlank { s.optString("resolution", "720") }
            val firstRes = rawRes.split(",").firstOrNull()?.trim().orEmpty().ifBlank { "720" }

            streams.add(
                StreamSource(
                    url = effectiveUrl,
                    format = effectiveKind,
                    resolution = normalizeResolution(firstRes),
                    sizeBytes = sizeBytes,
                    cookie = cleanCookie(signCookie)
                )
            )
        }

        val subsArr = data.optJSONArray("subtitles") ?: data.optJSONArray("captions")
        val subs = parseSubtitleTracks(subsArr)
        return PlayInfoResult(streams = sortStreamsByResolution(streams), subtitles = subs)
    }

    private fun parseDownloadResources(root: JSONObject, season: Int): List<DownloadResource> {
        val data = root.optJSONObject("data") ?: root
        val list = data.optJSONArray("list")
            ?: data.optJSONArray("downloads")
            ?: data.optJSONArray("resourceList")
            ?: JSONArray()
        val out = mutableListOf<DownloadResource>()
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val link = item.optString("resourceLink")
                .ifBlank { item.optString("downloadUrl") }
                .ifBlank { item.optString("url") }
            val durationSec = item.optInt("duration", 0)
            val sizeBytes = item.optLong("size", 0L)
            if (!isValidMediaUrl(link) || isShortDecoyClip(link, durationSec, sizeBytes)) continue
            out.add(
                DownloadResource(
                    url = link,
                    resolution = normalizeResolution(item.optString("resolution", "720")),
                    sizeBytes = sizeBytes,
                    season = item.optInt("se", season),
                    episode = item.optInt("ep", 0)
                )
            )
        }
        return out.sortedByDescending { parseResolutionNumber(it.resolution) }
    }

    private fun sortStreamsByResolution(streams: List<StreamSource>): List<StreamSource> =
        streams.sortedByDescending { parseResolutionNumber(it.resolution) }

    private fun parseResolutionNumber(res: String): Int =
        res.replace(Regex("[^0-9]"), "").toIntOrNull() ?: 0

    private fun normalizeResolution(res: String): String {
        val trimmed = res.trim().ifBlank { "720" }
        return if (trimmed.endsWith("p", ignoreCase = true) || trimmed.toIntOrNull() == null) {
            trimmed
        } else {
            "${trimmed}p"
        }
    }

    private fun cleanCookie(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val parts = raw.split(";").map { it.trim() }.filter { it.isNotEmpty() }
        return if (parts.isEmpty()) null else parts.joinToString("; ")
    }

    companion object {
        private const val BASE62_ALPHABET = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
        private val BASE62_RADIX = BigInteger.valueOf(62L)
        private val SCRAPER_NON_CDN_HOSTS = listOf(
            "fzmovies.",
            "vegamovies.",
            "pikahd.",
            "mkvcinemas.",
            "1tamilmv.",
            "onetamilmv.",
            "mlwbd.",
            "ailok.pe"
        )

        fun encodeSubjectIdToDetailPath(subjectId: String?): String {
            val raw = subjectId?.trim().orEmpty()
            if (raw.isEmpty() || !raw.all { it.isDigit() }) return ""
            var n = raw.toBigIntegerOrNull() ?: return ""
            if (n <= BigInteger.ZERO) return ""
            val sb = StringBuilder()
            while (n > BigInteger.ZERO) {
                val qr = n.divideAndRemainder(BASE62_RADIX)
                sb.append(BASE62_ALPHABET[qr[1].toInt()])
                n = qr[0]
            }
            return "video-$sb"
        }

        fun isShortDecoyClip(url: String?, durationSec: Int, sizeBytes: Long): Boolean {
            if (url.isNullOrBlank()) return false
            if (isDecoyUrl(url)) return true
            val u = url.lowercase()
            val isDirectFile = u.contains(".mp4") || u.contains(".mkv")
            if (!isDirectFile) return false
            if (sizeBytes == 824_720L) return true
            if (durationSec in 1..45) return true
            if (sizeBytes in 1L..5_000_000L) return true
            return false
        }

        fun isDecoyUrl(url: String?): Boolean {
            if (url.isNullOrBlank()) return false
            val u = url.lowercase()
            if (u.contains("b164fbfb4347792950bdfbfb563d39d9") ||
                u.contains("80da52722ee7de7a4303290af6783424") ||
                u.contains("macdn.aoneroom.com") ||
                u.contains("aoneroom.com/other") ||
                u.contains("/other/") ||
                u.contains("/upgrade/") ||
                u.contains("/notice/") ||
                u.contains("dummy") ||
                u.contains("decoy") ||
                u.contains("update_app") ||
                u.contains("app_update") ||
                u.contains("discontinued") ||
                u.contains("version_legacy")
            ) {
                return true
            }
            if (u.contains("aoneroom.com") && (u.endsWith(".mp4") || u.contains(".mp4?"))) {
                return true
            }
            return false
        }

        fun isValidMediaUrl(url: String?): Boolean {
            if (url.isNullOrBlank()) return false
            if (isDecoyUrl(url)) return false
            val lower = url.trim().lowercase()
            if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
            if (lower.contains("ailok.pe") || lower.contains("/info/") ||
                lower.contains(".html") || lower.contains(".htm")
            ) {
                return false
            }
            val host = runCatching { URI(url.trim()).host?.lowercase().orEmpty() }.getOrDefault("")
            if (host.isNotEmpty() && SCRAPER_NON_CDN_HOSTS.any { host.contains(it) }) {
                return false
            }
            val hasExt = lower.contains(".mp4") || lower.contains(".m3u8") ||
                lower.contains(".mpd") || lower.contains(".m4s") || lower.contains(".mkv")
            val hasCdn = host.endsWith("hakunaymatata.com") || host.endsWith("akamaized.net") ||
                host.endsWith("aliyuncs.com") || host.endsWith("cloudcdn.net") ||
                host.endsWith("cloudfront.net") || host.endsWith("moviecdn.net") ||
                host.endsWith("aoneroom.com")
            return hasExt || hasCdn
        }

        fun guessMediaKind(url: String): String {
            val lower = url.lowercase()
            return when {
                lower.contains(".m3u8") -> "HLS"
                lower.contains(".mpd") -> "DASH"
                else -> "MP4"
            }
        }

        private fun decodeB64(b64: String, isCloudFront: Boolean): String {
            var s = b64.trim()
            s = if (isCloudFront) {
                s.replace('-', '+').replace('~', '/').replace('_', '=')
            } else {
                s.replace('-', '+').replace('~', '/').replace('_', '/')
            }
            while (s.length % 4 != 0) s += "="
            val decoded = Base64.getDecoder().decode(s)
            return String(decoded, StandardCharsets.UTF_8)
        }

        fun extractRealStreamFromCookie(cookie: String?): Pair<String, String>? {
            if (cookie.isNullOrBlank()) return null
            val parts = cookie.split(";")
            for (part in parts) {
                val trimmed = part.trim()
                if (trimmed.startsWith("CloudFront-Policy=")) {
                    val b64 = trimmed.removePrefix("CloudFront-Policy=")
                    runCatching {
                        val decoded = decodeB64(b64, isCloudFront = true)
                        val match = Regex("\"Resource\"\\s*:\\s*\"([^\"]+)\"").find(decoded)
                        if (match != null) {
                            val rawRes = match.groupValues[1]
                            val base = if (rawRes.endsWith("*")) rawRes.dropLast(1) else rawRes
                            return when {
                                base.contains("/hls/") || base.contains(".m3u8") ->
                                    (if (base.endsWith(".m3u8")) base else "${base}local.m3u8") to "hls"
                                base.contains("/dash/") || base.contains(".mpd") ->
                                    (if (base.endsWith(".mpd")) base else "${base}index_web.mpd") to "dash"
                                else -> base to guessMediaKind(base).lowercase()
                            }
                        }
                    }
                }
                if (trimmed.contains("Edge-Cache-Cookie") || trimmed.contains("urlprefix=")) {
                    val subparts = if (trimmed.contains(":")) trimmed.split(":") else listOf(trimmed)
                    for (sub in subparts) {
                        val sTrim = sub.trim()
                        if (sTrim.contains("urlprefix=")) {
                            val b64 = sTrim.substringAfter("urlprefix=").trim()
                            runCatching {
                                val prefix = decodeB64(b64, isCloudFront = false).trim()
                                if (prefix.startsWith("http://") || prefix.startsWith("https://")) {
                                    return when {
                                        prefix.contains("/hls/") || prefix.contains(".m3u8") -> {
                                            val fixed = when {
                                                prefix.endsWith(".m3u8") -> prefix
                                                prefix.endsWith("/") -> "${prefix}local.m3u8"
                                                else -> "$prefix/local.m3u8"
                                            }
                                            fixed to "hls"
                                        }
                                        prefix.contains("/dash/") || prefix.contains(".mpd") -> {
                                            val fixed = when {
                                                prefix.endsWith(".mpd") -> prefix
                                                prefix.endsWith("/") -> "${prefix}index_web.mpd"
                                                else -> "$prefix/index_web.mpd"
                                            }
                                            fixed to "dash"
                                        }
                                        else -> prefix to guessMediaKind(prefix).lowercase()
                                    }
                                }
                            }
                        }
                    }
                }
            }
            return null
        }
    }
}

private class ApiHttpException(val code: Int, val body: String) : Exception("HTTP $code: $body")
