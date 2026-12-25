package com.kinobox.movie.data.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets

class MovieBoxSignerTest {

    private val signer = MovieBoxSigner()
    private val fixedTs = 1700000000123L

    @Test
    fun canonicalQuery_matchesPython() {
        val actual = signer.canonicalQuery("z=last&a=first&m=mid%20val&empty=")
        assertEquals("a=first&empty=&m=mid+val&z=last", actual)
    }

    @Test
    fun signGet_matchesPythonHmacMd5() {
        val sig = signer.sign(
            method = "GET",
            path = "/wefeed-mobile-bff/subject-api/play-info",
            query = "se=1&subjectId=12345&ep=4",
            headers = mapOf("accept" to "application/json, text/plain, */*"),
            body = null,
            timestampMs = fixedTs
        )
        assertEquals("1700000000123|2|TyZpRweUko7/a7EOTVcCVQ==", sig)
    }

    @Test
    fun signPostJson_matchesPythonHmacMd5() {
        val body = """{"page":1,"perPage":20,"keyword":"inception"}""".toByteArray(StandardCharsets.UTF_8)
        val sig = signer.sign(
            method = "POST",
            path = "/wefeed-mobile-bff/subject-api/search/v2",
            query = "",
            headers = mapOf(
                "accept" to "application/json, text/plain, */*",
                "content-type" to "application/json"
            ),
            body = body,
            timestampMs = fixedTs
        )
        assertEquals("1700000000123|2|QHVsZ3plvYLD1bgxIYFBvg==", sig)
    }

    @Test
    fun signLargeBody_truncatesAt102400Bytes_matchesPython() {
        val bigBody = ByteArray(150_000) { 'A'.code.toByte() }
        val sig = signer.sign(
            method = "POST",
            path = "/wefeed-mobile-bff/upload",
            query = "",
            headers = mapOf("content-type" to "application/octet-stream"),
            body = bigBody,
            timestampMs = fixedTs
        )
        assertEquals("1700000000123|2|D4Hv1FsQFRnd2NUJQm5S5A==", sig)
    }

    @Test
    fun generateClientToken_matchesPython() {
        val token = MovieBoxSigner.generateClientToken(fixedTs)
        assertEquals("1700000000123,8bb2b37cedae787f581503a05e847ec5", token)
    }

    @Test
    fun generateClientInfo_matchesPython() {
        val info = MovieBoxSigner.generateClientInfo("deadbeef1234")
        val expected = """{"package_name":"com.community.oneroom","version_name":"4.0.05.1217.03","version_code":50020142,"os":"android","os_version":"14","device_id":"deadbeef1234","install_store":"google_play","brand":"Google","model":"Pixel 8 Pro","system_language":"en","net":"WIFI","region":"US","timezone":"America/New_York","sp_code":"0"}"""
        assertEquals(expected, info)
    }

    @Test
    fun encodeSubjectIdToDetailPath_matchesLiveLittleEndianBase62() {
        assertEquals("video-e1BOR6f19C7", MovieBoxApi.encodeSubjectIdToDetailPath("6391474290696802080"))
        assertEquals("video-scvPmbJTca1", MovieBoxApi.encodeSubjectIdToDetailPath("977486567826752424"))
        assertEquals("video-MqZKEJMxTN7", MovieBoxApi.encodeSubjectIdToDetailPath("6550540489174007904"))
        assertEquals("video-ksfGzr62U31", MovieBoxApi.encodeSubjectIdToDetailPath("892145080713338392"))
        assertEquals("video-gSTz8SqQH14", MovieBoxApi.encodeSubjectIdToDetailPath("3380307824923362856"))
        assertEquals("video-0MuKFeTW5R", MovieBoxApi.encodeSubjectIdToDetailPath("718764678582780728"))
        assertEquals("", MovieBoxApi.encodeSubjectIdToDetailPath(""))
        assertEquals("", MovieBoxApi.encodeSubjectIdToDetailPath("not-a-number"))
    }

    @Test
    fun decoyChecks_rejectUpdateClipAndAcceptRealStream() {
        assertTrue(MovieBoxApi.isDecoyUrl("https://macdn.aoneroom.com/other/2026/10/10/80da52722ee7de7a4303290af6783424.mp4"))
        assertTrue(MovieBoxApi.isShortDecoyClip("https://cdn.aoneroom.com/update.mp4", 23, 824720L))
        // Spoofed duration=4374 on /resource with decoy byte size 824720 must still be rejected
        assertTrue(MovieBoxApi.isShortDecoyClip("https://unknown-cdn.example.com/clip.mp4", 4374, 824720L))
        // Unknown CDN short 23s clip with 0 reported size must still be rejected
        assertTrue(MovieBoxApi.isShortDecoyClip("https://unknown-cdn.example.com/clip.mp4", 23, 0L))
        // Scraper HTML / dead non-CDN links in resourceDetectors must be rejected
        assertFalse(MovieBoxApi.isValidMediaUrl("https://www.fzmovies.cms/movie-Scene_hi_1080P.html/season-0/episode-0"))
        assertFalse(MovieBoxApi.isValidMediaUrl("https://new.pikahd.co/9659aae7/Movie.mkv"))
        // Real hakunaymatata CDN streams (even with /vegamovies/ path folder) must be accepted
        assertTrue(MovieBoxApi.isValidMediaUrl("https://bcdnxw5.hakunaymatata.com/vegamovies/eef25f4de036ee6a.mp4?sign=abc"))
        assertFalse(MovieBoxApi.isDecoyUrl("https://bcdnxw5.hakunaymatata.com/resource/c69f69fb.mp4?sign=abc"))
        assertFalse(MovieBoxApi.isShortDecoyClip("https://bcdnxw5.hakunaymatata.com/resource/c69f69fb.mp4", 1465, 324115465L))
    }
}
