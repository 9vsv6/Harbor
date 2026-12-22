package app.harbor.android.data.notifications

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.net.Uri
import app.harbor.android.MainActivity
import app.harbor.android.R
import app.harbor.android.i18n.I18n
import kotlinx.coroutines.flow.MutableStateFlow

/** Android's own notifications for new episodes, Harbor's community and app updates. */
internal object SystemNotifications {
    /** [sound] is a raw resource's name: Android keeps a channel's sound, and a resource's number changes between versions. */
    enum class Channel(val id: String, val label: String, val detail: String? = null, val sound: String? = null, val silent: Boolean = false) {
        Episodes("new-episodes", "New episodes"),
        Messages("harbor-messages", "Messages"),
        Social("harbor-social", "Harbor community"),
        Updates("app-updates", "App updates"),
        // Android ties a sound to its channel, so each tone has one.
        ReminderChime("reminders-chime", "Reminders", "Chime", sound = "reminder_chime"),
        ReminderPulse("reminders-pulse", "Reminders", "Pulse", sound = "reminder_pulse"),
        ReminderSilent("reminders-silent", "Reminders", "Silent", silent = true);

        val title: String get() = listOfNotNull(label, detail).joinToString(" · ") { I18n.tr(it) }
    }

    private const val ACTION = "app.harbor.android.OPEN_NOTIFICATION"
    private const val EXTRA = "target"
    private const val ID = 2

    /** A tapped notification's page, until the app has a screen to open it from. */
    val pending = MutableStateFlow<NotificationTarget?>(null)

    fun allowed(context: Context): Boolean = context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()

    /** True when [intent] came from one of these notifications. */
    fun receive(intent: Intent?): Boolean {
        if (intent?.action != ACTION) return false
        NotificationTarget.decode(intent.getStringExtra(EXTRA))?.let { pending.value = it }
        // Used up: the activity made again (a rotation) must not open it a second time.
        intent.action = null
        return true
    }

    /** [tag] names what it is about: the same tag replaces its notification. */
    fun post(context: Context, channel: Channel, tag: String, title: String, text: String?, target: NotificationTarget, at: Long = System.currentTimeMillis()) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return
        // Creating it again only renames it, after the display language changed.
        manager.createNotificationChannel(NotificationChannel(channel.id, channel.title, NotificationManager.IMPORTANCE_DEFAULT).apply {
            if (channel.silent) setSound(null, null)
            channel.sound?.let {
                setSound(
                    Uri.parse("android.resource://${context.packageName}/raw/$it"),
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
                )
            }
        })
        val intent = Intent(context, MainActivity::class.java).setAction(ACTION).putExtra(EXTRA, target.encode())
        val open = PendingIntent.getActivity(context, "${channel.id}:$tag".hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = Notification.Builder(context, channel.id)
            .setSmallIcon(R.drawable.set_bell)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setWhen(at)
            .setShowWhen(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .build()
        manager.notify(tag, ID, notification)
    }

    /** The bell was opened: what it lists needs no notification any more. */
    fun clearSocial(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        runCatching { manager.activeNotifications.filter { it.notification.channelId == Channel.Social.id }.forEach { manager.cancel(it.tag, it.id) } }
    }
}
