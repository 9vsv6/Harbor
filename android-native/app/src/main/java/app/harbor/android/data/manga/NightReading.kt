package app.harbor.android.data.manga

import kotlinx.serialization.Serializable

/**
 * PC src/lib/manga/night-reading.ts: a display-only filter on the reader's pages (brightness, warmth,
 * invert), always on or on a schedule. Downloads and cached pages keep their original pixels.
 */
@Serializable
data class NightReading(
    val mode: String = "off",
    val brightness: Int = 65,
    val warmth: Int = 0,
    val inverted: Boolean = false,
    val start: String = "21:00",
    val end: String = "07:00",
) {
    /** Out-of-range or malformed values fall back, as PC's normalizeNightReading does. */
    fun normalized(): NightReading {
        val time = Regex("^([01][0-9]|2[0-3]):[0-5][0-9]$")
        return NightReading(
            mode = mode.takeIf { it == "on" || it == "scheduled" } ?: "off",
            brightness = brightness.coerceIn(20, 100),
            warmth = warmth.coerceIn(0, 100),
            inverted = inverted,
            start = start.takeIf(time::matches) ?: DEFAULT.start,
            end = end.takeIf(time::matches) ?: DEFAULT.end,
        )
    }

    /** Local wall-clock minute of the day. An overnight schedule spans midnight; equal times never apply. */
    fun activeAt(minuteOfDay: Int): Boolean {
        if (mode != "scheduled") return mode == "on"
        val s = minutes(start)
        val e = minutes(end)
        return if (s < e) minuteOfDay in s until e else s > e && (minuteOfDay >= s || minuteOfDay < e)
    }

    /**
     * The 4x5 color matrix (row-major, offsets in 0..255) for CSS `invert(1) sepia(w) brightness(b)`
     * applied in that order: inverting first makes white paper black before it is warmed and dimmed.
     * Null when nothing changes.
     */
    fun matrix(): FloatArray? {
        if (!inverted && warmth == 0 && brightness == 100) return null
        var m = IDENTITY
        if (inverted) m = then(m, floatArrayOf(-1f, 0f, 0f, 0f, 255f, 0f, -1f, 0f, 0f, 255f, 0f, 0f, -1f, 0f, 255f, 0f, 0f, 0f, 1f, 0f))
        if (warmth > 0) {
            val a = warmth / 100f
            val k = 1f - a
            m = then(m, floatArrayOf(
                0.393f + 0.607f * k, 0.769f - 0.769f * k, 0.189f - 0.189f * k, 0f, 0f,
                0.349f - 0.349f * k, 0.686f + 0.314f * k, 0.168f - 0.168f * k, 0f, 0f,
                0.272f - 0.272f * k, 0.534f - 0.534f * k, 0.131f + 0.869f * k, 0f, 0f,
                0f, 0f, 0f, 1f, 0f,
            ))
        }
        if (brightness != 100) {
            val b = brightness / 100f
            m = then(m, floatArrayOf(b, 0f, 0f, 0f, 0f, 0f, b, 0f, 0f, 0f, 0f, 0f, b, 0f, 0f, 0f, 0f, 0f, 1f, 0f))
        }
        return m
    }

    companion object {
        val DEFAULT = NightReading()
        private val IDENTITY = floatArrayOf(1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)

        private fun minutes(value: String): Int = value.split(':').let { (it[0].toIntOrNull() ?: 0) * 60 + (it.getOrNull(1)?.toIntOrNull() ?: 0) }

        /** [first] applied, then [next]: next x first in 4x5 affine form. */
        internal fun then(first: FloatArray, next: FloatArray): FloatArray {
            val out = FloatArray(20)
            for (r in 0 until 4) {
                for (c in 0 until 5) {
                    var v = if (c == 4) next[r * 5 + 4] else 0f
                    for (k in 0 until 4) v += next[r * 5 + k] * first[k * 5 + c]
                    out[r * 5 + c] = v
                }
            }
            return out
        }
    }
}
