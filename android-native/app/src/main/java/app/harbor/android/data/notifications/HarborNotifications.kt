package app.harbor.android.data.notifications

import app.harbor.android.data.HarborSocial
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.time.Instant

/*
 * Harbor's notification feed (PC lib/social/notifications.ts and notification-preferences.ts):
 * theme and social notifications from harborcommunity.site, merged, and the bell's categories.
 */

internal data class BellItem(
    /** The server's id behind "t:" (theme) or "s:" (social), so the two never clash. */
    val id: String,
    val theme: Boolean,
    val kind: String,
    val title: String?,
    val body: String?,
    val cover: String?,
    val entityType: String?,
    val targetId: String?,
    val data: JsonObject?,
    val at: Long,
    val read: Boolean,
) {
    fun text(key: String): String? = (data?.get(key) as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

    /** Who did it: a name for reviews, comments and themes. */
    val actor: String?
        get() = (data?.get("actor") as? JsonObject)?.let { a -> a.str("name") ?: a.str("handle") } ?: text("actor")
    val actorHandle: String? get() = (data?.get("actor") as? JsonObject)?.str("handle")
    val actorAvatar: String? get() = (data?.get("actor") as? JsonObject)?.str("avatarUrl")
}

private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

internal object HarborNotifications {
    private fun moment(value: JsonElement?): Long {
        val raw = value as? JsonPrimitive ?: return 0
        val number = raw.longOrNull ?: raw.doubleOrNull?.toLong()
        // Seconds or milliseconds, or an ISO date.
        if (number != null) return if (number in 1 until 100_000_000_000L) number * 1000 else number
        return runCatching { Instant.parse(raw.contentOrNull).toEpochMilli() }.getOrDefault(0)
    }

    private fun rows(answer: JsonElement?): List<JsonObject> =
        ((answer as? JsonObject)?.get("notifications") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

    private fun JsonObject.flag(key: String) = (this[key] as? JsonPrimitive)?.booleanOrNull == true

    fun parseTheme(answer: JsonElement?): List<BellItem> = rows(answer).mapNotNull { o ->
        BellItem(
            id = "t:" + (o.str("id") ?: return@mapNotNull null), theme = true, kind = o.str("type") ?: return@mapNotNull null,
            title = null, body = null, cover = o.str("cover"), entityType = "theme", targetId = o.str("themeId"),
            data = buildJsonObject {
                o.str("themeName")?.let { put("name", it) }
                o.str("actor")?.let { put("actor", it) }
                o.str("count")?.let { put("count", it) }
            },
            at = moment(o["createdAt"]), read = o.flag("read"),
        )
    }.distinctBy { it.id }

    fun parseSocial(answer: JsonElement?): List<BellItem> = rows(answer).mapNotNull { o ->
        val type = o.str("type") ?: return@mapNotNull null
        val title = o.str("title")
        val data = o["data"] as? JsonObject
        val kind = when {
            type == "badge-earned" -> "badge-received"
            type == "friend-request" && title == "Request accepted" -> "friend-accepted"
            else -> type
        }
        BellItem(
            id = "s:" + (o.str("id") ?: return@mapNotNull null), theme = false, kind = kind, title = title, body = o.str("body"),
            cover = data?.str("posterUrl"), entityType = o.str("entityType"), targetId = o.str("entityId"),
            data = data, at = moment(o["createdAt"]), read = o.flag("read"),
        )
    }.distinctBy { it.id }

    suspend fun theme(token: String) = parseTheme(HarborSocial.call("GET", "/me/notifications", token))
    suspend fun social(token: String) = parseSocial(HarborSocial.call("GET", "/social/me/notifications", token))
    suspend fun markThemeRead(token: String) { HarborSocial.call("POST", "/me/notifications/read", token, JsonObject(emptyMap())) }
    suspend fun markSocialRead(token: String) { HarborSocial.call("POST", "/social/me/notifications/read", token, JsonObject(emptyMap())) }

    suspend fun preferences(token: String): Map<String, Boolean> =
        BellCategories.parse(HarborSocial.call("GET", "/social/me/notification-preferences", token))

    suspend fun savePreferences(preferences: Map<String, Boolean>, token: String) {
        HarborSocial.call("PATCH", "/social/me/notification-preferences", token, buildJsonObject {
            put("preferences", BellCategories.encode(preferences))
        })
    }

    data class ReviewText(val title: String?, val review: String?, val spoiler: Boolean)

    suspend fun review(id: String, token: String): ReviewText? =
        (HarborSocial.call("GET", "/social/reviews/${HarborSocial.enc(id)}", token) as? JsonObject)?.let { o ->
            ReviewText(o.str("title"), o.str("review"), o.flag("spoiler"))
        }
}

/** What the bell shows, by category (PC notification-preferences.ts); all on until turned off. */
internal object BellCategories {
    data class Category(val id: String, val label: String, val group: String)

    val all = listOf(
        Category("review_likes", "Liked your review", "Reviews and profiles"),
        Category("review_comments", "Commented on your review", "Reviews and profiles"),
        Category("profile_comments", "Commented on your profile", "Reviews and profiles"),
        Category("mentions", "Mentioned you", "Reviews and profiles"),
        Category("friend_requests", "Sent you a friend request", "Friends and groups"),
        Category("friend_accepted", "Accepted your friend request", "Friends and groups"),
        Category("group_invites", "Invited you to a group", "Friends and groups"),
        Category("group_posts", "New group posts", "Friends and groups"),
        Category("group_activity", "Group activity and role changes", "Friends and groups"),
        Category("watch_party_invites", "Watch party invitations", "Watch parties"),
        Category("watch_party_activity", "Someone joined your watch party", "Watch parties"),
        Category("theme_comments", "Commented on your theme", "Themes"),
        Category("theme_downloads", "Theme download milestones", "Themes"),
        Category("theme_ratings", "Theme rating milestones", "Themes"),
        Category("badges", "Earned a badge", "Harbor"),
        Category("game_sources", "Game source availability", "Harbor"),
        Category("diagnostics", "Diagnostics requests", "Harbor"),
        Category("system", "Messages from Harbor", "Harbor"),
        Category("other", "Other notifications", "Harbor"),
    )

    /** Android has no Games section, so its category is kept for PC but not listed. */
    val shown = all.filter { it.id != "game_sources" }

    fun of(item: BellItem): String = if (item.theme) when (item.kind) {
        "comment" -> "theme_comments"
        "downloads" -> "theme_downloads"
        "stars" -> "theme_ratings"
        else -> "other"
    } else when (item.kind) {
        "friend-request" -> "friend_requests"
        "friend-accepted" -> "friend_accepted"
        "review_reaction" -> "review_likes"
        "review_comment" -> "review_comments"
        "comment" -> "profile_comments"
        "mention" -> "mentions"
        "group-added", "group-invite" -> "group_invites"
        "group-post" -> "group_posts"
        "group-role", "group-invite-accepted" -> "group_activity"
        "badge-received" -> "badges"
        "watch_party_invite" -> "watch_party_invites"
        "watch_party_join" -> "watch_party_activity"
        "diagnostics-request" -> "diagnostics"
        "system", "stremio_rebound" -> "system"
        "game-source-available" -> "game_sources"
        else -> "other"
    }

    /** Direct messages have their own unread count, so they never appear in the bell. */
    fun enabled(item: BellItem, preferences: Map<String, Boolean>) = item.kind != "direct_message" && on(of(item), preferences)

    fun on(category: String, preferences: Map<String, Boolean>) = preferences[category] != false

    fun parse(answer: JsonElement?): Map<String, Boolean> {
        val o = answer as? JsonObject ?: return emptyMap()
        val saved = o["preferences"] as? JsonObject ?: o
        return saved.mapNotNull { (key, value) -> (value as? JsonPrimitive)?.booleanOrNull?.let { key to it } }.toMap()
    }

    /** Every category, with any the server knows and this version doesn't kept as they were. */
    fun encode(preferences: Map<String, Boolean>): JsonObject = buildJsonObject {
        preferences.forEach { (key, value) -> put(key, value) }
        all.forEach { put(it.id, on(it.id, preferences)) }
    }
}
