package app.harbor.android.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import app.harbor.android.i18n.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.harbor.android.data.Meta
import app.harbor.android.data.Repository
import app.harbor.android.data.notifications.Reminder
import app.harbor.android.data.notifications.ReminderSound
import app.harbor.android.data.notifications.ReminderTone
import app.harbor.android.data.notifications.SystemNotifications
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Text
import app.harbor.android.ui.theme.solid

/** PC's "Remind me about" panel (reminder-button.tsx): new episodes, new seasons and the tone. */
@Composable
internal fun ReminderPanel(repository: Repository, meta: Meta, poster: String?, onClose: () -> Unit) {
    val context = LocalContext.current
    val existing = remember(meta.id) { repository.reminders.value.firstOrNull { it.id == meta.id } }
    var episodes by rememberSaveable(meta.id) { mutableStateOf(existing?.episodes ?: true) }
    var seasons by rememberSaveable(meta.id) { mutableStateOf(existing?.seasons ?: true) }
    var tone by rememberSaveable(meta.id) { mutableStateOf(existing?.tone ?: ReminderTone.Chime.id) }
    var allowed by remember { mutableStateOf(SystemNotifications.allowed(context)) }
    /** Saved, but Android doesn't let Harbor notify: the panel stays to say so. */
    var refused by rememberSaveable(meta.id) { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        allowed = SystemNotifications.allowed(context)
        onPauseOrDispose { }
    }
    DisposableEffect(Unit) { onDispose { ReminderSound.stop() } }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = SystemNotifications.allowed(context)
        if (allowed) onClose() else refused = true
    }
    fun save() {
        repository.setReminder(
            Reminder(meta.id, meta.name, poster, episodes, seasons, tone, existing?.createdAt ?: System.currentTimeMillis()),
        )
        app.harbor.android.i18n.I18n.toast(context, I18n.tr(if (existing != null) "Reminder updated" else "Reminder set"), Toast.LENGTH_SHORT).show()
        when {
            allowed -> onClose()
            canAsk(context) -> permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            else -> refused = true
        }
    }

    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
            PanelLabel("Remind me about", Modifier.weight(1f))
            if (existing != null) Text(
                "Remove", color = HeroActionDanger, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) {
                    repository.removeReminder(meta.id)
                    app.harbor.android.i18n.I18n.toast(context, I18n.tr("Reminder removed"), Toast.LENGTH_SHORT).show()
                    onClose()
                }.padding(horizontal = 8.dp, vertical = 8.dp),
            )
        }
        ReminderChoice("New episodes", "When a new episode airs", episodes) { episodes = it }
        ReminderChoice("New seasons", "When a new season premieres", seasons) { seasons = it }
        PanelLabel("Tone", Modifier.padding(top = 8.dp, bottom = 8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ReminderTone.entries.forEach { option ->
                val chosen = tone == option.id
                Box(
                    Modifier.weight(1f).heightIn(min = 40.dp).clip(RoundedCornerShape(12.dp))
                        .background(if (chosen) HarborColors.Raised else HarborColors.Ink.copy(alpha = 0.05f))
                        .border(1.dp, if (chosen) HeroMenuEdge else Color.Transparent, RoundedCornerShape(12.dp))
                        .selectable(chosen, role = Role.RadioButton) { tone = option.id; ReminderSound.play(context, option) }
                        .padding(horizontal = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(option.label, color = if (chosen) HarborColors.Ink else HarborColors.InkMuted, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        val ready = episodes || seasons
        Box(
            Modifier.padding(top = 12.dp).fillMaxWidth().heightIn(min = 44.dp)
                .solid(CircleShape, HarborColors.solid(if (ready) 1f else 0.4f)).clickable(enabled = ready, role = Role.Button) { save() }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(if (existing != null) "Save changes" else "Set reminder", color = HarborColors.OnSolid, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        }
        // Set earlier, or just now, while Android blocks Harbor's notifications: it would stay silent.
        if (!allowed && (refused || (existing != null && !canAsk(context)))) Column(
            Modifier.padding(top = 10.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(HeroActionDanger.copy(alpha = 0.12f))
                .clickable(role = Role.Button) { openNotificationSettings(context) }.padding(12.dp),
        ) {
            Text("Notifications are blocked", color = HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text("Allow them for Harbor in Android's settings.", color = HarborColors.InkMuted, fontSize = 12.sp)
        }
        Text("Harbor checks a few times a day, even while it's closed.", color = HarborColors.InkSubtle, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
    }
}

private fun canAsk(context: Context) = Build.VERSION.SDK_INT >= 33 &&
    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

@Composable
private fun PanelLabel(text: String, modifier: Modifier = Modifier) =
    Text(I18n.tr(text).uppercase(), color = HarborColors.InkSubtle, fontSize = 11.sp, fontWeight = FontWeight.Medium, letterSpacing = 1.3.sp, modifier = modifier)

@Composable
private fun ReminderChoice(label: String, detail: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).toggleable(on, role = Role.Checkbox, onValueChange = onChange).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.size(22.dp).clip(CircleShape).background(if (on) HarborColors.Accent.copy(alpha = 0.15f) else Color.Transparent)
                .border(1.5.dp, if (on) HarborColors.Accent else HarborColors.InkSubtle, CircleShape),
            contentAlignment = Alignment.Center,
        ) { if (on) Icon(Icons.Rounded.Check, null, tint = HarborColors.Accent, modifier = Modifier.size(14.dp)) }
        Column(Modifier.weight(1f)) {
            Text(label, color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(detail, color = HarborColors.InkSubtle, fontSize = 12.sp)
        }
    }
}
