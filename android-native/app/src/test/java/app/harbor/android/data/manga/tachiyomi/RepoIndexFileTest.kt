package app.harbor.android.data.manga.tachiyomi

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

class RepoIndexFileTest {
    private fun varint(out: ByteArrayOutputStream, value: Long) {
        var v = value
        while (v and 0x7fL.inv() != 0L) { out.write((v and 0x7f or 0x80).toInt()); v = v ushr 7 }
        out.write(v.toInt())
    }
    private fun number(field: Int, value: Long) = ByteArrayOutputStream().also { varint(it, field * 8L); varint(it, value) }.toByteArray()
    private fun bytes(field: Int, value: ByteArray) = ByteArrayOutputStream().also { varint(it, field * 8L + 2); varint(it, value.size.toLong()); it.write(value) }.toByteArray()
    private fun text(field: Int, value: String) = bytes(field, value.toByteArray())

    private val store = run {
        val resources = text(1, "https://x.test/a/tachiyomi-ar.site-v1.6.2.apk") + text(2, "https://x.test/icon.png") + text(3, "https://x.test/a.jar")
        val source = number(1, 9124545289113350724) + text(2, "Site") + text(3, "ar") + text(4, "https://site.test")
        val extension = text(1, "Site") + text(2, "eu.kanade.tachiyomi.extension.ar.site") + bytes(3, resources) + text(4, "1.6") +
            number(5, 106002) + text(6, "1.6.2") + number(7, 3) + bytes(8, source)
        text(1, "Store") + text(2, "ST") + text(3, "ab12") + bytes(4, text(1, "https://x.test")) + bytes(101, bytes(1, extension))
    }

    private fun check(index: RepoIndexFile.Index) {
        assertEquals("Store", index.name)
        assertEquals("ab12", index.signingKey)
        val e = index.extensions.single()
        assertEquals("eu.kanade.tachiyomi.extension.ar.site", e.pkg)
        assertEquals("ar", e.lang)
        assertEquals(106002L, e.code)
        assertEquals("1.6.2", e.version)
        assertEquals(1, e.nsfw)
        assertEquals("https://x.test/a/tachiyomi-ar.site-v1.6.2.apk", e.apkUrl)
        assertEquals("tachiyomi-ar.site-v1.6.2.apk", e.apk)
        assertEquals("9124545289113350724", e.sources.single().id)
        assertEquals("https://site.test", e.sources.single().baseUrl)
    }

    @Test fun `plain`() = check(RepoIndexFile.read(store))

    @Test fun `gzipped`() = check(RepoIndexFile.read(ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(store) } }.toByteArray()))
}
