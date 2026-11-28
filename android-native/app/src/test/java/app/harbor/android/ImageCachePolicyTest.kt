package app.harbor.android

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageCachePolicyTest {
    @Test
    fun lowRamFlagAppliesEvenWithALargerHeap() {
        assertTrue(usesSmallerImageCache(isLowRamDevice = true, memoryClassMb = 512))
    }

    @Test
    fun heapThresholdIncludes256Mb() {
        assertTrue(usesSmallerImageCache(isLowRamDevice = false, memoryClassMb = 128))
        assertTrue(usesSmallerImageCache(isLowRamDevice = false, memoryClassMb = 256))
        assertFalse(usesSmallerImageCache(isLowRamDevice = false, memoryClassMb = 257))
    }
}
