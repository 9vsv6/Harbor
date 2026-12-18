package app.harbor.android.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/**
 * Harbor's own ranking of actors (lib/harbor-rank.ts): the first [LIMIT] of the list its server
 * publishes. The whole list is over half a megabyte, so only those few are kept, for six hours.
 */
object TopPeople {
    @Serializable
    data class Title(val title: String = "")

    @Serializable
    data class Person(
        val id: Int,
        val rank: Int = 0,
        val name: String = "",
        val profilePath: String? = null,
        val majorAwardWins: Int = 0,
        val topTitles: List<Title> = emptyList(),
    )

    private const val LIMIT = 24
    private const val STALE_MS = 6 * 60 * 60_000L
    private const val URL = "https://harborcommunity.site/rank/harbor-acting-all.json"

    private fun prefs(context: Context) = context.getSharedPreferences("top_people", Context.MODE_PRIVATE)

    /** What was kept last time, however old: drawn while [load] asks again. */
    private fun kept(context: Context): List<Person> = prefs(context).getString("list", null)
        ?.let { runCatching { Net.json.decodeFromString<List<Person>>(it) }.getOrNull() }.orEmpty()

    suspend fun load(context: Context): List<Person> = withContext(Dispatchers.IO) {
        val old = kept(context)
        if (old.isNotEmpty() && System.currentTimeMillis() - prefs(context).getLong("at", 0) < STALE_MS) return@withContext old
        val fresh = try {
            Net.json.decodeFromString<List<Person>>(Net.get(URL)).take(LIMIT).map { it.copy(topTitles = it.topTitles.take(1)) }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { emptyList() }
        if (fresh.isEmpty()) return@withContext old
        prefs(context).edit().putString("list", Net.json.encodeToString(fresh)).putLong("at", System.currentTimeMillis()).apply()
        fresh
    }
}
