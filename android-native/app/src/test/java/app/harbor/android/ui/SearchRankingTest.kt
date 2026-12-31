package app.harbor.android.ui

import app.harbor.android.data.Meta
import org.junit.Assert.assertEquals
import org.junit.Test

class SearchRankingTest {
    @Test fun normalizedExactTitleLeadsPrefixAndKeepsTiesInSourceOrder() {
        val wife = Meta("wife", "movie", "The Office Wife")
        val us = Meta("us", "series", "The Office")
        val uk = Meta("uk", "series", "Thé—Office")
        val special = Meta("special", "series", "The Office Christmas Special")
        val substring = Meta("substring", "movie", "Inside the Office")
        val alias = Meta("alias", "series", "Alias Match")

        val results = rankSearchResults(listOf(wife, alias, us, special, substring, uk), "  THE office! ")

        assertEquals(listOf(us, uk, wife, special, substring, alias), results)
    }

    @Test fun topMatchUsesItsTitleTierAndKeepsAddonMetadata() {
        val exact = Meta("exact", "series", "The Office")
        val prefix = Meta("prefix", "movie", "The Office Wife")
        val addonTop = Meta("top", "series", "The Office Special", poster = "addon-poster")

        val results = rankSearchResults(listOf(prefix, exact, addonTop), "the office", addonTop.copy(poster = "tmdb-poster"))

        assertEquals(listOf(exact, addonTop, prefix), results)
    }

    @Test fun aliasTopMatchLeadsTheRemainingResults() {
        val exact = Meta("exact", "series", "The Office")
        val prefix = Meta("prefix", "movie", "The Office Wife")
        val substring = Meta("substring", "movie", "Inside the Office")
        val top = Meta("top", "series", "Alias Match")

        assertEquals(listOf(exact, prefix, top, substring), rankSearchResults(listOf(substring, prefix, exact), "the office", top))
    }

    @Test fun theTitleAsTypedLeadsOneThatDiffersInPunctuation() {
        val shout = Meta("shout", "anime", "Home!")
        val home = Meta("home", "movie", "Home")
        val alone = Meta("alone", "movie", "Home Alone")

        assertEquals(listOf(home, shout, alone), rankSearchResults(listOf(shout, alone, home), "home"))
        assertEquals(listOf(shout, home, alone), rankSearchResults(listOf(home, alone, shout), "home!"))
        assertEquals(listOf(shout, home, alone), rankSearchResults(listOf(home, alone, shout), "home", shout))
    }

    @Test fun punctuationOnlyQueryKeepsSourceOrder() {
        val results = listOf(Meta("first", "movie", "Zulu"), Meta("second", "series", "Alpha"))

        assertEquals(results, rankSearchResults(results, "?!"))
    }

    @Test fun aLeadingArticleDoesNotCountAgainstATitle() {
        val junk = Meta("junk", "movie", "Matrix Dreads")
        val film = Meta("film", "movie", "The Matrix")
        val sequel = Meta("sequel", "movie", "The Matrix Resurrections")
        val inside = Meta("inside", "movie", "Inside the Matrix")

        assertEquals(listOf(film, junk, sequel, inside), rankSearchResults(listOf(inside, junk, film, sequel), "matrix"))
    }
}
