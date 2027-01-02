package app.harbor.android.data.theme

import android.content.Context
import app.harbor.android.data.Net
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.net.URLEncoder
import java.security.SecureRandom

/** A theme published to Harbor's community store (lib/theme-store.ts StoreTheme). */
@Serializable
data class StoreTheme(
    val id: String = "",
    val name: String = "",
    val author: String = "",
    val authorHandle: String? = null,
    val authorAvatar: String? = null,
    val blurb: String = "",
    val swatch: List<String> = emptyList(),
    val cover: String? = null,
    val screenshots: List<String> = emptyList(),
    val layout: String? = null,
    val downloads: Int = 0,
    val ratingAvg: Double = 0.0,
    val ratingCount: Int = 0,
    val visibility: String = "public",
    val status: String = "approved",
    val share: String = "",
    val createdAt: String = "",
    val updatedAt: String? = null,
    val versionsCount: Int = 0,
    val hasPendingUpdate: Boolean = false,
    val updateSubmittedAt: String? = null,
)

/** One comment on a community theme (lib/theme-store.ts ThemeComment). */
@Serializable
data class ThemeComment(
    val id: String = "",
    val themeId: String = "",
    val parentId: String? = null,
    val author: String = "",
    val authorId: String = "",
    val authorHandle: String? = null,
    val authorAvatar: String? = null,
    val body: String = "",
    val createdAt: String = "",
    val canDelete: Boolean = false,
)

@Serializable
private data class BrowseResponse(val themes: List<StoreTheme> = emptyList())

@Serializable
private data class CommentsResponse(val comments: List<ThemeComment> = emptyList())

/**
 * Read-only client for Harbor's community theme store (lib/theme-store.ts): browse, inspect,
 * read comments, and download themes into [ThemeLibrary].
 */
object ThemeStore {
    private const val ORIGIN = "https://harborcommunity.site"
    private const val API = "$ORIGIN/themes/api"
    private const val PREFS = "theme_store"
    private const val KEY_CLIENT_ID = "client_id"

    @Volatile private var appContext: Context? = null
    @Volatile private var cachedClientId: String? = null
    @Volatile private var clientIdPersisted = false

    /** Keeps an application context so [clientId] persists across launches in SharedPreferences. */
    fun init(context: Context) {
        appContext = context.applicationContext
    }

    suspend fun browse(sort: String = "top", query: String = ""): List<StoreTheme> {
        val trimmed = query.trim()
        val url = buildString {
            append(API).append("/themes?sort=").append(enc(sort))
            if (trimmed.isNotEmpty()) append("&q=").append(enc(trimmed))
        }
        val body = Net.get(url)
        return withContext(Net.parseDispatcher) {
            Net.json.decodeFromString(BrowseResponse.serializer(), body).themes.map(::normalize)
        }
    }

    suspend fun theme(id: String): StoreTheme {
        val body = Net.get("$API/themes/${enc(id)}")
        return withContext(Net.parseDispatcher) {
            normalize(Net.json.decodeFromString(StoreTheme.serializer(), body))
        }
    }

    suspend fun comments(id: String): List<ThemeComment> {
        val body = Net.get("$API/themes/${enc(id)}/comments")
        return withContext(Net.parseDispatcher) {
            Net.json.decodeFromString(CommentsResponse.serializer(), body).comments.map(::normalizeComment)
        }
    }

    suspend fun download(theme: StoreTheme, context: Context? = null): HarborTheme {
        val cid = withContext(Dispatchers.IO) { clientId(context) }
        val url = "$API/themes/${enc(theme.id)}/file?clientId=${enc(cid)}"
        val text = Net.get(url, maxBytes = ThemeFiles.MAX_BYTES.toLong())
        val parsed = withContext(Net.parseDispatcher) { ThemeFiles.parse(text) }
        val preview = theme.cover ?: theme.screenshots.firstOrNull()
        val ready = parsed.copy(
            storeId = theme.id,
            storeVersion = theme.versionsCount,
            preview = preview,
        )
        return ThemeLibrary.save(ready)
    }

    /** Store themes whose [StoreTheme.versionsCount] is higher than the saved [HarborTheme.storeVersion]. */
    fun updatesFor(saved: List<HarborTheme>, store: List<StoreTheme>): List<StoreTheme> {
        val installed = HashMap<String, Int>()
        for (theme in saved) {
            val sid = theme.storeId ?: continue
            val prev = installed[sid]
            if (prev == null || theme.storeVersion > prev) installed[sid] = theme.storeVersion
        }
        return store.filter { t ->
            val current = installed[t.id] ?: return@filter false
            t.versionsCount > current
        }
    }

    /** Random 24 hex characters kept in SharedPreferences "theme_store". */
    fun clientId(context: Context? = null): String {
        val ctx = context?.applicationContext ?: appContext
        synchronized(this) {
            cachedClientId?.let { id ->
                if (clientIdPersisted || ctx == null) return id
            }
            val prefs = ctx?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val saved = prefs?.getString(KEY_CLIENT_ID, null)?.takeIf { it.length == 24 }
            if (saved != null) {
                cachedClientId = saved
                clientIdPersisted = true
                return saved
            }
            val created = cachedClientId ?: ByteArray(12).also { SecureRandom().nextBytes(it) }
                .joinToString("") { "%02x".format(it) }
            if (prefs != null) {
                prefs.edit().putString(KEY_CLIENT_ID, created).apply()
                clientIdPersisted = true
            }
            cachedClientId = created
            return created
        }
    }

    private fun abs(url: String?): String? {
        val u = url?.trim().orEmpty()
        if (u.isEmpty()) return null
        return when {
            u.startsWith("http://") || u.startsWith("https://") -> u
            u.startsWith("/") -> "$ORIGIN$u"
            else -> "$ORIGIN/$u"
        }
    }

    private fun bust(url: String?, rev: String?): String? {
        if (url.isNullOrEmpty() || rev.isNullOrEmpty()) return url
        val sep = if ('?' in url) '&' else '?'
        return "$url${sep}v=${enc(rev)}"
    }

    private fun normalize(t: StoreTheme): StoreTheme {
        // Match PC normalize(): prefer versionsCount (including 0) when present, falling back to updatedAt.
        val rev = if (t.versionsCount > 0 || t.updatedAt.isNullOrBlank()) t.versionsCount.toString() else t.updatedAt
        return t.copy(
            authorHandle = t.authorHandle?.takeIf { it.isNotBlank() },
            authorAvatar = abs(t.authorAvatar),
            cover = bust(abs(t.cover), rev),
            screenshots = t.screenshots.mapNotNull { bust(abs(it), rev) }.filter { it.isNotEmpty() },
        )
    }

    private fun normalizeComment(c: ThemeComment): ThemeComment = c.copy(
        parentId = c.parentId?.takeIf { it.isNotBlank() },
        authorHandle = c.authorHandle?.takeIf { it.isNotBlank() },
        authorAvatar = abs(c.authorAvatar),
    )

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
}
