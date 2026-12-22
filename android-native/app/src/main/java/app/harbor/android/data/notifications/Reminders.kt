package app.harbor.android.data.notifications

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import app.harbor.android.R
import kotlinx.serialization.Serializable

/** The sound a reminder makes: PC's three. Kept by [id], as PC names them. */
internal enum class ReminderTone(val id: String, val label: String, val sound: Int?, val channel: SystemNotifications.Channel) {
    Chime("chime", "Chime", R.raw.reminder_chime, SystemNotifications.Channel.ReminderChime),
    Pulse("pulse", "Pulse", R.raw.reminder_pulse, SystemNotifications.Channel.ReminderPulse),
    Silent("silent", "Silent", null, SystemNotifications.Channel.ReminderSilent);

    companion object {
        fun of(id: String) = entries.firstOrNull { it.id == id } ?: Chime
    }
}

/** "Remind me" on a show's page (PC src/lib/reminders.ts). */
@Serializable
data class Reminder(
    val id: String,
    val name: String,
    val poster: String? = null,
    val episodes: Boolean = true,
    val seasons: Boolean = true,
    val tone: String = "chime",
    /** What aired before this is not news. */
    val createdAt: Long = 0,
)

/** Decides what a reminder tells (PC src/lib/reminders-runner.tsx). */
internal object ReminderNews {
    data class Episode(val id: String, val season: Int, val episode: Int, val at: Long)

    sealed interface News {
        data class Season(val season: Int) : News
        data class One(val season: Int, val episode: Int) : News
        data class Several(val count: Int) : News
    }

    fun step(log: EpisodeNews.Log, reminders: List<Reminder>, released: List<EpisodeNews.Released>, now: Long): Pair<EpisodeNews.Log, List<EpisodeNews.Released>> {
        val since = reminders.associate { it.id to it.createdAt }
        return EpisodeNews.step(EpisodeNews.Log(since, log.told), since.keys, released, now)
    }

    /** A season's first episode is told as the season; null when what's new isn't what was asked for. */
    fun of(reminder: Reminder, fresh: List<Episode>): News? {
        val premiere = fresh.filter { it.episode == 1 }.maxByOrNull { it.season }
        return when {
            fresh.isEmpty() -> null
            reminder.seasons && premiere != null -> News.Season(premiere.season)
            !reminder.episodes -> null
            fresh.size == 1 -> News.One(fresh[0].season, fresh[0].episode)
            else -> News.Several(fresh.size)
        }
    }
}

/** Plays a tone when it's picked, so you hear what you choose. */
internal object ReminderSound {
    private var playing: MediaPlayer? = null

    fun play(context: Context, tone: ReminderTone) {
        stop()
        val sound = tone.sound ?: return
        val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        playing = runCatching { MediaPlayer.create(context.applicationContext, sound, attributes, 0) }.getOrNull()?.apply {
            setOnCompletionListener { stop() }
            start()
        }
    }

    fun stop() {
        playing?.release()
        playing = null
    }
}
