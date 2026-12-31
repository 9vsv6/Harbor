package app.harbor.android.data.profilesync

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/**
 * The free lookup keys (artwork, ratings, subtitles) that travel in `prefs.shared` while "Sync API keys" is on,
 * as Harbor PC's `src/lib/settings-sync/synced-keys.ts`. Debrid keys are never among them ([SecretSync]).
 *
 * This app keeps one set of keys for every profile, so only the primary profile's document carries them:
 * another profile's would hand them to an account that may be somebody else's.
 */
class ProfileSyncKeys(private val storage: ProfileSyncStorage, private val hostProvider: () -> ProfileSyncHost?) {
    companion object {
        const val SWITCH = "syncApiKeys"
        private const val SWITCH_KEY = "harbor.synckeys.on"
        private const val CLEARED_KEY = "harbor.synckeys.cleared"
        private val names = ListSerializer(String.serializer())

        private fun JsonElement?.text() = (this as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
        private fun JsonElement?.flag() = (this as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull

        private fun doc(fields: Map<String, JsonElement>) = JsonObject(mapOf("v" to JsonPrimitive(1), "fields" to JsonObject(fields)))

        fun drop(fields: Map<String, JsonElement>) = fields - ProfileSyncPrefs.KEYS

        /** A document without its keys and their switch, for the copy that can be put back. */
        fun strip(value: JsonElement): JsonElement =
            ProfileSyncPrefs.fields(value)?.let { doc(drop(it) - SWITCH) } ?: value

        /**
         * Ends a merge (synced-keys.ts settleKeys): a device that joins with key sync off keeps it off, and a key the
         * account only knows as emptied never empties one it has not seen.
         */
        fun settle(merged: Map<String, JsonElement>, mine: Map<String, JsonElement>, before: Map<String, JsonElement>?): Map<String, JsonElement> {
            if (merged[SWITCH].flag() == false || before == null && mine[SWITCH].flag() == false) {
                return drop(merged) + (SWITCH to JsonPrimitive(false))
            }
            val out = LinkedHashMap(merged)
            for (name in ProfileSyncPrefs.KEYS) {
                val own = mine[name]
                if (out[name].text() == "" && !own.text().isNullOrEmpty() && before?.get(name).text().isNullOrEmpty()) out[name] = own!!
            }
            return out
        }
    }

    var on: Boolean
        get() = storage.getString(SWITCH_KEY) != "0"
        set(value) = storage.putString(SWITCH_KEY, if (value) "1" else "0")

    /**
     * Keys emptied by hand. An empty key alone may also mean that this device never had it, and that must not
     * empty the other devices.
     */
    private var cleared: List<String>
        get() = storage.readJson(CLEARED_KEY, names, emptyList())
        set(value) = storage.writeJson(CLEARED_KEY, names, value)

    fun noteEdit(name: String, emptied: Boolean) {
        val rest = cleared - name
        cleared = if (emptied) rest + name else rest
    }

    /** The document to send, given what the account last held of it ([base]). */
    fun outgoing(profileId: String, value: JsonObject, base: JsonElement?): JsonObject {
        val host = hostProvider() ?: return value
        if (profileId != host.primaryId()) return value
        val fields = LinkedHashMap(ProfileSyncPrefs.fields(value) ?: return value)
        fields[SWITCH] = JsonPrimitive(on)
        if (!on) return doc(drop(fields))
        val own = host.readKeys()
        val received = ProfileSyncPrefs.fields(base).orEmpty()
        val emptied = cleared
        for (name in ProfileSyncPrefs.KEYS) {
            // A key this app has no use for is handed back as it came.
            val mine = own[name]
            when {
                !mine.isNullOrBlank() -> fields[name] = if (received[name].text() == mine) received.getValue(name) else JsonPrimitive(mine)
                name in received -> if (mine != null && name in emptied) fields[name] = JsonPrimitive("") else fields[name] = received.getValue(name)
                else -> fields.remove(name)
            }
        }
        return doc(fields)
    }

    fun apply(profileId: String, value: JsonElement) {
        val host = hostProvider() ?: return
        if (profileId != host.primaryId()) return
        val fields = ProfileSyncPrefs.fields(value) ?: return
        fields[SWITCH].flag()?.let { if (it != on) on = it }
        if (!on) return
        val own = host.readKeys()
        val patch = own.mapNotNull { (name, mine) ->
            val next = fields[name]?.takeIf { it !is JsonNull }.text()?.trim() ?: return@mapNotNull null
            if (next == mine) null else name to next
        }.toMap()
        if (patch.isNotEmpty()) host.writeKeys(patch)
    }
}
