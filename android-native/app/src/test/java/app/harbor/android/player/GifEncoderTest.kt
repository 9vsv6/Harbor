package app.harbor.android.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.math.abs

/** Read back with Java's own GIF reader, by name: Android's classes, which tests compile against, don't have it. */
class GifEncoderTest {
    private class Picture(val width: Int, val height: Int, private val pixels: IntArray) {
        fun getRGB(x: Int, y: Int) = pixels[y * width + x]
    }

    private fun encoded(width: Int, height: Int, vararg frames: IntArray): List<Picture> {
        val out = ByteArrayOutputStream()
        GifEncoder(out, width, height).apply { frames.forEach { frame(it, 100) }; finish() }
        val imageIO = Class.forName("javax.imageio.ImageIO")
        val readerType = Class.forName("javax.imageio.ImageReader")
        val imageType = Class.forName("java.awt.image.BufferedImage")
        val int = Int::class.javaPrimitiveType
        val reader = (imageIO.getMethod("getImageReadersByFormatName", String::class.java).invoke(null, "gif") as Iterator<*>).next()
        val input = imageIO.getMethod("createImageInputStream", Any::class.java).invoke(null, ByteArrayInputStream(out.toByteArray()))
        readerType.getMethod("setInput", Any::class.java).invoke(reader, input)
        val count = readerType.getMethod("getNumImages", Boolean::class.javaPrimitiveType).invoke(reader, true) as Int
        return (0 until count).map { i ->
            val image = readerType.getMethod("read", int).invoke(reader, i)
            val w = imageType.getMethod("getWidth").invoke(image) as Int
            val h = imageType.getMethod("getHeight").invoke(image) as Int
            Picture(w, h, imageType.getMethod("getRGB", int, int, int, int, IntArray::class.java, int, int).invoke(image, 0, 0, w, h, null, 0, w) as IntArray)
        }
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
