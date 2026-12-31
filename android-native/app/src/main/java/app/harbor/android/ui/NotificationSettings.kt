package app.harbor.android.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.harbor.android.data.NotificationSettings
import app.harbor.android.data.Repository
import app.harbor.android.data.notifications.BellCategories
import app.harbor.android.data.notifications.NotificationCenter
import app.harbor.android.data.notifications.SystemNotifications

/** Settings, Notifications: this device's own notifications, then what the bell lists. */
@Composable
internal fun NotificationSettingsPage(repository: Repository) {
    val context = LocalContext.current
    val settings by repository.settings.collectAsState()
    val bell by NotificationCenter.state.collectAsState()
    val choices = settings.notificationGroup
    var allowed by remember { mutableStateOf(SystemNotifications.allowed(context)) }
    // Allowed or blocked in Android's settings meanwhile.
    LifecycleResumeEffect(Unit) {
        allowed = SystemNotifications.allowed(context)
        onPauseOrDispose { }
    }
    var refused by rememberSaveable { mutableStateOf(false) }
    /** The switch waiting for Android's answer. */
    var asked by rememberSaveable { mutableStateOf<String?>(null) }
    fun save(name: String, on: Boolean) = repository.updateSettings { it.copy(notificationGroup = it.notificationGroup.with(name, on)) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val name = asked
        asked = null
        allowed = SystemNotifications.allowed(context)
        if (granted && allowed) { if (name != null) save(name, true) } else refused = true
    }
    fun turn(name: String, on: Boolean) {
        val canAsk = Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        when {
            !on || allowed -> save(name, on)
            canAsk -> { asked = name; permission.launch(Manifest.permission.POST_NOTIFICATIONS) }
            else -> refused = true
        }
    }

    SettingsSection("Android notifications", "Android notifications from Harbor. Choose what it may tell you about.") {
        if (!allowed && (refused || choices.any)) LinkRow("Notifications are blocked", "Allow them for Harbor in Android's settings.") { openNotificationSettings(context) }
        ToggleRow("New episodes", "When an episode of a show in your library or Continue watching comes out.", choices.notifyEpisodes) { turn("episodes", it) }
        if (bell.account != null) {
            ToggleRow("Messages", "When someone sends you a message on Harbor.", choices.notifyMessages) { turn("messages", it) }
            ToggleRow("Harbor community", "Friend requests, reviews, groups and the other kinds you leave on below.", choices.notifySocial) { turn("social", it) }
        }
        ToggleRow("App updates", "When a new version of Harbor is out.", choices.notifyUpdates) { turn("updates", it) }
    }
    if (bell.account != null) {
        SettingsSection("Inside Harbor", "Choose what your notifications list. What you turn off doesn't count on your picture.") {
            if (bell.syncFailed) SyncFailed()
        }
        BellCategories.shown.groupBy { it.group }.forEach { (group, categories) ->
            SettingsGroup {
                SettingsLabel(group)
                categories.forEach { c -> ToggleRow(c.label, null, BellCategories.on(c.id, bell.preferences)) { NotificationCenter.setPreference(repository, c.id, it) } }
            }
        }
    }
}

private fun NotificationSettings.with(name: String, on: Boolean) = when (name) {
    "episodes" -> copy(notifyEpisodes = on)
    "messages" -> copy(notifyMessages = on)
    "social" -> copy(notifySocial = on)
    else -> copy(notifyUpdates = on)
}

internal fun openNotificationSettings(context: Context) {
    runCatching {
        context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
