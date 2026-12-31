package app.harbor.android.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import app.harbor.android.MainActivity

internal object DownloadNotifications {
    private const val CHANNEL = "offline-downloads"

    fun progress(context: Context, item: SavedDownload, done: Long, total: Long) {
        val percent = if (total > 0) (done.coerceIn(0, total) * 100 / total).toInt() else 0
        notify(context, item, "Downloading", "active") {
            setOngoing(true)
            setProgress(100, percent, total <= 0)
        }
    }

    fun completed(context: Context, item: SavedDownload) =
        notify(context, item, "Download complete", "saved") { setAutoCancel(true) }

    /** A download that gave up (PC tells you through its download list and desktop notice). */
    fun failed(context: Context, item: SavedDownload) =
        notify(context, item, "Download failed", "saved") {
            setAutoCancel(true)
            setSmallIcon(android.R.drawable.stat_notify_error)
        }

    /** Asks for notification permission once, from the screen that started a download (Android 13+). */
    fun askPermission(context: Context) {
        var current: Context? = context
        while (current is android.content.ContextWrapper && current !is MainActivity) current = current.baseContext
        val activity = current as? MainActivity ?: return
        activity.runOnUiThread { activity.askForNotificationsOnce() }
    }

    fun dismiss(context: Context, id: Long, both: Boolean = false) {
        runCatching {
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.cancel("active-$id", 1)
            if (both) manager.cancel("saved-$id", 1)
        }
    }

    private fun notify(context: Context, item: SavedDownload, label: String, tag: String, build: Notification.Builder.() -> Unit) {
        runCatching {
            val manager = context.getSystemService(NotificationManager::class.java)
            if (!manager.areNotificationsEnabled()) return
            manager.createNotificationChannel(NotificationChannel(CHANNEL, app.harbor.android.i18n.I18n.tr("Downloads"), NotificationManager.IMPORTANCE_LOW))
            val launch = PendingIntent.getActivity(context, 0, Intent(context, app.harbor.android.HarborActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            val notification = Notification.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(item.title)
                .setContentText(app.harbor.android.i18n.I18n.tr(label))
                .setContentIntent(launch)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setOnlyAlertOnce(true)
                .apply(build).build()
            manager.notify("$tag-${item.downloadId}", 1, notification)
        }
    }
}
