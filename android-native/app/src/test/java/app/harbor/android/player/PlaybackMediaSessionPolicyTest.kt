package app.harbor.android.player

import app.harbor.android.data.Video
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackMediaSessionPolicyTest {
    private fun snapshot(
        playing: Boolean = true,
        buffering: Boolean = false,
        ended: Boolean = false,
        title: String = "Severance",
        subtitle: String? = "S1 E2  \u00B7  Half Loop",
        artUrl: String? = "https://example.com/thumb.jpg",
        durationMs: Long = 3_000_000L,
        positionMs: Long = 10_000L,
        bufferedMs: Long = 30_000L,
        speed: Float = 1f,
        hasNext: Boolean = true,
        hasPrevious: Boolean = true,
    ) = PlaybackMediaSessionPolicy.StateSnapshot(
        playing = playing,
        buffering = buffering,
        ended = ended,
        title = title,
        subtitle = subtitle,
        artUrl = artUrl,
        durationMs = durationMs,
        positionMs = positionMs,
        bufferedMs = bufferedMs,
        speed = speed,
        hasNext = hasNext,
        hasPrevious = hasPrevious,
    )

    @Test fun commandGateRequiresOwnershipAndNotCasting() {
        assertTrue(PlaybackMediaSessionPolicy.shouldAcceptCommand(isOwner = true, isCasting = false, nowMs = 1_000L, lastActionAtMs = 0L))
        assertFalse(PlaybackMediaSessionPolicy.shouldAcceptCommand(isOwner = false, isCasting = false, nowMs = 1_000L, lastActionAtMs = 0L))
        assertFalse(PlaybackMediaSessionPolicy.shouldAcceptCommand(isOwner = true, isCasting = true, nowMs = 1_000L, lastActionAtMs = 0L))
        assertFalse(PlaybackMediaSessionPolicy.shouldAcceptCommand(isOwner = true, isCasting = false, isLocked = true, nowMs = 1_000L, lastActionAtMs = 0L))
    }

    @Test fun commandGateDebouncesButtonsButAllowsImmediateSeeks() {
        assertFalse(PlaybackMediaSessionPolicy.shouldAcceptCommand(isOwner = true, isCasting = false, nowMs = 1_200L, lastActionAtMs = 1_000L, debounce = true))
        assertTrue(PlaybackMediaSessionPolicy.shouldAcceptCommand(isOwner = true, isCasting = false, nowMs = 1_350L, lastActionAtMs = 1_000L, debounce = true))
        assertTrue(PlaybackMediaSessionPolicy.shouldAcceptCommand(isOwner = true, isCasting = false, nowMs = 1_050L, lastActionAtMs = 1_000L, debounce = false))
    }

    @Test fun publishDeduplicatesUnchangedTicksAndDetectsDrift() {
        val initial = snapshot(playing = true, positionMs = 10_000L)
        val first = PlaybackMediaSessionPolicy.decidePublish(initial, nowMs = 1_000L, lastMetadataKey = null, lastPlaybackKey = null, lastPositionMs = null, lastPositionAtMs = 0L, lastPlaying = false)
        assertTrue(first.updateMetadata)
        assertTrue(first.updatePlaybackState)
        assertTrue(first.updateNotification)

        val steady = snapshot(playing = true, positionMs = 11_000L)
        val noDrift = PlaybackMediaSessionPolicy.decidePublish(
            steady,
            nowMs = 2_000L,
            lastMetadataKey = initial.metadataKey(),
            lastPlaybackKey = initial.playbackKey(),
            lastPositionMs = 10_000L,
            lastPositionAtMs = 1_000L,
            lastPlaying = true,
        )
        assertFalse(noDrift.any)

        val drifted = snapshot(playing = true, positionMs = 13_000L)
        val onDrift = PlaybackMediaSessionPolicy.decidePublish(
            drifted,
            nowMs = 2_000L,
            lastMetadataKey = initial.metadataKey(),
            lastPlaybackKey = initial.playbackKey(),
            lastPositionMs = 10_000L,
            lastPositionAtMs = 1_000L,
            lastPlaying = true,
        )
        assertFalse(onDrift.updateMetadata)
        assertTrue(onDrift.updatePlaybackState)
        assertFalse(onDrift.updateNotification)

        val periodic = PlaybackMediaSessionPolicy.decidePublish(
            snapshot(playing = true, positionMs = 15_000L),
            nowMs = 6_000L,
            lastMetadataKey = initial.metadataKey(),
            lastPlaybackKey = initial.playbackKey(),
            lastPositionMs = 10_000L,
            lastPositionAtMs = 1_000L,
            lastPlaying = true,
        )
        assertTrue(periodic.updatePlaybackState)
    }

    @Test fun pausedSessionUpdatesOnPauseAndPositionChange() {
        val paused = snapshot(playing = false, positionMs = 20_000L)
        val transition = PlaybackMediaSessionPolicy.decidePublish(
            paused,
            nowMs = 2_000L,
            lastMetadataKey = paused.metadataKey(),
            lastPlaybackKey = snapshot(playing = true, positionMs = 20_000L).playbackKey(),
            lastPositionMs = 20_000L,
            lastPositionAtMs = 1_500L,
            lastPlaying = true,
        )
        assertFalse(transition.updateMetadata)
        assertTrue(transition.updatePlaybackState)
        assertTrue(transition.updateNotification)

        val pausedSeek = PlaybackMediaSessionPolicy.decidePublish(
            snapshot(playing = false, positionMs = 21_000L),
            nowMs = 3_000L,
            lastMetadataKey = paused.metadataKey(),
            lastPlaybackKey = paused.playbackKey(),
            lastPositionMs = 20_000L,
            lastPositionAtMs = 2_000L,
            lastPlaying = false,
        )
        assertTrue(pausedSeek.updatePlaybackState)
    }

    @Test fun bufferingDoesNotExtrapolatePositionAndSpeedIsRespected() {
        val buffering = snapshot(playing = true, buffering = true)
        val stalled = PlaybackMediaSessionPolicy.decidePublish(
            buffering,
            nowMs = 3_000L,
            lastMetadataKey = buffering.metadataKey(),
            lastPlaybackKey = buffering.playbackKey(),
            lastPositionMs = buffering.positionMs,
            lastPositionAtMs = 1_000L,
            lastPlaying = true,
        )
        assertFalse(stalled.any)

        val fast = snapshot(speed = 2f, positionMs = 12_000L)
        val advancing = PlaybackMediaSessionPolicy.decidePublish(
            fast,
            nowMs = 2_000L,
            lastMetadataKey = fast.metadataKey(),
            lastPlaybackKey = fast.playbackKey(),
            lastPositionMs = 10_000L,
            lastPositionAtMs = 1_000L,
            lastPlaying = true,
        )
        assertFalse(advancing.any)
    }

    @Test fun previousBeforeFollowsAiringOrderAndIsolatesSpecials() {
        val episodes = listOf(
            Video(id = "tt1:0:1", season = 0, episode = 1),
            Video(id = "tt1:1:1", season = 1, episode = 1),
            Video(id = "tt1:1:2", season = 1, episode = 2),
            Video(id = "tt1:2:1", season = 2, episode = 1),
        )
        assertNull(previousBefore(episodes, "tt1:1:1"))
        assertEquals("tt1:1:1", previousBefore(episodes, "tt1:1:2")?.id)
        assertEquals("tt1:1:2", previousBefore(episodes, "tt1:2:1")?.id)
        assertNull(previousBefore(episodes, "tt1:0:1"))
    }
}
