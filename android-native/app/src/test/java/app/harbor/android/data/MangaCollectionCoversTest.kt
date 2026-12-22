package app.harbor.android.data

import app.harbor.android.data.manga.MANGA_COLLECTIONS
import app.harbor.android.data.manga.collectionCover
import org.junit.Assert.assertEquals
import org.junit.Test

class MangaCollectionCoversTest {
    @Test fun everyCollectionTitleHasACover() {
        // AniList has no entry for this one; it shows the plain book tile.
        assertEquals(listOf("My Picture Diary"), MANGA_COLLECTIONS.flatMap { it.titles }.distinct().filter { collectionCover(it) == null })
    }
}
