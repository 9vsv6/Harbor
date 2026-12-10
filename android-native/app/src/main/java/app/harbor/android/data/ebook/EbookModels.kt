package app.harbor.android.data.ebook

import kotlinx.serialization.Serializable

// Mirrors PC src/lib/ebook/{api,library,sources,reader-state,tracking,nyt,collections,universes,browse-filters}.ts.
@Serializable
data class Ebook(
    val id: String,
    val title: String,
    val authors: List<String> = emptyList(),
    val cover: String? = null,
    val description: String = "",
    val genres: List<String> = emptyList(),
    val providerId: String = "gutenberg",
    val sourceItemId: String = "",
    val downloadUrl: String? = null,
    val localFile: String? = null,
    val format: String = "epub",
    val anilistId: Int? = null,
    val language: String = "",
    val googleBooksId: String? = null,
    val openLibraryId: String? = null,
    val wikidataId: String? = null,
    val isbn: String? = null,
    val seriesTitle: String? = null,
    val altTitle: String? = null,
    val year: Int? = null,
    val publishedAt: String? = null,
    val status: String? = null,
    val originalLanguage: String? = null,
    val chaptersCount: Int? = null,
    val volumesCount: Int? = null,
    val score: Int? = null,
    val trendingScore: Int? = null,
    val pages: Int? = null,
    val editionCount: Int? = null,
    val readerRating: Double? = null,
    val readerRatingCount: Int? = null,
    val shelvedBy: Int? = null,
    val siteUrl: String? = null,
    val providerName: String? = null,
)

@Serializable
data class EbookSource(
    val id: String,
    val name: String,
    val kind: String,
    val location: String,
    /** PC's EBookHtmlSourceConfig or plugin manifest+settings JSON, unchanged for interchange. */
    val config: String = "",
    val enabled: Boolean = true,
)

@Serializable
data class EbookPosition(
    val chapter: Int = 0,
    val progress: Float = 0f,
    val updatedAt: Long = 0,
    val finished: Boolean = false,
    val chapterId: String = "",
)

/** Normalized 0..1 bounding rectangle for PDF highlights and text selection overlays. */
@Serializable
data class EbookPdfRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
)

@Serializable
data class EbookPassage(
    val id: String,
    val bookId: String,
    val chapter: Int,
    val progress: Float,
    val text: String,
    val chapterId: String = "",
    val start: Int = -1,
    val end: Int = -1,
    val title: String = "",
    val body: String = "",
    val color: String = "#f2c867",
    val density: Float = .35f,
    val tags: String = "",
    val reference: Boolean = false,
    val bookmark: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val pdfPage: Int = -1,
    val pdfRects: List<EbookPdfRect> = emptyList(),
)

@Serializable
data class EbookTracking(
    val mediaId: Int,
    val status: String = "PLANNING",
    val progress: Int = 0,
    val progressVolumes: Int = 0,
    val pending: Boolean = true,
)

/** Mirrors PC src/lib/custom-fonts.ts CustomFont entry (supports ttf, otf, woff, woff2). */
@Serializable
data class EbookCustomFont(
    val id: String,
    val name: String,
    val path: String,
    val format: String,
)

@Serializable
data class EbookState(
    val sources: List<EbookSource> = emptyList(),
    val books: List<Ebook> = emptyList(),
    val library: Set<String> = emptySet(),
    val favorites: Set<String> = emptySet(),
    val readLater: Set<String> = emptySet(),
    val positions: Map<String, EbookPosition> = emptyMap(),
    val chapterPositions: Map<String, Float> = emptyMap(),
    val passages: List<EbookPassage> = emptyList(),
    val tracking: Map<String, EbookTracking> = emptyMap(),
    val repoUrls: List<String> = emptyList(),
    val lastRepoCheckAt: Long = 0L,
    val customFonts: List<EbookCustomFont> = emptyList(),
)

@Serializable
data class EbookReaderSettings(
    val mode: String = "harbor",
    val pdfContinuous: Boolean = false,
    val pdfFitMode: String = "page",
    val pdfZoom: Float = 1f,
    val doubleGap: Int = 16,
    val fontSize: Int = 19,
    val lineHeight: Float = 1.85f,
    val width: Int = 768,
    val margin: Int = 24,
    val background: String = "dark",
    val brightness: Int = 100,
    val font: String = "literary",
    val customFont: String = "",
    val direction: String = "auto",
    val focusMode: Boolean = false,
    val pageTurnSound: Boolean = true,
    val narrationVoice: String = "",
    val narrationRate: Float = 1f,
    val backgroundImage: String = "",
    val backgroundOpacity: Float = 0.25f,
    val backgroundBlur: Int = 0,
    val translationEnabled: Boolean = false,
    val translationApiKey: String = "",
    val translationModel: String = "deepseek-v4-flash",
    val translationLanguage: String = "en",
    val googleBooksApiKey: String = "",
    val nytApiKey: String = "",
    val autoCheckRepos: Boolean = true,
    val titleLanguage: String = "auto",
)

@Serializable
data class EbookChapter(val id: String, val title: String)

@Serializable
data class EbookContent(val text: String, val images: List<String> = emptyList())

data class EbookPackage(val book: Ebook, val chapters: List<EbookChapter>)

/** Mirrors PC src/lib/ebook/api.ts EBookAdaptation. */
@Serializable
data class EbookAdaptation(
    val id: String,
    val kind: String, // "anime" | "manga" | "liveAction"
    val title: String,
    val altTitles: List<String> = emptyList(),
    val source: String = "anilist",
    val anilistId: Int? = null,
    val wikidataId: String? = null,
    val poster: String? = null,
    val year: Int? = null,
    val format: String? = null,
    val relation: String? = null,
    val description: String? = null,
    val siteUrl: String? = null,
)

data class EbookAdaptations(
    val manga: List<EbookAdaptation> = emptyList(),
    val anime: List<EbookAdaptation> = emptyList(),
    val liveAction: List<EbookAdaptation> = emptyList(),
) {
    val all: List<EbookAdaptation> get() = anime + manga + liveAction
    val isEmpty: Boolean get() = anime.isEmpty() && manga.isEmpty() && liveAction.isEmpty()
}

/** Mirrors PC src/lib/ebook/nyt.ts. */
@Serializable
data class EbookNytBook(
    val rank: Int,
    val rankLastWeek: Int = 0,
    val weeksOnList: Int = 0,
    val title: String,
    val author: String = "",
    val description: String = "",
    val publisher: String = "",
    val isbn13: String? = null,
    val cover: String? = null,
)

@Serializable
data class EbookNytList(
    val name: String,
    val encodedName: String,
    val displayName: String,
    val books: List<EbookNytBook> = emptyList(),
)

@Serializable
data class EbookNytSnapshot(
    val fetchedAt: Long,
    val publishedDate: String = "",
    val lists: List<EbookNytList> = emptyList(),
)

/** Mirrors PC src/lib/ebook/collections.ts EBookSourceCollection. */
data class EbookCollection(
    val id: String,
    val name: String,
    val subtitle: String,
    val kind: String, // "award" | "subject" | "series" | "catalog"
    val books: List<Ebook>,
)

/** Mirrors PC src/lib/ebook/universes.ts EBookUniverse. */
data class EbookUniverse(
    val id: String,
    val name: String,
    val query: String,
    val aliases: List<String> = emptyList(),
    val accentHue: Int = 36,
    val logo: String? = null,
    val backdrop: String? = null,
)

/** Mirrors PC src/lib/ebook/browse-filters.ts + ebook.tsx titleLanguage. */
data class EbookBrowseFilters(
    val status: String = "any", // "any" | "ongoing" | "completed" | "hiatus"
    val language: String = "any", // "any" | "chinese" | "korean" | "japanese" | ISO code
    val sort: String = "popular", // "popular" | "name" | "chapters" | "rating" | "trending"
    val categoryGroup: String = "All", // "All" | "Fiction" | "Non-fiction"
    val category: String = "",
    val titleLanguage: String = "auto", // "auto" | "en" | "ar" | "original"
)

val Ebook.hasReadingSource: Boolean get() = providerId.startsWith("html:") || providerId.startsWith("plugin:")
