package app.harbor.android.data

import org.junit.Assert.assertEquals
import org.junit.Test

class AppUpdateSignerTest {
    private val old = 0x40
    private val new = 0x08000000

    @Test fun android9AsksForSignersBothWays() = assertEquals(old or new, AppUpdate.signerFlags(28))

    @Test fun otherVersionsAskOnce() {
        assertEquals(old, AppUpdate.signerFlags(27))
        assertEquals(new, AppUpdate.signerFlags(29))
    }
}
