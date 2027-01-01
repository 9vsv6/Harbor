package app.harbor.android.data.iptv

import kotlinx.serialization.Serializable

/** Harbor PC's src/lib/iptv/types.ts. [attrs] keeps the raw #EXTINF attributes and vlcopt-* headers. */
@Serializable
data class IptvChannel(
    val id: String,
    val tvgId: String? = null,
    val name: String,
    val logo: String? = null,
    val group: String? = null,
    val url: String,
    val catchupSource: String? = null,
    val durationSec: Double? = null,
    val attrs: Map<String, String> = emptyMap(),
)

@Serializable
enum class PlaylistKind { M3u, Xtream, Epg }

@Serializable
data class XtreamLogin(val server: String, val username: String, val password: String)

/** A playlist the user added. Holds sign-in details: never log it, and redact its URLs in any message. */
@Serializable
data class PlaylistSource(
    val id: String,
    val name: String,
    val url: String,
    val epgUrl: String? = null,
    val kind: PlaylistKind = PlaylistKind.M3u,
    val xtream: XtreamLogin? = null,
    /** Set once an M3U fetch has looked for a guide URL in the playlist header. */
    val epgHeaderChecked: Boolean = false,
)

/** What the add/edit playlist form holds (playlist-entry.ts PlaylistFormValue). */
data class PlaylistForm(
    val name: String = "",
    val kind: PlaylistKind = PlaylistKind.M3u,
    val url: String = "",
    val epgUrl: String = "",
    val server: String = "",
    val username: String = "",
    val password: String = "",
)

@Serializable
data class IptvPlaylist(
    val id: String,
    val name: String,
    val url: String,
    val epgUrl: String? = null,
    val channels: List<IptvChannel> = emptyList(),
    val fetchedAt: Long = 0,
    val groups: List<String> = emptyList(),
    /** Every guide the playlist's header lists; [epgUrl] is the first. */
    val guides: List<String> = emptyList(),
)

@Serializable
data class EpgProgram(
    val channelTvgId: String,
    val title: String,
    val description: String? = null,
    val startMs: Long,
    val endMs: Long,
    val category: String? = null,
    val iconUrl: String? = null,
)

@Serializable
data class EpgChannelMeta(val displayName: String? = null, val icon: String? = null)

/** Programmes by the guide's own channel id, each list sorted by start. */
@Serializable
data class EpgIndex(
    val byChannel: Map<String, List<EpgProgram>> = emptyMap(),
    val channelMeta: Map<String, EpgChannelMeta> = emptyMap(),
    val fetchedAt: Long = 0,
) {
    // Kept here and not in a map keyed by the guide: that would hash every programme on each lookup.
    internal val idIndex: Map<String, String> by lazy { EpgResolver.idIndex(this) }
    internal val nameIndex: Map<String, String> by lazy { EpgResolver.nameIndex(this) }

    /** Builds both indexes now, so the first lookup on the main thread doesn't. */
    internal fun warm() {
        idIndex
        nameIndex
    }
}

@Serializable
data class StoredFavorite(
    val id: String, val sourceId: String, val name: String, val logo: String? = null,
    val group: String? = null, val url: String = "", val tvgId: String? = null,
)

@Serializable
data class ChannelStat(
    val id: String, val sourceId: String, val name: String, val logo: String? = null,
    val group: String? = null, val url: String, val count: Int = 0, val lastAt: Long = 0,
)

@Serializable
data class GroupPrefs(val pinned: List<String> = emptyList(), val hidden: List<String> = emptyList())

data class Country(val code: String, val name: String, val short: String)
data class CountryCount(val country: Country, val count: Int)

/** One programme slot pair for "now": [progress] is 0..1 through [current]. */
data class NowNext(val current: EpgProgram?, val next: EpgProgram?, val progress: Float?)

/** Harbor PC's top-networks.ts rows ("Broadcast", "Sports"…), resolved against a playlist. */
data class NetworkTile(val name: String, val logo: String?, val channel: IptvChannel)
data class NetworkRail(val key: String, val title: String, val networks: List<NetworkTile>)
