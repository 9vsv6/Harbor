package app.harbor.android.ui.discovery

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import app.harbor.android.data.HarborPeople
import app.harbor.android.data.HarborProfile
import app.harbor.android.data.HarborSocial
import app.harbor.android.data.ProfileAccount
import app.harbor.android.data.Repository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import java.util.UUID

/**
 * Mirrors Harbor PC:
 * - src/lib/social/user-discovery.ts
 * - src/lib/social/mutual-score.ts
 * - src/lib/social/profile-card-summary.ts
 * - src/views/user-discovery/use-user-discovery.ts
 */

enum class DiscoveryOrder(val value: String, val label: String) {
    Username("username", "A\u2013Z"),
    Activity("activity", "Recent activity"),
    Reviews("reviews", "Written reviews"),
    Newest("newest", "Newest members"),
    Oldest("oldest", "Oldest members"),
}

data class DiscoveryOptions(
    val query: String = "",
    val minMatch: Int? = null,
    val minShared: Int = 10,
    val minRatings: Int = 0,
    val canvas: Boolean = false,
    val orders: List<DiscoveryOrder> = emptyList(),
    val reviewDirection: String = "desc",
) {
    val hasActiveFilters: Boolean
        get() = query.isNotEmpty() || minMatch != null || minRatings > 0 || canvas || orders.isNotEmpty()

    val reviewsOnly: Boolean
        get() = orders.size == 1 && orders.first() == DiscoveryOrder.Reviews
}

data class MutualMatch(
    val score: Int?,
    val count: Int,
)

data class DiscoveredUser(
    val id: String,
    val handle: String,
    val displayName: String,
    val avatarUrl: String?,
    val verified: Boolean,
    val memberSince: String?,
    val showJoinDate: Boolean,
    val ratingCount: Int,
    val hasCanvas: Boolean,
    val match: MutualMatch?,
    val friendStatus: String,
    val friendEdgeId: String?,
)

data class UserDiscoveryPage(
    val filterVersion: Int,
    val users: List<DiscoveredUser>,
    val total: Int,
    val nextCursor: String?,
)

data class DiscoveryCardSummary(
    val handle: String,
    val alias: String,
    val avatarUrl: String?,
    val bannerUrl: String?,
    val verified: Boolean,
    val presence: String,
    val location: String?,
    val slogan: String?,
    val description: String?,
    val memberSince: String?,
    val showJoinDate: Boolean,
    val cardFrom: Long?,
    val cardTo: Long?,
    val cardAccent: Long?,
    val cardNameColor: Long?,
    val cardHandleColor: Long?,
    val cardBioColor: Long?,
    val friendStatus: String,
    val friendEdgeId: String?,
)

internal const val BACKEND_VERSION_ERROR =
    "These discovery filters require the latest backend deployment."

/** API client mirroring src/lib/social/user-discovery.ts and src/lib/social/profile-card-appearance.ts. */
object UserDiscoveryApi {
    private val CARD_THEMES = mapOf(
        "harbor" to Triple(0xFF7B5CFF, 0xFF1B1030, 0xFF7B5CFF),
        "aurora" to Triple(0xFF22D3EE, 0xFF4F46E5, 0xFF22D3EE),
        "midnight" to Triple(0xFF1E293B, 0xFF020617, 0xFF94A3B8),
        "ember" to Triple(0xFFF97316, 0xFF7F1D1D, 0xFFFB923C),
        "forest" to Triple(0xFF10B981, 0xFF064E3B, 0xFF34D399),
        "rose" to Triple(0xFFF43F5E, 0xFF4C0519, 0xFFFB7185),
        "mono" to Triple(0xFF262626, 0xFF0A0A0A, 0xFFA3A3A3),
    )

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
    private fun JsonObject.bool(key: String): Boolean = (this[key] as? JsonPrimitive)?.booleanOrNull == true
    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

    private fun parseHexColor(raw: String?): Long? {
        val hex = raw?.trim()?.removePrefix("#") ?: return null
        if (hex.length != 6) return null
        return hex.toLongOrNull(16)?.let { 0xFF000000L or it }
    }

    private fun parseDiscoveredUser(o: JsonObject): DiscoveredUser? {
        val handle = o.str("handle")?.takeIf { it.isNotBlank() } ?: return null
        val match = o.obj("match")?.let { m ->
            MutualMatch(
                score = (m["score"] as? JsonPrimitive)?.doubleOrNull?.toInt(),
                count = m.int("count") ?: 0,
            )
        }
        return DiscoveredUser(
            id = o.str("id").orEmpty().ifBlank { handle },
            handle = handle,
            displayName = o.str("displayName")?.takeIf { it.isNotBlank() }
                ?: o.str("alias")?.takeIf { it.isNotBlank() }
                ?: handle,
            avatarUrl = o.str("avatarUrl")?.takeIf { it.isNotBlank() },
            verified = o.bool("verified"),
            memberSince = o.str("memberSince")?.takeIf { it.isNotBlank() },
            showJoinDate = o["showJoinDate"]?.let { (it as? JsonPrimitive)?.booleanOrNull } != false,
            ratingCount = o.int("ratingCount") ?: 0,
            hasCanvas = o.bool("hasCanvas"),
            match = match,
            friendStatus = o.str("friendStatus")?.takeIf { it.isNotBlank() } ?: "none",
            friendEdgeId = o.str("friendEdgeId")?.takeIf { it.isNotBlank() },
        )
    }

    suspend fun fetchDiscoveredUsers(
        options: DiscoveryOptions,
        seed: String,
        token: String?,
        cursor: String? = null,
    ): UserDiscoveryPage {
        val query = options.query.trim().replace(Regex("^@+"), "")
        val sort = options.orders.firstOrNull()?.value ?: "random"
        val dateSort = sort == "newest" || sort == "oldest"
        val rated = options.minRatings > 0
        val minRatings = if (options.minRatings > 0) options.minRatings else 1
        val match = token != null && options.minMatch != null
        val minMatch = options.minMatch ?: 50

        val params = buildList {
            add("sort=${HarborSocial.enc(sort)}")
            add("limit=24")
            if (options.orders.isNotEmpty() && !dateSort) {
                add("order=${HarborSocial.enc(options.orders.joinToString(",") { it.value })}")
            }
            if (options.reviewsOnly) {
                add("reviewDirection=${HarborSocial.enc(options.reviewDirection)}")
            }
            if (seed.isNotBlank()) add("seed=${HarborSocial.enc(seed)}")
            if (query.isNotEmpty()) add("q=${HarborSocial.enc(query)}")
            if (rated) {
                add("rated=1")
                add("minRatings=$minRatings")
            }
            if (match) {
                add("minMatch=$minMatch")
                add("minShared=${options.minShared}")
            }
            if (options.canvas) add("canvas=1")
            if (!cursor.isNullOrBlank()) add("cursor=${HarborSocial.enc(cursor)}")
        }.joinToString("&")

        val data = HarborSocial.call("GET", "/social/users?$params", token) as? JsonObject
            ?: return UserDiscoveryPage(0, emptyList(), 0, null)
        val filterVersion = data.int("filterVersion") ?: 0

        if (options.reviewDirection == "asc" && options.reviewsOnly && filterVersion < 4) {
            throw IllegalStateException(BACKEND_VERSION_ERROR)
        }
        if ((sort == "random" || (!dateSort && options.orders.isNotEmpty())) && filterVersion < 3) {
            throw IllegalStateException(BACKEND_VERSION_ERROR)
        }
        if ((match || (rated && minRatings > 1)) && filterVersion < 2) {
            throw IllegalStateException(BACKEND_VERSION_ERROR)
        }

        val users = (data["users"] as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonObject)?.let(::parseDiscoveredUser) }
            .distinctBy { it.id }
        return UserDiscoveryPage(
            filterVersion = filterVersion,
            users = users,
            total = data.int("total") ?: users.size,
            nextCursor = data.str("nextCursor")?.takeIf { it.isNotBlank() },
        )
    }

    suspend fun fetchCardSummary(handle: String, token: String?): DiscoveryCardSummary? {
        val o = HarborSocial.call("GET", "/social/u/${HarborSocial.enc(handle)}", token) as? JsonObject
            ?: return null
        val card = o.obj("profileCard")
        val theme = card?.str("theme")
        val preset = if (theme == "custom" && parseHexColor(card.str("from")) != null && parseHexColor(card.str("to")) != null) {
            Triple(parseHexColor(card.str("from"))!!, parseHexColor(card.str("to"))!!, 0xFF7B5CFFL)
        } else {
            CARD_THEMES[theme]
        }
        val cardFrom = preset?.first
        val cardTo = preset?.second
        val cardAccent = parseHexColor(card?.str("accent")) ?: preset?.third
        val rawBanner = card?.str("bgUrl")?.takeIf { it.isNotBlank() } ?: o.str("bannerUrl")?.takeIf { it.isNotBlank() }
        val banner = HarborProfile.image(rawBanner)
        val presence = (o.str("presence") ?: o.str("status"))
            ?.takeIf { it in setOf("online", "away", "dnd", "offline") }
            ?: if (o.bool("online")) "online" else "offline"

        return DiscoveryCardSummary(
            handle = o.str("handle")?.takeIf { it.isNotBlank() } ?: handle,
            alias = o.str("alias")?.takeIf { it.isNotBlank() }
                ?: o.str("displayName")?.takeIf { it.isNotBlank() }
                ?: handle,
            avatarUrl = o.str("avatarUrl")?.takeIf { it.isNotBlank() },
            bannerUrl = banner,
            verified = o.bool("verified") && !o.bool("hideVerified"),
            presence = presence,
            location = o.str("location")?.takeIf { it.isNotBlank() },
            slogan = o.str("slogan")?.takeIf { it.isNotBlank() },
            description = o.str("description")?.takeIf { it.isNotBlank() },
            memberSince = o.str("memberSince")?.takeIf { it.isNotBlank() },
            showJoinDate = o["showJoinDate"]?.let { (it as? JsonPrimitive)?.booleanOrNull } != false,
            cardFrom = cardFrom,
            cardTo = cardTo,
            cardAccent = cardAccent,
            cardNameColor = parseHexColor(card?.str("nameColor")) ?: parseHexColor(card?.str("textColor")),
            cardHandleColor = parseHexColor(card?.str("handleColor")),
            cardBioColor = parseHexColor(card?.str("bioColor")),
            friendStatus = o.str("friendStatus")?.takeIf { it.isNotBlank() } ?: "none",
            friendEdgeId = o.str("friendEdgeId")?.takeIf { it.isNotBlank() },
        )
    }
}

/**
 * Bounded profile-card summary cache and friend-status sync bus.
 * Mirrors src/lib/social/profile-card-summary.ts and publishFriendStatus in views/profile/context-targets.tsx.
 */
object DiscoveryProfileCache {
    private const val TTL_MS = 30_000L
    private val semaphore = Semaphore(4)
    private val entries = mutableStateMapOf<String, Pair<DiscoveryCardSummary, Long>>()
    private val friendStatuses = mutableStateMapOf<String, String>()
    private val inflight = mutableMapOf<String, Deferred<DiscoveryCardSummary?>>()

    private fun cacheKey(viewerId: String?, handle: String): String =
        "${viewerId ?: "anon"}:${handle.lowercase()}"

    fun getSummary(viewerId: String?, handle: String): DiscoveryCardSummary? =
        entries[cacheKey(viewerId, handle)]?.first

    fun getFriendStatus(viewerId: String?, handle: String): String? =
        friendStatuses[cacheKey(viewerId, handle)]

    fun publishFriendStatus(viewerId: String?, handle: String, status: String) {
        val key = cacheKey(viewerId, handle)
        friendStatuses[key] = status
        entries[key]?.let { (summary, at) ->
            entries[key] = summary.copy(friendStatus = status) to at
        }
    }

    suspend fun loadSummary(
        viewerId: String?,
        handle: String,
        actor: ProfileAccount,
    ): DiscoveryCardSummary? {
        val key = cacheKey(viewerId, handle)
        val now = System.currentTimeMillis()
        entries[key]?.let { (summary, at) ->
            if (now - at < TTL_MS) return summary
        }
        val existing = synchronized(inflight) { inflight[key] }
        if (existing != null) return existing.await()

        return coroutineScope {
            val task = async {
                semaphore.withPermit {
                    val fetched = actor.read { token -> UserDiscoveryApi.fetchCardSummary(handle, token) }
                    if (fetched != null) {
                        withContext(Dispatchers.Main.immediate) {
                            entries[key] = fetched to System.currentTimeMillis()
                            friendStatuses[key] = fetched.friendStatus
                            // Evict stale entries older than 10x TTL (matches PC profile-card-summary.ts).
                            val cutoff = System.currentTimeMillis() - TTL_MS * 10
                            val staleKeys = entries.entries.filter { it.value.second < cutoff }.map { it.key }
                            staleKeys.forEach { entries.remove(it) }
                        }
                    }
                    fetched
                }
            }
            synchronized(inflight) { inflight[key] = task }
            try {
                task.await()
            } finally {
                synchronized(inflight) {
                    if (inflight[key] === task) inflight.remove(key)
                }
            }
        }
    }
}

@Stable
class UserDiscoveryController(
    val users: List<DiscoveredUser>,
    val total: Int,
    val loading: Boolean,
    val loadingMore: Boolean,
    val error: String?,
    val shortQuery: Boolean,
    val hasMore: Boolean,
    val friends: Set<String>,
    val loadMore: () -> Unit,
    val reload: () -> Unit,
)

/** Mirrors src/views/user-discovery/use-user-discovery.ts. */
@Composable
fun rememberUserDiscovery(
    repository: Repository,
    options: DiscoveryOptions,
    seed: String,
    viewerId: String?,
): UserDiscoveryController {
    val scope = rememberCoroutineScope()
    val actor = remember(repository, viewerId, repository.loadedProfileId) { ProfileAccount(repository) }
    var users by remember { mutableStateOf<List<DiscoveredUser>>(emptyList()) }
    var total by remember { mutableIntStateOf(0) }
    var cursor by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var friends by remember { mutableStateOf<Set<String>>(emptySet()) }
    var generation by remember { mutableIntStateOf(0) }

    val shortQuery = options.query.trim().replace(Regex("^@+"), "").length == 1

    LaunchedEffect(viewerId) {
        friends = emptySet()
        if (viewerId != null) {
            runCatching {
                actor.read { token ->
                    if (token != null) HarborPeople.friends(token).map { it.handle.lowercase() }.toSet()
                    else emptySet()
                }
            }.onSuccess { friends = it }
        }
    }

    LaunchedEffect(options, seed, shortQuery, retry, viewerId) {
        val currentGen = ++generation
        users = emptyList()
        cursor = null
        total = 0
        error = null
        loadingMore = false
        loading = !shortQuery
        if (shortQuery) return@LaunchedEffect
        delay(if (options.query.isBlank()) 280 else app.harbor.android.ui.TYPING_PAUSE)
        try {
            val page = actor.read { token ->
                UserDiscoveryApi.fetchDiscoveredUsers(options, seed, token)
            }
            if (currentGen != generation) return@LaunchedEffect
            users = page.users
            total = page.total
            cursor = page.nextCursor
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (currentGen == generation) {
                error = e.message ?: "Could not load people."
            }
        } finally {
            if (currentGen == generation) loading = false
        }
    }

    val loadMoreAction: () -> Unit = {
        val nextCursor = cursor
        val activeGen = generation
        if (nextCursor != null && !loadingMore && !loading) {
            loadingMore = true
            error = null
            scope.launch {
                try {
                    val page = actor.read { token ->
                        UserDiscoveryApi.fetchDiscoveredUsers(options, seed, token, nextCursor)
                    }
                    if (activeGen != generation) return@launch
                    if (page.nextCursor == nextCursor) {
                        throw IllegalStateException("The next page could not be loaded. Try again.")
                    }
                    users = (users + page.users).distinctBy { it.id }
                    cursor = page.nextCursor
                    total = page.total
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (activeGen == generation) {
                        error = e.message ?: "Could not load people."
                    }
                } finally {
                    if (activeGen == generation) loadingMore = false
                }
            }
        }
    }

    return UserDiscoveryController(
        users = users,
        total = total,
        loading = loading,
        loadingMore = loadingMore,
        error = error,
        shortQuery = shortQuery,
        hasMore = cursor != null,
        friends = friends,
        loadMore = loadMoreAction,
        reload = { retry++ },
    )
}

internal fun newDiscoverySeed(): String = UUID.randomUUID().toString()
