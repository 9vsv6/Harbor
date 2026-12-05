package app.harbor.android.ui.profile

internal object ProfileSocialServices {
    private data class Service(val label: String, val url: String?)
    private val services = linkedMapOf(
        "discord" to Service("Discord", null), "steam" to Service("Steam", "https://steamcommunity.com/id/"),
        "twitter" to Service("X", "https://x.com/"), "youtube" to Service("YouTube", "https://youtube.com/@"),
        "twitch" to Service("Twitch", "https://twitch.tv/"), "github" to Service("GitHub", "https://github.com/"),
        "instagram" to Service("Instagram", "https://instagram.com/"), "tiktok" to Service("TikTok", "https://tiktok.com/@"),
        "spotify" to Service("Spotify", "https://open.spotify.com/user/"), "mal" to Service("MyAnimeList", "https://myanimelist.net/profile/"),
        "letterboxd" to Service("Letterboxd", "https://letterboxd.com/"), "trakt" to Service("Trakt", "https://trakt.tv/users/"),
        "simkl" to Service("Simkl", "https://simkl.com/"), "kick" to Service("Kick", "https://kick.com/"),
        "bluesky" to Service("Bluesky", "https://bsky.app/profile/"), "reddit" to Service("Reddit", "https://reddit.com/user/"),
        "pinterest" to Service("Pinterest", "https://pinterest.com/"),
    )
    val keys get() = services.keys
    fun label(key: String) = services[key]?.label ?: key
    fun normalize(key: String, value: String) = value.trim().removePrefix("@")
        .replace(if (key == "discord") Regex("[^A-Za-z0-9_.#-]") else Regex("[^A-Za-z0-9_.-]"), "").take(64)
    fun url(key: String, value: String): String? = services[key]?.url?.let { prefix ->
        normalize(key, value).takeIf { it.isNotEmpty() }?.let { prefix + java.net.URLEncoder.encode(it, "UTF-8") }
    }
}
