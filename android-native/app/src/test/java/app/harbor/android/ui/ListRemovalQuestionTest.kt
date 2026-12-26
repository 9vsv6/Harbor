package app.harbor.android.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ListRemovalQuestionTest {
    @Test fun asksOnlyForAnilistAndMyAnimeList() {
        assertTrue(requiresListRemovalQuestion("AniList"))
        assertTrue(requiresListRemovalQuestion("MyAnimeList"))
        assertFalse(requiresListRemovalQuestion("Simkl"))
        assertFalse(requiresListRemovalQuestion("Trakt"))
        assertFalse(requiresListRemovalQuestion("PMDB"))
        assertFalse(requiresListRemovalQuestion("PublicMetaDB"))
        assertFalse(requiresListRemovalQuestion(""))
    }

    @Test fun formatsTitleAndBodyWithServiceName() {
        assertEquals("Remove from AniList?", listRemovalTitle("AniList"))
        assertEquals("Remove from MyAnimeList?", listRemovalTitle("MyAnimeList"))
        assertEquals(
            "AniList keeps your progress, score and notes in the list entry. Removing it deletes them too.",
            listRemovalBody("AniList"),
        )
        assertEquals(
            "MyAnimeList keeps your progress, score and notes in the list entry. Removing it deletes them too.",
            listRemovalBody("MyAnimeList"),
        )
    }

    @Test fun confirmGuardRunsActionOnlyOnce() {
        val guard = ListRemovalConfirmGuard()
        var count = 0
        assertFalse(guard.confirmed)
        assertTrue(guard.confirm { count++ })
        assertTrue(guard.confirmed)
        assertFalse(guard.confirm { count++ })
        assertFalse(guard.confirm { count++ })
        assertEquals(1, count)
    }
}
