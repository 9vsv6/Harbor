package app.harbor.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream

class NativeTraceTest {
    private fun varint(value: Long) = ByteArrayOutputStream().apply {
        var v = value
        while (v and 0x7f.inv() != 0L) { write(((v and 0x7f) or 0x80).toInt()); v = v ushr 7 }
        write(v.toInt())
    }.toByteArray()

    private fun number(field: Int, value: Long) = varint(field.toLong() shl 3) + varint(value)
    private fun bytes(field: Int, value: ByteArray) = varint((field.toLong() shl 3) or 2) + varint(value.size.toLong()) + value
    private fun text(field: Int, value: String) = bytes(field, value.toByteArray())

    private fun thread(id: Long, function: String) = bytes(
        16, number(1, id) + bytes(2, text(2, "worker") + bytes(5, text(1, "secret memory")) +
            bytes(4, number(1, 0x1234) + text(4, function) + text(6, "/data/app/x/lib/arm64/libonnxruntime.so"))),
    )

    @Test fun `names the signal and the crashed thread's frames only`() {
        val trace = number(5, 100) + number(6, 300) + bytes(10, number(1, 4) + text(2, "SIGILL") + text(4, "ILL_ILLOPC")) +
            text(14, "abort https://example.test/?token=abc") + thread(200, "other") + thread(300, "MlasConv")
        val summary = NativeTrace.summary(trace)!!
        assertEquals("Native crash: SIGILL ILL_ILLOPC\n    at libonnxruntime.so+0x1234 (MlasConv)\n", summary)
        assertFalse("token" in summary || "secret" in summary)
    }

    @Test fun `nothing without the crashed thread`() {
        assertNull(NativeTrace.summary(ByteArray(0)))
        assertNull(NativeTrace.summary(number(6, 5) + thread(4, "other")))
    }
}
