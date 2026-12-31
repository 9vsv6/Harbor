package app.harbor.android.data.notifications

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.harbor.android.HarborApp
import app.harbor.android.data.AppUpdate
import app.harbor.android.data.CalendarItem
import app.harbor.android.data.Discover
import app.harbor.android.data.HarborPeople
import app.harbor.android.data.Meta
import app.harbor.android.data.Net
import app.harbor.android.data.NotificationSettings
import app.harbor.android.data.Repository
import app.harbor.android.i18n.I18n
import app.harbor.android.perf.Perf
import app.harbor.android.ui.bellText
import app.harbor.android.ui.heroText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/** The background checks, and how often each runs. */
internal enum class NotificationCheck(val minutes: Long) {
    Episodes(180), Social(30), Updates(1440);

    val work: String get() = "notifications-${name.lowercase(java.util.Locale.ROOT)}"
}

/** What each profile was already told, on this device. */
internal class NewsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("harbor_notification_news", Context.MODE_PRIVATE)

    fun episodes(profile: String): EpisodeNews.Log =
        prefs.getString("episodes.$profile", null)?.let { runCatching { Net.json.decodeFromString(EpisodeNews.Log.serializer(), it) }.getOrNull() } ?: EpisodeNews.Log()
    fun saveEpisodes(profile: String, log: EpisodeNews.Log) =
        prefs.edit().putString("episodes.$profile", Net.json.encodeToString(EpisodeNews.Log.serializer(), log)).apply()
    /** What the reminders on shows' pages told, apart from the library's own episodes. */
    fun reminders(profile: String): EpisodeNews.Log =
        prefs.getString("reminders.$profile", null)?.let { runCatching { Net.json.decodeFromString(EpisodeNews.Log.serializer(), it) }.getOrNull() } ?: EpisodeNews.Log()
    fun saveReminders(profile: String, log: EpisodeNews.Log) =
        prefs.edit().putString("reminders.$profile", Net.json.encodeToString(EpisodeNews.Log.serializer(), log)).apply()
    fun forgetEpisodes(profile: String) = prefs.edit().remove("episodes.$profile").apply()

    fun social(profile: String, account: String): SocialNews.Log =
        prefs.getString("social.$profile.$account", null)?.let { runCatching { Net.json.decodeFromString(SocialNews.Log.serializer(), it) }.getOrNull() } ?: SocialNews.Log()
    fun saveSocial(profile: String, account: String, log: SocialNews.Log) =
        prefs.edit().putString("social.$profile.$account", Net.json.encodeToString(SocialNews.Log.serializer(), log)).apply()

    var update: String?
        get() = prefs.getString("update", null)
        set(value) = prefs.edit().putString("update", value).apply()
}

internal object NotificationWork {
    /** The checks [settings] needs. A kids profile gets none, and the community's need a Harbor account. */
    fun wanted(settings: NotificationSettings, signedIn: Boolean, kids: Boolean, reminders: Boolean = false): Set<NotificationCheck> = if (kids) emptySet() else buildSet {
        if (settings.notifyEpisodes || reminders) add(NotificationCheck.Episodes)
        if (signedIn && (settings.notifyMessages || settings.notifySocial)) add(NotificationCheck.Social)
        if (settings.notifyUpdates) add(NotificationCheck.Updates)
    }

    /** Schedules and cancels the checks as the profile, its settings and its Harbor account change. */
    @OptIn(FlowPreview::class)
    suspend fun follow(context: Context, repository: Repository) {
        repository.ready.first { it }
        combine(repository.settings, repository.activeProfile, repository.accounts.harbor, repository.reminders) { settings, profile, harbor, reminders ->
            Triple(settings.notificationGroup, profile?.id, harbor?.user?.id) to reminders.isNotEmpty()
        }.distinctUntilChanged().debounce(800).collect { (choices, reminders) ->
            val (settings, _, account) = choices
            val wanted = wanted(settings, account != null, repository.activeKidConfig() != null, reminders)
            val profile = repository.loadedProfileId
            val news = NewsStore(context)
            // Off starts over: turning it on again must not tell everything since.
            if (!settings.notifyEpisodes) news.forgetEpisodes(profile)
            if (account != null && !(settings.notifyMessages && settings.notifySocial)) {
                var log = news.social(profile, account)
                if (!settings.notifyMessages) log = SocialNews.forget(log, MESSAGES)
                if (!settings.notifySocial) log = listOf(THEME, SOCIAL, REQUESTS).fold(log, SocialNews::forget)
                news.saveSocial(profile, account, log)
            }
            val manager = WorkManager.getInstance(context)
            for (check in NotificationCheck.entries) {
                if (check in wanted) manager.enqueueUniquePeriodicWork(check.work, ExistingPeriodicWorkPolicy.KEEP, request(check))
                else manager.cancelUniqueWork(check.work)
            }
        }
    }

    private fun request(check: NotificationCheck) =
        PeriodicWorkRequestBuilder<NotificationWorker>(check.minutes, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInputData(workDataOf(NotificationWorker.CHECK to check.name))
            .build()

    const val THEME = "theme"
    const val SOCIAL = "social"
    const val REQUESTS = "requests"
    const val MESSAGES = "messages"
}

class NotificationWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val check = NotificationCheck.entries.firstOrNull { it.name == inputData.getString(CHECK) } ?: return Result.failure()
        if (Perf.isTv || !SystemNotifications.allowed(applicationContext)) return Result.success()
        val repository = (applicationContext as HarborApp).repository
        withTimeoutOrNull(30_000) { repository.ready.first { it } } ?: return Result.retry()
        if (repository.activeKidConfig() != null) return Result.success()
        return try {
            when (check) {
                NotificationCheck.Episodes -> {
                    // One that didn't load must not keep the other from being told.
                    val reminded = attempt { reminders(repository) }
                    episodes(repository)
                    reminded.getOrThrow()
                }
                NotificationCheck.Social -> social(repository)
                NotificationCheck.Updates -> update(repository)
            }
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (runAttemptCount < 3) Result.retry() else Result.success()
        }
    }

    /** The shows with "Remind me" on, whether or not they are in the library. */
    private suspend fun reminders(repository: Repository) {
        val profile = repository.loadedProfileId
        val asked = repository.reminders.value
        if (asked.isEmpty()) return
        withTimeoutOrNull(45_000) { repository.addons.first { it.isNotEmpty() } } ?: throw java.io.IOException("No addons yet")
        val items = asked.chunked(MAX_SHOWS).flatMap { part -> aroundNow(repository, part.map { Meta(id = it.id, type = "series", name = it.name, poster = it.poster) }) }
        // Switched profile, or removed, while loading.
        if (repository.loadedProfileId != profile) return
        val reminders = repository.reminders.value.filter { r -> asked.any { it.id == r.id } }
        val news = NewsStore(applicationContext)
        val (log, fresh) = ReminderNews.step(
            news.reminders(profile), reminders,
            items.map { EpisodeNews.Released(it.videoId!!, it.meta.id, aired(it)) }, System.currentTimeMillis(),
        )
        news.saveReminders(profile, log)
        val ids = fresh.map { it.id }.toSet() - repository.deviceHistory.value.keys
        for (reminder in reminders) {
            val episodes = items.filter { it.videoId in ids && it.meta.id == reminder.id }.distinctBy { it.videoId }
                .map { ReminderNews.Episode(it.videoId!!, it.season ?: 1, it.episode ?: 0, aired(it)) }.sortedBy { it.at }
            val text = when (val told = ReminderNews.of(reminder, episodes)) {
                null -> continue
                is ReminderNews.News.Season -> heroText("Season {n} has started", "n" to told.season.toString())
                is ReminderNews.News.One -> heroText("S{s} E{e} is out now", "s" to told.season.toString(), "e" to told.episode.toString())
                is ReminderNews.News.Several -> heroText("{n} new episodes", "n" to told.count.toString())
            }
            SystemNotifications.post(
                applicationContext, ReminderTone.of(reminder.tone).channel, reminder.id, reminder.name, text,
                NotificationTarget(NotificationTarget.TITLE, profile, reminder.id, "series", reminder.name, reminder.poster), episodes.last().at,
            )
        }
    }

    /** The episodes of [shows] out in this month, and the last one while it's only days old. */
    private suspend fun aroundNow(repository: Repository, shows: List<Meta>): List<CalendarItem> {
        val today = LocalDate.now()
        return listOf(YearMonth.from(today.minusDays(3)), YearMonth.from(today)).distinct()
            .flatMap { Discover.libraryCalendar(shows, repository.metaAddons(), it) }
            .filter { it.videoId != null }
    }

    /** A bare date has no time: mid-morning, so nothing rings at midnight. */
    private fun aired(item: CalendarItem) = item.atMs ?: item.date.atTime(9, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private suspend fun episodes(repository: Repository) {
        val profile = repository.loadedProfileId
        if (!repository.settings.value.notificationGroup.notifyEpisodes) return
        if (repository.library.value.isNotEmpty()) repository.refreshLibraryIfStale()
        withTimeoutOrNull(45_000) { repository.addons.first { it.isNotEmpty() } } ?: throw java.io.IOException("No addons yet")
        // The library follows the addons; a profile without one goes on with its list.
        withTimeoutOrNull(20_000) { repository.library.first { it.isNotEmpty() } }
        val hideAnime = repository.settings.value.hideAnime
        val saved = if (repository.accounts.nuvioActive) repository.accounts.nuvioLibrary.value else repository.myList.value
        // Most recent first: the calendar looks at a limited number of shows.
        val shows = (repository.continueWatching.value.map { it.meta } +
            repository.library.value.filter { !it.removed && !it.temp }.sortedByDescending { it.state?.lastWatched ?: it.mtime.orEmpty() }.map { it.toMeta() } +
            saved)
            .filter { it.type == "series" && !(hideAnime && it.id.substringBefore(':') in ANIME) }
            .distinctBy { it.id }.take(MAX_SHOWS)
        if (shows.isEmpty()) return
        val items = aroundNow(repository, shows)
        // Switched profile, or turned off, while loading: these aren't theirs.
        if (repository.loadedProfileId != profile || !repository.settings.value.notificationGroup.notifyEpisodes) return
        val news = NewsStore(applicationContext)
        val (log, fresh) = EpisodeNews.step(
            news.episodes(profile), shows.map { it.id }.toSet() + items.map { it.meta.id },
            items.map { EpisodeNews.Released(it.videoId!!, it.meta.id, aired(it)) }, System.currentTimeMillis(),
        )
        news.saveEpisodes(profile, log)
        val ids = fresh.map { it.id }.toSet() - repository.deviceHistory.value.keys
        // A show with its own reminder is told by that one, with its tone.
        val reminded = repository.reminders.value.map { it.id }.toSet()
        items.filter { it.videoId in ids && it.meta.id !in reminded }.distinctBy { it.videoId }.groupBy { it.meta.id }.forEach { (showId, episodes) ->
            val latest = episodes.maxBy(::aired)
            val text = if (episodes.size == 1) latest.label else heroText("{n} new episodes", "n" to episodes.size.toString())
            SystemNotifications.post(
                applicationContext, SystemNotifications.Channel.Episodes, showId, latest.meta.name, text,
                NotificationTarget(NotificationTarget.TITLE, profile, showId, "series", latest.meta.name, latest.meta.poster), aired(latest),
            )
        }
    }

    private suspend fun social(repository: Repository) {
        val profile = repository.loadedProfileId
        val account = repository.accounts.harbor.value?.user?.id ?: return
        val settings = repository.settings.value.notificationGroup
        val theme = if (settings.notifySocial) attempt { repository.harborCall { HarborNotifications.theme(it.token) } }.getOrNull() else null
        val feed = if (settings.notifySocial) attempt { repository.harborCall { HarborNotifications.social(it.token) } }.getOrNull() else null
        val requests = if (settings.notifySocial) attempt { repository.harborCall { HarborPeople.pending(it.token) } }.getOrNull() else null
        val inbox = if (settings.notifyMessages) attempt { repository.harborCall { HarborPeople.inbox(it.token) } }.getOrNull() else null
        if (repository.loadedProfileId != profile || repository.accounts.harbor.value?.user?.id != account ||
            repository.settings.value.notificationGroup != settings) return
        val news = NewsStore(applicationContext)
        val bell = BellStore(applicationContext)
        val preferences = bell.preferences(account)
        val dismissed = bell.dismissed(account)
        var log = news.social(profile, account)
        fun fresh(source: String, keys: List<String>?): Set<String> {
            if (keys == null) return emptySet()
            val (next, new) = SocialNews.step(log, source, keys)
            log = next
            return new
        }
        val newItems = fresh(NotificationWork.THEME, theme?.map { it.id }) + fresh(NotificationWork.SOCIAL, feed?.map { it.id })
        val newRequests = fresh(NotificationWork.REQUESTS, requests?.map { it.edgeId })
        val newMessages = fresh(NotificationWork.MESSAGES, inbox?.conversations?.map(::messageKey))
        // Saved first: a notification told twice is worse than one lost to a crash here.
        news.saveSocial(profile, account, log)

        val items = (theme.orEmpty() + feed.orEmpty()).filter {
            it.id in newItems && !it.read && it.id !in dismissed && it.kind != "friend-request" && BellCategories.enabled(it, preferences)
        }
        val people = if (BellCategories.on("friend_requests", preferences)) requests.orEmpty().filter { it.edgeId in newRequests } else emptyList()
        val toBell = NotificationTarget(NotificationTarget.BELL, profile)
        if (items.size + people.size > MAX_SINGLE) {
            SystemNotifications.post(applicationContext, SystemNotifications.Channel.Social, "summary", "Harbor",
                heroText("{n} new notifications", "n" to (items.size + people.size).toString()), toBell)
        } else {
            people.forEach { SystemNotifications.post(applicationContext, SystemNotifications.Channel.Social, "f:${it.edgeId}", I18n.tr("Friend request"), it.name, toBell) }
            items.forEach { item ->
                val text = bellText(item)
                SystemNotifications.post(applicationContext, SystemNotifications.Channel.Social, item.id, text.heading, text.detail, toBell, item.at.takeIf { it > 0 } ?: System.currentTimeMillis())
            }
        }
        inbox?.conversations?.filter { messageKey(it) in newMessages && it.unread > 0 && !it.lastMine && !it.muted }?.forEach { chat ->
            SystemNotifications.post(applicationContext, SystemNotifications.Channel.Messages, chat.id, chat.other?.name ?: I18n.tr("New message"), chat.last,
                NotificationTarget(NotificationTarget.CHAT, profile, chat.id, name = chat.other?.name))
        }
    }

    private fun messageKey(chat: HarborPeople.Conversation) = "${chat.id}@${chat.at}"

    private suspend fun update(repository: Repository) {
        if (!repository.settings.value.notificationGroup.notifyUpdates) return
        val release = AppUpdate.newRelease(applicationContext) ?: return
        val news = NewsStore(applicationContext)
        if (news.update == release.version) return
        news.update = release.version
        SystemNotifications.post(applicationContext, SystemNotifications.Channel.Updates, "update",
            heroText("Harbor {version} is available", "version" to release.version), I18n.tr("Tap to update."),
            NotificationTarget(NotificationTarget.UPDATE, repository.loadedProfileId))
    }

    internal companion object {
        const val CHECK = "check"
        private const val MAX_SINGLE = 4
        private const val MAX_SHOWS = 60
        private val ANIME = setOf("kitsu", "mal", "anilist")
    }
}
