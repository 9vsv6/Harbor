package app.harbor.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.harbor.android.R
import app.harbor.android.data.Repository
import app.harbor.android.i18n.Text

/*
 * Optional sections, as Harbor PC's install features (src-tauri/src/install_features.rs: ebook,
 * manga; Anime is Harbor's hideAnime). PC picks them in its installer; Android has no installer,
 * so new users choose on setup's last page and existing users get a one-time pop-up after the update.
 * Phones and tablets only: TV has no Manga or eBooks.
 */

/** Anime, Manga, eBooks, Plugins and Live TV on/off rows, applied immediately; Manga on offers a backup to restore. */
@Composable
internal fun SectionsChooser(repository: Repository, modifier: Modifier = Modifier) {
    val settings by repository.settings.collectAsState()
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionRow(JumpGlyphs.anime, "Anime", "Anime view, seasonal rows and AniList / MAL tracking.", !settings.hideAnime) { on ->
            repository.updateSettings { it.copy(hideAnime = !on) }
        }
        SectionRow(R.drawable.nav_manga, "Manga", "Read manga from your sources and Mihon extensions.", settings.mangaEnabled) { on ->
            repository.updateSettings { it.copy(mangaGroup = it.mangaGroup.copy(mangaEnabled = on)) }
        }
        androidx.compose.animation.AnimatedVisibility(settings.mangaEnabled) {
            app.harbor.android.ui.manga.MihonRestoreRow(
                title = "Restore from Mihon or another app",
                body = "Bring your manga from Mihon, Tachiyomi, Komikku and other apps that save .tachibk backups.",
            )
        }
        SectionRow(R.drawable.nav_ebook, "eBooks", "Read eBooks, PDFs and light novels.", settings.ebooksEnabled) { on ->
            repository.updateSettings { it.copy(mangaGroup = it.mangaGroup.copy(ebooksEnabled = on)) }
        }
        NavSection(repository, settings, "plugins", R.drawable.set_puzzle, "Plugins", "Your installed plugins' pages. Shows once a plugin is installed.")
        NavSection(repository, settings, "live", R.drawable.nav_live, "Live TV", "Your own IPTV playlists, with a TV guide.")
    }
}

/** A section Settings > Sections hides by PC's nav id. */
@Composable
private fun NavSection(repository: Repository, settings: app.harbor.android.data.AppSettings, id: String, icon: Int, title: String, body: String) {
    SectionRow(icon, title, body, settings.navShown(id)) { on ->
        repository.updateSettings { s -> s.copy(mangaGroup = s.mangaGroup.copy(navHidden = if (on) s.navHidden - id else (s.navHidden + id).distinct())) }
    }
}

@Composable
private fun SectionRow(icon: Int, title: String, body: String, on: Boolean, onChange: (Boolean) -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape)
            .background(if (on) HarborColors.Accent.copy(alpha = 0.08f) else HarborColors.Canvas.copy(alpha = 0.35f))
            .border(1.dp, if (on) HarborColors.Accent.copy(alpha = 0.45f) else HarborColors.EdgeSoft, shape)
            .clickable { onChange(!on) }.padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(painterResource(icon), null, tint = if (on) HarborColors.Accent else HarborColors.InkMuted, modifier = Modifier.size(24.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(body, color = HarborColors.InkSubtle, fontSize = 12.5.sp, lineHeight = 17.sp)
        }
        Switch(
            checked = on, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = HarborColors.Accent, checkedThumbColor = HarborColors.Canvas),
        )
    }
}

/** One-time pop-up for people who finished setup before sections were optional. */
@Composable
internal fun SectionsPrompt(repository: Repository) {
    fun done() = repository.updateSettings { it.copy(mangaGroup = it.mangaGroup.copy(sectionsPromptSeen = true)) }
    Dialog(onDismissRequest = ::done, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val shape = RoundedCornerShape(18.dp)
        Column(
            Modifier.padding(20.dp).widthIn(max = 480.dp).fillMaxWidth().clip(shape)
                .background(HarborColors.Elevated).border(1.dp, HarborColors.EdgeSoft, shape).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("New: choose your sections", color = HarborColors.Ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "Harbor now has Manga and eBooks. Turn on the sections you want; you can change this any time in Settings.",
                color = HarborColors.InkMuted, fontSize = 14.sp, lineHeight = 20.sp,
            )
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) { SectionsChooser(repository) }
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                Box(
                    Modifier.height(44.dp).clip(RoundedCornerShape(50)).background(HarborColors.Ink)
                        .clickable { done() }.padding(horizontal = 24.dp),
                    contentAlignment = Alignment.Center,
                ) { Text("Done", color = HarborColors.Canvas, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}
