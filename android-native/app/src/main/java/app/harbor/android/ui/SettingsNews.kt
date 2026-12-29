package app.harbor.android.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.KidsFilter
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Text
import app.harbor.android.perf.Perf

/**
 * What was added to Settings lately (phones and tablets): its group and page carry a "New" tag until the
 * page is opened. Kept on this device, for all its profiles.
 */
internal object SettingsNews {
    /** [id] is what gets saved as seen, so it never changes; [title] is the setting's heading or row, tagged too. */
    data class Item(val id: String, val page: String, val title: String)

    /** Add a line for each new setting; drop the lines of versions long gone. */
    val items = listOf(
        // 1.0.24
        Item("android-notifications", "Notifications", "Android notifications"),
        Item("mihon-restore", "Manga", "Restore Mihon backup"),
        // After 1.0.24
        Item("bar-order", "NavSections", "Customize navigation"),
        Item("discord-server", "About", "Harbor for Android on Discord"),
        Item("user-agent", "UserAgent", "Default user agent"),
        Item("cw-episode-still", "ContinueWatching", "Episode pictures on cards"),
        Item("cw-plugins", "ContinueWatching", "Plugins in Continue Watching"),
        Item("metron", "TrackMetron", "Metron"),
        Item("harbor-relay", "Relay", "Harbor Relay"),
        Item("comic-vine", "TrackComicVine", "Comic Vine"),
    )

    private const val PREFS = "harbor-settings-news"
    private const val SEEN = "seen"

    private var seen by mutableStateOf<Set<String>?>(null)

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(context: Context) {
        if (seen == null) seen = prefs(context).getStringSet(SEEN, null).orEmpty().toSet()
    }

    fun unseen(page: String): List<Item> = seen?.let(::unseen).orEmpty().filter { it.page == page }

    fun unseen(seen: Set<String>): List<Item> = items.filter { it.id !in seen }

    /** Something new waits in Settings: the side rail's gear says so, or your picture where Settings is in its menu. Not for TV or a kids profile. */
    @Composable
    fun waiting(): Boolean {
        if (Perf.isTv) return false
        follow()
        return KidsFilter.activeKid == null && seen?.let(::unseen).orEmpty().isNotEmpty()
    }

    /** Reads what was seen, once. */
    @Composable
    fun follow() {
        val context = LocalContext.current
        remember { load(context) }
    }

    fun markSeen(context: Context, page: String) = save(context, unseen(page))

    /** A first setup: everything is new to them, so nothing is tagged. */
    fun markAllSeen(context: Context) {
        load(context)
        save(context, items)
    }

    private fun save(context: Context, opened: List<Item>) {
        val before = seen ?: return
        val next = before + opened.map { it.id }
        if (next == before) return
        seen = next
        prefs(context).edit().putStringSet(SEEN, next).apply()
    }
}

/** The small mark for icons and your picture, where the word doesn't fit. */
@Composable
internal fun NewDot(modifier: Modifier = Modifier) {
    Box(modifier.size(12.dp).clip(CircleShape).background(HarborColors.Canvas).padding(2.dp).clip(CircleShape).background(HarborColors.Accent))
}

/** The titles to tag on the open settings page: what was new when it was opened. */
internal val LocalNewTitles = compositionLocalOf { emptySet<String>() }

@Composable
internal fun NewTag() {
    // Each language's own word, in one shape: some are saved in capitals, some aren't.
    val word = I18n.tr("New").lowercase().replaceFirstChar { it.uppercase() }
    Box(Modifier.clip(RoundedCornerShape(50)).background(HarborColors.Accent.copy(alpha = 0.16f)).padding(horizontal = 8.dp, vertical = 2.dp)) {
        Text(word, color = HarborColors.Accent, fontSize = 11.5.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** [content], with the tag behind it when [on]. */
@Composable
internal fun WithNewTag(on: Boolean, content: @Composable () -> Unit) {
    if (!on) return content()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f, fill = false)) { content() }
        NewTag()
    }
}

/** A setting's title, tagged while it's new. */
@Composable
internal fun NewTitle(title: String, content: @Composable () -> Unit) = WithNewTag(title in LocalNewTitles.current, content)
