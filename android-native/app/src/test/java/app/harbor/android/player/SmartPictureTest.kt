package app.harbor.android.player

import app.harbor.android.data.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** PC tests/smart-picture.test.ts, with Android's lighter defaults and Anime4K ladder. */
class SmartPictureTest {
    @Test fun tiersUseTheRealPictureIncludingLetterboxesAndPortrait() {
        assertNull(SmartPicture.tier(0, 1080))
        assertEquals("SD", SmartPicture.tier(720, 480))
        assertEquals("HD", SmartPicture.tier(1280, 536))
        assertEquals("HD", SmartPicture.tier(536, 1280))
        assertEquals("FHD", SmartPicture.tier(1920, 800))
        assertEquals("2K", SmartPicture.tier(2560, 1440))
        assertEquals("4K", SmartPicture.tier(4096, 2160))
        assertEquals("8K", SmartPicture.tier(7680, 4320))
    }

    @Test fun maximumAndBalancedChooseDistinctUpscalers() {
        val max = AppSettings(pictureGroup = AppSettings().pictureGroup.copy(smartPictureStrength = "max"))
        assertEquals("FSRCNNX 16", SmartPicture.plan(true, 1920, 1080, max).upscaler)
        assertEquals("FSRCNNX 8 LineArt", SmartPicture.plan(true, 1920, 1080, max, 1).upscaler)
        assertEquals("NNEDI3 256", SmartPicture.plan(false, 720, 480, max).upscaler)
        assertEquals("NNEDI3 64", SmartPicture.plan(false, 720, 480, max, 1).upscaler)
        assertEquals("NNEDI3 32", SmartPicture.plan(false, 1280, 720, max, 1).upscaler)
        assertEquals("FSRCNNX 8", SmartPicture.plan(false, 1920, 1080, max, 1).upscaler)
    }

    @Test fun defaultsAndTerminalLevelsStayLight() {
        val defaults = AppSettings()
        assertNull(SmartPicture.plan(false, 1920, 1080, defaults).upscaler)
        assertEquals("Sharpen only", SmartPicture.plan(false, 3840, 2160, defaults).what)
        assertFalse(SmartPicture.plan(true, 7680, 4320, defaults).active)
        assertFalse(SmartPicture.plan(true, 1920, 1080, defaults, 4).active)
        assertEquals(4, SmartPicture.level("max", Int.MAX_VALUE))
        assertEquals(0, SmartPicture.level("max", -1))
        val noFinish = defaults.copy(pictureGroup = defaults.pictureGroup.copy(smartPictureStrength = "max", smartPictureSharpen = false))
        // 4K's first two levels are identical; skip the redundant level.
        assertEquals(2, SmartPicture.plan(true, 3840, 2160, noFinish).stepDown)
    }

    @Test fun stylizedUsesTheMobileEscapeLadderAndFaithfulFinishingIsOrdered() {
        val stylized = AppSettings(pictureGroup = AppSettings().pictureGroup.copy(smartPictureLook = "stylized"))
        assertEquals("light", SmartPicture.plan(true, 1920, 1080, stylized).animeLevel)
        assertEquals("restore-light", SmartPicture.plan(true, 1920, 1080, stylized, 1).animeLevel)
        val faithful = AppSettings(pictureGroup = AppSettings().pictureGroup.copy(smartPictureStrength = "max", smartPictureLineThinner = true))
        val files = SmartPicture.plan(true, 1920, 1080, faithful).files.map { it.file }
        assertEquals("FSRCNNX_x2_16-0-4-1.glsl", files.first())
        assertEquals("Anime-Line-Thinner-FHD.glsl", files.last())
        assertEquals("Anime4K_Restore_CNN_Soft_S.glsl", files[files.lastIndex - 1])
        assertFalse(SmartPicture.plan(false, 1920, 1080, faithful).files.any { it.file.startsWith("Anime") })
    }

    @Test fun guardRequiresTwoSlowWindowsAndContinuesAfterCleanPlayback() {
        val guard = SmartPicture.Guard()
        guard.reset(0)
        fun at(t: Long, drops: Long) = guard.sample(SmartPicture.Guard.Sample(t, t, drops, 0), 25.0)
        assertFalse(at(4000, 0))
        assertFalse(at(12000, 0))
        assertFalse(at(20000, 20))
        assertTrue(at(28000, 40))
    }

    @Test fun stylizedFallbackSkipsChainsAlreadyCappedByTheDevice() {
        val settings = AppSettings(pictureGroup = AppSettings().pictureGroup.copy(smartPictureLook = "stylized", smartPictureStrength = "max"))
        val light = SmartPicture.plan(true, 1920, 1080, settings, animeLevelLimit = 3)
        assertEquals("light", light.animeLevel)
        assertEquals("Anime4K, fast", light.what)
        assertEquals(3, light.stepDown)
        val restore = SmartPicture.plan(true, 1920, 1080, settings, animeLevelLimit = 5)
        assertEquals("restore-light", restore.animeLevel)
        assertEquals(4, restore.stepDown)
        assertFalse(SmartPicture.plan(true, 1920, 1080, settings, animeLevelLimit = 6).active)
    }

    @Test fun decoderDropsAndSeeksCannotCauseAStepDown() {
        val guard = SmartPicture.Guard()
        guard.reset(0)
        assertFalse(guard.sample(SmartPicture.Guard.Sample(4000, 4000, 0, 0), 25.0))
        assertFalse(guard.sample(SmartPicture.Guard.Sample(12000, 12000, 20, 1), 25.0))
        assertFalse(guard.sample(SmartPicture.Guard.Sample(20000, 80000, 40, 1), 25.0))
        assertFalse(guard.sample(SmartPicture.Guard.Sample(28000, 88000, 60, 1), 25.0))
    }
}
