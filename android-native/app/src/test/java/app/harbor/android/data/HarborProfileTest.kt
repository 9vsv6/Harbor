package app.harbor.android.data

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class HarborProfileTest {
    @Test
    fun partialPrivateSummaryDoesNotEnableSharingWhenEdited() {
        val p = Net.json.decodeFromJsonElement<HarborProfile.Summary>(Net.json.parseToJsonElement("""
            {"handle":"captain","alias":null,"private":true,"customHtml":"ignored"}
        """))
        assertEquals("captain", p.settings().alias)
        assertFalse(p.settings().shareActivity)
        assertFalse(p.activityPublic)
        assertFalse(p.friendsPublic)
        assertTrue(p.isPrivate)
        assertEquals(listOf("friends", "badges"), p.statLayout.hidden)
    }

    @Test
    fun profileSettingsCanClearFieldsWithoutClearingUnsupportedCustomization() {
        val settings = HarborProfile.Summary(handle = "captain", alias = "Captain").settings()
        val payload = Net.json.encodeToJsonElement(settings).jsonObject
        assertEquals(JsonPrimitive(""), payload["slogan"])
        assertEquals(JsonPrimitive(""), payload["description"])
        assertEquals(JsonPrimitive(false), payload["shareActivity"])
        assertEquals(JsonArray(emptyList()), payload["socials"])
        assertFalse(payload.containsKey("audioUrl"))
        assertFalse(payload.containsKey("customHtml"))
        assertFalse(payload.containsKey("cardLayout"))
    }

    @Test
    fun desktopProfileCollectionsKeepPagingAndRelationshipFields() {
        val summary = Net.json.decodeFromJsonElement<HarborProfile.Summary>(Net.json.parseToJsonElement("""
            {"handle":"captain","alias":"Captain","friendStatus":"incoming","friendEdgeId":"edge",
             "counts":{"minutesWatched":135,"episodesWatched":3},
             "ratings":{"count":1,"avg":8.5,"recent":[{"itemKey":"tt123","score":8.5,"title":"Film"}]},
             "socials":[{"service":"discord","value":"captain","url":null}],"statLayout":{"hidden":[]}}
        """))
        assertEquals("edge", summary.friendEdgeId)
        assertEquals(135L, summary.counts.minutesWatched)
        assertEquals(8.5, summary.ratings!!.recent.single().score, 0.0)
        assertEquals("discord", summary.socials.single().service)
        assertTrue(summary.statLayout.hidden.isEmpty())
        val page = Net.json.decodeFromJsonElement<HarborProfile.Comments>(Net.json.parseToJsonElement("""
            {"comments":[{"id":"reply","parentId":"root","authorHandle":"captain","likeCount":3,"liked":true}],"nextCursor":"next"}
        """))
        assertEquals("next", page.nextCursor)
        assertEquals("root", page.comments.single().parentId)
        assertEquals(3, page.comments.single().likeCount)
        assertNull(page.total)
    }
}
