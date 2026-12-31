package app.harbor.android.data.manga.upscale

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** Which model a page suits: MangaJaNai (Best) is for black and white screentone pages only. */
enum class MangaPageType { COLOR, SMOOTH, MONO }

/**
 * PC src/lib/manga/upscale/page-color.ts and tone-preservation.ts, on ARGB pixels. Pure functions,
 * so the engine samples the bitmap and these decide.
 */
object MangaPageTone {
    const val TILE = 12
    const val GRID = 16

    /**
     * Conservative: a grayscale-only model must not erase color. Mild paper tint can safely use a
     * color model; a false "monochrome" costs much more. Takes a 128x128 sample of the page.
     */
    fun hasPageChroma(px: IntArray): Boolean {
        var weak = 0
        var strong = 0
        var subtle = 0
        var total = 0
        for (c in px) {
            if ((c ushr 24) < 128) continue
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            val chroma = max(r, max(g, b)) - min(r, min(g, b))
            total++
            if (chroma >= 8) subtle++
            if (chroma >= 16) weak++
            if (chroma >= 32) strong++
        }
        return total == 0 || subtle >= total * 0.03 || weak >= total * 0.005 || strong >= total * 0.001
    }

    /**
     * Unscaled patches ([GRID]x[GRID] tiles of [TILE]px): shrinking a screentone makes it look like
     * smooth gray. A page with substantial smooth midtones and little repeating contrast goes to Fast.
     */
    fun hasSmoothMonochromeShading(px: IntArray, width: Int, height: Int): Boolean {
        var smooth = 0
        var textured = 0
        var total = 0
        fun gray(x: Int, y: Int) = (px[y * width + x] shr 16) and 0xFF
        var top = 0
        while (top + TILE <= height) {
            var left = 0
            while (left + TILE <= width) {
                var lo = 255
                var hi = 0
                var mid = 0
                var opaque = 0
                var reversals = 0
                for (y in top until top + TILE) {
                    for (x in left until left + TILE) {
                        if ((px[y * width + x] ushr 24) < 128) continue
                        val v = gray(x, y)
                        opaque++
                        lo = min(lo, v)
                        hi = max(hi, v)
                        if (v in 30..225) mid++
                        if (x > left && x < left + TILE - 1) {
                            val a = v - gray(x - 1, y)
                            val b = gray(x + 1, y) - v
                            if (a * b < 0 && min(abs(a), abs(b)) >= 12) reversals++
                        }
                        if (y > top && y < top + TILE - 1) {
                            val a = v - gray(x, y - 1)
                            val b = gray(x, y + 1) - v
                            if (a * b < 0 && min(abs(a), abs(b)) >= 12) reversals++
                        }
                    }
                }
                if (opaque >= TILE * TILE * 0.95) {
                    total++
                    if (mid >= opaque * 0.9 && hi - lo <= 18) smooth++
                    if (reversals >= opaque * 0.1) textured++
                }
                left += TILE
            }
            top += TILE
        }
        return total >= 16 && smooth >= total * 0.12 && textured < total * 0.2 && smooth >= textured * 2.5
    }

    private const val RADIUS = 8
    private const val MAX_CORRECTION = 64f
    private const val ENDPOINT_FADE = 24f

    private fun luma(c: Int) = ((c shr 16) and 0xFF) * 0.2126f + ((c shr 8) and 0xFF) * 0.7152f + (c and 0xFF) * 0.0722f

    private fun toneWeight(l: Float) = min(1f, min(l / ENDPOINT_FADE, (255f - l) / ENDPOINT_FADE)).coerceAtLeast(0f)

    private fun blurAxis(input: FloatArray, output: FloatArray, width: Int, height: Int, vertical: Boolean) {
        val length = if (vertical) height else width
        val lines = if (vertical) width else height
        val stride = if (vertical) width else 1
        for (line in 0 until lines) {
            val base = if (vertical) line else line * width
            var sum = 0f
            for (i in -RADIUS..RADIUS) sum += input[base + i.coerceIn(0, length - 1) * stride]
            for (i in 0 until length) {
                output[base + i * stride] = sum / (2 * RADIUS + 1)
                sum -= input[base + max(0, i - RADIUS) * stride]
                sum += input[base + min(length - 1, i + RADIUS + 1) * stride]
            }
        }
    }

    /**
     * The Best model restores screentones and linework but can shift a scan's broad shading. Matches
     * the source's local brightness while keeping the 2x detail, without lifting ink or dimming paper.
     * Runs on the padded tile, before its overlap is cut, so the blur reaches across tile edges.
     * [enhanced] is exactly 2x [source] in each direction and is corrected in place.
     */
    fun preserveBestTone(source: IntArray, enhanced: IntArray, width: Int, height: Int) {
        if (width < 1 || height < 1 || source.size != width * height || enhanced.size != width * height * 4) return
        val residual = FloatArray(width * height)
        val scratch = FloatArray(residual.size)
        val weight = FloatArray(residual.size)
        val stride = width * 2
        for (y in 0 until height) {
            for (x in 0 until width) {
                val p = y * width + x
                val i = y * 2 * stride + x * 2
                val a = luma(enhanced[i])
                val b = luma(enhanced[i + 1])
                val c = luma(enhanced[i + stride])
                val d = luma(enhanced[i + stride + 1])
                residual[p] = luma(source[p]) - (a + b + c + d) / 4f
                weight[p] = (toneWeight(a) + toneWeight(b) + toneWeight(c) + toneWeight(d)) / 4f
            }
        }
        blurAxis(residual, scratch, width, height, false)
        blurAxis(scratch, residual, width, height, true)
        blurAxis(weight, scratch, width, height, false)
        blurAxis(scratch, weight, width, height, true)
        // Paper and ink dilute the correction in halftone regions: scale by the share that can take it.
        for (i in residual.indices) residual[i] /= max(0.25f, weight[i])

        for (y in 0 until height * 2) {
            val sy = ((y + 0.5f) / 2f - 0.5f).coerceIn(0f, (height - 1).toFloat())
            val y0 = floor(sy).toInt()
            val y1 = min(height - 1, y0 + 1)
            val fy = sy - y0
            for (x in 0 until width * 2) {
                val sx = ((x + 0.5f) / 2f - 0.5f).coerceIn(0f, (width - 1).toFloat())
                val x0 = floor(sx).toInt()
                val x1 = min(width - 1, x0 + 1)
                val fx = sx - x0
                val topRow = residual[y0 * width + x0] * (1 - fx) + residual[y0 * width + x1] * fx
                val bottomRow = residual[y1 * width + x0] * (1 - fx) + residual[y1 * width + x1] * fx
                val delta = (topRow * (1 - fy) + bottomRow * fy).coerceIn(-MAX_CORRECTION, MAX_CORRECTION)
                val i = y * stride + x
                val c = enhanced[i]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                // Tapered at black and white; one offset for all three channels keeps the hue.
                val bounded = (delta * toneWeight(luma(c))).coerceIn(-min(r, min(g, b)).toFloat(), (255 - max(r, max(g, b))).toFloat())
                val o = Math.round(bounded)
                enhanced[i] = (c and 0xFF000000.toInt()) or ((r + o).coerceIn(0, 255) shl 16) or ((g + o).coerceIn(0, 255) shl 8) or (b + o).coerceIn(0, 255)
            }
        }
    }
}
