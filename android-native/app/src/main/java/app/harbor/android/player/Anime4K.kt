package app.harbor.android.player

import android.content.Context
import app.harbor.android.data.Net
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.IOException

/**
 * Anime4K for mpv, as Harbor's desktop player has it (`src/lib/player/anime4k-modes.ts`,
 * `src-tauri/src/anime4k.rs`): the same modes and shader chains, downloaded once from
 * the Anime4K project (MIT) into the app's storage.
 */
object Anime4K {
    enum class Mode(val label: String, val sub: String) {
        A("Mode A", "Restore + upscale. The best all-rounder for most anime."),
        B("Mode B", "Softer restore. Kinder to compressed or noisy sources."),
        C("Mode C", "Denoise + upscale. Lightest, cleanest on already-sharp video."),
        AA("Mode A+A", "Double restore. Sharpest detail, for high-quality sources."),
        BB("Mode B+B", "Double soft restore. For heavy compression artifacts."),
        CA("Mode C+A", "Denoise then restore. Balanced cleanup and detail."),
    }

    private const val BASE = "https://raw.githubusercontent.com/bloc97/Anime4K/master/glsl"

    /** Remote path under glsl/ for each shader file. */
    private val FILES = mapOf(
        "Anime4K_Clamp_Highlights.glsl" to "Restore/Anime4K_Clamp_Highlights.glsl",
        "Anime4K_Restore_CNN_VL.glsl" to "Restore/Anime4K_Restore_CNN_VL.glsl",
        "Anime4K_Restore_CNN_M.glsl" to "Restore/Anime4K_Restore_CNN_M.glsl",
        "Anime4K_Restore_CNN_Soft_VL.glsl" to "Restore/Anime4K_Restore_CNN_Soft_VL.glsl",
        "Anime4K_Restore_CNN_Soft_M.glsl" to "Restore/Anime4K_Restore_CNN_Soft_M.glsl",
        "Anime4K_Upscale_CNN_x2_VL.glsl" to "Upscale/Anime4K_Upscale_CNN_x2_VL.glsl",
        "Anime4K_Upscale_CNN_x2_M.glsl" to "Upscale/Anime4K_Upscale_CNN_x2_M.glsl",
        "Anime4K_Upscale_Denoise_CNN_x2_VL.glsl" to "Upscale%2BDenoise/Anime4K_Upscale_Denoise_CNN_x2_VL.glsl",
        "Anime4K_Upscale_Denoise_CNN_x2_M.glsl" to "Upscale%2BDenoise/Anime4K_Upscale_Denoise_CNN_x2_M.glsl",
        "Anime4K_Restore_CNN_S.glsl" to "Restore/Anime4K_Restore_CNN_S.glsl",
        "Anime4K_Restore_CNN_Soft_S.glsl" to "Restore/Anime4K_Restore_CNN_Soft_S.glsl",
        "Anime4K_Upscale_CNN_x2_S.glsl" to "Upscale/Anime4K_Upscale_CNN_x2_S.glsl",
        "Anime4K_Upscale_Denoise_CNN_x2_S.glsl" to "Upscale%2BDenoise/Anime4K_Upscale_Denoise_CNN_x2_S.glsl",
        "Anime4K_AutoDownscalePre_x2.glsl" to "Upscale/Anime4K_AutoDownscalePre_x2.glsl",
        "Anime4K_AutoDownscalePre_x4.glsl" to "Upscale/Anime4K_AutoDownscalePre_x4.glsl",
    )

    private const val CLAMP = "Anime4K_Clamp_Highlights.glsl"
    private const val D2 = "Anime4K_AutoDownscalePre_x2.glsl"
    private const val D4 = "Anime4K_AutoDownscalePre_x4.glsl"
    private const val UPSCALE_M = "Anime4K_Upscale_CNN_x2_M.glsl"

    /**
     * PC's chains (anime4k-modes.ts chainFiles): "hq" uses the VL networks, "fast" the M ones; the
     * final upscale and the optional second restore are the light kernels, S on fast and M on hq,
     * as upstream's low-end and high-end presets. Fast used M for those too, twice the work of
     * PC's on a tablet's 2880 px screen, where the final upscale runs on an already doubled picture.
     */
    /**
     * The levels Harbor runs, heaviest first. HQ and Fast are PC's tiers; the rest are only reached
     * when a device can't keep up (PlayerActivity's frame watch): Balanced restores with M and
     * upscales with S (upstream's own low-end mix), Light uses S throughout, and the restore levels
     * clean the lines at the video's own size and let mpv scale it.
     */
    val levels = listOf("hq", "fast", "balanced", "light", "restore", "restore-light")

    /** A level's chain. */
    internal fun chain(mode: Mode, level: String): List<String> = when (level) {
        "hq" -> chain(mode, hq = true)
        "balanced" -> chain(mode, hq = false, restoreSize = "M", upscaleSize = "S")
        "light" -> chain(mode, hq = false, light = true)
        "restore" -> chain(mode, hq = false, restoreOnly = true)
        "restore-light" -> chain(mode, hq = false, light = true, restoreOnly = true)
        else -> chain(mode, hq = false)
    }

    internal fun chain(mode: Mode, hq: Boolean, light: Boolean = false, restoreOnly: Boolean = false, restoreSize: String? = null, upscaleSize: String? = null): List<String> {
        // Light (only when Fast can't keep up, see PlayerActivity's frame watch): S networks throughout.
        val big = if (light) "S" else if (hq) "VL" else "M"
        val restoreNet = restoreSize ?: big
        val upscaleNet = upscaleSize ?: big
        // Restore only: Anime4K cleans the lines at the video's own size and mpv scales it to the
        // screen. On a tablet a 1080p video is only 1.7x the screen, so doubling it to 2160p first
        // (most of the cost) is thrown away again.
        if (restoreOnly) return when (mode) {
            Mode.A, Mode.AA, Mode.CA -> listOf(CLAMP, "Anime4K_Restore_CNN_$big.glsl")
            Mode.B, Mode.BB, Mode.C -> listOf(CLAMP, "Anime4K_Restore_CNN_Soft_$big.glsl")
        }
        val restore = "Anime4K_Restore_CNN_$restoreNet.glsl"
        val restoreSoft = "Anime4K_Restore_CNN_Soft_$restoreNet.glsl"
        val upscale = "Anime4K_Upscale_CNN_x2_$upscaleNet.glsl"
        val denoise = "Anime4K_Upscale_Denoise_CNN_x2_$upscaleNet.glsl"
        val restoreLight = "Anime4K_Restore_CNN_S.glsl"
        val restoreSoftLight = "Anime4K_Restore_CNN_Soft_S.glsl"
        val second = if (hq) UPSCALE_M else "Anime4K_Upscale_CNN_x2_S.glsl"
        return when (mode) {
            Mode.A -> listOf(CLAMP, restore, upscale, D2, D4, second)
            Mode.B -> listOf(CLAMP, restoreSoft, upscale, D2, D4, second)
            Mode.C -> listOf(CLAMP, denoise, D2, D4, second)
            Mode.AA -> listOf(CLAMP, restore, upscale, restoreLight, D2, D4, second)
            Mode.BB -> listOf(CLAMP, restoreSoft, upscale, D2, D4, restoreSoftLight, second)
            Mode.CA -> listOf(CLAMP, denoise, D2, D4, restoreLight, second)
        }
    }

    private fun dir(context: Context) = File(context.filesDir, "anime4k")

    /** Paths of the mode's shaders, downloading any that are missing. */
    suspend fun shaders(context: Context, mode: Mode, level: String): List<String> = withContext(Dispatchers.IO) {
        chain(mode, level).map { name ->
            currentCoroutineContext().ensureActive()
            file(context, name)
        }
    }

    /** PC smart-packs.ts: check every file before enabling Smart picture. */
    internal suspend fun ensureFiles(context: Context) = withContext(Dispatchers.IO) {
        FILES.keys.forEach { currentCoroutineContext().ensureActive(); file(context, it) }
    }

    private val downloads = Mutex()

    internal suspend fun file(context: Context, name: String): String = downloads.withLock {
        val target = File(dir(context).apply { mkdirs() }, name)
        if (!target.exists() || target.length() == 0L) download(name, target)
        target.absolutePath
    }

    private suspend fun download(name: String, target: File) {
        val remote = FILES[name] ?: throw IOException("Unknown shader $name")
        val body = Net.get("$BASE/$remote")
        // A real shader starts with mpv hook directives; anything else is an error page.
        if ("//!" !in body) throw IOException("$name didn't look like a shader")
        val partial = File(target.parentFile, "$name.part")
        partial.writeText(body)
        if (!partial.renameTo(target)) throw IOException("Couldn't save $name")
    }
}
