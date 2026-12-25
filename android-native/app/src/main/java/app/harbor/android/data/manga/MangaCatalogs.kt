package app.harbor.android.data.manga

import android.content.Context
import app.harbor.android.data.extensions.StoreCatalog
import app.harbor.android.data.manga.tachiyomi.TachiyomiLoader
import app.harbor.android.data.manga.tachiyomi.TachiyomiRepoManager
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.serialization.builtins.ListSerializer

/** The stores of Harbor plugins and Mangayomi sources, and the updates waiting in every kind of manga store. */
object MangaCatalogs {
    const val HOUR = 60 * 60_000L

    val harbor = StoreCatalog("manga_plugins/plugin_stores.json", HarborPluginRepo.serializer()) { MangaPluginStore.fetchPluginRepo(it) }
    val mangayomi = StoreCatalog("manga_plugins/mangayomi_stores.json", ListSerializer(MangayomiIndexEntry.serializer())) { MangaPluginStore.fetchMangayomiIndex(it) }

    fun init(context: Context) {
        harbor.init(context)
        mangayomi.init(context)
    }

    /** Once a day, as the manga page opens: what's new in the stores of what you have installed. */
    suspend fun lookForUpdates() = coroutineScope {
        async { if (TachiyomiLoader.installed.value.isNotEmpty()) TachiyomiRepoManager.refreshIfOld(24 * HOUR) }
        async { if (MangaPluginStore.plugins.value.isNotEmpty()) harbor.refresh(MangaPluginStore.pluginRepos.value, 24 * HOUR) }
        async { if (MangaPluginStore.mangayomiSources.value.isNotEmpty()) mangayomi.refresh(MangaPluginStore.mangayomiRepos.value, 24 * HOUR) }
        Unit
    }

    /** How many installed extensions of each kind have a newer version: Mihon's, Harbor's, Mangayomi's. */
    val updates: Flow<List<Int>> = combine(
        combine(TachiyomiLoader.installed, TachiyomiRepoManager.available) { have, offered ->
            val codes = offered.associate { it.ext.pkg to it.ext.code }
            have.count { (codes[it.pkgName] ?: 0) > it.versionCode }
        },
        combine(MangaPluginStore.plugins, harbor.stores) { have, stores ->
            val offered = newestById(stores.values.flatMap { it.plugins }, { it.id }, { it.version }).associate { it.id to it.version }
            have.count { p -> offered[p.id]?.let { isNewerVersion(it, p.version) } == true }
        },
        combine(MangaPluginStore.mangayomiSources, mangayomi.stores) { have, stores ->
            val offered = newestById(stores.values.flatten(), { it.id }, { it.version }).associate { it.id to it.version }
            have.count { s -> offered[s.id]?.let { isNewerVersion(it, s.version) } == true }
        },
    ) { mihon, plugins, mangayomi -> listOf(mihon, plugins, mangayomi) }
}

/** Is version [a] newer than [b] ("1.4.10" > "1.4.9")? */
internal fun isNewerVersion(a: String, b: String): Boolean {
    fun parts(v: String): Pair<List<Int>, String?> {
        val clean = v.trim().removePrefix("v").removePrefix("V").substringBefore('+')
        val pre = clean.substringAfter('-', "").ifEmpty { null }
        return clean.substringBefore('-').split('.', '_').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 } to pre
    }
    val (x, xPre) = parts(a)
    val (y, yPre) = parts(b)
    for (i in 0 until maxOf(x.size, y.size)) {
        val c = x.getOrElse(i) { 0 }.compareTo(y.getOrElse(i) { 0 })
        if (c != 0) return c > 0
    }
    // Same numbers: a release is newer than its beta, never the other way.
    return xPre == null && yPre != null
}

/** One entry per extension across stores, the newest version kept (two stores listing it crashed the list). */
internal fun <T> newestById(items: List<T>, id: (T) -> String, version: (T) -> String): List<T> =
    items.groupBy(id).values.map { same -> same.reduce { best, next -> if (isNewerVersion(version(next), version(best))) next else best } }
