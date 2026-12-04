package com.kinobox.movie.data.api

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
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

    @Volatile
    var userToken: String? = null
        private set

    @Volatile
    var userId: String? = null
        private set

    private fun bootstrapSession() {
        try {
            val body = JSONObject().put("deviceModel", "Pixel 8 Pro")
            val resp = executeRequest(
                method = "POST",
                path = "/wefeed-mobile-bff/user-api/visitor-login",
                jsonBody = body,
                skipBootstrap = true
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
            executeRequest(
                method = "GET",
                path = "/wefeed-mobile-bff/subject-api/search-suggest",
                params = mapOf("q" to "a"),
                skipBootstrap = true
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
        userToken?.let { token ->
            headers.remove("x-client-token")
            headers.remove("token")
            headers["Authorization"] = "Bearer $token"
        }
        return headers
    }

    private fun executeRequest(
        method: String,
        path: String,
        params: Map<String, Any> = emptyMap(),
        jsonBody: JSONObject? = null,
        skipBootstrap: Boolean = false
    ): JSONObject {
        if (!skipBootstrap && userToken == null &&
            path != "/wefeed-mobile-bff/subject-api/search-suggest" &&
            path != "/wefeed-mobile-bff/user-api/visitor-login"
        ) {
            bootstrapSession()
        }

        val reqHeaders = buildDefaultHeaders()
        val bodyBytes = jsonBody?.toString()?.toByteArray(StandardCharsets.UTF_8)
        if (bodyBytes != null) {
            reqHeaders["content-type"] = "application/json"
            reqHeaders["content-length"] = bodyBytes.size.toString()
        }

        val queryStr = if (params.isEmpty()) {
            ""
        } else {
            params.entries.joinToString("&") { (k, v) ->
                "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v.toString(), "UTF-8")}"
            }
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

        val reqBody = bodyBytes?.toRequestBody("application/json; charset=utf-8".toMediaType())
        when (method.uppercase()) {
            "POST" -> requestBuilder.post(reqBody ?: ByteArray(0).toRequestBody(null))
            "GET" -> requestBuilder.get()
            else -> requestBuilder.method(method.uppercase(), reqBody)
        }

        client.newCall(requestBuilder.build()).execute().use { resp ->
            resp.header("x-user")?.let { xUser ->
                runCatching {
                    val obj = JSONObject(xUser)
                    obj.optString("token").takeIf { it.isNotEmpty() }?.let { userToken = it }
                    obj.optString("userId").takeIf { it.isNotEmpty() }?.let { userId = it }
                }
            }
            val raw = resp.body?.string().orEmpty()
            return if (raw.isBlank()) JSONObject() else JSONObject(raw)
        }
    }

    suspend fun getHomeTab(tabId: Int = 1, version: String = "0"): HomeFeed = withContext(Dispatchers.IO) {
        val json = executeRequest(
            method = "GET",
            path = "/wefeed-mobile-bff/tab-operating",
            params = mapOf("tabId" to tabId, "version" to version)
        )
        parseHomeFeed(json)
    }

    suspend fun search(
        keyword: String,
        page: Int = 1,
        perPage: Int = 20,
        subjectType: Int? = null
    ): List<SubjectItem> = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("page", page)
            .put("perPage", perPage)
            .put("keyword", keyword)
        if (subjectType != null) {
            body.put("subjectType", subjectType)
        }
        val json = executeRequest(
            method = "POST",
            path = "/wefeed-mobile-bff/subject-api/search/v2",
            jsonBody = body
        )
        parseSearchResults(json)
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
        parseSeasonInfo(json)
    }

    suspend fun getPlayInfo(subjectId: String, season: Int = 1, episode: Int = 1): PlayInfoResult =
        withContext(Dispatchers.IO) {
            val json = executeRequest(
                method = "GET",
                path = "/wefeed-mobile-bff/subject-api/play-info",
                params = mapOf("subjectId" to subjectId, "se" to season, "ep" to episode)
            )
            parsePlayInfo(json)
        }

    suspend fun getDownloadResources(
        subjectId: String,
        season: Int = 1,
        epFrom: Int = 1,
        epTo: Int = 10,
        resolution: Int = 0
    ): List<DownloadResource> = withContext(Dispatchers.IO) {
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
        parseDownloadResources(json, season)
    }

    private fun parseHomeFeed(root: JSONObject): HomeFeed {
        val data = root.optJSONObject("data") ?: root
        val sections = mutableListOf<HomeSection>()
        var hero: SubjectItem? = null

        val operatingList = data.optJSONArray("operatingList") ?: JSONArray()
        for (i in 0 until operatingList.length()) {
            val op = operatingList.optJSONObject(i) ?: continue
            val sectionTitle = op.optString("title").ifBlank { "Featured" }
            val items = mutableListOf<SubjectItem>()

            val banner = op.optJSONObject("banner")
            if (banner != null) {
                val bannerItems = banner.optJSONArray("items") ?: JSONArray()
                for (j in 0 until bannerItems.length()) {
                    val b = bannerItems.optJSONObject(j) ?: continue
                    val subjectObj = b.optJSONObject("subject") ?: b
                    parseSubject(subjectObj)?.let { item ->
                        if (hero == null) hero = item
                        items.add(item)
                    }
                }
            }

            val subjects = op.optJSONArray("subjects") ?: JSONArray()
            for (j in 0 until subjects.length()) {
                val sObj = subjects.optJSONObject(j) ?: continue
                parseSubject(sObj)?.let { item ->
                    if (hero == null) hero = item
                    items.add(item)
                }
            }

            if (items.isNotEmpty()) {
                sections.add(HomeSection(title = sectionTitle, items = items))
            }
        }
        return HomeFeed(hero = hero, sections = sections)
    }

    private fun parseSearchResults(root: JSONObject): List<SubjectItem> {
        val data = root.optJSONObject("data") ?: root
        val arr = data.optJSONArray("items")
            ?: data.optJSONArray("results")
            ?: data.optJSONArray("subjects")
            ?: JSONArray()
        val out = mutableListOf<SubjectItem>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val subjectObj = obj.optJSONObject("subject") ?: obj
            parseSubject(subjectObj)?.let { out.add(it) }
        }
        return out
    }

    private fun parseSubject(obj: JSONObject): SubjectItem? {
        val id = obj.optString("subjectId").ifBlank { obj.optString("id") }
        val title = obj.optString("title").ifBlank { obj.optString("name") }
        if (id.isBlank() || title.isBlank()) return null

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
        val rating = obj.optString("imdbRatingValue").ifBlank {
            val score = obj.optDouble("score", 0.0)
            if (score > 0.0) String.format("%.1f", score) else ""
        }

        return SubjectItem(
            subjectId = id,
            title = title,
            coverUrl = coverUrl,
            backdropUrl = backdropUrl,
            subjectType = obj.optInt("subjectType", 1),
            releaseYear = year,
            rating = rating,
            genre = obj.optString("genre"),
            description = obj.optString("description"),
            durationMinutes = obj.optInt("duration", 0) / 60
        )
    }

    private fun parseSeasonInfo(root: JSONObject): List<SeasonInfo> {
        val data = root.optJSONObject("data") ?: root
        val seasonsArr = data.optJSONArray("seasons") ?: JSONArray()
        val result = mutableListOf<SeasonInfo>()
        for (i in 0 until seasonsArr.length()) {
            val sObj = seasonsArr.optJSONObject(i) ?: continue
            val seNum = sObj.optInt("se", i + 1)
            val maxEp = sObj.optInt("maxEp", 0)
            val epArr = sObj.optJSONArray("episodes")
            val episodes = mutableListOf<EpisodeItem>()
            if (epArr != null && epArr.length() > 0) {
                for (j in 0 until epArr.length()) {
                    val eObj = epArr.optJSONObject(j) ?: continue
                    val epNum = eObj.optInt("ep", j + 1)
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
            } else {
                for (epNum in 1..maxEp) {
                    episodes.add(EpisodeItem(season = seNum, episode = epNum, title = "Episode $epNum"))
                }
            }
            result.add(SeasonInfo(seasonNumber = seNum, episodeCount = episodes.size, episodes = episodes))
        }
        return result
    }

    private fun parsePlayInfo(root: JSONObject): PlayInfoResult {
        val data = root.optJSONObject("data") ?: root
        val streams = mutableListOf<StreamSource>()
        val streamsArr = data.optJSONArray("streams") ?: JSONArray()
        for (i in 0 until streamsArr.length()) {
            val s = streamsArr.optJSONObject(i) ?: continue
            val url = s.optString("url")
            if (url.isBlank()) continue
            val res = s.optString("resolutions").ifBlank { s.optString("resolution", "720p") }
            val fmt = s.optString("format").ifBlank {
                if (url.contains(".m3u8")) "HLS" else "MP4"
            }
            streams.add(
                StreamSource(
                    url = url,
                    format = fmt,
                    resolution = res,
                    sizeBytes = s.optLong("size", 0L)
                )
            )
        }

        val subs = mutableListOf<SubtitleTrack>()
        val subsArr = data.optJSONArray("subtitles") ?: data.optJSONArray("captions") ?: JSONArray()
        for (i in 0 until subsArr.length()) {
            val sub = subsArr.optJSONObject(i) ?: continue
            val url = sub.optString("url")
            val lang = sub.optString("lanName").ifBlank { sub.optString("language", "English") }
            if (url.isNotBlank()) {
                subs.add(SubtitleTrack(language = lang, url = url))
            }
        }
        return PlayInfoResult(streams = streams, subtitles = subs)
    }

    private fun parseDownloadResources(root: JSONObject, season: Int): List<DownloadResource> {
        val data = root.optJSONObject("data") ?: root
        val list = data.optJSONArray("downloads")
            ?: data.optJSONArray("list")
            ?: data.optJSONArray("resourceList")
            ?: JSONArray()
        val out = mutableListOf<DownloadResource>()
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val url = item.optString("url")
            if (url.isBlank()) continue
            out.add(
                DownloadResource(
                    url = url,
                    resolution = item.optString("resolution", "720p"),
                    sizeBytes = item.optLong("size", 0L),
                    season = item.optInt("se", season),
                    episode = item.optInt("ep", 0)
                )
            )
        }
        return out
    }
}
