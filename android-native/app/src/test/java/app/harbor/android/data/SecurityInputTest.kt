package app.harbor.android.data

import java.io.IOException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SecurityInputTest {
    @Test fun setupCodePreservesDisplayAliasesAndValidatesAlphabet() {
        assertEquals("0112ABCD3EFG", PhoneSetupProtocol.normalize("Oil2 abcd-3efg"))
        assertTrue(PhoneSetupProtocol.validCode(PhoneSetupProtocol.normalize("Oil2 abcd-3efg")))
        assertFalse(PhoneSetupProtocol.validCode("U112ABCD3EFG"))
        assertTrue(PhoneSetupProtocol.validCode(PhoneSetupProtocol.mintCode()))
    }

    @Test fun pairingTargetsAreCanonicalPrivateIpv4Addresses() {
        listOf("10.20.30.40", "172.16.1.1", "172.31.0.1", "192.168.0.1").forEach {
            assertTrue(it, PhoneSetupProtocol.isPrivateAddress(it))
        }
        listOf("172.32.0.1", "192.168.001.2", "192.168.1", "192.168.1.256", "127.0.0.1", "::1",
            "8.8.8.8", "192.168.1.2:11471", "192.168.1.2/", "192.168.1.2@example.com").forEach {
            assertFalse(it, PhoneSetupProtocol.isPrivateAddress(it))
        }
    }

    @Test fun aStrangersWrongCodesLockOnlyTheirOwnDevice() {
        val attempts = PhoneSetupAttempts(100)
        repeat(8) { attempts.recordFailure("192.168.1.66", it.toLong()) }
        assertFalse(attempts.canAttempt("192.168.1.66", 50))
        assertTrue(attempts.addressLockedOut("192.168.1.66"))
        // The phone being set up can still pair.
        assertTrue(attempts.canAttempt("192.168.1.20", 50))
        assertFalse(attempts.lockedOut)
        assertTrue(attempts.claim(50))
    }

    @Test fun wrongCodesArePacedAndTheSessionExpires() {
        val attempts = PhoneSetupAttempts(100_000)
        attempts.recordFailure("a", 10)
        assertEquals(10 + PhoneSetupAttempts.PACE_MS, attempts.nextCheckAt)
        assertTrue(attempts.canAttempt(99_999))
        assertFalse(attempts.canAttempt(100_000))
    }

    @Test fun aGlobalCapStillEndsAFloodFromManyAddresses() {
        val attempts = PhoneSetupAttempts(Long.MAX_VALUE)
        repeat(PhoneSetupAttempts.GLOBAL) { attempts.recordFailure("10.0.0.${it % 250}", it.toLong()) }
        assertTrue(attempts.lockedOut)
        assertFalse(attempts.claim(1))
    }

    @Test fun setupCanBeClaimedOnlyOnce() {
        val attempts = PhoneSetupAttempts(100)
        assertTrue(attempts.claim(99))
        assertFalse(attempts.canAttempt(99))
        assertFalse(attempts.claim(99))
    }

    @Test fun setupEnvelopeUsesFreshSaltAndNonceAndChecksAuthentication() {
        val code = "0123ABCD4567"
        val plain = "backup".toByteArray()
        val first = PhoneSetupProtocol.seal(plain, code)
        val second = PhoneSetupProtocol.seal(plain, code)
        assertNotEquals(first["s"], second["s"])
        assertNotEquals(first["i"], second["i"])
        val envelope = PhoneSetupProtocol.Envelope.parse(first)
        assertEquals("backup", envelope.open(code))
        assertThrows(javax.crypto.AEADBadTagException::class.java) { envelope.open("0123ABCD4568") }
        val changed = JsonObject(first + ("d" to second.getValue("d")))
        assertThrows(javax.crypto.AEADBadTagException::class.java) { PhoneSetupProtocol.Envelope.parse(changed).open(code) }
        assertThrows(IllegalArgumentException::class.java) {
            PhoneSetupProtocol.Envelope.parse(JsonObject(first + ("v" to JsonPrimitive(2))))
        }
        assertThrows(IllegalArgumentException::class.java) {
            PhoneSetupProtocol.Envelope.parse(JsonObject(first + ("i" to JsonPrimitive("AAAA"))))
        }
    }

    @Test fun boundedReadsCountBytesAndRequireEof() {
        assertEquals("abc", "abc".byteInputStream().readBoundedText(3, "too large"))
        assertThrows(IOException::class.java) { "abcd".byteInputStream().readBoundedText(3, "too large") }
        assertThrows(IOException::class.java) { "\u00e9".byteInputStream().readBoundedText(1, "too large") }
    }

    @Test fun jsonLimitsIgnoreQuotedPunctuationAndRejectExcessDepthOrEntries() {
        requireJsonLimits("""{"text":"a \" [,] {things}"}""", maxDepth = 1, maxSeparators = 1)
        assertThrows(IllegalArgumentException::class.java) { requireJsonLimits("[[[]]]", maxDepth = 2) }
        assertThrows(IllegalArgumentException::class.java) { requireJsonLimits("[1,2,3]", maxSeparators = 1) }
    }

    @Test fun backupAvatarNamesCannotSelectAnotherPath() {
        assertTrue(isBackupAvatarName("main.jpg"))
        assertFalse(isBackupAvatarName(".."))
        assertFalse(isBackupAvatarName("../prefs"))
        assertFalse(isBackupAvatarName("..\\prefs"))
        assertEquals("svg", backupAvatarExtension("svg+xml"))
        assertNull(backupAvatarExtension("jpeg/../../prefs"))
    }

    @Test fun backupPreferencesCannotOverrideStoredTypes() {
        assertNull(nativeBackupPreferenceType("setupStep"))
        assertEquals("b", nativeBackupPreferenceType("autoPlay"))
        assertEquals("b", nativeBackupPreferenceType("autoPlay@profile"))
        assertEquals("s", nativeBackupPreferenceType("authKey"))
        assertEquals("s", nativeBackupPreferenceType("settings@profile"))
    }

    @Test fun desktopBackupCannotRedirectAnExistingPosterKey() {
        assertFalse(PosterService.canRestoreCustomUrl("https://other.example", "https://current.example", retainsKey = true))
        assertTrue(PosterService.canRestoreCustomUrl("https://current.example/", "https://current.example", retainsKey = true))
        assertTrue(PosterService.canRestoreCustomUrl("https://api.ratingposterdb.com", null, retainsKey = true))
        assertTrue(PosterService.canRestoreCustomUrl("https://other.example/{imdbId}.jpg", null, retainsKey = true))
        assertTrue(PosterService.canRestoreCustomUrl("https://other.example", null, retainsKey = false))
    }

    @Test fun updateAssetMustMatchTheHarborRelease() {
        val tag = "android-v1.2.3"
        val filename = "Harbor_1.2.3_android-armv7.apk"
        val official = "https://github.com/9vsv6/Harbor/releases/download/$tag/$filename"
        assertTrue(isHarborReleaseAsset(official, tag, filename))
        assertFalse(isHarborReleaseAsset(official.replace("https:", "http:"), tag, filename))
        assertFalse(isHarborReleaseAsset(official.replace("github.com", "github.com.example.org"), tag, filename))
        assertFalse(isHarborReleaseAsset(official + "?redirect=true", tag, filename))
        assertFalse(isHarborReleaseAsset(official, "android-v1.2.2", filename))
    }

    @Test fun browserLinksUseOnlyHttpAndHttpsWithoutCredentials() {
        assertEquals("http://192.168.1.2/configure", addonBrowserUrl("http://192.168.1.2/configure"))
        assertEquals("https://example.com/", addonBrowserUrl("https://example.com"))
        assertNull(addonBrowserUrl("file:///data/private"))
        assertNull(addonBrowserUrl("intent://configure"))
        assertNull(addonBrowserUrl("https://name:key@example.com/configure"))
    }

    @Test fun crashStackKeepsFramesAndTypesWithoutMessages() {
        val error = IllegalStateException("token=secret", IOException("https://private.example"))
        val report = crashStack(error)
        assertTrue(report.contains("IllegalStateException"))
        assertTrue(report.contains("IOException"))
        assertTrue(report.contains("SecurityInputTest"))
        assertFalse(report.contains("secret"))
        assertFalse(report.contains("private.example"))
    }
}
