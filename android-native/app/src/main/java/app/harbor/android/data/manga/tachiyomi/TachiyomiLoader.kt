// Native Tachiyomi / Mihon extension discovery & ClassLoader bridge.
// Discovers installed extension APKs via PackageManager metadata (tachiyomi.extension.class /
// tachiyomi.extension.factory), verifies lib version, loads sources with PathClassLoader,
// and wraps CatalogueSource instances as Harbor MangaProvider instances.
package app.harbor.android.data.manga.tachiyomi

import android.app.Application
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import app.harbor.android.data.Net
import app.harbor.android.data.manga.MangaChapter
import app.harbor.android.data.manga.MangaPage
import app.harbor.android.data.manga.MangaProvider
import app.harbor.android.data.manga.MangaSummary
import app.harbor.android.data.manga.MangaTag
import dalvik.system.PathClassLoader
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.SourceFactory
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class InstalledTachiyomiExtension(
    val name: String,
    val pkgName: String,
    val versionName: String,
    val versionCode: Long,
    val libVersion: Double,
    val lang: String,
    val isNsfw: Boolean,
    val sources: List<CatalogueSource>,
    val error: String? = null,
)

object TachiyomiLoader {
    private const val TAG = "TachiyomiLoader"
    private const val EXTENSION_FEATURE = "tachiyomi.extension"
    private const val METADATA_SOURCE_CLASS = "tachiyomi.extension.class"
    private const val METADATA_SOURCE_FACTORY = "tachiyomi.extension.factory"
    private const val METADATA_NSFW = "tachiyomi.extension.nsfw"
    private const val LIB_VERSION_MIN = 1.2
    // Mihon 0.20+ extensions are built on tachiyomix 1.6 (suspend API; the host keeps the old Rx path for 1.2–1.5).
    private const val LIB_VERSION_MAX = 1.6
    private const val METADATA_EXTENSION_LIB = "tachiyomix.extensionLib"
    private const val METADATA_CONTENT_WARNING = "tachiyomix.contentWarning"

    private val _installed = MutableStateFlow<List<InstalledTachiyomiExtension>>(emptyList())
    val installed: StateFlow<List<InstalledTachiyomiExtension>> = _installed.asStateFlow()

    private val _providers = MutableStateFlow<List<MangaProvider>>(emptyList())
    val providers: StateFlow<List<MangaProvider>> = _providers.asStateFlow()

    @Volatile
    private var initialized = false

    /** The extensions' HTTP client: a browser's user agent, cookies and the Cloudflare check. */
    @Volatile
    var client: OkHttpClient? = null
        private set

    fun init(app: Application) {
        if (initialized) return
        initialized = true
        val networkHelper = NetworkHelper(app)
        client = networkHelper.client
        // Explicit class keys: the reified addSingleton<T>() reads T from an anonymous subclass's generic
        // signature, which R8 strips in release builds, so every binding landed under Object and
        // extensions failed with "no binding registered for class android.app.Application".
        Injekt.addSingleton(ExplicitType(Application::class.java), app)
        Injekt.addSingleton(ExplicitType(Context::class.java), app)
        Injekt.addSingleton(ExplicitType(NetworkHelper::class.java), networkHelper)
        Injekt.addSingleton(ExplicitType(OkHttpClient::class.java), networkHelper.client)
        Injekt.addSingleton(ExplicitType(Json::class.java), Net.json)
        Injekt.addSingleton(ExplicitType(ProtoBuf::class.java), ProtoBuf)
        TachiyomiRepoManager.init(app)
        // Off the main thread: opening every extension's code took its time out of the app's start.
        reloadSoon(app)
    }

    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO + app.harbor.android.data.BackgroundFailures)

    /** What an extension was loaded from, so one that hasn't changed isn't opened again. */
    private class Loaded(val stamp: String, val extension: InstalledTachiyomiExtension, val providers: List<MangaProvider>)

    private val kept = HashMap<String, Loaded>()

    fun reloadSoon(context: Context) {
        val app = context.applicationContext
        scope.launch { reload(app) }
    }

    /** Opens one extension afresh, for settings it reads only as it starts. */
    fun reopen(context: Context, pkgName: String) {
        val app = context.applicationContext
        scope.launch {
            synchronized(kept) { kept.remove(pkgName) }
            reload(app)
        }
    }

    /** Loads what was installed, updated or removed since last time; the rest stay as they are, with what they remember. */
    fun reload(context: Context): Unit = synchronized(kept) {
        val pm = context.packageManager
        val flags = PackageManager.GET_CONFIGURATIONS or PackageManager.GET_META_DATA
        val packages = runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledPackages(flags)
            }
        }.getOrDefault(emptyList())

        var changed = false
        val found = packages.filter(::isTachiyomiExtension)
        for (pkg in found) {
            val stamp = "${pkg.lastUpdateTime}|${pkg.applicationInfo?.sourceDir}"
            // One that couldn't load is tried again: what it needed may be there now.
            if (kept[pkg.packageName]?.let { it.stamp == stamp && it.extension.error == null } == true) continue
            val extension = loadExtension(context, pm, pkg)
            if (kept[pkg.packageName]?.extension?.error != extension.error || extension.error == null) changed = true
            kept[pkg.packageName] = Loaded(stamp, extension, providersOf(extension))
        }
        if (kept.keys.retainAll(found.map { it.packageName }.toSet())) changed = true
        if (!changed) return
        val loaded = kept.values.sortedBy { it.extension.name.lowercase(Locale.ROOT) }
        _installed.value = loaded.map { it.extension }
        _providers.value = loaded.flatMap { it.providers }
        app.harbor.android.data.manga.MangaSources.bump()
    }

    /** One source that fails to set up (missing host class, bad init) is skipped, not fatal. */
    private fun providersOf(ext: InstalledTachiyomiExtension): List<MangaProvider> = ext.sources.mapNotNull { src ->
        try {
            TachiyomiMangaProvider(src, ext)
        } catch (t: Throwable) {
            Log.w(TAG, "Skipping a source from ${ext.pkgName}", t)
            null
        }
    }

    private fun isTachiyomiExtension(pkg: PackageInfo): Boolean {
        val features = pkg.reqFeatures
        if (features?.any { it.name == EXTENSION_FEATURE } == true) return true
        val meta = pkg.applicationInfo?.metaData ?: return false
        return meta.containsKey(METADATA_SOURCE_CLASS) || meta.containsKey(METADATA_SOURCE_FACTORY)
    }

    private fun loadExtension(
        context: Context,
        pm: PackageManager,
        pkg: PackageInfo,
    ): InstalledTachiyomiExtension {
        val appInfo = pkg.applicationInfo
        val pkgName = pkg.packageName
        val versionName = pkg.versionName.orEmpty()
        val versionCode = if (Build.VERSION.SDK_INT >= 28) pkg.longVersionCode else @Suppress("DEPRECATION") pkg.versionCode.toLong()
        val label = appInfo?.loadLabel(pm)?.toString().orEmpty()
            .removePrefix("Tachiyomi: ")
            .removePrefix("Mihon: ")
            .ifBlank { pkgName }
        val meta = appInfo?.metaData
        val isNsfw = (meta?.getInt(METADATA_NSFW, 0) ?: 0) == 1 || (meta?.getInt(METADATA_CONTENT_WARNING, 0) ?: 0) == 2
        // tachiyomix 1.6 declares its lib in metadata; older extensions encode it in versionName ("1.4.12").
        val declaredLib = meta?.takeIf { it.containsKey(METADATA_EXTENSION_LIB) }
            ?.let { runCatching { it.getFloat(METADATA_EXTENSION_LIB).toString().toDouble() }.getOrNull() ?: it.getString(METADATA_EXTENSION_LIB)?.toDoubleOrNull() }
        val libVersion = declaredLib ?: versionName.substringBeforeLast('.').toDoubleOrNull() ?: 1.4
        val lang = extractLang(pkgName)

        if (appInfo == null) {
            return InstalledTachiyomiExtension(label, pkgName, versionName, versionCode, libVersion, lang, isNsfw, emptyList(), "Missing ApplicationInfo")
        }
        if (libVersion < LIB_VERSION_MIN || libVersion > LIB_VERSION_MAX) {
            return InstalledTachiyomiExtension(
                label, pkgName, versionName, versionCode, libVersion, lang, isNsfw, emptyList(),
                "Incompatible extension lib version ($libVersion)",
            )
        }

        val classNames = (meta?.getString(METADATA_SOURCE_CLASS) ?: meta?.getString(METADATA_SOURCE_FACTORY))
            ?.split(';')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()

        if (classNames.isEmpty()) {
            return InstalledTachiyomiExtension(label, pkgName, versionName, versionCode, libVersion, lang, isNsfw, emptyList(), "No source class declared")
        }

        return try {
            val classLoader = PathClassLoader(appInfo.sourceDir, appInfo.nativeLibraryDir, context.classLoader)
            ExtensionFailures.watch(classLoader)
            val sources = mutableListOf<CatalogueSource>()
            for (rawClass in classNames) {
                val fqcn = if (rawClass.startsWith(".")) pkgName + rawClass else rawClass
                val instance = Class.forName(fqcn, false, classLoader).getDeclaredConstructor().newInstance()
                when (instance) {
                    is CatalogueSource -> sources += instance
                    is SourceFactory -> sources += instance.createSources().filterIsInstance<CatalogueSource>()
                    is Source -> { /* non-catalogue source skipped */ }
                }
            }
            val detectedLang = sources.firstOrNull()?.lang?.takeIf { it.isNotBlank() } ?: lang
            InstalledTachiyomiExtension(label, pkgName, versionName, versionCode, libVersion, detectedLang, isNsfw, sources)
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to load extension $pkgName", t)
            InstalledTachiyomiExtension(label, pkgName, versionName, versionCode, libVersion, lang, isNsfw, emptyList(), t.message ?: t.javaClass.simpleName)
        }
    }

    private fun extractLang(pkgName: String): String {
        val parts = pkgName.split('.')
        val idx = parts.indexOf("extension")
        return if (idx >= 0 && idx + 1 < parts.size) parts[idx + 1] else "all"
    }
}

class TachiyomiMangaProvider(
    val source: CatalogueSource,
    val extension: InstalledTachiyomiExtension,
) : MangaProvider {
    override val id: String = "tachi_${source.id}"
    override val name: String = source.name
    override val lang: String = source.lang.ifBlank { extension.lang }
    override val nsfw: Boolean = extension.isNsfw
    override val baseUrl: String = (source as? HttpSource)?.baseUrl.orEmpty()

    private val mangaUrlCache = ConcurrentHashMap<String, SManga>()
    private val chapterCache = ConcurrentHashMap<String, SChapter>()

    private fun headersMap(): Map<String, String>? {
        val http = source as? HttpSource ?: return null
        val h = http.headers
        if (h.size == 0) return null
        val map = LinkedHashMap<String, String>(h.size)
        for (i in 0 until h.size) map[h.name(i)] = h.value(i)
        return map
    }

    private fun toSummary(sm: SManga): MangaSummary {
        mangaUrlCache[sm.url] = sm
        val statusText = when (sm.status) {
            SManga.ONGOING -> "Ongoing"
            SManga.COMPLETED -> "Completed"
            SManga.LICENSED -> "Licensed"
            SManga.PUBLISHING_FINISHED -> "Finished"
            SManga.CANCELLED -> "Cancelled"
            SManga.ON_HIATUS -> "On Hiatus"
            else -> null
        }
        return MangaSummary(
            id = sm.url,
            title = sm.title,
            cover = sm.thumbnail_url,
            status = statusText,
            description = sm.description,
            author = sm.author ?: sm.artist,
            sourceId = id,
            headers = headersMap(),
        )
    }

    private fun pageFromOffset(offset: Int): Int = (offset / 24) + 1

    /** Extension failures reach logcat (tag TachiyomiLoader) before the UI turns them into "nothing found". */
    private suspend fun <T> logged(what: String, block: suspend () -> T): T = try {
        block()
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (t: Throwable) {
        Log.w("TachiyomiLoader", "$what failed in ${extension.pkgName} (lib ${extension.libVersion})", t)
        throw if (t is Exception) t else RuntimeException(t)
    }

    override suspend fun popular(offset: Int, tagId: String?): List<MangaSummary> = withContext(Dispatchers.IO) {
        logged("popular") { source.getPopularManga(pageFromOffset(offset)).mangas.map(::toSummary) }
    }

    override val hasLatest: Boolean get() = source.supportsLatest

    override suspend fun filters(): FilterList = withContext(Dispatchers.IO) { logged("filters") { source.getFilterList() } }

    override suspend fun filtered(query: String, filters: FilterList, offset: Int): List<MangaSummary> = withContext(Dispatchers.IO) {
        logged("filtered") { source.getSearchManga(pageFromOffset(offset), query, filters).mangas.map(::toSummary) }
    }

    override suspend fun latest(offset: Int): List<MangaSummary> = withContext(Dispatchers.IO) {
        if (source.supportsLatest) logged("latest") { source.getLatestUpdates(pageFromOffset(offset)).mangas.map(::toSummary) }
        else popular(offset, null)
    }

    override suspend fun search(query: String, offset: Int, tagId: String?): List<MangaSummary> = withContext(Dispatchers.IO) {
        logged("search") { source.getSearchManga(pageFromOffset(offset), query, source.getFilterList()).mangas.map(::toSummary) }
    }

    override suspend fun detail(id: String): MangaSummary? = withContext(Dispatchers.IO) {
        val seed = mangaUrlCache[id] ?: SManga.create().apply {
            url = id
            title = id
        }
        val full = runCatching { source.getMangaUpdate(seed, emptyList(), fetchDetails = true, fetchChapters = false).manga }.getOrDefault(seed)
        full.url = id
        if (full.title.isBlank()) full.title = seed.title
        if (full.thumbnail_url.isNullOrBlank()) full.thumbnail_url = seed.thumbnail_url
        toSummary(full)
    }

    override suspend fun chapters(id: String, refresh: Boolean): List<MangaChapter> = withContext(Dispatchers.IO) {
        val seed = mangaUrlCache[id] ?: SManga.create().apply {
            url = id
            title = id
        }
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        logged("chapters") { source.getMangaUpdate(seed, emptyList(), fetchDetails = false, fetchChapters = true).chapters }.map { ch ->
            chapterCache[ch.url] = ch
            val chNum = when {
                ch.chapter_number >= 0f -> {
                    val v = ch.chapter_number
                    if (v % 1f == 0f) v.toInt().toString() else v.toString()
                }
                else -> Regex("\\d+(?:\\.\\d+)?").find(ch.name)?.value
            }
            MangaChapter(
                id = ch.url,
                chapter = chNum,
                title = ch.name,
                pages = 0,
                language = lang,
                group = ch.scanlator,
                publishAt = ch.date_upload.takeIf { it > 0L }?.let { fmt.format(Date(it)) },
            )
        }
    }

    override suspend fun chapterUrl(chapterId: String): String? = withContext(Dispatchers.IO) {
        val http = source as? HttpSource ?: return@withContext null
        val ch = chapterCache[chapterId] ?: SChapter.create().apply { url = chapterId; name = chapterId }
        try { http.getChapterUrl(ch) } catch (e: Exception) { null } catch (e: LinkageError) { null }
    }

    override suspend fun pageUrls(chapterId: String): List<MangaPage> = withContext(Dispatchers.IO) {
        val ch = chapterCache[chapterId] ?: SChapter.create().apply {
            url = chapterId
            name = chapterId
        }
        val hdrs = headersMap()
        val pages = logged("pages") { source.getPageList(ch) }
        pages.mapNotNull { page ->
            val img = page.imageUrl
            if (img.isNullOrBlank()) {
                val http = source as? HttpSource ?: return@mapNotNull null
                val address = ExtensionPages.later("${source.id}|$chapterId|${page.index}|${page.url}", http.client) {
                    page.imageUrl = kotlinx.coroutines.runBlocking { http.getImageUrl(page) }
                    http.imageRequest(page)
                }
                return@mapNotNull MangaPage(url = address, headers = hdrs)
            }
            img.takeIf { it.isNotBlank() }?.let { url ->
                (source as? HttpSource)?.let { http ->
                    page.imageUrl = url
                    try {
                        // Looked up by the address OkHttp makes of it, which may be spelled differently.
                        ExtensionPages.remember(url.toHttpUrl().toString(), http.client, http.imageRequest(page))
                    } catch (t: Throwable) {
                        Log.w("TachiyomiLoader", "No page request from ${extension.pkgName}", t)
                    }
                }
                MangaPage(url = url, headers = hdrs)
            }
        }
    }

    override suspend fun tags(): List<MangaTag> = emptyList()
}

/** A TypeReference with its type given directly, safe from R8 removing generic signatures. */
private class ExplicitType<T>(override val type: java.lang.reflect.Type) : uy.kohesive.injekt.api.TypeReference<T>
