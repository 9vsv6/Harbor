package app.harbor.android.data.notifications

import app.harbor.android.data.AppSettings
import app.harbor.android.data.HarborPeople
import app.harbor.android.data.Net
import app.harbor.android.data.NotificationSettings
import app.harbor.android.data.encodeSettings
import app.harbor.android.data.savedSettings
import app.harbor.android.ui.bellText
import app.harbor.android.ui.bellTime
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationsTest {
    private fun json(text: String) = Net.json.parseToJsonElement(text)
    private fun social(type: String, extra: String = "") =
        HarborNotifications.parseSocial(json("""{"notifications":[{"id":"1","type":"$type","createdAt":"2026-01-02T03:04:05Z","read":false$extra}]}""")).single()

    private val hour = 3_600_000L
    private val day = 24 * hour
    private val now = 1_800_000_000_000L
    private fun ep(id: String, at: Long, show: String = "tt1") = EpisodeNews.Released(id, show, at)

    @Test fun parsesBothFeeds() {
        val theme = HarborNotifications.parseTheme(json("""{"notifications":[{"id":1,"type":"downloads","themeId":"x","themeName":"Dusk","count":100,"actor":null,"createdAt":1700000000,"read":true},{"type":"stars"}]}""")).single()
        assertEquals("t:1", theme.id)
        assertEquals(1_700_000_000_000L, theme.at)
        assertTrue(theme.read)
        assertEquals("Dusk hit 100 downloads", bellText(theme).detail)

        val review = social("review_comment", ""","data":{"actor":{"name":"Ann","handle":"ann"},"titleName":"Dune","posterUrl":"/p.jpg"}""")
        assertEquals("s:1", review.id)
        assertEquals("/p.jpg", review.cover)
        assertEquals("Ann commented on your review of Dune", bellText(review).detail)
        assertEquals(java.time.Instant.parse("2026-01-02T03:04:05Z").toEpochMilli(), review.at)
        assertTrue(HarborNotifications.parseSocial(null).isEmpty())
        assertTrue(HarborNotifications.parseSocial(json("[]")).isEmpty())
    }

    @Test fun mapsKindsToCategories() {
        assertEquals("friend_requests", BellCategories.of(social("friend-request")))
        assertEquals("friend_accepted", BellCategories.of(social("friend-request", ""","title":"Request accepted"""")))
        assertEquals("badges", BellCategories.of(social("badge-earned")))
        assertEquals("profile_comments", BellCategories.of(social("comment")))
        assertEquals("other", BellCategories.of(social("something-new")))
        assertFalse(BellCategories.enabled(social("direct_message"), emptyMap()))
        assertFalse(BellCategories.enabled(social("mention"), mapOf("mentions" to false)))
        assertTrue(BellCategories.enabled(social("mention"), emptyMap()))
    }

    @Test fun preferencesKeepWhatThisVersionDoesNotKnow() {
        val parsed = BellCategories.parse(json("""{"preferences":{"mentions":false,"future":false}}"""))
        val sent = BellCategories.encode(parsed)
        assertEquals("false", sent["mentions"].toString())
        assertEquals("false", sent["future"].toString())
        assertEquals("true", sent["game_sources"].toString())
        assertEquals(BellCategories.all.size + 1, sent.size)
    }

    @Test fun badgeCountsUnreadAndRequests() {
        val read = social("mention").copy(id = "s:2", read = true)
        val pending = HarborPeople.Pending("e", "bob", "Bob", null, "")
        val state = BellState("me", items = listOf(social("mention"), read, social("friend-request").copy(id = "s:3")), pending = listOf(pending))
        assertEquals(2, state.unread)
        assertEquals(2, state.visible.size)
        assertEquals(1, state.copy(dismissed = setOf("s:1")).unread)
        assertEquals(1, state.copy(preferences = mapOf("friend_requests" to false)).unread)
    }

    @Test fun firstEpisodeCheckIsSilentThenEachIsToldOnce() {
        val aired = ep("a", now - hour)
        val coming = ep("b", now + hour)
        val (first, none) = EpisodeNews.step(EpisodeNews.Log(), setOf("tt1"), listOf(aired, coming), now)
        assertTrue(none.isEmpty())
        val (second, told) = EpisodeNews.step(first, setOf("tt1"), listOf(aired, coming), now + 2 * hour)
        assertEquals(listOf("b"), told.map { it.id })
        assertTrue(EpisodeNews.step(second, setOf("tt1"), listOf(aired, coming), now + 5 * hour).second.isEmpty())
    }

    @Test fun aNewShowAndAMissingLibraryDoNotFlood() {
        val (log, _) = EpisodeNews.step(EpisodeNews.Log(), setOf("tt1"), emptyList(), now)
        // The library didn't load once; tt1 keeps its place, and tt2 starts from when it was added.
        val (gap, _) = EpisodeNews.step(log, emptySet(), emptyList(), now + hour)
        val (_, told) = EpisodeNews.step(gap, setOf("tt1", "tt2"), listOf(ep("a", now + hour), ep("c", now + hour, "tt2")), now + 2 * hour)
        assertEquals(listOf("a"), told.map { it.id })
        assertTrue(EpisodeNews.step(log, setOf("tt1"), listOf(ep("old", now + day)), now + 5 * day).second.isEmpty())
    }

    @Test fun aReminderTellsWhatAiredSinceItWasSetOnce() {
        val reminder = Reminder("tt1", "Show", createdAt = now)
        val released = listOf(ep("old", now - hour), ep("new", now + hour), ep("later", now + 9 * hour), ep("other", now + hour, "tt2"))
        val (log, told) = ReminderNews.step(EpisodeNews.Log(), listOf(reminder), released, now + 2 * hour)
        assertEquals(listOf("new"), told.map { it.id })
        assertTrue(ReminderNews.step(log, listOf(reminder), released, now + 3 * hour).second.isEmpty())
        // Removed and set again: only what airs from then on.
        assertEquals(listOf("later"), ReminderNews.step(log, listOf(reminder.copy(createdAt = now + 4 * hour)), released, now + 10 * hour).second.map { it.id })
    }

    @Test fun aReminderTellsOnlyWhatWasAskedFor() {
        fun e(season: Int, episode: Int) = ReminderNews.Episode("tt1:$season:$episode", season, episode, now)
        val both = Reminder("tt1", "Show")
        assertEquals(ReminderNews.News.Season(2), ReminderNews.of(both, listOf(e(2, 1), e(2, 2))))
        assertEquals(ReminderNews.News.One(2, 3), ReminderNews.of(both, listOf(e(2, 3))))
        assertEquals(ReminderNews.News.Several(2), ReminderNews.of(both, listOf(e(2, 3), e(2, 4))))
        assertNull(ReminderNews.of(both.copy(episodes = false), listOf(e(2, 3))))
        assertEquals(ReminderNews.News.One(2, 1), ReminderNews.of(both.copy(seasons = false), listOf(e(2, 1))))
        assertNull(ReminderNews.of(both, emptyList()))
    }

    @Test fun socialSourcesRememberTheirFirstAnswer() {
        val (first, none) = SocialNews.step(SocialNews.Log(), "social", listOf("1", "2"))
        assertTrue(none.isEmpty())
        val (second, new) = SocialNews.step(first, "social", listOf("3", "2"))
        assertEquals(setOf("3"), new)
        assertTrue(SocialNews.step(second, "social", listOf("1", "3")).second.isEmpty())
        assertTrue(SocialNews.step(second, "messages", listOf("9")).second.isEmpty())
        assertTrue(SocialNews.step(SocialNews.forget(second, "social"), "social", listOf("4")).second.isEmpty())
        // An empty first answer is an answer: the next one is news.
        val (empty, _) = SocialNews.step(SocialNews.Log(), "social", emptyList())
        assertEquals(setOf("5"), SocialNews.step(empty, "social", listOf("5")).second)
    }

    @Test fun targetsAreChecked() {
        val title = NotificationTarget(NotificationTarget.TITLE, "main", "tt1", "series", "Show")
        assertEquals(title, NotificationTarget.decode(title.encode()))
        assertNull(NotificationTarget.decode(title.copy(type = "other").encode()))
        assertNull(NotificationTarget.decode(title.copy(id = null).encode()))
        assertNull(NotificationTarget.decode(title.copy(page = "settings").encode()))
        assertNull(NotificationTarget.decode("nonsense"))
        assertNull(NotificationTarget.decode(null))
    }

    @Test fun checksFollowTheSettings() {
        val all = NotificationSettings(true, true, true, true)
        assertEquals(NotificationCheck.entries.toSet(), NotificationWork.wanted(all, signedIn = true, kids = false))
        assertEquals(setOf(NotificationCheck.Episodes, NotificationCheck.Updates), NotificationWork.wanted(all, signedIn = false, kids = false))
        assertTrue(NotificationWork.wanted(all, signedIn = true, kids = true).isEmpty())
        assertTrue(NotificationWork.wanted(NotificationSettings(), signedIn = true, kids = false).isEmpty())
        // A reminder needs the episode check, whatever the settings say.
        assertEquals(setOf(NotificationCheck.Episodes), NotificationWork.wanted(NotificationSettings(), signedIn = false, kids = false, reminders = true))
        assertTrue(NotificationWork.wanted(NotificationSettings(), signedIn = false, kids = true, reminders = true).isEmpty())
    }

    @Test fun settingsAreOffAndSavedFlat() {
        assertFalse(AppSettings().notificationGroup.any)
        val on = AppSettings(notificationGroup = NotificationSettings(notifyEpisodes = true))
        val saved = encodeSettings(on)
        assertFalse("notificationGroup" in (json(saved) as JsonObject))
        assertEquals(on.notificationGroup, savedSettings(saved).notificationGroup)
    }

    @Test fun timesReadAsOnPc() {
        assertEquals("just now", bellTime(now - 5_000, now))
        assertEquals("5m ago", bellTime(now - 5 * 60_000, now))
        assertEquals("3h ago", bellTime(now - 3 * hour, now))
        assertEquals("6d ago", bellTime(now - 6 * day, now))
        assertEquals("2w ago", bellTime(now - 15 * day, now))
    }
}
