package app.harbor.android.ui.sharedlist

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.harbor.android.data.HarborProfile
import app.harbor.android.data.HarborSocial
import app.harbor.android.data.Meta
import app.harbor.android.data.Net
import app.harbor.android.data.ProfileAccount
import app.harbor.android.data.Repository
import app.harbor.android.data.UserList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/**
 * Mirrors Harbor PC:
 * - src/lib/social/featured-lists.ts
 * - src/lib/social/list-likes.ts
 * - src/lib/social/save-list.ts
 * - src/lib/deep-link.ts (parseHarborList)
 * - src/views/shared-list/use-shared-list.ts
 */

private const val HARBOR_WEB_BASE = "https://harborcommunity.site"
private const val MAX_FEATURED_LISTS = 6
private const val MAX_FEATURED_ITEMS = 24
private const val MAX_LOCAL_LISTS = 24
private const val MAX_LOCAL_LIST_ITEMS = 100

/** Deep-link handoff from MainActivity.handleLink to HarborRoot. */
object IncomingSharedList {
    val pending = MutableStateFlow<Pair<String, String>?>(null)
}

data class SharedListItem(
    val id: String,
    val name: String,
    val poster: String?,
    val type: String,
) {
    fun toMeta(): Meta = Meta(
        id = id,
        type = type.ifBlank { "movie" },
        name = name,
        poster = poster?.takeIf { it.isNotBlank() },
    )
}

data class SharedListData(
    val id: String,
    val name: String,
    val description: String?,
    val items: List<SharedListItem>,
    val likeCount: Int,
    val liked: Boolean,
)

data class SharedListLike(
    val likeCount: Int,
    val liked: Boolean,
)

enum class SharedListStatus {
    Loading,
    Ready,
    Missing,
    Error,
}

enum class SaveListOutcome {
    Saved,
    AlreadySaved,
    Full,
    Error,
}

@Stable
class SharedListBundle(
    val status: SharedListStatus,
    val summary: HarborProfile.Summary?,
    val list: SharedListData?,
    val reload: () -> Unit,
)

object SharedListsApi {
    private fun JsonObject.str(key: String): String = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
    private fun JsonObject.objs(key: String): List<JsonObject> =
        (this[key] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()

    fun listShareUrl(handle: String, listId: String): String =
        "$HARBOR_WEB_BASE/list/${HarborSocial.enc(handle)}/${HarborSocial.enc(listId)}"

    fun listDeepLink(handle: String, listId: String): String =
        "harbor://list/${HarborSocial.enc(handle)}/${HarborSocial.enc(listId)}"

    /** Mirrors src/lib/social/featured-lists.ts normalizeListName. */
    fun normalizeListName(name: String): String =
        name.replace(Regex("[<>]"), "").replace(Regex("\\s+"), " ").trim().take(40)

    /**
     * Parses both PC's harbor://list/{handle}/{listId} deep link and
     * https://harborcommunity.site/list/{handle}/{listId} web links.
     */
    fun parseDeepLink(uri: Uri?): Pair<String, String>? {
        if (uri == null) return null
        val segments = uri.pathSegments.orEmpty().filter { it.isNotBlank() }
        return when {
            uri.scheme == "harbor" && uri.host == "list" && segments.size >= 2 -> {
                val handle = Uri.decode(segments[0]).trim()
                val listId = Uri.decode(segments[1]).trim()
                if (handle.isNotEmpty() && listId.isNotEmpty()) handle to listId else null
            }
            (uri.scheme == "https" || uri.scheme == "http") &&
                uri.host.equals("harborcommunity.site", ignoreCase = true) &&
                segments.size >= 3 && segments[0] == "list" -> {
                val handle = Uri.decode(segments[1]).trim()
                val listId = Uri.decode(segments[2]).trim()
                if (handle.isNotEmpty() && listId.isNotEmpty()) handle to listId else null
            }
            else -> null
        }
    }

    private fun parseList(o: JsonObject): SharedListData = SharedListData(
        id = o.str("id"),
        name = o.str("name"),
        description = o.str("description").takeIf { it.isNotBlank() },
        items = o.objs("items").mapNotNull { item ->
            val id = item.str("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            SharedListItem(
                id = id,
                name = item.str("name"),
                poster = item.str("poster").takeIf { it.isNotBlank() },
                type = item.str("type").ifBlank { "movie" },
            )
        },
        likeCount = (o["likeCount"] as? JsonPrimitive)?.intOrNull ?: 0,
        liked = (o["liked"] as? JsonPrimitive)?.booleanOrNull == true,
    )

    suspend fun fetchBundle(
        actor: ProfileAccount,
        handle: String,
        listId: String,
    ): Pair<HarborProfile.Summary, SharedListData?> = actor.read { token ->
        val raw = HarborSocial.call("GET", "/social/u/${HarborSocial.enc(handle)}", token) as? JsonObject
            ?: error("Could not load this list")
        val summary = Net.json.decodeFromJsonElement(HarborProfile.Summary.serializer(), raw)
        val found = raw.objs("featuredLists")
            .map(::parseList)
            .firstOrNull { it.id == listId }
        summary to found
    }

    /** Mirrors src/lib/social/list-likes.ts likeList / unlikeList. */
    suspend fun setListLike(
        actor: ProfileAccount,
        handle: String,
        listId: String,
        like: Boolean,
    ): SharedListLike = actor.write { token ->
        val path = "/social/lists/${HarborSocial.enc(handle)}/${HarborSocial.enc(listId)}/like"
        val res = HarborSocial.call(if (like) "POST" else "DELETE", path, token) as? JsonObject
            ?: error("Could not update list like.")
        SharedListLike(
            likeCount = (res["likeCount"] as? JsonPrimitive)?.intOrNull ?: 0,
            liked = (res["liked"] as? JsonPrimitive)?.booleanOrNull ?: like,
        )
    }

    /** Mirrors src/lib/social/save-list.ts saveList. */
    fun saveListToLibrary(
        repository: Repository,
        actor: ProfileAccount,
        list: SharedListData,
    ): SaveListOutcome {
        return try {
            actor.assertCurrent()
            if (list.items.isEmpty()) return SaveListOutcome.Error
            val existing = repository.shelves.value.lists
            val targetName = list.name.trim()
            if (targetName.isNotEmpty() && existing.any { it.name.trim().equals(targetName, ignoreCase = true) }) {
                return SaveListOutcome.AlreadySaved
            }
            if (existing.size >= MAX_LOCAL_LISTS) return SaveListOutcome.Full
            if (list.items.size > MAX_LOCAL_LIST_ITEMS) return SaveListOutcome.Error
            val id = repository.newList(
                name = targetName.ifEmpty { "Saved list" },
                description = list.description.orEmpty(),
            )
            // toggleInList prepends each item, so iterate in reverse to preserve list order.
            list.items.asReversed().forEach { item ->
                repository.toggleInList(id, item.toMeta())
            }
            SaveListOutcome.Saved
        } catch (_: Exception) {
            SaveListOutcome.Error
        }
    }

    /**
     * Ensures a local Library UserList is published in the user's Harbor profile featuredLists
     * so it has a real shareable URL (`https://harborcommunity.site/list/{handle}/{listId}`).
     */
    suspend fun ensureLibraryListPublished(
        actor: ProfileAccount,
        handle: String,
        localList: UserList,
    ): Pair<String, String> = actor.write { token ->
        val raw = HarborSocial.call("GET", "/social/u/${HarborSocial.enc(handle)}", token) as? JsonObject
            ?: error("Could not reach your Harbor profile.")
        val existing = raw.objs("featuredLists")
        val normalizedTarget = normalizeListName(localList.name)
        val matched = existing.firstOrNull { normalizeListName(it.str("name")) == normalizedTarget }

        val updatedEntry = buildJsonObject {
            put("id", matched?.str("id").orEmpty())
            put("name", normalizedTarget.ifBlank { "Untitled list" })
            if (localList.description.isNotBlank()) put("description", localList.description)
            put("items", JsonArray(localList.items.take(MAX_FEATURED_ITEMS).map { item ->
                buildJsonObject {
                    put("id", item.id)
                    put("type", item.type.ifBlank { "movie" })
                    put("name", item.name)
                    put("poster", item.poster.orEmpty())
                }
            }))
        }

        val nextLists = if (matched != null) {
            existing.map { if (normalizeListName(it.str("name")) == normalizedTarget) updatedEntry else it }
        } else {
            if (existing.size >= MAX_FEATURED_LISTS) {
                error("You already have $MAX_FEATURED_LISTS featured lists on your profile. Remove one from your profile to share another.")
            }
            existing + updatedEntry
        }

        val saved = HarborSocial.call(
            "PATCH",
            "/social/me/profile",
            token,
            buildJsonObject {
                put("featuredLists", JsonArray(nextLists))
                put("clearFeaturedLists", true)
            },
        ) as? JsonObject ?: error("Could not publish this list for sharing.")

        val echoed = saved.objs("featuredLists")
        val published = echoed.firstOrNull { normalizeListName(it.str("name")) == normalizedTarget }
            ?: matched
            ?: error("Could not confirm the shared list link.")
        val listId = published.str("id").takeIf { it.isNotBlank() }
            ?: error("Could not confirm the shared list ID.")
        handle to listId
    }
}

/** Mirrors src/views/shared-list/use-shared-list.ts. */
@Composable
fun rememberSharedList(
    repository: Repository,
    handle: String,
    listId: String,
    viewerId: String?,
): SharedListBundle {
    val actor = remember(repository, viewerId, repository.loadedProfileId) { ProfileAccount(repository) }
    var status by remember(handle, listId, viewerId) { mutableStateOf(SharedListStatus.Loading) }
    var summary by remember(handle, listId, viewerId) { mutableStateOf<HarborProfile.Summary?>(null) }
    var list by remember(handle, listId, viewerId) { mutableStateOf<SharedListData?>(null) }
    var nonce by remember { mutableIntStateOf(0) }

    LaunchedEffect(handle, listId, viewerId, nonce) {
        if (handle.isBlank() || listId.isBlank()) {
            status = SharedListStatus.Missing
            return@LaunchedEffect
        }
        status = SharedListStatus.Loading
        summary = null
        list = null
        try {
            val (fetchedSummary, foundList) = SharedListsApi.fetchBundle(actor, handle, listId)
            summary = fetchedSummary
            list = foundList
            status = if (foundList != null) SharedListStatus.Ready else SharedListStatus.Missing
        } catch (e: CancellationException) {
            throw e
        } catch (e: HarborSocial.ApiError) {
            status = if (e.status == 404) SharedListStatus.Missing else SharedListStatus.Error
        } catch (_: Exception) {
            status = SharedListStatus.Error
        }
    }

    return SharedListBundle(
        status = status,
        summary = summary,
        list = list,
        reload = { nonce++ },
    )
}
