package app.harbor.android.ui.theme

import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.R
import app.harbor.android.data.AppSettings
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.CardRow
import app.harbor.android.ui.HGhostButton
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HarborDisplay
import app.harbor.android.ui.HarborHeading
import app.harbor.android.ui.RowText
import app.harbor.android.ui.SettingsFlow
import coil.compose.AsyncImage
import java.io.File

/** Harbor's name and mark: yours, else the theme's, else null for the usual ones. */
object HarborLogo {
    val mark: Any? get() = picture(HarborDisplay.settings.themeMark ?: HarborLook.theme.mark)
    val wordmark: Any? get() = picture(HarborDisplay.settings.themeWordmark ?: HarborLook.theme.wordmark)

    /** What Coil can load: it doesn't read data: addresses, so those are unpacked. */
    private fun picture(source: String?): Any? = when {
        source == null -> null
        source.startsWith("data:") -> runCatching {
            val body = source.substringAfter(',')
            if (source.substringBefore(',').endsWith("base64")) Base64.decode(body.trim(), Base64.DEFAULT) else android.net.Uri.decode(body).toByteArray()
        }.getOrNull()
        source.startsWith("https://") -> source
        source.startsWith("/") -> File(source)
        else -> null
    }
}

/** The mark at the top of the side bar. */
@Composable
fun HarborMark(modifier: Modifier) {
    val own = HarborLogo.theMark()
    var failed by remember(own) { mutableStateOf(false) }
    if (own != null && !failed) AsyncImage(own, "Harbor", modifier, contentScale = ContentScale.Fit, onError = { failed = true })
    else Icon(painterResource(R.drawable.harbor_mark), "Harbor", tint = HarborColors.Ink, modifier = modifier)
}

@Composable
private fun HarborLogo.theMark(): Any? {
    val source = HarborDisplay.settings.themeMark ?: HarborLook.theme.mark
    return remember(source) { mark }
}

/** Logo & app icon (logo-picker.tsx). */
@Composable
internal fun LogoTab(settings: AppSettings, set: SetSettings) {
    SettingsFlow {
        HarborHeading("Logo & app icon", "Your own Harbor name and mark, and the icon on your home screen.")
        LogoRow("Logo", "Shown when Harbor opens. A transparent PNG or WebP looks best.", "wordmark", settings.themeWordmark, 720, wide = true) { path ->
            set { s -> s.withTheme { it.copy(themeWordmark = path) } }
        }
        LogoRow("Mark", "The small one, at the top of the side bar and when Harbor opens.", "mark", settings.themeMark, 256, wide = false) { path ->
            set { s -> s.withTheme { it.copy(themeMark = path) } }
        }
    }
    if (!app.harbor.android.perf.Perf.isTv) AppIconPicker()
}

@Composable
private fun LogoRow(title: String, body: String, name: String, path: String?, longest: Int, wide: Boolean, onChange: (String?) -> Unit) {
    val picker = rememberPicturePicker(name, longest, opaque = false) { new -> path?.let { File(it).delete() }; onChange(new) }
    CardRow {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            RowText(title, body)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(if (wide) 140.dp else 56.dp, 56.dp).clip(RoundedCornerShape(10.dp)).background(HarborColors.Canvas).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(10.dp)).padding(8.dp), contentAlignment = Alignment.Center) {
                    when {
                        path != null -> AsyncImage(File(path), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                        wide -> NameText("Harbor", color = HarborColors.Ink, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, fontFamily = app.harbor.android.ui.HarborFonts.display(HarborDisplay.fontPair))
                        else -> Icon(painterResource(R.drawable.harbor_mark), null, tint = HarborColors.Ink, modifier = Modifier.size(34.dp))
                    }
                }
                HGhostButton(onClick = picker.pick, enabled = !picker.busy) { Text(if (path == null) "Upload" else "Replace") }
                if (path != null) HGhostButton(onClick = { onChange(null); File(path).delete() }) { Text("Reset") }
            }
        }
    }
}

@Composable
private fun AppIconPicker() {
    val context = LocalContext.current
    var current by remember { mutableStateOf(AppIcons.current(context)) }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        HarborHeading("App icon", "The one on your home screen changes when you leave Harbor. Some home screens take it off the page it was on; you'll find it in the app list.")
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = (maxWidth / 104.dp).toInt().coerceIn(3, 9)
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                AppIcons.all.chunked(columns).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { icon -> AppIconTile(icon, icon.id == current, Modifier.weight(1f)) { AppIcons.pick(context, icon.id); current = icon.id } }
                        repeat(columns - row.size) { Box(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppIconTile(icon: AppIcon, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(modifier.clip(RoundedCornerShape(14.dp)).clickable(enabled = !on, onClick = onClick).padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Box {
            // An icon's two layers, half as big again as what the home screen shows of them.
            Box(Modifier.size(72.dp).clip(shape).background(colorResource(icon.back)).border(if (on) 2.5.dp else 1.dp, if (on) HarborColors.Accent else HarborColors.EdgeSoft, shape)) {
                Image(painterResource(icon.front), null, Modifier.requiredSize(108.dp))
            }
            if (on) Box(Modifier.align(Alignment.TopEnd).size(22.dp).clip(CircleShape).background(HarborColors.Accent), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Check, "Selected", tint = HarborColors.OnAccent, modifier = Modifier.size(15.dp))
            }
        }
        NameText(icon.label, color = if (on) HarborColors.Ink else HarborColors.InkMuted, fontSize = 13.sp, lineHeight = 17.sp, textAlign = TextAlign.Center, fontWeight = FontWeight.Medium)
    }
}
