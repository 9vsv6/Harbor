package app.harbor.android.ui

import app.harbor.android.data.notifications.BellItem
import app.harbor.android.i18n.I18n

/** A notification's words (PC notification-rows.tsx): what happened, and to what. */
internal data class BellText(val heading: String, val detail: String?)

internal fun bellText(item: BellItem): BellText {
    val who = item.actor ?: I18n.tr("Someone")
    if (item.theme) {
        val name = item.text("name").orEmpty()
        val count = item.text("count") ?: "0"
        return when (item.kind) {
            "comment" -> BellText(I18n.tr("New comment"), heroText("{actor} commented on {name}", "actor" to who, "name" to name))
            "downloads" -> BellText(I18n.tr("Downloads milestone"), heroText("{name} hit {count} downloads", "name" to name, "count" to count))
            "stars" -> BellText(I18n.tr("Ratings milestone"), heroText("{name} reached {count} five-star ratings", "name" to name, "count" to count))
            else -> BellText(I18n.tr("Notification"), name.ifEmpty { null })
        }
    }
    val said = listOfNotNull(item.title, item.body).distinct().joinToString("\n").ifEmpty { null }
    val title = item.text("titleName")
    return when (item.kind) {
        "badge-received" -> {
            val badge = item.text("name") ?: item.text("badge") ?: item.text("badgeName")
            BellText(
                if (badge != null) heroText("You earned the {name} badge", "name" to badge) else I18n.tr("You earned a new badge"),
                I18n.tr("Congrats! Tap to view your badges."),
            )
        }
        "friend-accepted" -> BellText(I18n.tr("Friend request accepted"), item.body ?: item.title)
        "review_reaction" -> BellText(I18n.tr("Liked your review"), title?.let { heroText("{actor} liked your review of {title}", "actor" to who, "title" to it) } ?: said)
        "review_comment" -> BellText(I18n.tr("Commented on your review"), title?.let { heroText("{actor} commented on your review of {title}", "actor" to who, "title" to it) } ?: said)
        "comment" -> BellText(I18n.tr("New comment"), said)
        "mention" -> BellText(I18n.tr("You were mentioned"), said)
        "group-added", "group-invite" -> BellText(I18n.tr("Group invite"), said)
        "group-post" -> BellText(I18n.tr("New group post"), said)
        "diagnostics-request" -> BellText(I18n.tr("Diagnostics requested"), said)
        "system", "stremio_rebound" -> BellText(I18n.tr("Message from Harbor"), said)
        else -> BellText(item.title ?: I18n.tr("Notification"), item.body)
    }
}

/** "5m ago", as PC's bell. */
internal fun bellTime(at: Long, now: Long = System.currentTimeMillis()): String {
    if (at <= 0) return ""
    val minutes = ((now - at) / 60_000).coerceAtLeast(0)
    fun ago(template: String, n: Long) = heroText(template, "n" to n.toString())
    return when {
        minutes < 1 -> I18n.tr("just now")
        minutes < 60 -> ago("{n}m ago", minutes)
        minutes < 1440 -> ago("{n}h ago", minutes / 60)
        minutes < 10_080 -> ago("{n}d ago", minutes / 1440)
        else -> ago("{n}w ago", minutes / 10_080)
    }
}
