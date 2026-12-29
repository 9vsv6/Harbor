package app.harbor.android.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.math.abs

/** Read back with Java's own GIF reader. */
class GifEncoderTest {
    private fun encoded(width: Int, height: Int, vararg frames: IntArray): List<java.awt.image.BufferedImage> {
        val out = ByteArrayOutputStream()
        GifEncoder(out, width, height).apply { frames.forEach { frame(it, 100) }; finish() }
        val reader = ImageIO.getImageReadersByFormatName("gif").next()
        reader.input = ImageIO.createImageInputStream(ByteArrayInputStream(out.toByteArray()))
        return (0 until reader.getNumImages(true)).map(reader::read)
    }

    private fun apart(a: Int, b: Int) = listOf(16, 8, 0).maxOf { abs((a shr it and 255) - (b shr it and 255)) }

    @Test fun flatFramesComeBackAsTheyWere() {
        val red = IntArray(64 * 36) { 0xFFCC2010.toInt() }
        val halves = IntArray(64 * 36) { if (it % 64 < 32) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
        val read = encoded(64, 36, red, halves)
        assertEquals(2, read.size)
        assertTrue(apart(red[0], read[0].getRGB(10, 10)) <= 8)
        assertTrue(apart(halves[0], read[1].getRGB(5, 20)) <= 8)
        assertTrue(apart(halves[63], read[1].getRGB(60, 20)) <= 8)
    }

    @Test fun aBusyFrameSurvivesTheCodeTableFillingUp() {
        val width = 480; val height = 270
        val random = java.util.Random(7)
        val busy = IntArray(width * height) { i ->
            val x = i % width; val y = i / width
            (0xFF shl 24) or ((x * 255 / width) shl 16) or ((y * 255 / height) shl 8) or random.nextInt(64)
        }
        val read = encoded(width, height, busy).single()
        assertEquals(width, read.width); assertEquals(height, read.height)
        val average = busy.indices.map { apart(busy[it], read.getRGB(it % width, it / width)) }.average()
        assertTrue("average difference $average", average < 24)
    }
}
