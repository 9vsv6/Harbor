package app.harbor.android.player

import org.junit.Assert.assertEquals
import org.junit.Test

/** The chains match Harbor PC's anime4k-modes.ts. */
class Anime4KChainTest {
    @Test fun fastEndsOnTheSmallKernels() {
        assertEquals(
            listOf("Anime4K_Clamp_Highlights.glsl", "Anime4K_Restore_CNN_M.glsl", "Anime4K_Upscale_CNN_x2_M.glsl",
                "Anime4K_AutoDownscalePre_x2.glsl", "Anime4K_AutoDownscalePre_x4.glsl", "Anime4K_Upscale_CNN_x2_S.glsl"),
            Anime4K.chain(Anime4K.Mode.A, hq = false),
        )
        assertEquals(
            listOf("Anime4K_Clamp_Highlights.glsl", "Anime4K_Restore_CNN_Soft_M.glsl", "Anime4K_Upscale_CNN_x2_M.glsl",
                "Anime4K_AutoDownscalePre_x2.glsl", "Anime4K_AutoDownscalePre_x4.glsl", "Anime4K_Restore_CNN_Soft_S.glsl", "Anime4K_Upscale_CNN_x2_S.glsl"),
            Anime4K.chain(Anime4K.Mode.BB, hq = false),
        )
    }

    @Test fun hqUsesVlThenM() {
        assertEquals(
            listOf("Anime4K_Clamp_Highlights.glsl", "Anime4K_Restore_CNN_VL.glsl", "Anime4K_Upscale_CNN_x2_VL.glsl",
                "Anime4K_Restore_CNN_S.glsl", "Anime4K_AutoDownscalePre_x2.glsl", "Anime4K_AutoDownscalePre_x4.glsl", "Anime4K_Upscale_CNN_x2_M.glsl"),
            Anime4K.chain(Anime4K.Mode.AA, hq = true),
        )
    }

    @Test fun restoreOnlySkipsTheUpscale() {
        assertEquals(listOf("Anime4K_Clamp_Highlights.glsl", "Anime4K_Restore_CNN_S.glsl"), Anime4K.chain(Anime4K.Mode.A, hq = false, light = true, restoreOnly = true))
        assertEquals(listOf("Anime4K_Clamp_Highlights.glsl", "Anime4K_Restore_CNN_Soft_M.glsl"), Anime4K.chain(Anime4K.Mode.C, hq = false, restoreOnly = true))
    }

    @Test fun balancedRestoresWithMAndUpscalesWithS() {
        assertEquals(
            listOf("Anime4K_Clamp_Highlights.glsl", "Anime4K_Restore_CNN_M.glsl", "Anime4K_Upscale_CNN_x2_S.glsl",
                "Anime4K_AutoDownscalePre_x2.glsl", "Anime4K_AutoDownscalePre_x4.glsl", "Anime4K_Upscale_CNN_x2_S.glsl"),
            Anime4K.chain(Anime4K.Mode.A, "balanced"),
        )
        assertEquals(Anime4K.chain(Anime4K.Mode.A, hq = true), Anime4K.chain(Anime4K.Mode.A, "hq"))
        assertEquals(listOf("Anime4K_Clamp_Highlights.glsl", "Anime4K_Restore_CNN_S.glsl"), Anime4K.chain(Anime4K.Mode.A, "restore-light"))
    }
}
