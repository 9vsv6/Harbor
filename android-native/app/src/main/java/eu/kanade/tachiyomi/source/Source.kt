// Tachiyomi / Mihon Source, CatalogueSource, ConfigurableSource, SourceFactory interfaces.
package eu.kanade.tachiyomi.source

import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.SMangaUpdate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import rx.Observable

interface Source {
    val id: Long
    val name: String
    val lang: String get() = ""

    /** @since tachiyomix 1.6 (moved up from CatalogueSource). */
    val supportsLatest: Boolean get() = false

    /** @since tachiyomix 1.6 (moved up from CatalogueSource). */
    fun getFilterList(): FilterList = FilterList()

    /** @since tachiyomix 1.6 */
    suspend fun getPopularManga(page: Int): MangasPage =
        throw UnsupportedOperationException("This source has no catalogue")

    /** @since tachiyomix 1.6 */
    suspend fun getLatestUpdates(page: Int): MangasPage =
        throw UnsupportedOperationException("This source has no catalogue")

    /** @since tachiyomix 1.6 */
    suspend fun getSearchManga(page: Int, query: String, filters: FilterList): MangasPage =
        throw UnsupportedOperationException("This source has no catalogue")

    /**
     * @since tachiyomix 1.6. Lib 1.2–1.5 extensions don't override it, so the default
     * keeps their getMangaDetails / getChapterList path.
     */
    suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val details = if (fetchDetails) getMangaDetails(manga) else manga
        val list = if (fetchChapters) getChapterList(manga) else chapters
        return SMangaUpdate(details, list)
    }

    @Deprecated("Use the non-RxJava API instead", replaceWith = ReplaceWith("getMangaDetails"))
    fun fetchMangaDetails(manga: SManga): Observable<SManga> =
        Observable.error(UnsupportedOperationException("Use getMangaDetails"))

    @Deprecated("Use the non-RxJava API instead", replaceWith = ReplaceWith("getChapterList"))
    fun fetchChapterList(manga: SManga): Observable<List<SChapter>> =
        Observable.error(UnsupportedOperationException("Use getChapterList"))

    @Deprecated("Use the non-RxJava API instead", replaceWith = ReplaceWith("getPageList"))
    fun fetchPageList(chapter: SChapter): Observable<List<Page>> =
        Observable.error(UnsupportedOperationException("Use getPageList"))

    @Suppress("DEPRECATION")
    suspend fun getMangaDetails(manga: SManga): SManga =
        withContext(Dispatchers.IO) { fetchMangaDetails(manga).toBlocking().first() }

    @Suppress("DEPRECATION")
    suspend fun getChapterList(manga: SManga): List<SChapter> =
        withContext(Dispatchers.IO) { fetchChapterList(manga).toBlocking().first() }

    @Suppress("DEPRECATION")
    suspend fun getPageList(chapter: SChapter): List<Page> =
        withContext(Dispatchers.IO) { fetchPageList(chapter).toBlocking().first() }
}

interface CatalogueSource : Source {
    override val lang: String
    override val supportsLatest: Boolean

    @Deprecated("Use the non-RxJava API instead", replaceWith = ReplaceWith("getPopularManga"))
    fun fetchPopularManga(page: Int): Observable<MangasPage> =
        Observable.error(UnsupportedOperationException("Use getPopularManga"))

    @Deprecated("Use the non-RxJava API instead", replaceWith = ReplaceWith("getSearchManga"))
    fun fetchSearchManga(page: Int, query: String, filters: FilterList): Observable<MangasPage> =
        Observable.error(UnsupportedOperationException("Use getSearchManga"))

    @Deprecated("Use the non-RxJava API instead", replaceWith = ReplaceWith("getLatestUpdates"))
    fun fetchLatestUpdates(page: Int): Observable<MangasPage> =
        Observable.error(UnsupportedOperationException("Use getLatestUpdates"))

    override fun getFilterList(): FilterList = FilterList()

    @Suppress("DEPRECATION")
    override suspend fun getPopularManga(page: Int): MangasPage =
        withContext(Dispatchers.IO) { fetchPopularManga(page).toBlocking().first() }

    @Suppress("DEPRECATION")
    override suspend fun getSearchManga(page: Int, query: String, filters: FilterList): MangasPage =
        withContext(Dispatchers.IO) { fetchSearchManga(page, query, filters).toBlocking().first() }

    @Suppress("DEPRECATION")
    override suspend fun getLatestUpdates(page: Int): MangasPage =
        withContext(Dispatchers.IO) { fetchLatestUpdates(page).toBlocking().first() }
}

interface ConfigurableSource : Source {
    fun setupPreferenceScreen(screen: PreferenceScreen)
}

interface SourceFactory {
    fun createSources(): List<Source>
}

interface UnmeteredSource
