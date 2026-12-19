package app.harbor.android.data

import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Mirrors PC src/lib/debrid/debridlink.ts: ready means listed files and status 6 or 100 %. */
class DebridLinkReadyTest {
    private fun ready(json: String) = Debrid.dlComplete(Net.json.parseToJsonElement(json).jsonObject)

    @Test fun decimalPercentagesCountAsComplete() {
        assertTrue(ready("""{"files":[{"name":"a.mkv","downloadPercent":100.0},{"name":"b.mkv","downloadPercent":100}]}"""))
        assertTrue(ready("""{"status":6,"files":[{"name":"a.mkv","downloadPercent":99.5}]}"""))
    }

    @Test fun unlistedOrPartialFilesAreNotReady() {
        assertFalse(ready("""{"status":6,"files":[]}"""))
        assertFalse(ready("""{"files":[{"name":"a.mkv","downloadPercent":99.9}]}"""))
        assertFalse(ready("""{"id":"x"}"""))
    }
}
