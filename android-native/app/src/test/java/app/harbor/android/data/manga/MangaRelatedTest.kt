package app.harbor.android.data.manga

import app.harbor.android.data.Net
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MangaRelatedTest {
    private fun json(text: String) = Net.json.parseToJsonElement(text).jsonObject

    private fun answer(relations: String, title: String = "Blue Lock") = json(
        """{"data":{"Page":{"media":[{"title":{"english":"$title","romaji":"Blue Lock"},"synonyms":["BLUELOCK"],"relations":{"edges":[$relations]},
        "recommendations":{"nodes":[{"mediaRecommendation":{"title":{"english":"Haikyu!!","romaji":"Haikyuu!!"},"coverImage":{"large":"c"}}},{"mediaRecommendation":null},
        {"mediaRecommendation":{"title":{"english":"Haikyu!!","romaji":"x"}}},{"mediaRecommendation":{"title":{"english":"Blue Lock"}}}]}}]}}}""",
    )

    private fun edge(id: Int, name: String, format: String, year: Int, kind: String = "ADAPTATION", type: String = "ANIME") =
        """{"relationType":"$kind","node":{"id":$id,"type":"$type","format":"$format","episodes":24,"averageScore":81,"startDate":{"year":$year},"title":{"english":"$name"}}}"""

    @Test fun picksTheMainSeries() {
        val found = MangaRelations.parse("Blue Lock", answer(listOf(
            edge(1, "Blue Lock Season 2", "TV", 2024), edge(2, "Blue Lock The Movie", "MOVIE", 2024),
            edge(3, "Blue Lock", "TV", 2022), edge(4, "Blue Lock: Episode Nagi", "MANGA", 2020, "SIDE_STORY", "MANGA"),
        ).joinToString()))
        assertEquals(3, found.anime?.anilistId)
        assertEquals(8.1, found.anime!!.score!!, 0.001)
        assertEquals(listOf("Haikyu!!"), found.similar.map { it.title })
    }

    @Test fun anotherTitlesAnswerIsIgnored() {
        val found = MangaRelations.parse("Batman: Pennyworth R.I.P.", answer(edge(3, "Blue Lock", "TV", 2022)))
        assertNull(found.anime)
        assertTrue(found.similar.isEmpty())
    }

    @Test fun nothingFound() {
        assertNull(MangaRelations.parse("Blue Lock", json("""{"data":{"Page":{"media":[]}}}""")).anime)
    }
}
