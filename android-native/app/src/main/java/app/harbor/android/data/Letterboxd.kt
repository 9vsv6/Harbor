package app.harbor.android.data

import kotlinx.serialization.Serializable

/**
 * Settings → Letterboxd (settings/letterboxd-panel.tsx): reviews on film pages, read from letterboxd.com. The
 * username only finds the reviews of people it follows. A watchlist and lists come from the address stremboxd.com
 * gives, installed as any other addon: its backend is not for apps to sign in to.
 */
@Serializable
data class LetterboxdSettings(val enabled: Boolean = false, val username: String = "")
