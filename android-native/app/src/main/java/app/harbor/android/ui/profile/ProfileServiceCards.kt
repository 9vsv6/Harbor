package app.harbor.android.ui.profile

import app.harbor.android.ui.theme.HarborGlass
import app.harbor.android.ui.theme.glass
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import app.harbor.android.i18n.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Link
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.R
import app.harbor.android.data.*
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.Tracker
import app.harbor.android.ui.TrackersPanel
import kotlinx.serialization.json.*

@Composable
internal fun ProfileServiceMark(service: String, size: androidx.compose.ui.unit.Dp) {
    Image(painterResource(if (service == "Simkl") R.drawable.logo_simkl else R.drawable.logo_letterboxd), null,
        modifier = Modifier.size(size).clip(RoundedCornerShape(maxOf(6.dp, size * .26f))))
}

/** PC service-card Shell: 16px header gutters, full-width 86px identity, 8px corners. */
@Composable
internal fun ProfileServiceShell(service: String, hideTitle: Boolean, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(8.dp), HarborColors.Surface, HarborColors.EdgeSoft)) {
        if (!hideTitle) Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ProfileServiceMark(service, 20.dp)
            Text(service.uppercase(), color = HarborColors.InkSubtle, fontSize = 12.sp, letterSpacing = 1.44.sp)
        }
        content()
    }
}

/** PC simkl-card.tsx / letterboxd-card.tsx: Simkl's owner reads and publishes, visitors use the snapshot; Letterboxd's card is only the owner's, from the username in Settings. */
@Composable
internal fun ProfileServiceCards(repository: Repository, actor: ProfileAccount, owner: Boolean, raw: JsonObject?) {
    val settings by repository.settings.collectAsState()
    val trackers by repository.trackers.collectAsState()
    var manage by remember { mutableStateOf<Tracker?>(null) }
    val hideTitle = (owner || raw?.flag("customEnabled") == true) && raw?.flag("hideCardTitles") == true
    // Earlier versions published the Letterboxd card: take it back.
    if (owner && raw?.get("letterboxd") is JsonObject) LaunchedEffect(actor) {
        profileResult { actor.write { HarborProfileSettings.patch(buildJsonObject { put("letterboxd", JsonNull) }, it) } }
    }
    listOf("simkl" to Tracker.Simkl).forEach { (key, tracker) ->
        val enabled = settings.showSimklCard
        if (!owner) {
            (raw?.get(key) as? JsonObject)?.let { ProfilePublishedService(tracker.label, it, false, hideTitle = hideTitle) }
        } else if (enabled) androidx.compose.runtime.key(key, actor) {
            var data by remember { mutableStateOf<JsonObject?>(null) }
            var loading by remember { mutableStateOf(true) }
            var error by remember { mutableStateOf<String?>(null) }
            var retry by remember { mutableIntStateOf(0) }
            val auth = trackers.simkl
            LaunchedEffect(auth, retry) {
                loading = true; error = null; data = null
                profileResult {
                    val next = profileSimklSnapshot(repository)
                    actor.assertCurrent()
                    check(repository.trackers.value.simkl == auth && repository.settings.value.showSimklCard)
                    actor.write { HarborProfileSettings.patch(buildJsonObject { put(key, next ?: JsonNull) }, it) }
                    data = next
                }.onFailure { error = "Could not reach Simkl." }
                loading = false
            }
            val current = data
            if (current != null) ProfilePublishedService(tracker.label, current, true, hideTitle = hideTitle,
                onManage = { manage = tracker })
            else ProfileServiceShell(tracker.label, hideTitle) {
                Column(Modifier.fillMaxWidth().heightIn(min = 172.dp).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically)) {
                    when {
                        loading -> CircularProgressIndicator(Modifier.size(24.dp), color = HarborColors.Accent)
                        error != null -> { ProfileError(error); ProfileAction("Try again") { retry++ } }
                        else -> {
                            ProfileServiceMark(tracker.label, 44.dp)
                            Text("Link Simkl and everything you watch shows up right here.", color = HarborColors.InkMuted, fontSize = 13.5.sp,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                            Button(onClick = { manage = tracker }, modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                                shape = RoundedCornerShape(6.dp), colors = ButtonDefaults.buttonColors(containerColor = HarborColors.Solid, contentColor = HarborColors.OnSolid)) {
                                Icon(Icons.Rounded.Link, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(8.dp)); Text(app.harbor.android.i18n.I18n.with("Connect {name}", tracker.label), fontSize = 14.sp)
                            }
                        }
                    }
                }
            }
        }
    }
    if (owner && settings.showLetterboxdCard) LetterboxdCard(settings.letterboxd.username.trim(), hideTitle) { manage = Tracker.Letterboxd }
    manage?.let { tracker -> ProfileModal(tracker.label, { manage = null }, maxWidth = 640.dp) {
        Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState())) {
            TrackersPanel(repository, settings, repository::updateSettings, only = tracker)
        }
    } }
}

/** PC letterboxd-card.tsx: built from the username in Settings; nothing is uploaded. */
@Composable
internal fun LetterboxdCard(username: String, hideTitle: Boolean, onSettings: (() -> Unit)?) {
    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    ProfileServiceShell("Letterboxd", hideTitle) {
        if (username.isNotEmpty()) Row(
            Modifier.fillMaxWidth().heightIn(min = 86.dp).background(if (HarborGlass.on) androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.16f) else HarborColors.Canvas.copy(alpha = 0.4f))
                .clickable { runCatching { uri.openUri("https://letterboxd.com/${HarborSocial.enc(username)}/") } }.padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            ProfileServiceMark("Letterboxd", 54.dp)
            app.harbor.android.i18n.NameText(username, color = HarborColors.Ink, fontSize = 19.sp, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        } else Column(
            Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            ProfileServiceMark("Letterboxd", 44.dp)
            Text("Add your Letterboxd username to link your profile here.", color = HarborColors.InkMuted, fontSize = 13.5.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            onSettings?.let { open ->
                Button(onClick = open, modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp), shape = RoundedCornerShape(6.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = HarborColors.Solid, contentColor = HarborColors.OnSolid)) { Text("Open settings", fontSize = 14.sp) }
            }
        }
    }
}
