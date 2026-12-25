package app.harbor.android.data

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DownloadPolicyTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun fileNameUsesSafeBoundedTitleAndUniqueId() {
        val url = checkNotNull(DownloadPolicy.url("https://example.test/weird.%2Fmkv?name=wrong.mp4"))
        val first = DownloadPolicy.filename("../A\u0000 B\\/:*?\"<>|\u202E" + "猫".repeat(300), url, -1)
        val second = DownloadPolicy.filename("../A\u0000 B\\/:*?\"<>|\u202E" + "猫".repeat(300), url, -2)
        assertNotEquals(first, second)
        assertTrue(first.endsWith(".mkv"))
        assertTrue(first.toByteArray().size < 255)
        assertFalse(first.any { it in "/\\:*?\"<>|\u0000\u202E" })
        assertFalse(first.startsWith('.'))
        assertTrue(DownloadPolicy.filename("...", url, -1).startsWith("Video-"))
    }

    @Test fun onlyDirectChildrenCanBeOpened() {
        val dir = temporary.newFolder("videos")
        assertNotNull(DownloadPolicy.child(dir, dir.resolve("video.mkv").path))
        assertNull(DownloadPolicy.child(dir, dir.resolve("../elsewhere.mkv").path))
        assertNull(DownloadPolicy.child(dir, dir.resolve("subfolder/video.mkv").path))
        assertNull(DownloadPolicy.child(dir, dir.resolve("..").path))
        assertNull(DownloadPolicy.child(dir, "video.mkv"))
    }

    @Test fun publicCleartextAndUnsafeRedirectsAreRejected() {
        val secure = checkNotNull(DownloadPolicy.url("https://example.test/start"))
        val local = checkNotNull(DownloadPolicy.url("http://192.168.0.55:8080/start"))
        assertNull(DownloadPolicy.url("http://example.test/video.mkv"))
        assertNull(DownloadPolicy.url("http://192.168.0.55:8080/video.mkv", secure))
        assertNull(DownloadPolicy.url("http://192.168.0.55:8081/video.mkv", local))
        assertNull(DownloadPolicy.url("file:///video.mkv", secure))
        assertNull(DownloadPolicy.url("https://user:password@example.test/video.mkv"))
        assertNull(DownloadPolicy.url("https://example.test/video.%6d3u8?name=video.mp4"))
        assertNotNull(DownloadPolicy.url("https://cdn.example.test/video.mkv", secure))
        assertNotNull(DownloadPolicy.url("http://192.168.0.55:8080/video.mkv", local))
        assertNotNull(DownloadPolicy.url("https://example.test/video.mkv", local))
    }

    @Test fun headersStayWithSecureOriginAndCannotOverrideRange() {
        val origin = checkNotNull(DownloadPolicy.url("https://example.test/start"))
        val mirror = checkNotNull(DownloadPolicy.url("https://cdn.example.test/video"))
        val local = checkNotNull(DownloadPolicy.url("http://localhost/video"))
        val home = checkNotNull(DownloadPolicy.url("http://192.168.1.20:8096/video"))
        val plain = "http://example.test/video".toHttpUrl()
        val headers = mapOf("Authorization" to "token", "Referer" to "https://example.test", "rAnGe" to "bytes=0-1", "Accept" to "*/*")
        assertEquals(headers - "rAnGe", DownloadPolicy.headers(origin, origin, headers))
        assertTrue(DownloadPolicy.headers(origin, mirror, headers).isEmpty())
        // A home media server needs its token over plain http. A site on the internet is refused, and would get none.
        assertNull(DownloadPolicy.url(plain.toString()))
        assertEquals(headers - "rAnGe", DownloadPolicy.headers(local, local, headers))
        assertEquals(headers - "rAnGe", DownloadPolicy.headers(home, home, headers))
        assertTrue(DownloadPolicy.headers(home, plain, headers).isEmpty())
        assertEquals(mapOf("Accept" to "*/*"), DownloadPolicy.headers(plain, plain, headers))
    }

    @Test fun resumeRequiresTheSameResourceAndAStrongValidator() {
        val strong = DownloadPolicy.validator("\"abcdef\"", null, null)
        val weak = DownloadPolicy.validator("W/\"abcdef\"", null, null)
        val record = DownloadCheckpoint("original", strong, 100)
        assertEquals("\"abcdef\"", strong)
        assertNull(weak)
        assertEquals(48L, DownloadPolicy.resumeOffset(record, "original", 48))
        assertEquals(0L, DownloadPolicy.resumeOffset(record, "replacement", 48))
        assertEquals(0L, DownloadPolicy.resumeOffset(record, "original", 100))
        assertEquals(0L, DownloadPolicy.resumeOffset(record.copy(validator = weak), "original", 48))
    }

    @Test fun lastModifiedNeedsEnoughDistanceFromDateToResume() {
        val modified = "Wed, 21 Oct 2015 07:28:00 GMT"
        assertEquals(modified, DownloadPolicy.validator(null, modified, "Wed, 21 Oct 2015 07:29:00 GMT"))
        assertNull(DownloadPolicy.validator(null, modified, "Wed, 21 Oct 2015 07:28:59 GMT"))
        assertNull(DownloadPolicy.validator(null, modified, "invalid"))
    }

    @Test fun resumedRangesMustAgreeWithTheCheckpointAndBodyLength() {
        assertEquals(DownloadPolicy.Segment(50, 74, 100), DownloadPolicy.segment("bytes 50-74/100", 50, 100, 25))
        assertNull(DownloadPolicy.segment("bytes 49-74/100", 50, 100, 26))
        assertNull(DownloadPolicy.segment("bytes 50-99/101", 50, 100, 50))
        assertNull(DownloadPolicy.segment("bytes 50-100/100", 50, 100, 51))
        assertNull(DownloadPolicy.segment("bytes 50-99/100", 50, 100, 48))
        assertNull(DownloadPolicy.segment("bytes 50-99/*", 50, 100, 50))
        assertNull(DownloadPolicy.segment("bytes 50-99/999999999999999999999", 50, 100, 50))
    }

    @Test fun completionRejectsTruncatedOversizeAndUnframedBodies() {
        assertTrue(DownloadPolicy.complete(100, 100, true))
        assertTrue(DownloadPolicy.complete(100, -1, true))
        assertFalse(DownloadPolicy.complete(99, 100, true))
        assertFalse(DownloadPolicy.complete(101, 100, true))
        assertFalse(DownloadPolicy.complete(100, -1, false))
        assertFalse(DownloadPolicy.complete(0, -1, true))
        assertFalse(DownloadPolicy.complete(DownloadPolicy.MAX_BYTES + 1, -1, true))
    }

    @Test fun playlistAndErrorContentTypesAreRejected() {
        assertTrue(DownloadPolicy.mediaType("video/mp4"))
        assertTrue(DownloadPolicy.mediaType("application/octet-stream"))
        assertFalse(DownloadPolicy.mediaType("application/vnd.apple.mpegurl"))
        assertFalse(DownloadPolicy.mediaType("application/dash+xml"))
        assertFalse(DownloadPolicy.mediaType("Text/HTML; charset=UTF-8"))
        assertFalse(DownloadPolicy.mediaType("application/json"))
    }
}
