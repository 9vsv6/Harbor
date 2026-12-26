package app.harbor.android.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/** How you arranged one page (Home, Movies, Shows or Anime): block ids in your order, and the ones you hid. */
@Serializable
data class PageLayout(val order: List<String> = emptyList(), val hidden: List<String> = emptyList()) {
    val changed: Boolean get() = order.isNotEmpty() || hidden.isNotEmpty()
}

/** Something a page shows that can be moved or hidden. [title] is English; screens translate it. */
@Serializable
data class PageBlock(val id: String, val title: String)

/** Arranging a page's blocks, as Harbor PC's `src/lib/page-rows.ts`. */
object PageRows {
    /** The big banner on top. It can be hidden, but not moved. */
    const val HERO = "hero"
    const val SERVICE_PICK = "service-pick"
    const val MOODS = "moods"

    /**
     * A catalog row's id. TMDB rows go by their English title: their request can hold today's date. The rows
     * that change every day share an id, or hiding one would only last until tomorrow.
     */
    fun id(key: String, tmdbTitle: String?): String = when {
        tmdbTitle == null -> key
        HarborRows.isServicePick(tmdbTitle) -> SERVICE_PICK
        HarborRows.isMood(tmdbTitle) -> MOODS
        else -> "tmdb:$tmdbTitle"
    }

    fun title(id: String, title: String): String = when (id) {
        SERVICE_PICK -> "Picked from your services"
        MOODS -> "Moods of the day"
        else -> title
    }

    /** [available] in your order. A block the order doesn't name keeps its place after the one it usually follows. */
    fun arranged(available: List<String>, layout: PageLayout): List<String> {
        val blocks = available.distinct()
        val out = layout.order.distinct().filter { it in blocks }.toMutableList()
        if (out.isEmpty()) return blocks
        var cursor = 0
        for (id in blocks) {
            val at = out.indexOf(id)
            if (at >= 0) cursor = at + 1 else out.add(cursor++, id)
        }
        return out
    }

    /** What the page draws: in your order, without what you hid. Items sharing an id stay together. */
    fun <T> show(items: List<T>, layout: PageLayout, id: (T) -> String): List<T> {
        if (!layout.changed) return items
        val groups = items.groupBy(id)
        return arranged(groups.keys.toList(), layout).filter { it !in layout.hidden }.flatMap { groups.getValue(it) }
    }

    /** Moves [id] to place [to] among [available]; the banner stays on top. */
    fun move(layout: PageLayout, available: List<String>, id: String, to: Int): PageLayout {
        val now = arranged(available - HERO, layout)
        val from = now.indexOf(id)
        if (from < 0 || to !in now.indices || to == from) return layout
        val next = now.toMutableList().apply { add(to, removeAt(from)) }
        if (next == (available - HERO).distinct()) return layout.copy(order = emptyList())
        // A block with nothing to show today (an empty Continue watching) keeps its place for when it is back.
        layout.order.forEachIndexed { index, gone ->
            if (gone in next) return@forEachIndexed
            val before = layout.order.take(index).lastOrNull { it in next }
            next.add(if (before == null) 0 else next.indexOf(before) + 1, gone)
        }
        return layout.copy(order = next)
    }

    fun toggle(layout: PageLayout, id: String): PageLayout =
        layout.copy(hidden = if (id in layout.hidden) layout.hidden - id else layout.hidden + id)
}

/** The blocks each page last had, in Harbor's own order, so they can be arranged away from the page. */
object PageBlocks {
    private val serializer = ListSerializer(PageBlock.serializer())
    private val _known = MutableStateFlow<Map<String, List<PageBlock>>>(emptyMap())
    /** By page: "home", "movies", "shows", "anime". A page not opened yet is missing. */
    val known: StateFlow<Map<String, List<PageBlock>>> = _known.asStateFlow()
    private var profile: String? = null

    /** The page Settings > Customize pages opens on, when a page sent you there. */
    @Volatile var asked: String? = null

    private fun store(context: Context): SharedPreferences = context.getSharedPreferences("page-blocks", Context.MODE_PRIVATE)

    /** Reads [profileId]'s pages; call before using [known]. */
    @Synchronized
    fun open(context: Context, profileId: String) {
        if (profile == profileId) return
        profile = profileId
        _known.value = store(context).all.mapNotNull { (key, raw) ->
            if (key.substringBefore('/') != profileId || raw !is String) return@mapNotNull null
            runCatching { key.substringAfter('/') to Net.json.decodeFromString(serializer, raw) }.getOrNull()
        }.toMap()
    }

    @Synchronized
    fun update(context: Context, profileId: String, page: String, blocks: List<PageBlock>) {
        open(context, profileId)
        if (blocks.isEmpty() || _known.value[page] == blocks) return
        _known.update { it + (page to blocks) }
        store(context).edit().putString("$profileId/$page", Net.json.encodeToString(serializer, blocks)).apply()
    }
}
