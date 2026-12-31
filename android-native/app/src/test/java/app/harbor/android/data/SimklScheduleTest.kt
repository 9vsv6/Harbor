package app.harbor.android.data

import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class SimklScheduleTest {
    private fun json(value: String) = Net.json.parseToJsonElement(value).jsonObject

    @Test fun picksTheFirstUpcomingAiringForEachPlannedOrWatchingTitle() {
        val tracked = SimklSchedule.readTracked(json("""{
          "shows":[
            {"status":"watching","show":{"ids":{"simkl":11,"imdb":"tt11"},"title":"Watching"}},
            {"status":"hold","show":{"ids":{"simkl":22,"imdb":"tt22"},"title":"Paused"}},
            {"status":"plantowatch","show":{"ids":{"tmdb":33},"title":"Planned"}}
          ],
          "anime":[{"status":"plantowatch","show":{"ids":{"mal":44},"title":"Anime"}}],
          "movies":[{"status":"plantowatch","movie":{"ids":{"tmdb":33},"title":"Different Film"}}]
        }"""))
        val tv = SimklSchedule.readAirings(json("""{
          "metadata":{
            "11":{"title":"Watching","ids":{"imdb":"tt11"}},
            "22":{"title":"Paused","ids":{"imdb":"tt22"}},
            "33":{"title":"Planned","ids":{"tmdb":"33"}}
          },
          "calendar":[
            {"simkl_id":11,"date":"2026-05-04"},
            {"simkl_id":22,"date":"2026-05-02"},
            {"simkl_id":11,"date":"2026-06-02"},
            {"simkl_id":11,"date":"2026-04-30"},
            {"simkl_id":33,"date":"2026-05-03"},
            {"simkl_id":11,"date":"2026-05-06"},
            {"simkl_id":99,"date":"2026-05-01"}
          ]
        }"""), "tv")
        val anime = SimklSchedule.readAirings(json("""{
          "metadata":{"44":{"title":"Anime","ids":{"mal":"44"},"ratings":{"simkl":{"rating":7.5}}}},
          "calendar":[{"simkl_id":44,"date":"2026-05-01T12:00:00Z","episode":{"season":1,"episode":3}}]
        }"""), "anime")
        val today = LocalDate.of(2026, 5, 1)
        assertEquals(listOf("Anime", "Planned", "Watching"), SimklSchedule.upcomingTitles(tracked, tv + anime, today, false).map { it.name })
        assertEquals(listOf("Planned", "Watching"), SimklSchedule.upcomingTitles(tracked, tv + anime, today, true).map { it.name })
        assertEquals(today, anime.single().date)
        assertEquals(3, anime.single().episode)
        assertEquals(7.5, anime.single().rating, 0.001)
    }
}
