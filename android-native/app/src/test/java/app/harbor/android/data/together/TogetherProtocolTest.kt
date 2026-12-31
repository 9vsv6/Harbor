package app.harbor.android.data.together

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TogetherProtocolTest {
    @Test fun `an invite survives its own links`() {
        val invite = RoomInvite("wss://harbor-together-relay.sam.workers.dev", "ABC234")
        assertEquals("harbor://together?harbor-relay=wss%3A%2F%2Fharbor-together-relay.sam.workers.dev&harbor-room=ABC234", invite.deepLink())
        assertEquals(invite, RoomInvite.parse(invite.deepLink()))
        assertEquals(invite, RoomInvite.parse("  " + invite.webLink() + "\n"))
        assertEquals(invite, RoomInvite.parse(invite.deepLink().replace("ABC234", "abc234").replace("together?", "together/?")))
    }

    @Test fun `the public relay's old address follows its move`() {
        assertEquals(Relay.PUBLIC, RoomInvite.parse("harbor://together?harbor-relay=wss%3A%2F%2Fpub.harbor.site&harbor-room=ABC234")?.relayUrl)
        assertEquals(Relay.PUBLIC, Relay.migrated("https://PUB.harbor.site/"))
        assertTrue(Relay.isPublic("wss://pub.harbor.site"))
        assertFalse(Relay.isPublic("wss://pub.harbor.site.example"))
    }

    @Test fun `broken or disguised invites are refused`() {
        listOf(
            "harbor://together?harbor-room=ABC234",
            "harbor://together?harbor-relay=wss%3A%2F%2Fa.example&harbor-room=ABC23",
            "harbor://together?harbor-relay=wss%3A%2F%2Fa.example&harbor-room=ABC-34",
            "harbor://together?harbor-relay=wss%3A%2F%2Fa.example&harbor-relay=wss%3A%2F%2Fb.example&harbor-room=ABC234",
            "harbor://together?harbor-relay=https%3A%2F%2Fa.example&harbor-room=ABC234",
            "harbor://together?harbor-relay=wss%3A%2F%2Fme%3Apw%40a.example&harbor-room=ABC234",
            "harbor://together?harbor-relay=wss%3A%2F%2Fa.example%23x&harbor-room=ABC234",
            "harbor://detail?harbor-relay=wss%3A%2F%2Fa.example&harbor-room=ABC234",
            "javascript:alert(1)", "", "ABC234",
        ).forEach { assertNull(it, RoomInvite.parse(it)) }
    }

    @Test fun `addresses become web sockets`() {
        assertEquals("wss://a.example", Relay.socketBase("a.example/"))
        assertEquals("wss://a.example/x", Relay.socketBase("https://a.example/x//"))
        assertEquals("ws://192.168.1.4:8787", Relay.socketBase("http://192.168.1.4:8787"))
        assertEquals("https://a.example", Relay.httpBase("wss://a.example"))
        assertTrue(Relay.outdated(null)); assertTrue(Relay.outdated(10)); assertFalse(Relay.outdated(11))
        assertFalse(Relay.needsUpdate(Relay.PUBLIC, null)); assertTrue(Relay.needsUpdate("wss://relay.example", null)); assertFalse(Relay.needsUpdate("wss://relay.example", 11))
    }

    @Test fun `room codes`() {
        repeat(50) { val c = RoomCodes.generate(); assertEquals(c, RoomCodes.normalize(c)); assertEquals(6, c.length); assertTrue(c.none { it in "IO01" }) }
        assertEquals("ABC234", RoomCodes.normalize(" abc-234 xyz"))
    }

    @Test fun `a desktop host's state is read whole`() {
        val state = SyncState.read(Json.parseToJsonElement("""{"mediaId":"tt1","mediaTitle":"Show","episode":{"season":1,"episode":2.0,"name":"Two"},"posterUrl":null,
            "positionSeconds":12.5,"playing":true,"speed":1,"buffering":false,"sampledAt":1767000000123.5,"cause":{"by":"x","action":"seek","id":1767000000000},
            "source":{"title":"A","infoHash":"ABCDEF0123456789","fileIdx":3},"updatedAt":1767000000200,"updatedBy":"x","hostClientId":null,"future":{"a":1}}"""))!!
        assertEquals("tt1|1|2", state.mediaKey)
        assertEquals(1767000000123, state.sampledAt)
        assertEquals("abcdef0123456789", state.source?.infoHash)
        assertEquals(PlaybackAction.Seek, state.cause?.action)
        assertEquals(state, SyncState.read(state.json()))
        assertNull(SyncState.read(Json.parseToJsonElement("""{"positionSeconds":"12","playing":true,"updatedAt":1,"updatedBy":"x"}""")))
    }

    @Test fun `commands need what they act on`() {
        assertNull(RoomCommand.read(Json.parseToJsonElement("""{"action":"seek"}""")))
        assertNull(RoomCommand.read(Json.parseToJsonElement("""{"action":"stop"}""")))
        assertEquals(RoomCommand(PlaybackAction.Pause, 3.0), RoomCommand.read(Json.parseToJsonElement("""{"action":"pause","positionSeconds":3}""")))
    }

    @Test fun `tokens`() {
        assertEquals("abc", RelayDeploy.cleanToken(" Bearer abc\n"))
        assertTrue(RelayDeploy.validToken("a".repeat(40)))
        assertFalse(RelayDeploy.validToken("a".repeat(30) + "\nX: y"))
        assertFalse(RelayDeploy.validToken("كلمة".repeat(10)))
        // Another token helps against these, trying again doesn't.
        assertTrue(CloudflareError(10023, "No access to the specified resource.", 403).refused)
        assertTrue(CloudflareError(6003, "Invalid request headers", 400).refused)
        assertFalse(CloudflareError(10065, "already in use", 409).refused)
    }
}
