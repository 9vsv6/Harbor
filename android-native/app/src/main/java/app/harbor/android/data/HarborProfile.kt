package app.harbor.android.data

import app.harbor.android.data.Net.await
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName
import kotlinx.serialization.json.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** The desktop profile contract; unrelated customization fields stay on the server. */
object HarborProfile {
    @Serializable
    data class Counts(
        val hoursWatched: Long = 0, val minutesWatched: Long? = null,
        val episodesWatched: Int = 0, val moviesWatched: Int = 0, val mangaRead: Int = 0,
        val friends: Int = 0, val badges: Int = 0,
    )
    @Serializable
    data class Watching(
        val kind: String = "watching", val title: String? = null, val sub: String? = null,
        val posterUrl: String? = null, val paused: Boolean = false, val partySize: Int? = null,
        val positionSec: Double = 0.0, val positionAt: Long = 0, val durationSec: Double = 0.0,
    )
    @Serializable
    data class Rating(
        val itemKey: String, val mediaType: String = "movie", val title: String = "",
        val posterUrl: String? = null, val score: Double = 0.0, val review: String? = null,
        val spoiler: Boolean = false, val at: String = "",
    )
    @Serializable
    data class Ratings(val count: Int = 0, val avg: Double = 0.0, val recent: List<Rating> = emptyList())
    @Serializable
    data class RatingPage(val items: List<Rating> = emptyList(), val nextCursor: String? = null)
    @Serializable
    data class Social(val service: String, val value: String, val label: String? = null)
    @Serializable
    data class StatLayout(val hidden: List<String> = listOf("friends", "badges"))
    @Serializable
    data class CardLayout(val order: List<String> = emptyList(), val hidden: List<String> = emptyList())
    @Serializable
    data class CardAppearance(val bgUrl: String? = null)
    @Serializable
    data class Showcase(
        val kind: String, val title: String = "", val posterUrl: String? = null, val caption: String? = null,
        val metaId: String? = null, val themeId: String? = null, val downloads: Int = 0,
        val ratingAvg: Double = 0.0, val ratingCount: Int = 0,
    )
    @Serializable
    data class Theme(val id: String, val name: String, val cover: String? = null, val status: String = "pending", val downloads: Int = 0)
    @Serializable
    data class Summary(
        val handle: String, val alias: String = "", val avatarUrl: String? = null, val bannerUrl: String? = null, val id: String? = null,
        val shownBadges: List<String> = emptyList(), val featured: Boolean = false, val dmPolicy: String? = null,
        val customEnabled: Boolean = false, val hideTopBanner: Boolean = false, val profileFont: String = "",
        val verified: Boolean = false, val hideVerified: Boolean = false, val slogan: String = "",
        val description: String = "", val pronouns: String = "", val location: String = "", val customUrl: String = "",
        val online: Boolean = false, val presence: String? = null, val status: String? = null, val memberSince: String = "",
        val showJoinDate: Boolean = true, val profileCard: CardAppearance? = null, val showcase: Showcase? = null,
        val counts: Counts = Counts(), val ratings: Ratings? = null, val watching: Watching? = null,
        val isOwner: Boolean = false, val friendStatus: String = "none", val friendEdgeId: String? = null,
        val shareActivity: Boolean = false, val activityPublic: Boolean = false, val friendsPublic: Boolean = false,
        val friendsVisibility: String = "everyone", @SerialName("private") val isPrivate: Boolean = false,
        val socials: List<Social> = emptyList(), val statLayout: StatLayout = StatLayout(), val cardLayout: CardLayout = CardLayout(),
    ) {
        fun settings() = Settings(alias.trim().ifBlank { handle }, slogan, pronouns, location, customUrl, description, shareActivity, friendsVisibility, isPrivate,
            socials.map { Social(it.service, it.value) }, showJoinDate)
        val backgroundUrl get() = profileCard?.bgUrl?.takeIf { it.isNotBlank() } ?: bannerUrl
        val resolvedPresence get() = presence ?: status ?: if (online) "online" else "offline"
    }
    @Serializable
    data class Settings(
        val alias: String, val slogan: String, val pronouns: String, val location: String,
        val customUrl: String, val description: String, val shareActivity: Boolean,
        val friendsVisibility: String, @SerialName("private") val isPrivate: Boolean, val socials: List<Social>,
        val showJoinDate: Boolean = true,
    )
    @Serializable
    data class Friend(
        val handle: String, val alias: String = "", val avatarUrl: String? = null,
        val slogan: String = "", val online: Boolean = false, val presence: String? = null, val status: String? = null,
    )
    @Serializable
    data class Badge(val id: String, val name: String, val description: String = "", val tier: String = "bronze", val iconUrl: String? = null)
    @Serializable
    data class Activity(val id: String, val kind: String, val title: String = "", val subtitle: String? = null,
        val posterUrl: String? = null, val rating: Double? = null, val at: String = "")
    @Serializable
    data class Group(val id: String, val name: String, val description: String = "", val avatarUrl: String? = null, val memberCount: Int = 0)
    @Serializable
    data class Comment(
        val id: String, val parentId: String? = null, val authorHandle: String, val authorAlias: String = "",
        val authorVerified: Boolean = false, val authorAvatarUrl: String? = null, val body: String = "",
        val at: String = "", val likeCount: Int = 0, val liked: Boolean = false, val edited: Boolean = false,
    )
    @Serializable
    data class Comments(val comments: List<Comment> = emptyList(), val total: Int? = null, val nextCursor: String? = null)
    @Serializable
    data class Like(val likeCount: Int, val liked: Boolean)

    private fun path(handle: String) = "/social/u/${HarborSocial.enc(handle)}"
    private inline fun <reified T> decode(value: JsonElement?): T = Net.json.decodeFromJsonElement(value ?: error("Harbor returned an empty response."))
    suspend fun summary(handle: String, token: String?) = decode<Summary>(HarborSocial.call("GET", path(handle), token))
    suspend fun friends(handle: String, token: String?) = decode<List<Friend>>(HarborSocial.call("GET", "${path(handle)}/friends", token))
    suspend fun badges(handle: String, token: String?) = decode<List<Badge>>(HarborSocial.call("GET", "${path(handle)}/badges", token))
    suspend fun activity(handle: String, token: String?) = decode<List<Activity>>(HarborSocial.call("GET", "${path(handle)}/activity?limit=24", token))
    suspend fun groups(handle: String, owner: Boolean, token: String?): List<Group> {
        val d = HarborSocial.call("GET", if (owner) "/social/groups/mine" else "/social/groups/user/${HarborSocial.enc(handle)}", token)
        return decode(if (d is JsonObject) d["groups"] else d)
    }
    suspend fun createGroup(name: String, description: String, visibility: String, tags: List<String>, token: String): Group {
        require(name.trim().length in 1..48 && description.length <= 200)
        require(visibility == "invite" || visibility == "public")
        return decode(HarborSocial.call("POST", "/social/groups", token, buildJsonObject {
            put("name", name.trim()); put("description", description.trim()); put("visibility", visibility)
            put("tags", JsonArray(tags.map { JsonPrimitive(it) }))
        }))
    }
    suspend fun discoverGroups(query: String, token: String?): List<Group> {
        val response = HarborSocial.call("GET", "/social/groups/discover?q=${HarborSocial.enc(query)}", token)
        return decode((response as? JsonObject)?.get("groups"))
    }
    suspend fun themes(token: String): List<Theme> {
        val response = HarborSocial.call("GET", "/me/themes", token)
        return decode<List<Theme>>((response as? JsonObject)?.get("themes")).filter { it.status == "approved" }
    }
    suspend fun featureTheme(themeId: String?, token: String): Summary = decode(HarborSocial.call("POST", "/social/profile/showcase", token,
        buildJsonObject { if (themeId == null) put("clear", true) else { put("kind", "theme"); put("themeId", themeId) } }))
    suspend fun saveSlogan(slogan: String, token: String): Summary = decode(HarborSocial.call("PATCH", "/social/me/profile", token,
        buildJsonObject { put("slogan", slogan.trim().take(100)) }))
    suspend fun comments(handle: String, token: String?, cursor: String? = null) = decode<Comments>(HarborSocial.call("GET",
        "${path(handle)}/comments" + (cursor?.let { "?cursor=${HarborSocial.enc(it)}" } ?: ""), token))
    suspend fun post(handle: String, body: String, parentId: String?, token: String) = decode<Comment>(HarborSocial.call("POST", "${path(handle)}/comments", token,
        buildJsonObject { put("body", body); parentId?.let { put("parentId", it) } }))
    suspend fun delete(handle: String, id: String, token: String) {
        HarborSocial.call("DELETE", "${path(handle)}/comments/${HarborSocial.enc(id)}", token)
    }
    suspend fun like(handle: String, id: String, liked: Boolean, token: String): Like {
        val result = decode<Like>(HarborSocial.call(if (liked) "POST" else "DELETE", "${path(handle)}/comments/${HarborSocial.enc(id)}/like", token))
        check(result.liked == liked && result.likeCount >= 0) { "The comment update could not be confirmed. Try again." }
        return result
    }
    suspend fun ratings(handle: String, token: String?, cursor: String? = null) = decode<RatingPage>(HarborSocial.call("GET",
        "${path(handle)}/ratings" + (cursor?.let { "?cursor=${HarborSocial.enc(it)}" } ?: ""), token))
    private val withDefaults = kotlinx.serialization.json.Json(from = Net.json) { encodeDefaults = true }

    suspend fun save(settings: Settings, token: String) {
        // With defaults written: Net.json leaves out values equal to the default, so turning "Show join
        // date" back on (true is the default) never reached the server.
        val body = withDefaults.encodeToJsonElement(Settings.serializer(), settings).jsonObject.toMutableMap()
        body["socials"] = JsonArray(settings.socials.map { buildJsonObject { put("service", it.service); put("value", it.value) } })
        HarborSocial.call("PATCH", "/social/me/profile", token, JsonObject(body))
    }
    suspend fun media(kind: String, bytes: ByteArray?, token: String) {
        require(kind == "avatar" || kind == "banner")
        if (bytes == null) {
            HarborSocial.call("POST", "/social/profile/$kind/remove", token)
            return
        }
        val request = Request.Builder().url("https://harborcommunity.site/themes/api/social/profile/$kind")
            .header("Authorization", "Bearer $token").header("Accept", "application/json")
            .post(MultipartBody.Builder().setType(MultipartBody.FORM)
                .addFormDataPart(kind, "$kind.webp", bytes.toRequestBody("image/webp".toMediaType())).build()).build()
        Net.client.newCall(request).await { response ->
            if (!response.isSuccessful) {
                val body = runCatching { Net.json.parseToJsonElement(response.body?.string().orEmpty()) as? JsonObject }.getOrNull()
                throw HarborSocial.ApiError(response.code, (body?.get("error") as? JsonPrimitive)?.content ?: "Could not update $kind.")
            }
        }
    }
    fun image(url: String?) = url?.takeIf { it.isNotBlank() }?.let { if (it.startsWith("/")) "https://harborcommunity.site$it" else it }
}

/** Capture the actor before launching a mutation, including across token renewal. */
class ProfileAccount(private val repository: Repository) {
    private val profile = repository.loadedProfileId
    private val user = repository.accounts.harbor.value?.user?.id
    fun assertCurrent() {
        check(repository.loadedProfileId == profile && repository.accounts.harbor.value?.user?.id == user) { "Your account changed. Reopen the profile." }
    }
    suspend fun <T> read(block: suspend (String?) -> T): T {
        assertCurrent()
        val result = if (user == null) block(null) else write { block(it) }
        assertCurrent()
        return result
    }
    suspend fun <T> write(block: suspend (String) -> T): T {
        assertCurrent()
        check(user != null) { "Sign in to your Harbor account first." }
        val result = repository.accounts.withHarbor(renewOn = { (it as? HarborSocial.ApiError)?.status == 401 }) { session ->
            assertCurrent()
            block(session.token)
        }
        assertCurrent()
        return result
    }
}

internal suspend fun <T> profileResult(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Result.failure(e)
}
