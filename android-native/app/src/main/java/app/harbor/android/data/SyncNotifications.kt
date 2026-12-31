package app.harbor.android.data

/** Mirrors anilist/sync.ts, mal/sync.ts, manga/sync.ts, and profile-sync notifications without parsing display text. */
data class TrackerSyncEvent(
    val service: String,
    val kind: Kind,
    val title: String = "",
    val episode: Int? = null,
    val chapter: Int? = null,
    val rewatch: Boolean = false,
    val error: Error? = null,
    val manga: Boolean = chapter != null,
    val profileSync: Boolean = false,
) {
    enum class Kind { Syncing, Ok, Watching, Error, Idle }
    enum class Error { UpdateNotConfirmed, Unreachable, TitleMiss }

    val heading: String
        get() = when {
            profileSync && kind == Kind.Syncing -> "Syncing profile"
            profileSync && kind == Kind.Ok -> "Profile synced"
            profileSync -> "Profile sync"
            kind == Kind.Syncing -> if (rewatch) "Rewatching on $service" else "Syncing to $service"
            kind == Kind.Watching -> "Now watching on $service"
            kind == Kind.Ok -> if (rewatch) "Rewatched on $service" else "Synced to $service"
            manga -> "Manga sync"
            else -> "$service sync"
        }

    val detail: String
        get() = when {
            profileSync -> title.ifEmpty {
                when (kind) {
                    Kind.Syncing -> "Syncing with your Harbor account…"
                    Kind.Ok -> "Changes saved to your Harbor account."
                    Kind.Error -> "Couldn't reach Harbor cloud sync."
                    else -> ""
                }
            }
            kind == Kind.Error -> when (error) {
                Error.UpdateNotConfirmed -> if (manga) "Service did not confirm the update." else "${if (service == "MyAnimeList") "MAL" else service} did not confirm the update."
                Error.TitleMiss -> if (manga) "Couldn't match this manga on your tracker." else "Couldn't match this title on your tracker."
                else -> if (manga) "Couldn't reach the tracking service." else "Couldn't reach $service."
            }
            kind == Kind.Watching -> title
            chapter != null -> "$title · Chapter $chapter"
            episode != null -> "$title · Episode $episode"
            else -> title
        }
}

/** PC's update-not-confirmed: a successful response did not echo the requested progress. */
internal class SyncUpdateNotConfirmed : Exception()
