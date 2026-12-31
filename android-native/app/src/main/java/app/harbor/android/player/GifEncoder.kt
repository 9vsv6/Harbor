package app.harbor.android.player

import java.io.OutputStream

/**
 * Writes an animated GIF frame by frame, so a long recording is never held in memory. Each frame
 * gets its own 255 colours (median cut): one palette for a whole scene bands badly in dark films.
 */
internal class GifEncoder(private val out: OutputStream, private val width: Int, private val height: Int) {
    private val histogram = IntArray(1 shl 15)
    private val nearest = ByteArray(1 shl 15)
    private val indexes = ByteArray(width * height)

    init {
        out.write("GIF89a".toByteArray(Charsets.US_ASCII))
        short(width); short(height)
        out.write(0x70); out.write(0); out.write(0)
        // Netscape's extension: play again and again.
        out.write(byteArrayOf(0x21, 0xFF.toByte(), 11))
        out.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
        out.write(byteArrayOf(3, 1, 0, 0, 0))
    }

    /** [argb] is one frame, row by row; it stays up for [delayMs]. */
    fun frame(argb: IntArray, delayMs: Long) {
        require(argb.size == width * height)
        val palette = quantize(argb)
        out.write(byteArrayOf(0x21, 0xF9.toByte(), 4, 4))
        // Players read anything under 20 ms as "unset" and slow it down.
        short((delayMs / 10).toInt().coerceIn(2, 65_535))
        out.write(0); out.write(0)
        out.write(0x2C); short(0); short(0); short(width); short(height)
        out.write(0x87) // Its own table of 256 colours.
        out.write(palette)
        compress()
    }

    fun finish() { out.write(0x3B); out.flush() }

    private fun short(value: Int) { out.write(value and 0xFF); out.write(value shr 8 and 0xFF) }

    /** Fills [indexes] and returns the colour table. */
    private fun quantize(argb: IntArray): ByteArray {
        histogram.fill(0)
        for (color in argb) histogram[bucket(color)]++
        val used = histogram.indices.filter { histogram[it] > 0 }.toIntArray()
        val boxes = mutableListOf(ColorBox(used, 0, used.size))
        while (boxes.size < 256) {
            // The box that is both wide and busy is where one colour is worst.
            val widest = boxes.filter { it.to - it.from > 1 }.maxByOrNull { it.spread().toLong() * it.count(histogram) } ?: break
            if (widest.spread() == 0) break
            boxes.remove(widest)
            boxes += widest.split(histogram)
        }
        val table = ByteArray(256 * 3)
        boxes.forEachIndexed { index, box ->
            var red = 0L; var green = 0L; var blue = 0L; var total = 0L
            for (i in box.from until box.to) {
                val color = box.colors[i]; val n = histogram[color].toLong()
                red += n * (color shr 10); green += n * (color shr 5 and 31); blue += n * (color and 31); total += n
                nearest[color] = index.toByte()
            }
            table[index * 3] = widen(red, total); table[index * 3 + 1] = widen(green, total); table[index * 3 + 2] = widen(blue, total)
        }
        for (i in argb.indices) indexes[i] = nearest[bucket(argb[i])]
        return table
    }

    /** The average of 5-bit values as 8 bits. */
    private fun widen(sum: Long, total: Long): Byte = Math.round(sum.toDouble() / total.coerceAtLeast(1) * 255 / 31).toByte()

    private fun bucket(color: Int) = (color shr 19 and 31 shl 10) or (color shr 11 and 31 shl 5) or (color shr 3 and 31)

    private class ColorBox(val colors: IntArray, val from: Int, val to: Int) {
        private fun channel(color: Int, c: Int) = color shr (10 - c * 5) and 31
        private var widestChannel = 0
        private val spread: Int
        private var count = -1L

        init {
            var best = -1
            for (c in 0..2) {
                var low = 31; var high = 0
                for (i in from until to) { val v = channel(colors[i], c); if (v < low) low = v; if (v > high) high = v }
                if (high - low > best) { best = high - low; widestChannel = c }
            }
            spread = best.coerceAtLeast(0)
        }

        fun spread() = spread
        fun count(histogram: IntArray): Long {
            if (count < 0) { count = 0; for (i in from until to) count += histogram[colors[i]] }
            return count
        }

        /** Two boxes with about as many pixels each. */
        fun split(histogram: IntArray): List<ColorBox> {
            val part = colors.copyOfRange(from, to).sortedBy { channel(it, widestChannel) }.toIntArray()
            val half = count(histogram) / 2
            var seen = 0L
            var cut = 1
            for (i in part.indices) { seen += histogram[part[i]]; if (seen >= half) { cut = i + 1; break } }
            cut = cut.coerceIn(1, part.size - 1)
            return listOf(ColorBox(part, 0, cut), ColorBox(part, cut, part.size))
        }
    }

    // ---- LZW, as GIF packs it: codes from 9 to 12 bits, in blocks of up to 255 bytes ----

    private val block = ByteArray(255)
    private var blockSize = 0
    private var bits = 0
    private var bitCount = 0

    private fun compress() {
        out.write(8)
        blockSize = 0; bits = 0; bitCount = 0
        val keys = IntArray(TABLE); val codes = IntArray(TABLE)
        keys.fill(-1)
        var size = 9
        var next = 258
        code(CLEAR, size)
        var prefix = indexes[0].toInt() and 0xFF
        for (i in 1 until indexes.size) {
            val value = indexes[i].toInt() and 0xFF
            val key = prefix shl 8 or value
            var slot = (key * -0x61c88647 ushr 19)
            while (keys[slot] != -1 && keys[slot] != key) slot = (slot + 1) and (TABLE - 1)
            if (keys[slot] == key) { prefix = codes[slot]; continue }
            code(prefix, size)
            if (next < 4096) {
                keys[slot] = key; codes[slot] = next
                if (next == 1 shl size) size++
                next++
            } else {
                code(CLEAR, size)
                keys.fill(-1); size = 9; next = 258
            }
            prefix = value
        }
        code(prefix, size)
        // The reader adds an entry for that last code too, which can widen the one after it.
        if (next == 1 shl size && size < 12) size++
        code(END, size)
        if (bitCount > 0) byte(bits and 0xFF)
        flushBlock()
        out.write(0)
    }

    private fun code(value: Int, size: Int) {
        bits = bits or (value shl bitCount)
        bitCount += size
        while (bitCount >= 8) { byte(bits and 0xFF); bits = bits ushr 8; bitCount -= 8 }
    }

    private fun byte(value: Int) {
        block[blockSize++] = value.toByte()
        if (blockSize == block.size) flushBlock()
    }

    private fun flushBlock() {
        if (blockSize == 0) return
        out.write(blockSize)
        out.write(block, 0, blockSize)
        blockSize = 0
    }

    private companion object {
        const val CLEAR = 256
        const val END = 257
        const val TABLE = 1 shl 13
    }
}
