package app.harbor.android.data.ebook

import android.content.Context
import app.harbor.android.data.Net
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import java.io.File
import java.net.URLEncoder
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/**
 * Mirrors PC src/lib/ebook/{api,browse-filters,collections,universes,nyt,nyt-match,nyt-rail}.ts.
 * Provides Google Books + Wikidata + Open Library aggregation, verified identity matching,
 * NYT bestseller rails, award & subject collections, adaptations, author universes,
 * recommendations, browse filters, and title-language display helpers.
 */
object EbookMetadata {
    const val NYT_PRIMARY_LIST = "combined-print-and-e-book-fiction"
    const val NYT_ATTRIBUTION = "Data provided by The New York Times"
    private const val NYT_API = "https://api.nytimes.com/svc/books/v3/lists/full-overview.json"
    private const val NYT_FRESH_MS = 7L * 24 * 60 * 60 * 1000
    private const val NYT_PREFIX = "nyt:"

    val CATEGORIES: Map<String, List<String>> = linkedMapOf(
        "Fiction" to listOf(
            "Novel", "Novella", "Short story", "Fantasy", "Science fiction", "Romance",
            "Mystery / Detective", "Thriller / Suspense", "Horror", "Historical fiction",
            "Adventure", "Literary fiction", "Young Adult (YA)",
        ),
        "Non-fiction" to listOf(
            "Self-help / Personal development", "Psychology", "Philosophy",
            "Biography / Autobiography / Memoir", "History", "Business & Finance",
            "Science", "Technology", "Health & Fitness", "Politics & Society",
            "True crime", "Travel", "Education / Textbooks", "Reference / Guides",
            "Essays", "Religion & Spirituality", "Cookbooks",
        ),
    )

    val FILTER_GENRES: List<String> = listOf(
        "Cheat system", "Comedy", "Cultivation", "Fantasy", "LitRPG",
        "Mystery", "Romance", "Sci-fi", "Slice of Life", "Sports", "Thriller",
    )

    private val GENRE_ALIASES: Map<String, List<String>> = mapOf(
        "cheat system" to listOf("cheat system", "system"),
        "sci fi" to listOf("sci fi", "science fiction"),
        "mystery" to listOf("mystery", "detective"),
        "thriller" to listOf("thriller", "suspense"),
    )

    data class AwardDef(val id: String, val name: String, val subtitle: String, val titles: List<String>)

    val AWARD_COLLECTIONS: List<AwardDef> = listOf(
        AwardDef(
            "nyt-21st",
            "The Times: Best Books of the 21st Century",
            "From the New York Times critics' list of the century so far",
            listOf(
                "My Brilliant Friend", "The Warmth of Other Suns", "Wolf Hall", "The Known World",
                "The Corrections", "2666", "The Underground Railroad", "Austerlitz",
                "Never Let Me Go", "Gilead", "The Road", "Pachinko", "Normal People",
                "The Sympathizer", "Station Eleven", "Atonement", "Life After Life", "The Overstory",
            ),
        ),
        AwardDef(
            "screen",
            "Read It Before You Watch It",
            "Books behind the films and series everyone knows",
            listOf(
                "Dune", "The Lord of the Rings", "Fight Club", "No Country for Old Men",
                "The Shining", "Gone Girl", "The Martian", "Jurassic Park",
                "Do Androids Dream of Electric Sheep?", "The Godfather",
                "The Silence of the Lambs", "A Clockwork Orange", "The Hunger Games",
                "Ready Player One", "Call Me by Your Name", "The Handmaid's Tale",
                "The Girl with the Dragon Tattoo", "Life of Pi", "American Psycho", "Shutter Island",
            ),
        ),
        AwardDef(
            "banned",
            "Banned and Challenged",
            "Books someone tried to pull from a shelf",
            listOf(
                "1984", "Brave New World", "Fahrenheit 451", "To Kill a Mockingbird",
                "The Catcher in the Rye", "Beloved", "The Handmaid's Tale", "Lolita",
                "Animal Farm", "Slaughterhouse-Five", "The Color Purple", "Of Mice and Men", "Ulysses",
            ),
        ),
        AwardDef(
            "nobel",
            "Nobel Laureates in Literature",
            "Signature works by winners of the Nobel Prize",
            listOf(
                "One Hundred Years of Solitude", "The Old Man and the Sea", "Never Let Me Go",
                "Beloved", "The Stranger", "Snow", "Blindness", "Disgrace",
                "The Tin Drum", "Doctor Zhivago", "Lord of the Flies",
            ),
        ),
        AwardDef(
            "modern-classics",
            "Modern Classics",
            "Twentieth century books that never left the shelf",
            listOf(
                "The Great Gatsby", "Catch-22", "On the Road", "The Bell Jar",
                "One Flew Over the Cuckoo's Nest", "Slaughterhouse-Five",
                "The Catcher in the Rye", "Invisible Man", "Things Fall Apart",
                "Mrs Dalloway", "The Sun Also Rises",
            ),
        ),
        AwardDef(
            "dystopia",
            "Dystopias",
            "Futures nobody would choose to live in",
            listOf(
                "1984", "Brave New World", "Fahrenheit 451", "The Handmaid's Tale", "We",
                "The Road", "Never Let Me Go", "Parable of the Sower", "The Children of Men",
                "A Clockwork Orange", "Station Eleven",
            ),
        ),
        AwardDef(
            "crime",
            "Crime and Mystery Essentials",
            "Whodunits, noir, and psychological thrillers",
            listOf(
                "And Then There Were None", "Murder on the Orient Express", "The Big Sleep",
                "In Cold Blood", "Gone Girl", "The Name of the Rose",
                "The Girl with the Dragon Tattoo", "The Secret History", "The Hound of the Baskervilles",
            ),
        ),
    )

    val UNIVERSES: List<EbookUniverse> = listOf(
        EbookUniverse("against-the-gods", "Against the Gods", "Against the Gods", listOf("Ni Tian Xie Shen", "ضد الآلهة"), 18),
        EbookUniverse("reverend-insanity", "Reverend Insanity", "Reverend Insanity", listOf("Master of Gu", "Gu Daoist Master", "القس المجنون"), 350),
        EbookUniverse("lord-of-mysteries", "Lord of Mysteries", "Lord of Mysteries", listOf("Lord of the Mysteries", "لورد الغوامض"), 275),
        EbookUniverse("beginning-after-the-end", "The Beginning After the End", "The Beginning After the End", listOf("TBATE", "البداية بعد النهاية"), 225),
        EbookUniverse("omniscient-reader", "Omniscient Reader's Viewpoint", "Omniscient Reader's Viewpoint", listOf("Omniscient Reader", "ORV"), 205),
        EbookUniverse(
            "solo-leveling", "Solo Leveling", "Solo Leveling", listOf("Only I Level Up", "I Alone Level Up"), 260,
            logo = "https://artworks.thetvdb.com/banners/v4/series/389597/clearlogo/6749c5054f0aa.png",
            backdrop = "https://s4.anilist.co/file/anilistcdn/media/anime/banner/151807-37yfQA3ym8PA.jpg",
        ),
        EbookUniverse("martial-peak", "Martial Peak", "Martial Peak", listOf("Wu Lian Dian Feng"), 30),
        EbookUniverse("battle-through-the-heavens", "Battle Through the Heavens", "Battle Through the Heavens", listOf("Fights Break Sphere", "Dou Po Cang Qiong"), 12),
        EbookUniverse("tales-of-demons-and-gods", "Tales of Demons and Gods", "Tales of Demons and Gods", listOf("Yao Shen Ji"), 130),
        EbookUniverse("coiling-dragon", "Coiling Dragon", "Coiling Dragon", listOf("Panlong"), 45),
        EbookUniverse("i-shall-seal-the-heavens", "I Shall Seal the Heavens", "I Shall Seal the Heavens", listOf("Wo Yu Feng Tian"), 155),
        EbookUniverse("renegade-immortal", "Renegade Immortal", "Renegade Immortal", listOf("Xian Ni"), 195),
        EbookUniverse("a-will-eternal", "A Will Eternal", "A Will Eternal", listOf("Yi Nian Yong Heng"), 175),
        EbookUniverse("legendary-mechanic", "The Legendary Mechanic", "The Legendary Mechanic", listOf("Transcendental Mechanic"), 215),
        EbookUniverse("release-that-witch", "Release That Witch", "Release That Witch", listOf("Fang Kai Na Ge Nu Wu"), 325),
        EbookUniverse("kings-avatar", "The King's Avatar", "The King's Avatar", listOf("Quan Zhi Gao Shou"), 55),
        EbookUniverse("overlord", "Overlord", "Overlord", emptyList(), 285),
        EbookUniverse("mushoku-tensei", "Mushoku Tensei", "Mushoku Tensei", listOf("Jobless Reincarnation"), 38),
        EbookUniverse("re-zero", "Re:Zero", "Re Zero", listOf("Re:Zero Starting Life in Another World"), 300),
        EbookUniverse(
            "slime", "That Time I Got Reincarnated as a Slime", "That Time I Got Reincarnated as a Slime",
            listOf("Tensei Shitara Slime Datta Ken"), 210,
            logo = "https://artworks.thetvdb.com/banners/v4/series/352408/clearlogo/611c83c1eba90.png",
            backdrop = "https://s4.anilist.co/file/anilistcdn/media/anime/banner/101280-9t7J3774n955.jpg",
        ),
    )

    private val enrichmentCache = ConcurrentHashMap<String, List<Ebook>>()
    private val adaptationsCache = ConcurrentHashMap<String, EbookAdaptations>()

    // ---- Identity normalization & verified matching (PC src/lib/ebook/api.ts) ----

    // Kept ready: these run for every book on the page, and building one costs far more than using it.
    private val ARABIC_MARKS = Regex("[\u0610-\u061a\u0640\u064b-\u065f\u0670\u06d6-\u06ed]")
    private val ARABIC_ALEF = Regex("[أإآٱ]")
    private val NOT_WORD = Regex("[^\\p{L}\\p{N}]+")
    private val ARTICLES = Regex("\\b(?:a|an|the)\\b")
    private val SPACES = Regex("\\s+")
    private val MARKS = Regex("\\p{M}+")

    fun titleKey(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFKC)
        .lowercase(Locale.ROOT)
        .replace(ARABIC_MARKS, "")
        .replace(ARABIC_ALEF, "ا")
        .replace('ى', 'ي')
        .replace(NOT_WORD, " ")
        .trim()

    fun identityTitleKey(value: String): String = titleKey(value)
        .replace(ARTICLES, " ")
        .replace(SPACES, " ")
        .trim()

    fun authorListsMatch(left: List<String>, right: List<String>): Boolean = left.any { a ->
        right.any { b ->
            val x = titleKey(a)
            val y = titleKey(b)
            if (x.isEmpty() || y.isEmpty()) false
            else {
                val tx = x.split(' ').filter(String::isNotEmpty).sorted().joinToString(" ")
                val ty = y.split(' ').filter(String::isNotEmpty).sorted().joinToString(" ")
                x == y || tx == ty || (x.length > 4 && y.length > 4 && (x.contains(y) || y.contains(x)))
            }
        }
    }

    fun explicitMetadataMatch(source: Ebook, metadata: Ebook): Boolean =
        (source.anilistId != null && source.anilistId == metadata.anilistId) ||
            (!source.googleBooksId.isNullOrBlank() && source.googleBooksId == metadata.googleBooksId) ||
            (!source.openLibraryId.isNullOrBlank() && source.openLibraryId == metadata.openLibraryId) ||
            (!source.wikidataId.isNullOrBlank() && source.wikidataId == metadata.wikidataId) ||
            (!source.isbn.isNullOrBlank() && source.isbn == metadata.isbn)

    fun verifiedMetadataMatch(source: Ebook, metadata: Ebook): Boolean {
        if (explicitMetadataMatch(source, metadata)) return true
        val sourceTitles = buildSet {
            add(identityTitleKey(source.title))
            source.seriesTitle?.let { add(identityTitleKey(it)) }
            source.altTitle?.split('|')?.forEach { add(identityTitleKey(it)) }
        }.filter(String::isNotBlank).toSet()
        val metadataTitles = buildList {
            add(identityTitleKey(metadata.title))
            metadata.altTitle?.split('|')?.forEach { add(identityTitleKey(it)) }
        }.filter(String::isNotBlank)
        if (metadataTitles.none { it in sourceTitles }) return false
        if (metadata.providerId == "anilist") {
            return source.authors.isNotEmpty() && metadata.authors.isNotEmpty() && authorListsMatch(source.authors, metadata.authors)
        }
        if (metadata.providerId == "wikidata") {
            if (!Regex("\\b(?:(?:web|light)\\s+)?novel\\b|\\b(?:book|novel) series\\b|\\bliterary work\\b", RegexOption.IGNORE_CASE).containsMatchIn(metadata.description)) {
                return false
            }
            return source.authors.isEmpty() || metadata.authors.isEmpty() || authorListsMatch(source.authors, metadata.authors)
        }
        if (source.authors.isEmpty() || metadata.authors.isEmpty()) {
            if (source.year != null && metadata.year != null && abs(source.year - metadata.year) > 1) return false
            return true
        }
        return authorListsMatch(source.authors, metadata.authors)
    }

    fun mergeMetadata(base: Ebook, metadata: List<Ebook>): Ebook {
        var current = base
        for (candidate in metadata) {
            if (!verifiedMetadataMatch(current, candidate)) continue
            current = current.copy(
                authors = current.authors.ifEmpty { candidate.authors },
                cover = current.cover ?: candidate.cover,
                description = if (candidate.description.length > current.description.length) candidate.description else current.description,
                genres = (current.genres + candidate.genres).distinct().take(12),
                anilistId = current.anilistId ?: candidate.anilistId,
                googleBooksId = current.googleBooksId ?: candidate.googleBooksId,
                openLibraryId = current.openLibraryId ?: candidate.openLibraryId,
                wikidataId = current.wikidataId ?: candidate.wikidataId,
                isbn = current.isbn ?: candidate.isbn,
                seriesTitle = current.seriesTitle ?: candidate.seriesTitle,
                altTitle = listOfNotNull(current.altTitle, candidate.altTitle)
                    .flatMap { it.split('|') }.map(String::trim).filter(String::isNotBlank).distinct().joinToString("|").takeIf(String::isNotBlank),
                year = current.year ?: candidate.year,
                publishedAt = current.publishedAt ?: candidate.publishedAt,
                status = current.status ?: candidate.status,
                originalLanguage = current.originalLanguage ?: candidate.originalLanguage,
                pages = current.pages ?: candidate.pages,
                editionCount = current.editionCount ?: candidate.editionCount,
                readerRating = current.readerRating ?: candidate.readerRating,
                readerRatingCount = current.readerRatingCount ?: candidate.readerRatingCount,
                shelvedBy = current.shelvedBy ?: candidate.shelvedBy,
                siteUrl = current.siteUrl ?: candidate.siteUrl,
            )
        }
        return current
    }

    // ---- Google Books + Wikidata + Open Library aggregation ----

    suspend fun validateGoogleBooksApiKey(apiKey: String) {
        val key = apiKey.trim()
        if (key.isEmpty()) return
        val url = "https://www.googleapis.com/books/v1/volumes".toHttpUrl().newBuilder()
            .addQueryParameter("q", "intitle:Harbor")
            .addQueryParameter("maxResults", "1")
            .addQueryParameter("key", key)
            .build().toString()
        Net.get(url, maxBytes = 512 * 1024L)
    }

    suspend fun fetchGoogleBooksMetadata(book: Ebook, apiKey: String = ""): List<Ebook> = withContext(Dispatchers.IO) {
        runCatching {
            val q = buildString {
                if (!book.isbn.isNullOrBlank()) append("isbn:${book.isbn}")
                else {
                    append("intitle:\"${book.title}\"")
                    book.authors.firstOrNull()?.takeIf(String::isNotBlank)?.let { append(" inauthor:\"$it\"") }
                }
            }
            val builder = "https://www.googleapis.com/books/v1/volumes".toHttpUrl().newBuilder()
                .addQueryParameter("q", q)
                .addQueryParameter("maxResults", "5")
            if (apiKey.isNotBlank()) builder.addQueryParameter("key", apiKey.trim())
            val root = Net.parseObject(Net.get(builder.build().toString(), maxBytes = 2L * 1024 * 1024))
            (root["items"] as? JsonArray).orEmpty().mapNotNull { raw ->
                val item = raw as? JsonObject ?: return@mapNotNull null
                val id = item.str("id").takeIf(String::isNotBlank) ?: return@mapNotNull null
                val info = item["volumeInfo"] as? JsonObject ?: return@mapNotNull null
                val ids = (info["industryIdentifiers"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
                val isbn = ids.firstOrNull { it.str("type") == "ISBN_13" }?.str("identifier")
                    ?: ids.firstOrNull { it.str("type") == "ISBN_10" }?.str("identifier")
                val images = info["imageLinks"] as? JsonObject
                val cover = listOf("extraLarge", "large", "medium", "thumbnail", "smallThumbnail")
                    .firstNotNullOfOrNull { images?.str(it)?.takeIf(String::isNotBlank) }
                    ?.replace(Regex("^http:"), "https:")
                val published = info.str("publishedDate").takeIf(String::isNotBlank)
                val year = published?.let { Regex("\\d{4}").find(it)?.value?.toIntOrNull() }
                Ebook(
                    id = "googlebooks:$id",
                    title = info.str("title").ifBlank { book.title },
                    authors = info.strings("authors"),
                    cover = cover,
                    description = EbookFiles.plainHtml(info.str("description")),
                    genres = info.strings("categories"),
                    providerId = "googlebooks",
                    sourceItemId = id,
                    googleBooksId = id,
                    isbn = isbn,
                    altTitle = info.str("subtitle").takeIf(String::isNotBlank),
                    year = year,
                    publishedAt = published,
                    pages = info.str("pageCount").toIntOrNull(),
                    readerRating = info.str("averageRating").toDoubleOrNull(),
                    readerRatingCount = info.str("ratingsCount").toIntOrNull(),
                    siteUrl = info.str("infoLink").takeIf(String::isNotBlank),
                    language = info.str("language"),
                )
            }
        }.getOrDefault(emptyList())
    }

    suspend fun fetchWikidataMetadata(book: Ebook): List<Ebook> = withContext(Dispatchers.IO) {
        runCatching {
            val escaped = JsonPrimitive(book.title).toString()
            val lang = if (book.title.any { it in '\u0600'..'\u06FF' }) "ar" else "en"
            val sparql = """
                PREFIX wd: <http://www.wikidata.org/entity/>
                PREFIX wdt: <http://www.wikidata.org/prop/direct/>
                PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
                PREFIX skos: <http://www.w3.org/2004/02/skos/core#>
                SELECT DISTINCT ?item ?itemLabel ?itemDescription ?authorLabel ?olId ?gbId ?isbn ?date WHERE {
                  VALUES ?kind { wd:Q571 wd:Q8261 wd:Q277759 wd:Q1667921 wd:Q7725634 wd:Q47461344 }
                  ?item (rdfs:label|skos:altLabel) $escaped@$lang.
                  ?item wdt:P31 ?kind.
                  OPTIONAL { ?item wdt:P50 ?author. }
                  OPTIONAL { ?item wdt:P648 ?olId. }
                  OPTIONAL { ?item wdt:P675 ?gbId. }
                  OPTIONAL { ?item wdt:P212 ?isbn. }
                  OPTIONAL { ?item wdt:P577 ?date. }
                  SERVICE wikibase:label { bd:serviceParam wikibase:language "$lang,en,ar". }
                } LIMIT 5
            """.trimIndent()
            val url = "https://query.wikidata.org/sparql".toHttpUrl().newBuilder()
                .addQueryParameter("query", sparql)
                .addQueryParameter("format", "json")
                .build().toString()
            val req = Request.Builder().url(url)
                .header("Accept", "application/sparql-results+json")
                .header("User-Agent", "Harbor/1.0 (Android; eBook metadata)")
                .build()
            val root = Net.parseObject(Net.call(req, ownUserAgent = true))
            val bindings = root["results"]?.jsonObject?.get("bindings") as? JsonArray ?: return@runCatching emptyList()
            bindings.mapNotNull { raw ->
                val b = raw as? JsonObject ?: return@mapNotNull null
                val itemUri = b["item"]?.jsonObject?.str("value").orEmpty()
                val qid = Regex("Q\\d+$").find(itemUri)?.value ?: return@mapNotNull null
                val label = b["itemLabel"]?.jsonObject?.str("value").orEmpty().ifBlank { book.title }
                val desc = b["itemDescription"]?.jsonObject?.str("value").orEmpty()
                val date = b["date"]?.jsonObject?.str("value").orEmpty()
                val year = Regex("(\\d{4})").find(date)?.groupValues?.getOrNull(1)?.toIntOrNull()
                val candidate = Ebook(
                    id = "wikidata:$qid",
                    title = label,
                    authors = listOfNotNull(b["authorLabel"]?.jsonObject?.str("value")?.takeIf { it.isNotBlank() && !Regex("Q\\d+").matches(it) }),
                    description = desc,
                    providerId = "wikidata",
                    sourceItemId = qid,
                    wikidataId = qid,
                    openLibraryId = b["olId"]?.jsonObject?.str("value")?.takeIf(String::isNotBlank),
                    googleBooksId = b["gbId"]?.jsonObject?.str("value")?.takeIf(String::isNotBlank),
                    isbn = b["isbn"]?.jsonObject?.str("value")?.takeIf(String::isNotBlank),
                    year = year,
                    siteUrl = "https://www.wikidata.org/wiki/$qid",
                )
                if (!verifiedMetadataMatch(book, candidate)) return@mapNotNull null
                candidate
            }
        }.getOrDefault(emptyList())
    }

    private suspend fun fetchWikipediaSummary(title: String, lang: String): Pair<String, String?>? = runCatching {
        val encoded = URLEncoder.encode(title.replace(' ', '_'), "UTF-8")
        val url = "https://${if (lang == "ar") "ar" else "en"}.wikipedia.org/api/rest_v1/page/summary/$encoded"
        val obj = Net.parseObject(Net.get(url, maxBytes = 512 * 1024L))
        val extract = obj.str("extract")
        val image = obj["originalimage"]?.jsonObject?.str("source")?.takeIf(String::isNotBlank)
            ?: obj["thumbnail"]?.jsonObject?.str("source")?.takeIf(String::isNotBlank)
        extract to image
    }.getOrNull()

    suspend fun fetchOpenLibraryMetadata(book: Ebook): List<Ebook> = withContext(Dispatchers.IO) {
        runCatching {
            val fields = "key,title,alternative_title,author_name,cover_i,first_publish_year,isbn,series,subject,first_sentence,number_of_pages_median,edition_count,ratings_average,ratings_count,want_to_read_count,language"
            val builder = "https://openlibrary.org/search.json".toHttpUrl().newBuilder()
                .addQueryParameter("title", book.title)
                .addQueryParameter("limit", "5")
                .addQueryParameter("fields", fields)
            book.authors.firstOrNull()?.takeIf(String::isNotBlank)?.let { builder.addQueryParameter("author", it) }
            val root = Net.parseObject(Net.get(builder.build().toString(), maxBytes = 4L * 1024 * 1024))
            (root["docs"] as? JsonArray).orEmpty().mapNotNull { raw ->
                val item = raw as? JsonObject ?: return@mapNotNull null
                val key = item.str("key").removePrefix("/works/").takeIf(String::isNotBlank) ?: return@mapNotNull null
                val firstSentence = when (val fs = item["first_sentence"]) {
                    is JsonArray -> fs.firstOrNull()?.jsonPrimitive?.contentOrNull.orEmpty()
                    is JsonPrimitive -> fs.contentOrNull.orEmpty()
                    else -> ""
                }
                val alts = when (val alt = item["alternative_title"]) {
                    is JsonArray -> alt.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.joinToString("|")
                    is JsonPrimitive -> alt.contentOrNull.orEmpty()
                    else -> ""
                }
                Ebook(
                    id = "openlibrary:$key",
                    title = item.str("title").ifBlank { book.title },
                    authors = item.strings("author_name"),
                    cover = item.str("cover_i").takeIf(String::isNotBlank)?.let { "https://covers.openlibrary.org/b/id/$it-L.jpg" },
                    description = firstSentence,
                    genres = item.strings("subject").take(8),
                    providerId = "openlibrary",
                    sourceItemId = key,
                    openLibraryId = key,
                    isbn = item.strings("isbn").firstOrNull(),
                    seriesTitle = item.strings("series").firstOrNull(),
                    altTitle = alts.takeIf(String::isNotBlank),
                    year = item.str("first_publish_year").toIntOrNull(),
                    pages = item.str("number_of_pages_median").toIntOrNull(),
                    editionCount = item.str("edition_count").toIntOrNull(),
                    readerRating = item.str("ratings_average").toDoubleOrNull(),
                    readerRatingCount = item.str("ratings_count").toIntOrNull(),
                    shelvedBy = item.str("want_to_read_count").toIntOrNull(),
                    siteUrl = "https://openlibrary.org/works/$key",
                )
            }
        }.getOrDefault(emptyList())
    }

    /** Aggregates Google Books + Wikidata + Open Library with verified identity matching. */
    suspend fun enrich(book: Ebook, googleBooksApiKey: String = ""): Ebook {
        val key = listOf(book.title, book.authors.joinToString("|"), book.isbn, book.year, book.googleBooksId, book.openLibraryId, book.wikidataId, googleBooksApiKey).toString()
        enrichmentCache[key]?.let { return mergeMetadata(book, it) }
        val candidates = coroutineScope {
            val google = async { fetchGoogleBooksMetadata(book, googleBooksApiKey) }
            val wikidata = async { fetchWikidataMetadata(book) }
            val openLib = async { fetchOpenLibraryMetadata(book) }
            listOf(google, openLib, wikidata).awaitAll().flatten()
        }
        enrichmentCache[key] = candidates
        val merged = mergeMetadata(book, candidates)
        val wiki = candidates.firstOrNull { it.providerId == "wikidata" && verifiedMetadataMatch(book, it) }
        val summary = wiki?.let { fetchWikipediaSummary(it.title, if (it.title.any { ch -> ch in '\u0600'..'\u06FF' }) "ar" else "en") }
        return merged.copy(description = summary?.first?.takeIf { it.length > merged.description.length } ?: merged.description, cover = merged.cover ?: summary?.second)
    }

    // ---- Adaptations (PC src/lib/ebook/api.ts ebookAdaptations) ----

    suspend fun fetchAdaptations(book: Ebook): EbookAdaptations {
        val key = listOf(book.id, book.title, book.anilistId, book.wikidataId).toString()
        adaptationsCache[key]?.let { return it }
        val result = coroutineScope {
            val anilistJob = async { fetchAniListAdaptations(book) }
            val wikidataJob = async { fetchWikidataAdaptations(book) }
            val (anime, manga) = anilistJob.await()
            val liveAction = wikidataJob.await()
            EbookAdaptations(manga = manga, anime = anime, liveAction = liveAction)
        }
        // Nothing found may be a lookup that failed: ask again next time.
        if (result.all.isNotEmpty()) adaptationsCache[key] = result
        return result
    }

    private suspend fun fetchAniListAdaptations(book: Ebook): Pair<List<EbookAdaptation>, List<EbookAdaptation>> = withContext(Dispatchers.IO) {
        runCatching {
            val query = if (book.anilistId != null) {
                "query(\$id:Int){Media(id:\$id,type:MANGA,format:NOVEL){title{english romaji native}relations{edges{relationType node{id type format title{english romaji native}coverImage{large}startDate{year}description(asHtml:false)siteUrl}}}}}"
            } else {
                "query(\$search:String){Media(search:\$search,type:MANGA,format:NOVEL){title{english romaji native}relations{edges{relationType node{id type format title{english romaji native}coverImage{large}startDate{year}description(asHtml:false)siteUrl}}}}}"
            }
            val vars = buildJsonObject {
                if (book.anilistId != null) put("id", book.anilistId) else put("search", book.title)
            }
            val body = buildJsonObject { put("query", query); put("variables", vars) }.toString()
            val root = Net.parseObject(Net.postJson("https://graphql.anilist.co", body))
            val media = root["data"]?.jsonObject?.get("Media") as? JsonObject
            if (book.anilistId == null) {
                val titles = media?.get("title") as? JsonObject
                val wanted = (listOf(book.title) + book.altTitle.orEmpty().split('|')).map(::identityTitleKey).filter(String::isNotBlank)
                if (titles?.values.orEmpty().none { identityTitleKey(it.jsonPrimitive.contentOrNull.orEmpty()) in wanted }) return@runCatching emptyList<EbookAdaptation>() to emptyList()
            }
            val edges = media?.get("relations")?.jsonObject?.get("edges") as? JsonArray
                ?: return@runCatching emptyList<EbookAdaptation>() to emptyList()
            val anime = mutableListOf<EbookAdaptation>()
            val manga = mutableListOf<EbookAdaptation>()
            for (raw in edges) {
                val edge = raw as? JsonObject ?: continue
                val relation = edge.str("relationType")
                val node = edge["node"] as? JsonObject ?: continue
                val type = node.str("type")
                val format = node.str("format")
                if (format == "NOVEL") continue
                val id = node.str("id").toIntOrNull() ?: continue
                val titles = node["title"] as? JsonObject
                val title = titles?.str("english").orEmpty().ifBlank { titles?.str("romaji").orEmpty() }.ifBlank { titles?.str("native").orEmpty() }
                if (title.isBlank()) continue
                val item = EbookAdaptation(
                    id = "anilist:$id",
                    kind = if (type == "ANIME") "anime" else "manga",
                    title = title,
                    altTitles = listOfNotNull(titles?.str("romaji"), titles?.str("native")).filter(String::isNotBlank).distinct(),
                    source = "anilist",
                    anilistId = id,
                    poster = node["coverImage"]?.jsonObject?.str("large")?.takeIf(String::isNotBlank),
                    year = node["startDate"]?.jsonObject?.str("year")?.toIntOrNull(),
                    format = format.replace('_', ' ').lowercase(Locale.ROOT),
                    relation = relation.replace('_', ' ').lowercase(Locale.ROOT),
                    description = EbookFiles.plainHtml(node.str("description")),
                    siteUrl = node.str("siteUrl").takeIf(String::isNotBlank),
                )
                if (type == "ANIME") anime.add(item) else if (type == "MANGA") manga.add(item)
            }
            anime.distinctBy { it.id } to manga.distinctBy { it.id }
        }.getOrDefault(emptyList<EbookAdaptation>() to emptyList())
    }

    private suspend fun fetchWikidataAdaptations(book: Ebook): List<EbookAdaptation> = withContext(Dispatchers.IO) {
        runCatching {
            val qid = book.wikidataId ?: return@runCatching emptyList()
            val sparql = """
                PREFIX wd: <http://www.wikidata.org/entity/>
                PREFIX wdt: <http://www.wikidata.org/prop/direct/>
                SELECT ?adapt ?adaptLabel ?adaptDescription (SAMPLE(?imdbId) AS ?imdb) (MIN(?released) AS ?date) WHERE {
                  { ?adapt wdt:P144 wd:$qid. } UNION { wd:$qid wdt:P4969 ?adapt. }
                  VALUES ?kind { wd:Q11424 wd:Q5398426 wd:Q506240 wd:Q21191270 }
                  ?adapt wdt:P31 ?kind.
                  OPTIONAL { ?adapt wdt:P345 ?imdbId. }
                  OPTIONAL { ?adapt wdt:P577 ?released. }
                  SERVICE wikibase:label { bd:serviceParam wikibase:language "en". }
                } GROUP BY ?adapt ?adaptLabel ?adaptDescription LIMIT 16
            """.trimIndent()
            val url = "https://query.wikidata.org/sparql".toHttpUrl().newBuilder()
                .addQueryParameter("query", sparql)
                .addQueryParameter("format", "json")
                .build().toString()
            val req = Request.Builder().url(url)
                .header("Accept", "application/sparql-results+json")
                .header("User-Agent", "Harbor/1.0 (Android; eBook adaptations)")
                .build()
            val root = Net.parseObject(Net.call(req, ownUserAgent = true))
            val bindings = root["results"]?.jsonObject?.get("bindings") as? JsonArray ?: return@runCatching emptyList()
            bindings.mapNotNull { raw ->
                val b = raw as? JsonObject ?: return@mapNotNull null
                val uri = b["adapt"]?.jsonObject?.str("value").orEmpty()
                val id = Regex("Q\\d+$").find(uri)?.value ?: return@mapNotNull null
                val label = b["adaptLabel"]?.jsonObject?.str("value").orEmpty()
                if (label.isBlank() || label == id) return@mapNotNull null
                val date = b["date"]?.jsonObject?.str("value").orEmpty()
                EbookAdaptation(
                    id = "wikidata:$id",
                    kind = "liveAction",
                    title = label,
                    source = "wikidata",
                    wikidataId = id,
                    poster = b["imdb"]?.jsonObject?.str("value")?.takeIf { it.matches(Regex("tt\\d+")) }?.let { "https://images.metahub.space/poster/medium/$it/img" },
                    year = Regex("(\\d{4})").find(date)?.groupValues?.getOrNull(1)?.toIntOrNull(),
                    format = "film / series",
                    description = b["adaptDescription"]?.jsonObject?.str("value")?.takeIf(String::isNotBlank),
                    siteUrl = "https://www.wikidata.org/wiki/$id",
                )
            }.distinctBy { it.id }
        }.getOrDefault(emptyList())
    }

    // ---- Recommendations & Author Universes ----

    suspend fun recommendedBooks(book: Ebook, candidates: List<Ebook>): List<Ebook> = withContext(Dispatchers.IO) {
        val currentGenres = book.genres.map(::normalizeGenre).filter(String::isNotBlank)
        fun overlap(candidate: Ebook): Int {
            val cg = candidate.genres.map(::normalizeGenre).filter(String::isNotBlank)
            return currentGenres.count { wanted -> cg.any { g -> g == wanted || g.contains(wanted) || wanted.contains(g) } }
        }
        val pool = mutableListOf<Ebook>()
        if (book.anilistId != null) {
            runCatching {
                val query = "query(\$id:Int){Media(id:\$id,type:MANGA,format:NOVEL){recommendations(perPage:15,sort:RATING_DESC){nodes{mediaRecommendation{id format title{english romaji native}coverImage{large}description(asHtml:false)genres averageScore}}}}}"
                val body = buildJsonObject { put("query", query); put("variables", buildJsonObject { put("id", book.anilistId) }) }.toString()
                val root = Net.parseObject(Net.postJson("https://graphql.anilist.co", body))
                val nodes = root["data"]?.jsonObject?.get("Media")?.jsonObject?.get("recommendations")?.jsonObject?.get("nodes") as? JsonArray
                nodes.orEmpty().forEach { raw ->
                    val media = raw.jsonObject["mediaRecommendation"] as? JsonObject ?: return@forEach
                    if (media.str("format") != "NOVEL") return@forEach
                    val id = media.str("id").toIntOrNull() ?: return@forEach
                    val t = media["title"]?.jsonObject
                    pool.add(
                        Ebook(
                            id = "anilist:$id",
                            title = t?.str("english").orEmpty().ifBlank { t?.str("romaji").orEmpty() },
                            cover = media["coverImage"]?.jsonObject?.str("large")?.takeIf(String::isNotBlank),
                            description = EbookFiles.plainHtml(media.str("description")),
                            genres = media.strings("genres"),
                            providerId = "anilist",
                            anilistId = id,
                            score = media.str("averageScore").toIntOrNull(),
                        ),
                    )
                }
            }
        }
        if (pool.size < 6 && currentGenres.isNotEmpty()) {
            pool += browseSubject(book.genres.first())
        }
        pool += candidates
        val baseKey = titleKey(book.title)
        pool.filter { it.id != book.id && titleKey(it.title) != baseKey }
            .distinctBy { titleKey(it.seriesTitle ?: it.title) }
            .map { it to overlap(it) }
            .sortedWith(compareByDescending<Pair<Ebook, Int>> { it.second }.thenByDescending { it.first.score ?: 0 })
            .take(16).map { it.first }
    }

    suspend fun browseSubject(subject: String, limit: Int = 16): List<Ebook> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "https://openlibrary.org/search.json".toHttpUrl().newBuilder()
                .addQueryParameter("subject", subject)
                .addQueryParameter("limit", "$limit")
                .addQueryParameter("fields", "key,title,author_name,cover_i,first_publish_year,subject,ratings_average")
                .build().toString()
            val root = Net.parseObject(Net.get(url, maxBytes = 4L * 1024 * 1024))
            (root["docs"] as? JsonArray).orEmpty().mapNotNull { raw ->
                val item = raw as? JsonObject ?: return@mapNotNull null
                val key = item.str("key").removePrefix("/works/").takeIf(String::isNotBlank) ?: return@mapNotNull null
                Ebook(
                    id = "openlibrary:$key",
                    title = item.str("title"),
                    authors = item.strings("author_name"),
                    cover = item.str("cover_i").takeIf(String::isNotBlank)?.let { "https://covers.openlibrary.org/b/id/$it-L.jpg" },
                    genres = item.strings("subject").take(6),
                    providerId = "openlibrary",
                    sourceItemId = key,
                    openLibraryId = key,
                    year = item.str("first_publish_year").toIntOrNull(),
                    readerRating = item.str("ratings_average").toDoubleOrNull(),
                )
            }
        }.getOrDefault(emptyList())
    }

    fun normalizeUniverseTitle(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFKD)
        .lowercase(Locale.ROOT)
        .replace(MARKS, "")
        .replace(NOT_WORD, "")
        .trim()

    fun findUniverseMatch(universe: EbookUniverse, candidates: List<Ebook>): Ebook? {
        val keys = (listOf(universe.name, universe.query) + universe.aliases).map(::normalizeUniverseTitle).filter(String::isNotBlank)
        var best: Ebook? = null
        var bestScore = Double.NEGATIVE_INFINITY
        for (book in candidates) {
            val titles = buildList {
                add(normalizeUniverseTitle(book.title))
                book.seriesTitle?.let { add(normalizeUniverseTitle(it)) }
                book.altTitle?.split('|')?.forEach { add(normalizeUniverseTitle(it)) }
            }.filter(String::isNotBlank)
            var score = Double.NEGATIVE_INFINITY
            for (title in titles) {
                for (key in keys) {
                    var match = when {
                        title == key -> 100.0
                        title.startsWith(key) || key.startsWith(title) -> 55.0
                        title.contains(key) || key.contains(title) -> 25.0
                        else -> 0.0
                    }
                    if (match <= 0.0) continue
                    match -= abs(title.length - key.length) / 25.0
                    if (match > score) score = match
                }
            }
            if (!score.isFinite()) continue
            if (book.cover != null) score += 2.0
            score += (book.chaptersCount ?: 0).coerceAtMost(2000) / 2000.0
            if (score > bestScore) {
                bestScore = score
                best = book
            }
        }
        return best
    }

    suspend fun searchByAuthor(author: String): List<Ebook> {
        val url = "https://openlibrary.org/search.json".toHttpUrl().newBuilder()
            .addQueryParameter("author", author).addQueryParameter("limit", "20")
            .addQueryParameter("fields", "key,title,author_name,cover_i").build()
        return try {
            val root = Net.parseObject(Net.get(url.toString(), maxBytes = 2L * 1024 * 1024))
            (root["docs"] as? JsonArray).orEmpty().mapNotNull { raw ->
                val item = raw as? JsonObject ?: return@mapNotNull null
                val id = item.str("key").removePrefix("/works/").takeIf(String::isNotBlank) ?: return@mapNotNull null
                Ebook("openlibrary:$id", item.str("title"), item.strings("author_name"),
                    cover = item.str("cover_i").takeIf(String::isNotBlank)?.let { "https://covers.openlibrary.org/b/id/$it-L.jpg" },
                    providerId = "openlibrary", sourceItemId = id, openLibraryId = id)
            }
        } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (_: Exception) { emptyList() }
    }

    fun booksBySameAuthor(book: Ebook, candidates: List<Ebook>): List<Ebook> {
        val authors = book.authors.map(::titleKey).filter(String::isNotBlank).toSet()
        if (authors.isEmpty()) return emptyList()
        val selfTitle = normalizeUniverseTitle(book.title)
        val found = linkedMapOf<String, Ebook>()
        for (candidate in candidates) {
            if (candidate.id == book.id || normalizeUniverseTitle(candidate.title) == selfTitle) continue
            if (candidate.authors.none { titleKey(it) in authors }) continue
            val key = normalizeUniverseTitle(candidate.seriesTitle ?: candidate.title).ifBlank { candidate.id }
            val existing = found[key]
            if (existing == null || (existing.cover == null && candidate.cover != null)) found[key] = candidate
        }
        return found.values.toList()
    }

    // ---- Collections (PC src/lib/ebook/collections.ts) ----

    fun buildAwardCollections(pool: List<Ebook>): List<EbookCollection> {
        val byKey = pool.associateBy { identityTitleKey(it.title) }
        return AWARD_COLLECTIONS.mapNotNull { def ->
            val matched = def.titles.mapNotNull { title ->
                byKey[identityTitleKey(title)]
            }.distinctBy { it.id }
            if (matched.isEmpty()) null else EbookCollection("award:${def.id}", def.name, def.subtitle, "award", matched.take(18))
        }
    }

    // ---- Browse Filters & Title Language (PC src/lib/ebook/browse-filters.ts & ebook.tsx) ----

    private fun normalizeGenre(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFKD)
        .lowercase(Locale.ROOT)
        .replace(NOT_WORD, " ")
        .trim()

    /**
     * Genres as short names to read. Library catalogues file books under headings such as
     * "Courtship -- Fiction", "Fiction, Romance, Historical" and "Irish fiction (works by one author)".
     */
    fun subjectLabels(genres: List<String>): List<String> = genres.asSequence()
        .flatMap { if (it.startsWith("Fiction,", ignoreCase = true)) it.split(",") else it.split(" -- ") }
        .map { it.replace(Regex("""\s*\([^)]*\)"""), "").trim().trimEnd('.', ',') }
        .filter { it.length in 2..40 }
        .distinctBy(String::lowercase)
        .toList()
        .let { all -> all.filterNot { it.equals("Fiction", ignoreCase = true) }.ifEmpty { all } }

    fun ebookMatchesGenre(genres: List<String>, selected: String): Boolean {
        val wanted = normalizeGenre(selected)
        if (wanted.isEmpty()) return true
        val aliases = GENRE_ALIASES[wanted] ?: listOf(wanted)
        return genres.any { genre ->
            val candidate = normalizeGenre(genre)
            aliases.any { alias -> candidate == alias || candidate.contains(alias) || alias.contains(candidate) }
        }
    }

    private fun normalizeStatus(value: String?): String {
        val lower = value?.lowercase(Locale.ROOT).orEmpty()
        return when {
            Regex("complete|finished").containsMatchIn(lower) -> "completed"
            Regex("hiatus|paused|break").containsMatchIn(lower) -> "hiatus"
            Regex("ongoing|releasing|publishing|current").containsMatchIn(lower) -> "ongoing"
            else -> ""
        }
    }

    private fun normalizeLanguage(value: String?): String = when (value?.trim()?.lowercase(Locale.ROOT).orEmpty()) {
        "zh", "zho", "chi", "cn", "chinese" -> "chinese"
        "ko", "kor", "kr", "korean" -> "korean"
        "ja", "jpn", "jp", "japanese" -> "japanese"
        else -> value?.trim()?.lowercase(Locale.ROOT).orEmpty()
    }

    fun applyBrowseFilters(books: List<Ebook>, filters: EbookBrowseFilters): List<Ebook> {
        val filtered = books.filter { book ->
            val statusOk = filters.status == "any" || normalizeStatus(book.status) == filters.status
            val langOk = filters.language == "any" || filters.language.isBlank() ||
                normalizeLanguage(book.originalLanguage ?: book.language) == normalizeLanguage(filters.language)
            val categoryOk = when {
                filters.category.isNotBlank() -> ebookMatchesGenre(book.genres, filters.category)
                filters.categoryGroup != "All" -> {
                    val groupTerms = listOf(filters.categoryGroup) + CATEGORIES[filters.categoryGroup].orEmpty()
                    groupTerms.any { term -> ebookMatchesGenre(book.genres, term) }
                }
                else -> true
            }
            statusOk && langOk && categoryOk
        }
        return when (filters.sort) {
            "name" -> filtered.sortedBy { it.title.lowercase(Locale.ROOT) }
            "chapters" -> filtered.sortedByDescending { it.chaptersCount ?: -1 }
            "rating" -> filtered.sortedByDescending { it.score?.toDouble() ?: (it.readerRating?.times(20.0) ?: -1.0) }
            "trending" -> filtered.sortedByDescending { it.trendingScore ?: it.score ?: it.chaptersCount ?: -1 }
            else -> filtered
        }
    }

    /** Mirrors PC ebook.tsx ebookTitleForLanguage ("auto" | "en" | "ar" | "original"). */
    fun ebookTitleForLanguage(book: Ebook, titleLanguage: String): String {
        if (titleLanguage == "auto" || titleLanguage == "original") return book.title
        val candidates = listOf(book.title) + book.altTitle.orEmpty().split('|').map(String::trim).filter(String::isNotBlank)
        return when (titleLanguage) {
            "ar" -> candidates.firstOrNull { s -> s.any { it in '\u0600'..'\u06FF' } } ?: book.title
            "en" -> candidates.firstOrNull { s -> s.any { it in 'A'..'Z' || it in 'a'..'z' } && s.none { it in '\u0600'..'\u06FF' } } ?: book.title
            else -> book.title
        }
    }

    // ---- New York Times Bestsellers (PC src/lib/ebook/nyt.ts, nyt-match.ts, nyt-rail.ts) ----

    private fun nytCacheFile(context: Context): File = File(context.filesDir, "ebooks/nyt-snapshot.json")

    fun readNytSnapshot(context: Context): EbookNytSnapshot? = runCatching {
        val file = nytCacheFile(context)
        if (!file.isFile) return null
        val snap = Net.json.decodeFromString(EbookNytSnapshot.serializer(), file.readText())
        snap.takeIf { it.lists.isNotEmpty() }
    }.getOrNull()

    suspend fun loadNytBestsellers(context: Context, apiKey: String, forceRefresh: Boolean = false): EbookNytSnapshot? = withContext(Dispatchers.IO) {
        val cached = readNytSnapshot(context)
        if (!forceRefresh && cached != null && System.currentTimeMillis() - cached.fetchedAt < NYT_FRESH_MS) return@withContext cached
        val key = apiKey.trim()
        if (key.isEmpty()) return@withContext cached
        val fresh = runCatching {
            val url = NYT_API.toHttpUrl().newBuilder().addQueryParameter("api-key", key).build().toString()
            val root = Net.parseObject(Net.get(url, maxBytes = 6L * 1024 * 1024))
            val results = root["results"] as? JsonObject ?: return@runCatching null
            val lists = (results["lists"] as? JsonArray).orEmpty().mapNotNull { rawList ->
                val listObj = rawList as? JsonObject ?: return@mapNotNull null
                val encoded = listObj.str("list_name_encoded").trim()
                val name = listObj.str("list_name").trim()
                if (encoded.isEmpty() || name.isEmpty()) return@mapNotNull null
                val books = (listObj["books"] as? JsonArray).orEmpty().mapNotNull { rawBook ->
                    val b = rawBook as? JsonObject ?: return@mapNotNull null
                    val title = b.str("title").replace(Regex("\\s+"), " ").trim()
                    if (title.isEmpty()) return@mapNotNull null
                    EbookNytBook(
                        rank = b.str("rank").toIntOrNull() ?: 0,
                        rankLastWeek = b.str("rank_last_week").toIntOrNull() ?: 0,
                        weeksOnList = b.str("weeks_on_list").toIntOrNull() ?: 0,
                        title = title,
                        author = b.str("author").trim(),
                        description = b.str("description").trim(),
                        publisher = b.str("publisher").trim(),
                        isbn13 = b.str("primary_isbn13").takeIf(String::isNotBlank),
                        cover = b.str("book_image").takeIf(String::isNotBlank),
                    )
                }.sortedBy { it.rank }.take(15)
                if (books.isEmpty()) null else EbookNytList(name, encoded, listObj.str("display_name").ifBlank { name }, books)
            }
            if (lists.isEmpty()) null else EbookNytSnapshot(System.currentTimeMillis(), results.str("published_date"), lists).also { snap ->
                val file = nytCacheFile(context)
                file.parentFile?.mkdirs()
                file.writeText(Net.json.encodeToString(EbookNytSnapshot.serializer(), snap))
            }
        }.getOrNull()
        fresh ?: cached
    }

    fun nytList(snapshot: EbookNytSnapshot?, encodedName: String = NYT_PRIMARY_LIST): EbookNytList? =
        snapshot?.lists?.firstOrNull { it.encodedName == encodedName } ?: snapshot?.lists?.firstOrNull()

    fun nytRankMove(book: EbookNytBook): String = when {
        book.weeksOnList <= 1 || book.rankLastWeek == 0 -> "new"
        book.rank < book.rankLastWeek -> "up"
        book.rank > book.rankLastWeek -> "down"
        else -> "same"
    }

    fun isNytPlaceholder(id: String): Boolean = id.startsWith(NYT_PREFIX)

    fun nytRailItems(list: EbookNytList?, localPool: List<Ebook>): List<Ebook> {
        if (list == null) return emptyList()
        val keyed = localPool.map { it to identityTitleKey(it.title) }
        return list.books.map { nyt ->
            val wanted = identityTitleKey(nyt.title)
            val matched = keyed.firstOrNull { (candidate, key) ->
                (!nyt.isbn13.isNullOrBlank() && candidate.isbn == nyt.isbn13) ||
                    (key == wanted &&
                        (candidate.authors.isEmpty() || nyt.author.isBlank() || authorListsMatch(candidate.authors, listOf(nyt.author))))
            }
            matched?.first ?: Ebook(
                id = "$NYT_PREFIX${nyt.title}|${nyt.rank}",
                title = nyt.title,
                authors = listOfNotNull(nyt.author.takeIf(String::isNotBlank)),
                cover = nyt.cover,
                description = nyt.description,
                providerId = "nyt",
                isbn = nyt.isbn13,
            )
        }
    }

    fun nytBestsellerFor(snapshot: EbookNytSnapshot?, book: Ebook): Pair<EbookNytBook, EbookNytList>? {
        if (snapshot == null) return null
        val isbn = book.isbn?.replace(Regex("[^0-9xX]"), "")?.uppercase(Locale.ROOT).orEmpty()
        val key = identityTitleKey(book.title)
        var best: Pair<EbookNytBook, EbookNytList>? = null
        for (list in snapshot.lists) {
            val hit = list.books.firstOrNull { b ->
                (isbn.isNotEmpty() && b.isbn13?.replace(Regex("[^0-9xX]"), "")?.uppercase(Locale.ROOT) == isbn) ||
                    (key.isNotEmpty() && identityTitleKey(b.title) == key &&
                        (book.authors.isEmpty() || b.author.isBlank() || authorListsMatch(book.authors, listOf(b.author))))
            } ?: continue
            if (best == null || hit.rank < best.first.rank || (hit.rank == best.first.rank && hit.weeksOnList > best.first.weeksOnList)) {
                best = hit to list
            }
        }
        return best
    }
}
