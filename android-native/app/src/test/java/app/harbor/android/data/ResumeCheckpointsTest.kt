package app.harbor.android.data

import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.random.Random

class ResumeCheckpointsTest {
    @get:Rule val folder = TemporaryFolder()
    private val dir by lazy { File(folder.root, "checkpoints") }
    private val serializer = MapSerializer(String.serializer(), Resume.serializer())

    private fun at(position: Long) = Resume(position, 3_600_000, 1_700_000_000_000 + position, metaId = "tt1", type = "series", name = "اسم \"x\"", season = 1, episode = 2)
    private fun text(history: Map<String, Resume>) = Net.json.encodeToString(serializer, history)
    private fun load(text: String?): Map<String, Resume> = text?.let { Net.json.decodeFromString(serializer, it) } ?: emptyMap()

    /** What a launch after a crash reads. */
    private fun reopened(store: String, history: String?): Map<String, Resume> =
        ResumeCheckpoints(dir).over(store, history).let { if (it == null) load(history) else load(history) + it }

    @Test fun `a crash gives the same history as writing it whole, in the same order`() {
        val random = Random(7)
        repeat(300) { round ->
            val history = (0 until random.nextInt(0, 40)).associate { "tt$it:1:1" to at(random.nextLong(3_000_000)) }
            val disk = if (round % 10 == 0) null else text(history)
            val current = load(disk)
            val video = "tt${random.nextInt(50)}:1:1"
            val place = at(random.nextLong(3_000_000))
            ResumeCheckpoints(dir).run { put("resume", video, place); flush("resume", disk) }
            assertEquals((current + (video to place)).entries.toList(), reopened("resume", disk).entries.toList())
        }
    }

    @Test fun `only the newest place is written`() {
        val checkpoints = ResumeCheckpoints(dir)
        checkpoints.put("resume", "a", at(1)); checkpoints.put("resume", "a", at(2))
        checkpoints.flush("resume", null); checkpoints.flush("resume", null)
        assertEquals("a" to at(2), checkpoints.over("resume", null))
    }

    @Test fun `any later change of the history puts it out of use`() {
        val checkpoints = ResumeCheckpoints(dir)
        val before = text(mapOf("a" to at(1)))
        checkpoints.put("resume", "a", at(2)); checkpoints.flush("resume", before)
        for (other in listOf(null, "{}", text(mapOf("a" to at(3))), text(mapOf("a" to at(1), "b" to at(1))))) assertNull(checkpoints.over("resume", other))
    }

    @Test fun `a title finished in its first sitting does not come back`() {
        // Never saved before, so the history reads the same after it is finished.
        val checkpoints = ResumeCheckpoints(dir)
        val history = mapOf("other" to at(1))
        checkpoints.put("resume", "film", at(9)); checkpoints.flush("resume", text(history))
        checkpoints.put("resume", "film", at(10))
        checkpoints.cancel("resume")
        checkpoints.keepOnly("resume", history.keys)
        checkpoints.flush("resume", text(history))
        assertEquals(history, reopened("resume", text(history)))
    }

    @Test fun `a place still in the history is kept until the history is saved`() {
        val checkpoints = ResumeCheckpoints(dir)
        val before = text(mapOf("a" to at(1)))
        checkpoints.put("resume", "a", at(2)); checkpoints.flush("resume", before)
        checkpoints.keepOnly("resume", setOf("a"))
        assertEquals(at(2), reopened("resume", before)["a"])
    }

    @Test fun `profiles keep their own`() {
        val checkpoints = ResumeCheckpoints(dir)
        checkpoints.put("resume", "a", at(1)); checkpoints.put("resume@p/2", "b", at(2))
        checkpoints.flush("resume", null); checkpoints.flush("resume@p/2", null)
        assertEquals("a" to at(1), checkpoints.over("resume", null))
        assertEquals("b" to at(2), checkpoints.over("resume@p/2", null))
        assertEquals(setOf("resume", "resume@p/2"), checkpoints.stores().toSet())
        checkpoints.keepOnly("resume@p/2", emptySet())
        assertEquals(listOf("resume"), checkpoints.stores())
        checkpoints.clear()
        assertTrue(checkpoints.stores().isEmpty())
    }

    @Test fun `a cut off or damaged file is ignored`() {
        val checkpoints = ResumeCheckpoints(dir)
        assertNull(checkpoints.over("resume", null))
        checkpoints.put("resume", "a", at(1)); checkpoints.flush("resume", null)
        val file = dir.listFiles()!!.single()
        val whole = file.readText()
        // Stopped while writing: the part file is there and the last place still counts.
        File(dir, "${file.name}.part").writeText(whole.take(20))
        assertEquals("a" to at(1), checkpoints.over("resume", null))
        assertEquals(listOf("resume"), checkpoints.stores())
        for (bad in listOf("", whole.dropLast(5), "[]", "null")) {
            file.writeText(bad)
            assertNull(checkpoints.over("resume", null))
            assertTrue(checkpoints.stores().isEmpty())
        }
        checkpoints.put("resume", "a", at(3)); checkpoints.flush("resume", null)
        assertEquals("a" to at(3), checkpoints.over("resume", null))
    }

    @Test fun `a save stays small however long the history is`() {
        val history = text((0 until 5_000).associate { "tt$it:1:1" to at(it.toLong()) })
        ResumeCheckpoints(dir).run { put("resume", "tt1:1:1", at(5)); flush("resume", history) }
        assertTrue(history.length > 500_000)
        assertTrue(dir.listFiles()!!.sumOf { it.length() } < 1_000)
    }
}
