package app.harbor.android.data

/**
 * Reads the few parts of Android's native crash record (a Tombstone protobuf) worth sharing: the signal
 * and the crashed thread's frames. The record also holds memory and log lines, which may carry
 * addresses and tokens, so nothing else in it is read out.
 */
internal object NativeTrace {
    private const val MAX_FRAMES = 32

    fun summary(bytes: ByteArray): String? {
        var tid = 0L
        var signal = ""
        var code = ""
        val threads = ArrayList<Pair<Long, ByteArray>>()
        fields(bytes) { number, value, data ->
            when (number) {
                6 -> tid = value
                10 -> fields(data) { n, _, d ->
                    if (n == 2) signal = String(d)
                    if (n == 4) code = String(d)
                }
                16 -> {
                    var id = 0L
                    var thread = ByteArray(0)
                    fields(data) { n, v, d ->
                        if (n == 1) id = v
                        if (n == 2) thread = d
                    }
                    threads += id to thread
                }
            }
        }
        val crashed = threads.firstOrNull { it.first == tid }?.second ?: return null
        val frames = ArrayList<String>()
        fields(crashed) { number, _, data -> if (number == 4 && frames.size < MAX_FRAMES) frames += frame(data) }
        if (signal.isEmpty() && frames.isEmpty()) return null
        return buildString {
            appendLine("Native crash: $signal $code".trim())
            frames.forEach { appendLine("    at $it") }
        }
    }

    private fun frame(data: ByteArray): String {
        var pc = 0L
        var function = ""
        var file = ""
        fields(data) { n, v, d ->
            when (n) {
                1 -> pc = v
                4 -> function = String(d)
                6 -> file = String(d).substringAfterLast('/')
            }
        }
        return "$file+0x${java.lang.Long.toHexString(pc)}" + if (function.isEmpty()) "" else " ($function)"
    }

    /** Every field of one protobuf message: its number, its value when it is a number, its bytes when it isn't. */
    private fun fields(bytes: ByteArray, each: (number: Int, value: Long, data: ByteArray) -> Unit) {
        var at = 0
        fun varint(): Long {
            var result = 0L
            var shift = 0
            while (true) {
                val b = bytes[at++].toInt()
                result = result or ((b and 0x7f).toLong() shl shift)
                if (b and 0x80 == 0) return result
                shift += 7
            }
        }
        val none = ByteArray(0)
        while (at < bytes.size) {
            val key = varint()
            val number = (key ushr 3).toInt()
            when ((key and 7).toInt()) {
                0 -> each(number, varint(), none)
                1 -> { at += 8; each(number, 0, none) }
                2 -> {
                    val size = varint().toInt()
                    each(number, 0, bytes.copyOfRange(at, at + size))
                    at += size
                }
                5 -> { at += 4; each(number, 0, none) }
                else -> return
            }
        }
    }
}
