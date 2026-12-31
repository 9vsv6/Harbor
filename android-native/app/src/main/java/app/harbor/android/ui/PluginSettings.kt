package app.harbor.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.plugins.PluginPrefs
import app.harbor.android.data.plugins.Plugins
import app.harbor.android.i18n.Text

/** How plugins are used: the Settings tab of the plugin settings (PluginExtensionsScreen). */
@Composable
internal fun PluginUseSettings(prefs: PluginPrefs) {
    val cards = !app.harbor.android.perf.Perf.isTv
    if (cards) SettingsLabel("Sources")
    ToggleRow("Use plugins", "Pause or resume every plugin at once, without removing anything. The switch below decides where they are asked.", prefs.enabled) { v -> Plugins.setPrefs { it.copy(enabled = v) } }
    ToggleRow("Use plugins outside the Plugins page", "Let plugins be asked from a title's sources and the Play button too, not only on the Plugins page.", prefs.outsideTab) { v -> Plugins.setPrefs { it.copy(outsideTab = v) } }
    if (cards) ToggleRow("Show plugins in Search", "Search looks through your plugins too, and lists what each one finds. Plugins that can't search are left out.", prefs.inSearch) { v -> Plugins.setPrefs { it.copy(inSearch = v) } }
    ToggleRow("Plugins in Continue Watching", "Home's Continue Watching row shows what you're watching from plugins too. They are always on the Plugins page.", prefs.continueOnHome) { v -> app.harbor.android.data.plugins.Plugins.setPrefs { it.copy(continueOnHome = v) } }
    ToggleRow("Group by repository", "Show one source per repository in the picker instead of one per plugin. Useful when a repository ships many small providers.", prefs.groupByRepo) { v -> Plugins.setPrefs { it.copy(groupByRepo = v) } }
    if (cards) { WaitTime(); SettingsLabel("Posters") }
    ToggleRow("Show languages on plugin posters", "Badge Dub or Sub on a plugin's poster. Shown only when the plugin provides it.", prefs.posterLanguages) { v -> Plugins.setPrefs { it.copy(posterLanguages = v) } }
    ToggleRow("Show quality on plugin posters", "Badge the quality a plugin's listing names (HD, 4K, CAM). Shown only when the plugin provides it.", prefs.posterQuality) { v -> Plugins.setPrefs { it.copy(posterQuality = v) } }
    if (!cards) WaitTime()
}

@Composable
internal fun PluginAutoCheck(prefs: PluginPrefs) =
    ToggleRow("Check repositories daily", "Once a day, look for newer versions and show an Update button here. Harbor never installs an update by itself.", prefs.autoCheck) { v -> Plugins.setPrefs { it.copy(autoCheck = v) } }

@Composable
private fun WaitTime() {
    Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text("Wait time", color = HarborColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text("Each plugin's provider gets up to 25 seconds to answer a title's sources, and 20 seconds for a row or a search.", color = HarborColors.InkMuted, fontSize = 13.sp, lineHeight = 18.sp)
    }
}
