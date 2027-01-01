package app.harbor.android.data

import app.harbor.android.ui.CatalogList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AddonCatalogsTest {
    private fun cat(name: String?, type: String = "movie", id: String = name.orEmpty().lowercase(), vararg extra: ExtraDef) = CatalogDef(type, id, name, extra.toList())
    private fun addon(id: String, vararg catalogs: CatalogDef) = Addon("https://$id.test/manifest.json", Manifest(id, id.uppercase(), catalogs = catalogs.toList()))
    private fun row(name: String, type: String = "movie", vararg ids: String) = AddonCatalogs.Row(AddonCatalogs.Entry(addon("a"), cat(name, type)), ids.map { Meta(it, type) })

    @Test fun listsWhatCanBeBrowsedInInstallOrder() {
        val one = addon(
            "one", cat("Top"), cat("Find", extra = arrayOf(ExtraDef("search", true))), cat("By year", extra = arrayOf(ExtraDef("genre", true, listOf("2027", "2026")))),
            cat("No choices", extra = arrayOf(ExtraDef("genre", true))), cat(null, id = "x"), cat("Addons", "addon_catalog"),
        )
        val list = AddonCatalogs.list(listOf(one, addon("two", cat("New", "series")), one))
        assertEquals(listOf("one-movie-top", "one-movie-by year", "two-series-new"), list.map { it.key })
        assertEquals(mapOf("genre" to "2027"), list[1].catalog.startExtras)
        assertNull(CatalogDef("movie", "s", "S", extraRequired = listOf("search")).startExtras)
    }

    @Test fun repeatsOfHarborsRowsAreLeftOutUnlessAllAreAsked() {
        val own = listOf("Popular Movies" to "movie", "Trending Series" to "series")
        val rows = listOf(row("Popular"), row("Popular", "series"), row("Trending", "series"), row("Oscars"), row("Oscars"))
        assertEquals(listOf("Popular: Series", "Oscars"), AddonCatalogs.merge(own, rows, all = false).map { it.title })
        assertEquals(listOf("Popular: Movies", "Popular: Series", "Trending", "Oscars", "Oscars"), AddonCatalogs.merge(own, rows, all = true).map { it.title })
        // Names without a Latin letter aren't all the same row.
        assertEquals(2, AddonCatalogs.merge(own, listOf(row("أفلام عربية"), row("أفلام تركية")), all = false).size)
    }

    @Test fun animeAndStreamingServicesAreTold() {
        assertTrue(AddonCatalogs.isAnime("anime", "Top", emptyList()))
        assertTrue(AddonCatalogs.isAnime("series", "Kitsu Trending", emptyList()))
        assertTrue(AddonCatalogs.isAnime("series", "Top", listOf(Meta("kitsu:1", "series"), Meta("tt1", "series"))))
        assertFalse(AddonCatalogs.isAnime("series", "Animals", listOf(Meta("tt1", "series"))))
        assertTrue(AddonCatalogs.isStreamingService("Netflix Movies"))
        assertFalse(AddonCatalogs.isStreamingService("Maximum"))
    }

    @Test fun aCatalogGoesOnSeveralPagesAndOffAgain() {
        val entry = AddonCatalogs.Entry(addon("a"), cat("Oscars"))
        val one = AddonCatalogs.toggle(emptyList(), entry, "shows")!!
        val two = AddonCatalogs.toggle(one, entry, "home")!!
        assertEquals(listOf("home", "shows"), AddonCatalogs.sections(two, entry.key))
        assertEquals(emptyList<PinnedCatalog>(), AddonCatalogs.toggle(one, entry, "shows"))
        val full = (1..AddonCatalogs.PIN_CAP).map { PinnedCatalog("p$it", "P", listOf("home")) }
        assertNull(AddonCatalogs.toggle(full, entry, "home"))
    }

    @Test fun thePageListsPinsFirstAndLeavesHiddenOnesOut() {
        val all = AddonCatalogs.list(listOf(addon("one", cat("Top"), cat("New"), cat("Old")), addon("two", cat("Best", "series"))))
        val page = CatalogList(all, "", null, null, listOf("two-series-best", "gone"), setOf("one-movie-new"))
        assertEquals(listOf("two-series-best"), page.pins.map { it.key })
        assertEquals(listOf("one-movie-top", "one-movie-old"), page.groups.getValue("ONE").map { it.key })
        assertEquals(3, page.rest.getValue("ONE").size)
        assertEquals(listOf("Best"), CatalogList(all, "two", null, null, emptyList(), emptySet()).filtered.map { it.name })
        assertEquals(1, CatalogList(all, "", "series", null, emptyList(), emptySet()).filtered.size)
        // A filter whose addon is gone doesn't empty the page.
        assertEquals(4, CatalogList(all, "", "channel", "Gone", emptyList(), emptySet()).filtered.size)
    }

    @Test fun whatYouChoseIsSavedFlat() {
        val s = AppSettings(homeGroup = HomeSettings(homeShowAllAddonRows = true, catalogsPinned = listOf("a"), pinnedCatalogs = listOf(PinnedCatalog("a", "A", listOf("home")))))
        val saved = Net.json.parseToJsonElement(encodeSettings(s)) as kotlinx.serialization.json.JsonObject
        assertTrue("pinnedCatalogs" in saved && "homeGroup" !in saved)
        assertEquals(s.homeGroup, Net.json.decodeFromJsonElement(AppSettings.serializer(), nestSettingsGroups(saved)).homeGroup)
    }
}
