package app.harbor.android.data.together

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

/** Harbor's relays: the public one, addresses and versions (PC src/lib/together/relay-version.ts). */
object Relay {
    const val PUBLIC = "wss://pub.harborcommunity.site"
    /** Rooms on a relay older than this miss messages today's apps send. */
    const val REQUIRED_VERSION = 11
    /** The relay passes on who is loading, and holds the place of whoever drops. */
    const val SYNC_STATUS_VERSION = 12
    /** The relay passes on reactions and how far each guest is from the host. */
    const val SOCIAL_VERSION = 13
    /** Where invite links lead: the page offers to open Harbor. */
    const val INVITE_PAGE = "https://harborcommunity.site"

    private val oldPublic = Regex("^(?:(?:wss?|https?)://)?pub\\.harbor\\.site/?$", RegexOption.IGNORE_CASE)
    private val scheme = Regex("^[a-z][a-z0-9+.-]*://", RegexOption.IGNORE_CASE)

    /** Harbor's public relay moved; a saved or invited address on the old name follows it. */
    fun migrated(url: String): String = url.trim().let { if (oldPublic.matches(it)) PUBLIC else it }

    fun isPublic(url: String): Boolean = runCatching { URI(socketBase(url)).host.equals(URI(PUBLIC).host, true) }.getOrDefault(false)

    fun outdated(version: Int?): Boolean = version == null || version < REQUIRED_VERSION

    /** Worth telling the people in a room: Harbor's public relay updates on its own, and says no version when joined. */
    fun needsUpdate(url: String, version: Int?): Boolean = !isPublic(url) && outdated(version)

    /** "relay.example" and https:// addresses work too: a room is always a web socket. */
    fun socketBase(url: String): String {
        val raw = migrated(url).trimEnd('/')
        return when {
            raw.startsWith("https://", true) -> "wss://" + raw.substring(8)
            raw.startsWith("http://", true) -> "ws://" + raw.substring(7)
            scheme.containsMatchIn(raw) -> raw
            else -> "wss://$raw"
        }
    }

    fun httpBase(url: String): String = socketBase(url).let {
        when {
            it.startsWith("wss://", true) -> "https://" + it.substring(6)
            it.startsWith("ws://", true) -> "http://" + it.substring(5)
            else -> it
        }
    }

    /** Only a plain relay address: no sign-in, query or fragment hidden in it. */
    fun valid(url: String): Boolean {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return false
        return (uri.scheme.equals("wss", true) || uri.scheme.equals("ws", true)) && !uri.host.isNullOrEmpty() && uri.rawUserInfo == null && uri.rawFragment == null
    }
}

/** An invite to a room: harbor://together, or a web address with the same two parameters (PC src/lib/together/invite.ts). */
data class RoomInvite(val relayUrl: String, val room: String) {
    private fun params() = "harbor-relay=${URLEncoder.encode(relayUrl, "UTF-8")}&harbor-room=$room"
    fun deepLink() = "harbor://together?${params()}"
    fun webLink() = "${Relay.INVITE_PAGE}/?${params()}"

    companion object {
        /** Null for anything but a complete, well-formed invite. */
        fun parse(link: String): RoomInvite? {
            val uri = runCatching { URI(link.trim()) }.getOrNull() ?: return null
            when (uri.scheme?.lowercase()) {
                "harbor" -> if (uri.host != "together" || uri.rawPath !in setOf(null, "", "/") || uri.rawUserInfo != null || uri.port != -1 || uri.rawFragment != null) return null
                "https", "http" -> if (uri.host.isNullOrEmpty()) return null
                else -> return null
            }
            val params = uri.rawQuery.orEmpty().split('&').filter { it.isNotEmpty() }.map {
                runCatching { URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('=', ""), "UTF-8") }.getOrNull() ?: return null
            }
            val relay = Relay.migrated(params.filter { it.first == "harbor-relay" }.singleOrNull()?.second ?: return null)
            val room = (params.filter { it.first == "harbor-room" }.singleOrNull()?.second ?: return null).trim().uppercase(java.util.Locale.ROOT)
            if (room.length != RoomCodes.LENGTH || RoomCodes.normalize(room) != room || !Relay.valid(relay)) return null
            return RoomInvite(relay, room)
        }
    }
}
