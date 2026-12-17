package app.harbor.android.data.manga

import org.junit.Assert.assertEquals
import org.junit.Test

/** PC tests/manga-title-color.test.ts. */
class MangaTitleColorTest {
    @Test fun bracketedColorMarkersAreStripped() {
        assertEquals("Surviving the Game as a Barbarian", stripColorTag("Surviving the Game as a Barbarian (Color)"))
        assertEquals("Solo Leveling", stripColorTag("Solo Leveling (Official Colored)"))
        assertEquals("Solo Leveling", stripColorTag("Solo Leveling [Full Color]"))
        assertEquals("Solo Leveling", stripColorTag("Solo Leveling (Color Version)"))
        assertEquals("Solo Leveling", stripColorTag("Solo Leveling (Color, Volume)"))
        assertEquals("Solo Leveling", stripColorTag("Solo Leveling （Color）"))
        assertEquals("Solo Leveling", stripColorTag("Solo Leveling (Coloured)"))
        assertEquals("Solo Leveling Vol. 1", stripColorTag("Solo Leveling (Color) Vol. 1"))
    }

    @Test fun realUsesOfColorStay() {
        assertEquals("Color", stripColorTag("Color"))
        assertEquals("My Color Life", stripColorTag("My Color Life"))
        assertEquals("The Color of Magic (Novel)", stripColorTag("The Color of Magic (Novel)"))
        assertEquals("A Colorful Life (Colorful)", stripColorTag("A Colorful Life (Colorful)"))
    }

    @Test fun coloredEditionQualifiers() {
        val base = "JoJo's Bizarre Adventure: Part 7 Steel Ball Run"
        listOf(
            "(Digital Colored Comics)", "(Official Color)", "[Fan Colored]", "(Colored Edition)", "(Long Strip Official Colored)",
            " - Digital Colored Comics", " \u2013 Official Color", " \u2014 Fan Colored",
        ).forEach { suffix ->
            val title = if (suffix.startsWith(" ")) base + suffix else "$base $suffix"
            assertEquals(title, base, stripColorTag(title))
        }
    }
}
