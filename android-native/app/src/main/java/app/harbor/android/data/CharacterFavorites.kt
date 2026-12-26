package app.harbor.android.data

import android.content.Context
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/** Mirrors PC `src/lib/character-favorites.tsx`: profile-scoped favorite anime characters. */
@Serializable
data class CharacterFavoriteEntry(
    val id: String,
    val name: String,
    val image: String? = null,
    val addedAt: Long = 0L,
)

object CharacterFavorites {
    private const val PREFS = "harbor_character_favorites"
    private const val PREFIX = "harbor.charfavorites.v1."
    private val listSerializer = ListSerializer(CharacterFavoriteEntry.serializer())
    private val flows = ConcurrentHashMap<String, MutableStateFlow<Map<String, CharacterFavoriteEntry>>>()

    private fun keyFor(profileId: String): String = PREFIX + profileId.ifBlank { MAIN_PROFILE }

    private fun readMap(context: Context, profileId: String): Map<String, CharacterFavoriteEntry> {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(keyFor(profileId), null)
            ?: return emptyMap()
        return runCatching {
            Net.json.decodeFromString(listSerializer, raw)
                .filter { it.id.isNotBlank() }
                .associateBy { it.id }
        }.getOrDefault(emptyMap())
    }

    private fun writeMap(context: Context, profileId: String, map: Map<String, CharacterFavoriteEntry>) {
        val encoded = runCatching {
            Net.json.encodeToString(listSerializer, map.values.toList())
        }.getOrNull() ?: return
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(keyFor(profileId), encoded)
            .apply()
    }

    private fun flowFor(context: Context, profileId: String): MutableStateFlow<Map<String, CharacterFavoriteEntry>> {
        val pid = profileId.ifBlank { MAIN_PROFILE }
        return flows.computeIfAbsent(pid) { MutableStateFlow(readMap(context, pid)) }
    }

    fun observe(context: Context, profileId: String): StateFlow<Map<String, CharacterFavoriteEntry>> =
        flowFor(context, profileId).asStateFlow()

    fun has(context: Context, profileId: String, id: String): Boolean =
        id.isNotBlank() && flowFor(context, profileId).value.containsKey(id)

    fun toggle(context: Context, profileId: String, id: String, name: String, image: String? = null) {
        if (id.isBlank()) return
        val pid = profileId.ifBlank { MAIN_PROFILE }
        val flow = flowFor(context, pid)
        val next = LinkedHashMap(flow.value)
        if (next.containsKey(id)) {
            next.remove(id)
        } else {
            next[id] = CharacterFavoriteEntry(
                id = id,
                name = name,
                image = image,
                addedAt = System.currentTimeMillis(),
            )
        }
        writeMap(context, pid, next)
        flow.value = next
    }

    /** The favorites as the Harbor account has them now. */
    fun replace(context: Context, profileId: String, entries: List<CharacterFavoriteEntry>) {
        val pid = profileId.ifBlank { MAIN_PROFILE }
        val next = entries.associateBy { it.id }
        writeMap(context, pid, next)
        flowFor(context, pid).value = next
    }

    fun removeProfile(context: Context, profileId: String) {
        val pid = profileId.ifBlank { MAIN_PROFILE }
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .remove(keyFor(pid))
            .apply()
        flows[pid]?.value = emptyMap()
    }
}
