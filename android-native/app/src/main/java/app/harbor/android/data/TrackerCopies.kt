package app.harbor.android.data

import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonObject

/** Tracker sign-ins as they are stored, sent to another device or profile, and brought back by a backup. */
internal object TrackerCopies {
    /** Whether a store key holds a profile's tracker sign-ins ("trackers", "trackers@<profile>"). */
    fun isKey(name: String) = name == "trackers" || name.startsWith("trackers@")

    /** Each tracker is read by itself: one that can't be read must not sign you out of the others. */
    fun read(text: String?): TrackerSettings {
        val root = text?.let { runCatching { Net.json.parseToJsonElement(it) as? JsonObject }.getOrNull() } ?: return TrackerSettings()
        fun <T> part(name: String, serializer: KSerializer<T>): T? =
            (root[name] as? JsonObject)?.let { runCatching { Net.json.decodeFromJsonElement(serializer, it) }.getOrNull() }
        return TrackerSettings(
            trakt = part("trakt", TrackerAuth.serializer()),
            simkl = part("simkl", TrackerAuth.serializer()),
            anilist = part("anilist", TrackerAuth.serializer()),
            mal = part("mal", TrackerAuth.serializer()),
            refract = part("refract", RefractAuth.serializer()),
            metron = part("metron", app.harbor.android.data.manga.MetronAuth.serializer()),
            comicVine = part("comicVine", app.harbor.android.data.manga.ComicVineAuth.serializer()),
        )
    }

    /** Versions before this one kept a Stremboxd sign-in here; it is dropped from what is stored (forget-session.ts). */
    fun holdsStremboxd(text: String?) = text != null && "\"userToken\"" in text

    fun write(trackers: TrackerSettings): String = Net.json.encodeToString(TrackerSettings.serializer(), trackers)

    /**
     * The sign-ins another device or profile may have. Trakt and MyAnimeList renew with a key that works
     * once, so two holders sign each other out. Trakt's lasts a day: the other one signs in itself.
     * MyAnimeList's lasts a month and a TV has no other way to get it, so it goes without that key.
     */
    fun forAnother(trackers: TrackerSettings): TrackerSettings =
        trackers.copy(trakt = null, mal = trackers.mal?.takeIf { it.accessToken != null }?.copy(refreshToken = null))

    /**
     * What a device keeps when a backup or another device's setup arrives: the incoming sign-ins, and its
     * own wherever none came. Its own Trakt and MyAnimeList stay for the same account, since the incoming
     * renewal key may be spent already.
     */
    fun merge(own: TrackerSettings, incoming: TrackerSettings): TrackerSettings {
        fun TrackerAuth?.signedIn() = this?.takeIf { it.accessToken != null }
        fun renewing(mine: TrackerAuth?, theirs: TrackerAuth?): TrackerAuth? {
            val here = mine.signedIn()
            val there = theirs.signedIn()
            return when {
                here == null -> theirs ?: mine
                there == null -> here
                here.refreshToken != null && here.accountIdentity == there.accountIdentity -> here
                else -> there
            }
        }
        return TrackerSettings(
            trakt = renewing(own.trakt, incoming.trakt),
            simkl = incoming.simkl.signedIn() ?: own.simkl ?: incoming.simkl,
            anilist = incoming.anilist.signedIn() ?: own.anilist ?: incoming.anilist,
            mal = renewing(own.mal, incoming.mal),
            refract = incoming.refract ?: own.refract,
            metron = incoming.metron ?: own.metron,
            comicVine = incoming.comicVine ?: own.comicVine,
        )
    }
}
