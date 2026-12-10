package app.harbor.android.player

import android.content.Context
import app.harbor.android.data.AppSettings
import app.harbor.android.i18n.I18n
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Mirrors PC src/lib/player/smart-picture.ts and smart-packs.ts (mpv-anime-build v5.6).
 * Light is Android's default; the engine keeps its existing inexpensive full-screen passes.
 */
object SmartPicture {
    data class Ref(val pack: String, val file: String)
    data class Plan(
        val tier: String?, val anime: Boolean, val level: Int,
        val files: List<Ref> = emptyList(), val animeLevel: String? = null,
        val what: String = "Off", val stepDown: Int = 0,
    ) {
        val active get() = files.isNotEmpty() || animeLevel != null
        val key get() = "${if (anime) "anime" else "live"}:$tier"
        fun summary(): String = when (tier) {
            null -> I18n.tr("Waiting for the video's size")
            "8K" -> I18n.tr("8K video: nothing to add")
            else -> listOf(I18n.tr(if (anime) "Anime" else "Film or series"),
                mapOf("HD" to "720p", "FHD" to "1080p", "2K" to "1440p")[tier] ?: tier,
                I18n.tr(what)).joinToString(" · ")
        }
        val upscaler: String? get() {
            if (animeLevel != null) return "Anime4K"
            val name = files.firstOrNull { it.pack in setOf("fsrcnnx", "nnedi3") || it.file.startsWith("FSRCNNX") }?.file ?: return null
            return if (name.startsWith("nnedi3")) "NNEDI3 ${name.substringAfter("nns").substringBefore('-')}"
            else "FSRCNNX ${name.substringAfter("x2_").substringBefore('-')}${if ("LineArt" in name) " LineArt" else ""}"
        }
    }

    fun tier(width: Int, height: Int): String? {
        if (width <= 0 || height <= 0) return null
        val long = maxOf(width, height)
        val short = minOf(width, height)
        return when {
            short < 577 && long < 1100 -> "SD"
            short <= 720 || long <= 1280 -> "HD"
            short <= 1080 || long <= 1920 -> "FHD"
            short < 1450 -> "2K"
            long > 4096 || short > 2160 -> "8K"
            else -> "4K"
        }
    }

    fun level(strength: String, steps: Int) = ((when (strength) { "max" -> 0; "balanced" -> 1; else -> 2 }) + steps.coerceIn(0, 4)).coerceAtMost(4)

    fun plan(anime: Boolean, width: Int, height: Int, settings: AppSettings, steps: Int = 0, animeLevelLimit: Int = 0): Plan {
        val tier = tier(width, height)
        val level = level(settings.smartPictureStrength, steps)
        fun capped(at: Int): Plan {
            val plan = pick(anime, tier, at, settings)
            val requested = plan.animeLevel ?: return plan
            val limited = Anime4K.levels.getOrNull(maxOf(Anime4K.levels.indexOf(requested), animeLevelLimit))
            return plan.copy(animeLevel = limited, what = when (limited) {
                null -> "Off"
                "fast", "balanced" -> "Anime4K"
                else -> "Anime4K, fast"
            })
        }
        val now = capped(level)
        if (!now.active) return now
        val next = (level + 1..4).first { n ->
            val other = capped(n)
            now.files != other.files || now.animeLevel != other.animeLevel
        }
        return now.copy(stepDown = next - level)
    }

    private fun pick(anime: Boolean, tier: String?, level: Int, s: AppSettings): Plan {
        val idle = Plan(tier, anime, level)
        if (tier == null || tier == "8K" || level >= 4) return idle
        if (anime && s.smartPictureLook == "stylized") {
            // Keep Android's existing M/S and restore-only escape routes on mobile GPUs.
            val animeLevel = when (level) { 0 -> "fast"; 1 -> "balanced"; 2 -> "light"; else -> "restore-light" }
            return idle.copy(animeLevel = animeLevel, what = if (level < 2) "Anime4K" else "Anime4K, fast")
        }
        val files = buildList {
            val sharpSize = when (tier) { "SD" -> "SD"; "HD" -> if (anime) "720p" else "HD"; "4K" -> "4K"; else -> "1080p" }
            if (level < 3) {
                if (level <= 1 && tier != "4K") {
                    add(when {
                        anime && level == 0 -> Ref("fsrcnnx", "FSRCNNX_x2_16-0-4-1.glsl")
                        anime && tier != "SD" -> Ref("anime-build", "FSRCNNX_x2_8-0-4-1_LineArt.glsl")
                        anime -> Ref("fsrcnnx", "FSRCNNX_x2_8-0-4-1.glsl")
                        tier == "SD" -> Ref("nnedi3", "nnedi3-nns${if (level == 0) 256 else 64}-win8x4.hook")
                        tier == "HD" -> Ref("nnedi3", "nnedi3-nns${if (level == 0) 64 else 32}-win8x4.hook")
                        else -> Ref("fsrcnnx", "FSRCNNX_x2_${if (level == 0) 16 else 8}-0-4-1.glsl")
                    })
                }
                if (tier != "4K") {
                    add(Ref("krig", "KrigBilateral.glsl"))
                    if (level <= 1) add(Ref("ssimsuperres", "SSimSuperRes.glsl"))
                }
                if (level <= 1) add(Ref("ssimdownscaler", "SSimDownscaler.glsl"))
            }
            if (s.smartPictureSharpen) add(Ref("anime-build", "adaptive-sharpen-${if (anime) "anime" else "modern"}-$sharpSize.glsl"))
            if (anime && level < 3) {
                add(Ref("anime4k", "Anime4K_Restore_CNN_Soft_S.glsl"))
                val thinSize = when (tier) { "2K" -> "FHD"; else -> tier }
                if (s.smartPictureLineThinner) add(Ref("anime-build", "Anime-Line-Thinner-$thinSize.glsl"))
            }
        }
        return idle.copy(files = files, what = when {
            files.isEmpty() -> "Off"
            files.all { it.file.startsWith("adaptive-sharpen-") } -> "Sharpen only"
            level == 0 || level == 1 && tier == "4K" -> "Full chain"
            level == 1 -> "Lighter upscaler"
            level == 3 -> "Sharpen only"
            else -> "No upscaler"
        })
    }

    private fun memory(context: Context) = context.getSharedPreferences("smart-picture-device", Context.MODE_PRIVATE)
    fun steps(context: Context, key: String) = memory(context).getInt(key, 0).coerceIn(0, 4)
    fun rememberStep(context: Context, key: String, steps: Int) { memory(context).edit().putInt(key, steps.coerceIn(0, 4)).apply() }
    fun hasSteps(context: Context) = memory(context).all.values.any { it is Int && it > 0 }
    fun resetSteps(context: Context) { memory(context).edit().clear().apply() }

    /** No cached success marker: removed/incomplete packs are checked again on the next title. */
    suspend fun ensurePacks(context: Context) = withContext(Dispatchers.IO) {
        val settings = AppSettings()
        val sizes = listOf(720 to 480, 1280 to 720, 1920 to 1080, 2560 to 1440, 3840 to 2160)
        val refs = listOf(false, true).flatMap { anime -> sizes.flatMap { (w, h) ->
            (0..3).flatMap { pick(anime, tier(w, h), it, settings.copy(pictureGroup = settings.pictureGroup.copy(smartPictureLineThinner = true, smartPictureSharpen = true))).files }
        } }.distinct()
        refs.forEach { currentCoroutineContext().ensureActive(); resolve(context, it) }
        // All configured modes and Android fallback levels can be selected without a partial chain.
        Anime4K.ensureFiles(context)
    }

    suspend fun paths(context: Context, plan: Plan, mode: Anime4K.Mode): List<String> = withContext(Dispatchers.IO) {
        plan.animeLevel?.let { Anime4K.shaders(context, mode, it) } ?: plan.files.map { currentCoroutineContext().ensureActive(); resolve(context, it) }
    }

    private suspend fun resolve(context: Context, ref: Ref): String = if (ref.pack == "anime4k") Anime4K.file(context, ref.file)
        else MoreShaders.smartFile(context, ref.pack, ref.file)

    /** PC use-smart-picture.ts: two consecutive 8-second windows above 5%; decoder drops,
     * seeks, buffering, pause and speed changes break the measurement, never count as GPU load.
     */
    class Guard {
        private var first: Sample? = null
        private var last: Sample? = null
        private var strikes = 0
        private var settleUntil = 0L
        data class Sample(val at: Long, val pos: Long, val drops: Long, val decoderDrops: Long)
        fun reset(now: Long) { first = null; last = null; strikes = 0; settleUntil = now + 4000 }
        fun sample(now: Sample, fps: Double): Boolean {
            if (now.at < settleUntil || fps <= 0) return false
            val previous = last
            if (previous != null && (now.drops < previous.drops || now.decoderDrops != previous.decoderDrops ||
                    kotlin.math.abs((now.pos - previous.pos) - (now.at - previous.at)) > 1000)) {
                first = now; last = now; strikes = 0; return false
            }
            last = now
            val start = first ?: run { first = now; return false }
            val span = (now.at - start.at) / 1000.0
            if (span < 8) return false
            first = now
            strikes = if ((now.drops - start.drops) / (fps * span) > 0.05) strikes + 1 else 0
            return strikes >= 2
        }
    }
}
