@file:OptIn(ExperimentalSerializationApi::class)

package app.harbor.android.data.manga.tachiyomi

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromByteArray
import kotlinx.serialization.protobuf.ProtoBuf
import kotlinx.serialization.protobuf.ProtoNumber
import java.io.IOException
import java.util.zip.GZIPInputStream

/** Mihon's index.pb: what index.json holds, as (most often gzipped) protobuf. */
internal object RepoIndexFile {
    class Index(val name: String?, val signingKey: String?, val extensions: List<TachiyomiRepoExtension>)

    private const val NSFW = 3
    private const val LIMIT = 64 * 1024 * 1024

    fun read(bytes: ByteArray): Index {
        val zipped = bytes.size > 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()
        val store = ProtoBuf.decodeFromByteArray<Store>(if (zipped) unzip(bytes) else bytes)
        return Index(store.name.ifBlank { null }, store.signingKey.ifBlank { null }, store.list.extensions.mapNotNull { e ->
            if (e.pkg.isBlank() || e.resources.apkUrl.isBlank()) return@mapNotNull null
            val sources = e.sources.map { TachiyomiRepoSourceEntry(it.name, it.language, it.id.toString(), it.homeUrl) }
            TachiyomiRepoExtension(
                name = e.name.ifBlank { e.pkg }, pkg = e.pkg, apk = e.resources.apkUrl.substringAfterLast('/'),
                lang = TachiyomiRepoManager.languageOf(e.pkg, sources), code = e.versionCode, version = e.versionName,
                nsfw = if (e.contentWarning == NSFW) 1 else 0, sources = sources,
                apkUrl = e.resources.apkUrl, iconUrl = e.resources.iconUrl.ifBlank { null },
            )
        })
    }

    private fun unzip(bytes: ByteArray): ByteArray = GZIPInputStream(bytes.inputStream()).use { input ->
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            if (out.size() > LIMIT) throw IOException("Response is too large")
        }
        out.toByteArray()
    }

    @Serializable
    private class Store(
        @ProtoNumber(1) val name: String = "",
        @ProtoNumber(3) val signingKey: String = "",
        @ProtoNumber(101) val list: ExtensionList = ExtensionList(),
    )

    @Serializable
    private class ExtensionList(@ProtoNumber(1) val extensions: List<Extension> = emptyList())

    @Serializable
    private class Extension(
        @ProtoNumber(1) val name: String = "",
        @ProtoNumber(2) val pkg: String = "",
        @ProtoNumber(3) val resources: Resources = Resources(),
        @ProtoNumber(5) val versionCode: Long = 0,
        @ProtoNumber(6) val versionName: String = "1.0",
        @ProtoNumber(7) val contentWarning: Int = 0,
        @ProtoNumber(8) val sources: List<Source> = emptyList(),
    )

    @Serializable
    private class Resources(@ProtoNumber(1) val apkUrl: String = "", @ProtoNumber(2) val iconUrl: String = "")

    @Serializable
    private class Source(
        @ProtoNumber(1) val id: Long = 0,
        @ProtoNumber(2) val name: String = "",
        @ProtoNumber(3) val language: String = "",
        @ProtoNumber(4) val homeUrl: String = "",
    )
}
