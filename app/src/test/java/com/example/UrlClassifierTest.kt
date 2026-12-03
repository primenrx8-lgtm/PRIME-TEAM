package com.example

import com.example.data.local.VideoPlatform
import com.example.domain.InvalidUrlReason
import com.example.domain.UrlClassifier
import com.example.domain.UrlValidationResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlClassifierTest {

    @Test
    fun detectsYouTubeUrls() {
        val watch = UrlClassifier.classify("https://www.youtube.com/watch?v=aqz-KE-bpKQ")
        assertTrue(watch is UrlValidationResult.Valid)
        assertEquals(VideoPlatform.YOUTUBE, (watch as UrlValidationResult.Valid).platform)

        val shorts = UrlClassifier.classify("https://youtube.com/shorts/abc123")
        assertTrue(shorts is UrlValidationResult.Valid)
        assertEquals(VideoPlatform.YOUTUBE, (shorts as UrlValidationResult.Valid).platform)
        assertEquals("YouTube Shorts", shorts.subLabel)
    }

    @Test
    fun detectsTikTokAndFacebookUrls() {
        val tiktok = UrlClassifier.classify("https://www.tiktok.com/@creator/video/6718335390845095173")
        assertTrue(tiktok is UrlValidationResult.Valid)
        assertEquals(VideoPlatform.TIKTOK, (tiktok as UrlValidationResult.Valid).platform)

        val fb = UrlClassifier.classify("https://fb.watch/xyz123/")
        assertTrue(fb is UrlValidationResult.Valid)
        assertEquals(VideoPlatform.FACEBOOK, (fb as UrlValidationResult.Valid).platform)
    }

    @Test
    fun detectsDirectMp4Media() {
        val direct = UrlClassifier.classify("https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerBlazes.mp4")
        assertTrue(direct is UrlValidationResult.Valid)
        assertEquals(VideoPlatform.DIRECT_MEDIA, (direct as UrlValidationResult.Valid).platform)
    }

    @Test
    fun rejectsEmptyInsecureAndMalformedUrls() {
        val empty = UrlClassifier.classify("   ")
        assertEquals(UrlValidationResult.Invalid(InvalidUrlReason.EMPTY), empty)

        val http = UrlClassifier.classify("http://example.com/video.mp4")
        assertEquals(UrlValidationResult.Invalid(InvalidUrlReason.INSECURE_HTTP), http)

        val malformed = UrlClassifier.classify("not a valid url")
        assertEquals(UrlValidationResult.Invalid(InvalidUrlReason.MALFORMED), malformed)
    }
}
