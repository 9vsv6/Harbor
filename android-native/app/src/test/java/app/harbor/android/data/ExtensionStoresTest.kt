package app.harbor.android.data

import app.harbor.android.data.manga.tachiyomi.AvailableTachiyomiExtension
import app.harbor.android.data.manga.tachiyomi.ExtensionSigner
import app.harbor.android.data.manga.tachiyomi.TachiyomiRepoExtension
import app.harbor.android.data.manga.tachiyomi.TachiyomiRepoManager.newestOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExtensionStoresTest {
    private fun offer(store: String, code: Long, signer: String?) =
        AvailableTachiyomiExtension(TachiyomiRepoExtension("Manga", "pkg.manga", "m.apk", code = code), store, "$store/m.apk", "", signer)

    private val mine = offer("mine", 70, "key-a")
    private val newer = offer("newer", 71, "key-b")
    private fun pick(installed: String?, vararg offers: AvailableTachiyomiExtension) = newestOf(offers.map { listOf(it) }) { installed }.single().repoBaseUrl

    @Test fun `an installed extension is updated by the store that signed it`() {
        assertEquals("mine", pick("key-a", mine, newer))
        assertEquals("mine", pick("key-a", newer, mine))
        assertEquals("fresh", pick("key-a", mine, newer, offer("fresh", 72, "key-a")))
    }

    @Test fun `without that store, or before it is installed, the newest is offered`() {
        assertEquals("newer", pick("key-c", mine, newer))
        assertEquals("newer", pick(null, mine, newer))
        assertEquals("newer", pick(null, offer("old", 70, null), newer))
    }

    @Test fun `a store's key is read however it is written`() {
        val key = "9add655a78e96c4ec7a53ef89dccb557cb5d767489fac5e785d671a5a75d4da2"
        assertEquals(key, ExtensionSigner.plain(key.uppercase().chunked(2).joinToString(":")))
        assertNull(ExtensionSigner.plain("NOFINGERPRINT"))
    }
}
