package app.harbor.android.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * "Drop show", as Harbor PC: the show leaves Continue watching and is marked Dropped on every connected
 * tracker that supports it (lib/media-context-actions.ts dropContextTitle, lib/media-provider-actions.ts).
 */
internal object DropShow {
    fun droppable(meta: Meta): Boolean = meta.type == "series" || meta.type == "anime"

    private fun TrackerAuth?.signedIn() = this?.takeIf { it.accessToken != null }

    private fun anime(meta: Meta) = meta.type == "anime" || AnimeDetect.isAnime(meta)

    /** True as soon as one check says so; a check that fails counts as "no", never as an answer. */
    internal suspend fun anyTrue(checks: List<suspend () -> Boolean>): Boolean = coroutineScope {
        val answers = Channel<Boolean>(checks.size.coerceAtLeast(1))
        val jobs = checks.map { check ->
            launch {
                answers.send(try { check() } catch (e: CancellationException) { throw e } catch (_: Exception) { false })
            }
        }
        var found = false
        for (i in checks.indices) if (answers.receive()) { found = true; break }
        jobs.forEach { it.cancel() }
        found
    }

    /** A Trakt list of shows has this one, by IMDb or TMDB id. */
    internal fun listsShow(rows: JsonArray, ids: JsonObject): Boolean = rows.any { row ->
        val theirs = (row as? JsonObject)?.get("show").objectOrNull?.get("ids").objectOrNull ?: return@any false
        listOf("imdb", "tmdb").any { key ->
            val ours = ids[key]?.jsonPrimitive?.contentOrNull
            ours != null && theirs[key]?.jsonPrimitive?.contentOrNull == ours
        }
    }

    /** A connected tracker really has this show (lib/drop-show-eligibility.ts); being signed in isn't enough. */
    suspend fun tracked(repository: Repository, meta: Meta): Boolean {
        if (!droppable(meta)) return false
        val trackers = repository.trackers.value
        val checks = buildList<suspend () -> Boolean> {
            if (anime(meta)) {
                trackers.mal.signedIn()?.let { add { Mal.malId(meta.id)?.let { id -> repository.withMal { HeroTrackerActions.malState(it, id) }.status != null } == true } }
                trackers.anilist.signedIn()?.let { auth -> add { HeroTrackerActions.anilistId(meta.id)?.let { id -> HeroTrackerActions.anilistState(auth, id).status != null } == true } }
            }
            trackers.simkl.signedIn()?.let { add { repository.withSimkl { HeroTrackerActions.simklState(it, meta) }.let { it.status != null || it.watched } } }
            repository.accounts.pmdb.value?.let { session ->
                add {
                    val target = HeroTrackerActions.pmdbTarget(session, meta)
                    target != null && PublicMetaDb.tracksShow(session, repository.accounts.pmdbListId.value, target)
                }
            }
            trackers.trakt.signedIn()?.let {
                add {
                    val ids = HeroTrackerActions.traktIds(meta)
                    ids != null && anyTrue(listOf("/sync/watchlist/shows", "/sync/watched/shows", "/users/hidden/dropped?type=show&limit=1000").map { path ->
                        suspend { repository.withTrakt { auth -> listsShow(Net.json.parseToJsonElement(traktCall(Trakt.request(auth, path).build())) as JsonArray, ids) } }
                    })
                }
            }
        }
        return checks.isNotEmpty() && anyTrue(checks)
    }

    /** Trakt answers 201 with how many were added; a title it didn't know is listed under not_found. */
    internal fun confirmTrakt(response: JsonObject) {
        val missing = response["not_found"]
        val known = missing == null || missing is JsonObject && missing.values.all { it is JsonArray && it.isEmpty() }
        check(known && response["added"].objectOrNull?.get("shows")?.jsonPrimitive?.intOrNull != null) { UNCONFIRMED }
    }

    private const val UNCONFIRMED = "The action could not be completed."

    /** One outcome per tracker; Continue watching is cleared first, as on PC. */
    suspend fun drop(repository: Repository, meta: Meta): List<HeroActionOutcome> {
        require(droppable(meta)) { "The show could not be dropped." }
        val profile = repository.profileKey("heroAction")
        val trackers = repository.trackers.value
        val pmdb = repository.accounts.pmdb.value
        val listId = repository.accounts.pmdbListId.value
        // Token renewals change the saved sign-in, so only the profile is compared.
        fun guard() = check(repository.profileKey("heroAction") == profile) { "The active profile changed. Open the menu again." }
        val results = mutableListOf<HeroActionOutcome>()
        suspend fun run(provider: String, action: suspend () -> String?) {
            try { guard(); results += HeroActionOutcome(provider, action()) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { results += HeroActionOutcome(provider, if (e is IllegalStateException) e.message else UNCONFIRMED) }
        }
        val imdb = try { AnimeInfo.imdbFor(meta.id) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        guard()
        repository.dropContinueWatching(setOfNotNull(meta.id, meta.id.substringBefore(':').takeIf { it.startsWith("tt") }, imdb))
        results += HeroActionOutcome("Harbor")
        if (anime(meta)) {
            trackers.anilist.signedIn()?.let { auth -> run("AniList") {
                val id = HeroTrackerActions.anilistId(meta.id) ?: return@run "AniList identity unavailable."
                guard()
                var saved: String? = null
                AniListLibrary.save(auth, id, status = "DROPPED") { status, _ -> saved = status }
                check(saved == "DROPPED") { UNCONFIRMED }
                null
            } }
            trackers.mal.signedIn()?.let { run("MyAnimeList") {
                val id = Mal.malId(meta.id) ?: return@run "MyAnimeList identity unavailable."
                var saved: String? = null
                repository.withMal { auth -> guard(); MalLibrary.save(auth, id, status = "dropped") { status, _ -> saved = status } }
                check(saved == "dropped") { UNCONFIRMED }
                null
            } }
        }
        trackers.simkl.signedIn()?.let { run("Simkl") {
            repository.withSimkl { HeroTrackerActions.setSimkl(it, meta, "dropped", ::guard) }
            null
        } }
        trackers.trakt.signedIn()?.let { run("Trakt") {
            val ids = HeroTrackerActions.traktIds(meta) ?: return@run "No verified Trakt identity is available for this title."
            val body = buildJsonObject { put("shows", buildJsonArray { add(buildJsonObject { put("ids", ids) }) }) }.toString()
            repository.withTrakt { auth ->
                guard()
                confirmTrakt(Net.parseObject(traktCall(Trakt.request(auth, "/users/hidden/dropped").post(body.toRequestBody("application/json".toMediaType())).build())))
            }
            null
        } }
        pmdb?.let { session -> run("PublicMetaDB") {
            val target = HeroTrackerActions.pmdbTarget(session, meta)?.takeIf { it.tmdbId != null && it.mediaType == "tv" }
                ?: return@run "No verified PublicMetaDB identity is available for this title."
            guard()
            PublicMetaDb.dropShow(session, listId, target)
            null
        } }
        repository.trackerStatusChanged()
        return results
    }
}
