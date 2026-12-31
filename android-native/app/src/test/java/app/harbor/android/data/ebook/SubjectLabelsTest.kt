package app.harbor.android.data.ebook

import org.junit.Assert.assertEquals
import org.junit.Test

class SubjectLabelsTest {
    @Test fun catalogueHeadingsBecomeShortNames() {
        assertEquals(
            listOf("Courtship", "Domestic fiction", "England", "Romance", "Historical", "British and Irish fiction", "Drama"),
            EbookMetadata.subjectLabels(listOf("Courtship -- Fiction", "Domestic fiction", "England -- Fiction", "Fiction, Romance, Historical",
                "British and Irish fiction (fictional works by one author)", "courtship", "Drama")),
        )
    }

    @Test fun fictionStaysWhenItIsAllThereIs() {
        assertEquals(listOf("Fiction"), EbookMetadata.subjectLabels(listOf("Fiction")))
    }

    @Test fun plainGenresAreLeftAlone() {
        assertEquals(listOf("Slice of Life", "Fantasy"), EbookMetadata.subjectLabels(listOf("Slice of Life", "Fantasy")))
    }
}
