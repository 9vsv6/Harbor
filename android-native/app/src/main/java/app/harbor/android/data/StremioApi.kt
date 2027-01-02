package app.harbor.android.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

class StremioException(message: String) : Exception(message)

/** The Stremio account API (api.strem.io): sign-in, the addon collection and the library. */
object StremioApi {
    /** Changed only by tests, to a server of their own. */
    internal var api = "https://api.strem.io/api/"

    private suspend fun call(method: String, payload: JsonObject): JsonElement {
        val text = Net.postJson(api + method, payload.toString())
        val response = Net.json.parseToJsonElement(text).jsonObject
        val error = response["error"]
        if (error != null && error !is JsonNull) {
            throw StremioException((error as? JsonObject)?.string("message") ?: (error as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content ?: "Stremio request failed")
        }
        return response["result"] ?: JsonNull
    }

    data class Login(val authKey: String, val email: String)

    suspend fun login(email: String, password: String): Login {
        val result = call(
            "login",
            buildJsonObject {
                put("email", email)
                put("password", password)
                put("facebook", false)
            },
        ).jsonObject
        val authKey = result.string("authKey") ?: throw StremioException("No session returned")
        val user = result["user"].objectOrNull
        return Login(authKey, user?.string("email") ?: email)
    }

    /** The account's Stremio ID (user._id), which its library and addon collection are kept under. */
    suspend fun userId(authKey: String): String? =
        (call("getUser", buildJsonObject { put("authKey", authKey) }) as? JsonObject)?.string("_id")

    /** Whose session [authKey] is: the account's id and address. */
    suspend fun owner(authKey: String): Pair<String, String>? =
        (call("getUser", buildJsonObject { put("authKey", authKey) }) as? JsonObject)?.let { user -> user.string("_id")?.let { it to user.string("email").orEmpty() } }

    suspend fun addons(authKey: String): List<Addon> {
        val result = call(
            "addonCollectionGet",
            buildJsonObject {
                put("authKey", authKey)
                put("type", "user")
                put("update", false)
            },
        )
        val list = (result as? JsonObject)?.get("addons") ?: return emptyList()
        // One malformed addon must not hide the rest.
        return list.jsonArray.mapNotNull { runCatching { Net.json.decodeFromJsonElement(Addon.serializer(), it) }.getOrNull() }
    }

    /** The collection exactly as Stremio stores it, so a write sends every field back untouched. */
    suspend fun addonsRaw(authKey: String): List<JsonObject>? {
        val result = call(
            "addonCollectionGet",
            buildJsonObject {
                put("authKey", authKey)
                put("type", "user")
                put("update", false)
            },
        )
        return ((result as? JsonObject)?.get("addons") as? JsonArray)?.mapNotNull { it as? JsonObject }
    }

    /** Replaces the account's addon collection, as Stremio and Harbor do when you install or remove one. */
    suspend fun setAddonsRaw(authKey: String, addons: List<JsonObject>) {
        // An empty collection would leave the account with no addons at all; never send one.
        require(addons.isNotEmpty()) { "Refusing to save an empty addon collection" }
        call(
            "addonCollectionSet",
            buildJsonObject {
                put("authKey", authKey)
                put("type", "user")
                put("addons", JsonArray(addons))
            },
        )
    }

    suspend fun library(authKey: String): List<LibraryItem> = library(authKey, strict = false)

    internal suspend fun library(authKey: String, strict: Boolean): List<LibraryItem> = libraryIfChanged(authKey, null, strict).second.orEmpty()

    /** The library with its mark (every id and when it changed); null in place of the titles while the mark is still [seen]. With [held], an earlier read of this account, only what changed since is downloaded. */
    internal suspend fun libraryIfChanged(authKey: String, seen: JsonElement?, strict: Boolean = true, held: StremioLibrary? = null): Pair<JsonElement, List<LibraryItem>?> {
        val meta = call(
            "datastoreMeta",
            buildJsonObject {
                put("authKey", authKey)
                put("collection", "libraryItem")
            },
        )
        val ids = (meta as? JsonArray)?.mapNotNull { (it as? JsonArray)?.firstOrNull()?.jsonPrimitive?.content }
            ?: if (strict) throw StremioException("Couldn't read the library.") else return meta to emptyList()
        if (meta == seen) return meta to null
        if (ids.isEmpty()) return meta to emptyList()
        held?.let { changedLibrary(authKey, it, meta) }?.let { return meta to it }
        val items = call(
            "datastoreGet",
            buildJsonObject {
                put("authKey", authKey)
                put("collection", "libraryItem")
                put("all", true)
                putJsonArray("ids") { ids.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } }
            },
        )
        return meta to ((items as? JsonArray)?.mapNotNull(::decodeLibraryItem)
            ?: if (strict) throw StremioException("Couldn't read the library.") else emptyList())
    }

    internal fun decodeLibraryItem(item: JsonElement): LibraryItem? =
        runCatching { Net.json.decodeFromJsonElement(LibraryItem.serializer(), item) }.getOrNull()

    /** The library for [mark] out of [held] and the titles that changed since; null when it has to be downloaded whole. */
    private suspend fun changedLibrary(authKey: String, held: StremioLibrary, mark: JsonElement): List<LibraryItem>? {
        val changed = held.changedIn(mark) ?: return null
        return try {
            held.with(mark, changed, if (changed.isEmpty()) emptyList() else libraryItems(authKey, changed))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // No connection: the whole library wouldn't get through either.
            if (e is java.io.IOException && e !is Net.HttpError) throw e
            null
        }
    }

    /** One library item as Stremio stores it, every field kept (PC stremio.ts libraryGetOneStrict). */
    suspend fun libraryItem(authKey: String, id: String): JsonObject? =
        libraryItems(authKey, listOf(id), strict = false).firstOrNull { it.string("_id") == id }

    internal suspend fun libraryItems(authKey: String, ids: List<String>, strict: Boolean = true): List<JsonObject> {
        val items = call(
            "datastoreGet",
            buildJsonObject {
                put("authKey", authKey)
                put("collection", "libraryItem")
                put("all", false)
                putJsonArray("ids") { ids.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } }
            },
        )
        return (items as? JsonArray)?.mapNotNull { it as? JsonObject }
            ?: if (strict) throw StremioException("Couldn't read the library items.") else emptyList()
    }

    /** Writes a library item back (PC stremio.ts libraryPut). */
    suspend fun putLibraryItem(authKey: String, item: JsonObject) = putLibraryItems(authKey, listOf(item))

    internal suspend fun putLibraryItems(authKey: String, items: List<JsonObject>) {
        call(
            "datastorePut",
            buildJsonObject {
                put("authKey", authKey)
                put("collection", "libraryItem")
                put("changes", JsonArray(items))
            },
        )
    }
}
