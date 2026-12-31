package app.harbor.android.data.theme

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/** The colours theme files are written in (custom-themes.ts isColor): hex, rgb(), hsl(), oklch() and oklab(), as ARGB. */
object CssColor {
    private val function = Regex("""^(rgba?|hsla?|oklch|oklab)\(\s*(.*?)\s*\)$""", RegexOption.IGNORE_CASE)

    fun parse(text: String?): Int? {
        val s = text?.trim().orEmpty()
        if (s.startsWith("#")) return hex(s.drop(1))
        when (s.lowercase()) {
            "transparent" -> return 0
            "white" -> return 0xFFFFFFFF.toInt()
            "black" -> return 0xFF000000.toInt()
        }
        val (name, body) = function.find(s)?.destructured ?: return null
        val parts = body.replace('/', ' ').replace(',', ' ').split(' ').filter { it.isNotBlank() }
        if (parts.size !in 3..4) return null
        val alpha = parts.getOrNull(3)?.let { number(it, 1.0) ?: return null } ?: 1.0
        return when (name.lowercase()) {
            "rgb", "rgba" -> argb(alpha, (number(parts[0], 255.0) ?: return null) / 255, (number(parts[1], 255.0) ?: return null) / 255, (number(parts[2], 255.0) ?: return null) / 255)
            "hsl", "hsla" -> hsl(degrees(parts[0]) ?: return null, number(parts[1].withPercent(), 1.0) ?: return null, number(parts[2].withPercent(), 1.0) ?: return null, alpha)
            "oklch" -> {
                val chroma = number(parts[1], 0.4) ?: return null
                val hue = Math.toRadians(degrees(parts[2]) ?: return null)
                oklab(number(parts[0], 1.0) ?: return null, chroma * cos(hue), chroma * sin(hue), alpha)
            }
            "oklab" -> oklab(number(parts[0], 1.0) ?: return null, number(parts[1], 0.4) ?: return null, number(parts[2], 0.4) ?: return null, alpha)
            else -> null
        }
    }

    fun toHex(argb: Int): String =
        if (argb ushr 24 == 0xFF) "#%06x".format(argb and 0xFFFFFF) else "#%06x%02x".format(argb and 0xFFFFFF, argb ushr 24)

    /** [top] laid over an opaque [under]: glassy themes use see-through panels, which menus here can't be. */
    fun over(top: Int, under: Int): Int {
        val a = (top ushr 24) / 255.0
        fun mix(shift: Int) = ((top shr shift and 0xFF) * a + (under shr shift and 0xFF) * (1 - a)).roundToInt()
        return (0xFF shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
    }

    fun mix(from: Int, to: Int, part: Double): Int {
        fun one(shift: Int) = ((from shr shift and 0xFF) + ((to shr shift and 0xFF) - (from shr shift and 0xFF)) * part).roundToInt()
        return (from and 0xFF000000.toInt()) or (one(16) shl 16) or (one(8) shl 8) or one(0)
    }

    fun luminance(argb: Int): Double {
        fun channel(v: Int): Double = (v / 255.0).let { if (it <= 0.04045) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * channel(argb shr 16 and 0xFF) + 0.7152 * channel(argb shr 8 and 0xFF) + 0.0722 * channel(argb and 0xFF)
    }

    fun contrast(a: Int, b: Int): Double = (luminance(a) to luminance(b)).let { (x, y) -> (maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05) }

    /** theme.ts legibleAccent: [color] moved towards [ink] until it reads on [page]. */
    fun legible(color: Int, page: Int, ink: Int, ratio: Double): Int {
        for (step in 0..8) mix(color, ink, step / 10.0).let { if (contrast(it, page) >= ratio) return it }
        return mix(color, ink, 0.8)
    }

    /** theme.ts isLightColor. */
    fun isLight(argb: Int, above: Double = 0.55): Boolean =
        (0.2126 * (argb shr 16 and 0xFF) + 0.7152 * (argb shr 8 and 0xFF) + 0.0722 * (argb and 0xFF)) / 255 > above

    private fun String.withPercent() = if (endsWith("%")) this else "$this%"
    private fun degrees(s: String): Double? = s.lowercase().removeSuffix("deg").toDoubleOrNull()?.takeIf { it.isFinite() }

    private fun number(s: String, full: Double): Double? =
        (if (s.endsWith("%")) s.dropLast(1).toDoubleOrNull()?.let { it / 100 * full } else s.toDoubleOrNull())?.takeIf { it.isFinite() }

    private fun hex(h: String): Int? {
        val wide = when (h.length) {
            3, 4 -> h.map { "$it$it" }.joinToString("")
            6, 8 -> h
            else -> return null
        }
        val v = wide.toLongOrNull(16) ?: return null
        return if (wide.length == 6) (0xFF000000 or v).toInt() else ((v and 0xFF shl 24) or (v shr 8)).toInt()
    }

    private fun argb(a: Double, r: Double, g: Double, b: Double): Int {
        fun byte(v: Double) = (v.coerceIn(0.0, 1.0) * 255).roundToInt()
        return (byte(a) shl 24) or (byte(r) shl 16) or (byte(g) shl 8) or byte(b)
    }

    private fun hsl(h: Double, s: Double, l: Double, a: Double): Int {
        val c = (1 - abs(2 * l - 1)) * s
        val hue = ((h % 360) + 360) % 360 / 60
        val x = c * (1 - abs(hue % 2 - 1))
        val (r, g, b) = when (hue.toInt()) {
            0 -> Triple(c, x, 0.0); 1 -> Triple(x, c, 0.0); 2 -> Triple(0.0, c, x)
            3 -> Triple(0.0, x, c); 4 -> Triple(x, 0.0, c); else -> Triple(c, 0.0, x)
        }
        val m = l - c / 2
        return argb(a, r + m, g + m, b + m)
    }

    private fun oklab(l: Double, a: Double, b: Double, alpha: Double): Int {
        val x = (l + 0.3963377774 * a + 0.2158037573 * b).let { it * it * it }
        val y = (l - 0.1055613458 * a - 0.0638541728 * b).let { it * it * it }
        val z = (l - 0.0894841775 * a - 1.2914855480 * b).let { it * it * it }
        fun gamma(v: Double) = if (v <= 0.0031308) 12.92 * v else 1.055 * v.pow(1 / 2.4) - 0.055
        return argb(
            alpha,
            gamma(4.0767416621 * x - 3.3077115913 * y + 0.2309699292 * z),
            gamma(-1.2684380046 * x + 2.6097574011 * y - 0.3413193965 * z),
            gamma(-0.0041960863 * x - 0.7034186147 * y + 1.7076147010 * z),
        )
    }
}
