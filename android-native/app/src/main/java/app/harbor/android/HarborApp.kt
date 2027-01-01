package app.harbor.android

import android.app.ActivityManager
import android.app.Application
import android.content.ComponentCallbacks2
import app.harbor.android.data.Repository
import app.harbor.android.data.Tmdb
import app.harbor.android.ui.BrowseView
import app.harbor.android.ui.HarborDisplay
import app.harbor.android.ui.HomeCache
import app.harbor.android.ui.TrackerRows
import app.harbor.android.ui.tv.TvEnrich
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch

internal fun usesSmallerImageCache(isLowRamDevice: Boolean, memoryClassMb: Int): Boolean =
    isLowRamDevice || memoryClassMb <= 256

class HarborApp : Application(), coil.ImageLoaderFactory {
    private val smallerImageCache by lazy {
        getSystemService(ActivityManager::class.java)?.let {
            usesSmallerImageCache(it.isLowRamDevice, it.memoryClass)
        } ?: false
    }

    // Posters and backdrops stay on disk between launches: art at a given address never changes,
    // so the cache is used as is instead of asking each server whether it still may.
    override fun newImageLoader(): coil.ImageLoader = coil.ImageLoader.Builder(this)
        .okHttpClient { app.harbor.android.data.Net.client.newBuilder().addInterceptor(app.harbor.android.data.manga.PageProgress).addInterceptor(app.harbor.android.data.manga.suwayomi.SuwayomiServers).build() }
        .memoryCache { coil.memory.MemoryCache.Builder(this).maxSizePercent(if (smallerImageCache) 0.10 else 0.25).build() }
        .diskCache {
            coil.disk.DiskCache.Builder()
                .directory(cacheDir.resolve("image_cache"))
                .maxSizeBytes((if (smallerImageCache) 192L else 768L) * 1024 * 1024)
                .build()
        }
        .respectCacheHeaders(false)
        // TV boxes and low-memory phones: posters at half the memory, which on screen looks the same.
        .allowRgb565(app.harbor.android.perf.Perf.tier == app.harbor.android.perf.DeviceTier.LOW)
        .components { add(coil.decode.SvgDecoder.Factory()); add(app.harbor.android.data.plugins.PluginArtHeaders())
            add(app.harbor.android.data.manga.MangaPageLoads)
            add(app.harbor.android.data.manga.TallPages.Factory())
        }
        .build()

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Coil trims its own memory cache through its registered component callbacks.
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) TvEnrich.clearCache()
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) app.harbor.android.data.iptv.LiveTv.trimMemory()
    }

    lateinit var repository: Repository
        private set

    override fun onCreate() {
        super.onCreate()
        // First, so a crash anywhere after this is kept for the next launch to report.
        app.harbor.android.data.CrashReport.install(this)
        app.harbor.android.data.manga.cloudflare.MangaCloudflare.init(this)
        app.harbor.android.data.extensions.ExtensionNet.init(this)
        // Create the display language's state here, in the global snapshot. Made lazily by the first
        // screen to read it, it belonged to that screen's unfinished snapshot, and another screen
        // reading it then crashed ("Reading a state that was created after the snapshot was taken",
        // seen after the window changed size).
        app.harbor.android.i18n.I18n.code
        app.harbor.android.ui.HarborDisplay.settings
        // Before anything reads the device profile (Coil's loader is built on the first image).
        app.harbor.android.perf.Perf.init(this)
        app.harbor.android.perf.TvCompile.follow(this)
        app.harbor.android.data.Curated.init(this)
        // Start parsing curated lists before Home asks for them.
        Thread({
            app.harbor.android.data.Curated.lists()
        }, "harbor-warmup").apply { priority = Thread.NORM_PRIORITY - 1 }.start()
        app.harbor.android.data.StreamFit.init(this)
        app.harbor.android.data.CardLocalStore.init(this)
        repository = Repository(this)
        app.harbor.android.data.devices.DeviceNetwork.start(this, repository.appScope, repository.accounts, repository.profileSync, packageManager.getPackageInfo(packageName, 0).versionName.orEmpty(), repository.ready)
        if (!app.harbor.android.perf.Perf.isTv) app.harbor.android.data.devices.RemoteControl.casting = app.harbor.android.player.RemoteCaster(this)
        else app.harbor.android.data.devices.RemoteControl.wake = { app.harbor.android.ui.tv.TvScreensaver.wake() }
        app.harbor.android.data.devices.DeviceSettings.host = object : app.harbor.android.data.devices.DeviceSettings.Host {
            override fun state(): app.harbor.android.data.profilesync.SyncPrefs? =
                if (app.harbor.android.data.KidsFilter.activeKid != null) null
                else app.harbor.android.data.profilesync.SyncPrefs(repository.settings.value, repository.playerPrefs.value, repository.autoPlay.value)
            override fun write(change: (app.harbor.android.data.profilesync.SyncPrefs) -> app.harbor.android.data.profilesync.SyncPrefs) {
                val before = state() ?: return
                val after = change(before)
                if (after.settings != before.settings) repository.updateSettings { change(before.copy(settings = it)).settings }
                if (after.player != before.player) repository.updatePlayerPrefs { change(before.copy(player = it)).player }
                if (after.autoPlay != before.autoPlay) repository.setAutoPlay(after.autoPlay)
            }
        }
        repository.appScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { app.harbor.android.data.Downloads.resume(this@HarborApp) }
        }
        app.harbor.android.data.WhisperModel.init(this)
        app.harbor.android.data.SileroModel.init(this)
        app.harbor.android.data.MoonshineModels.init(this)
        // AnimeIdentity (a SQLite database, when installed) opens in Repository's background load.
        // Installed plugins (Cloudstream extensions) and their repositories.
        app.harbor.android.data.plugins.Plugins.init(this)
        app.harbor.android.data.plugins.PluginHistory.init(this, repository.appScope)
        app.harbor.android.data.iptv.LiveTv.init(this, repository.appScope, repository.settings)
        app.harbor.android.data.radio.Radio.init(this, repository.appScope)
        // Manga section (phones and tablets only — hidden on Android TV).
        if (!app.harbor.android.perf.Perf.isTv) {
            app.harbor.android.data.manga.MangaState.init(this)
            app.harbor.android.data.manga.MangaSources.init(this)
            app.harbor.android.data.ebook.EbookExtensions.init(this)
            app.harbor.android.data.manga.tachiyomi.TachiyomiLoader.init(this)
            app.harbor.android.data.manga.upscale.MangaUpscaleEngine.init(this)
            app.harbor.android.data.manga.upscale.MangaUpscaleQueue.init(this)
        }
        app.harbor.android.data.together.Together.init(this)
        // A room shows the profile's own name and colour; a kids profile takes no part in one.
        if (!app.harbor.android.perf.Perf.isTv) MainScope().launch {
            repository.activeProfile.collect { profile ->
                app.harbor.android.data.together.Together.identity(profile?.name, profile?.color)
                if (profile?.kid != null) app.harbor.android.data.together.Together.leave()
            }
        }
        app.harbor.android.data.Awards.init(this)
        app.harbor.android.data.AwardHistory.init(this)
        app.harbor.android.ui.HarborFonts.assets = assets
        app.harbor.android.data.theme.ThemeLibrary.load(this)
        app.harbor.android.data.PlayQueue.init(this)
        app.harbor.android.data.StremioSync.init(this)
        app.harbor.android.data.CardIds.init(this)
        repository.appScope.launch { repository.followSyncedMedia() }
        app.harbor.android.data.TitleSubs.init(this)
        // Look-and-feel settings reach every screen, the player's too, through HarborDisplay.
        val main = MainScope()
        main.launch {
            repository.ready.first { it }
            val settings = repository.settings.value
            // Configure and (unless deferred) warm up the local P2P torrent engine in filesDir.
            repository.appScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                app.harbor.android.data.TorrentEngine.configure(this@HarborApp, settings)
            }
            val view = BrowseView.Home
            HomeCache.load(this@HarborApp, HomeCache.key(view, repository.tmdbKey.value != null, settings))
            HomeCache.load(this@HarborApp, HomeCache.trackerFile(TrackerRows.key(view, settings, repository.trackers.value)))
        }
        main.launch {
            repository.settings.collect {
                val adult = app.harbor.android.data.AdultContent
                if (adult.choice != it.adultContent) {
                    adult.choice = it.adultContent
                    app.harbor.android.data.manga.MangaSources.adultContentChanged()
                }
                app.harbor.android.i18n.I18n.load(this@HarborApp, it.appLanguage)
                Tmdb.languageOverride = it.metadataLanguage
                Tmdb.imageLanguage = it.imageLanguage
                Tmdb.titleLanguage = it.titleLanguage
                Tmdb.region = it.region
                Tmdb.favourRegion = it.favourRegion
                Tmdb.translateTitles = it.translateTitles
                Tmdb.translateOverviews = it.translateOverviews
                // Last: screens redraw from this, and should find the languages above already set.
                HarborDisplay.settings = it
            }
        }
        if (!app.harbor.android.perf.Perf.isTv) main.launch { app.harbor.android.data.notifications.NotificationWork.follow(this@HarborApp, repository) }
        main.launch { repository.rpdbKey.collect { HarborDisplay.rpdbKey = it } }
        main.launch { repository.tmdbKey.collect { HarborDisplay.tmdbKey = it } }
        // The play queue follows the active profile.
        main.launch {
            repository.activeProfile.collect {
                app.harbor.android.data.PlayQueue.useProfile(it?.id)
                app.harbor.android.data.TitleSubs.useProfile(it?.id)
            }
        }
        main.launch {
            repository.savedIds.collect { HarborDisplay.myListIds = it }
        }
        main.launch { repository.followSavedTwins() }
        main.launch {
            // Watched: the Stremio library's, films marked watched on their page, and PublicMetaDB's history.
            kotlinx.coroutines.flow.combine(repository.library, repository.shelves, repository.accounts.pmdbWatched) { items, shelves, pmdb ->
                items.filter { (!it.removed || it.temp) && ((it.state?.timesWatched ?: 0) > 0 || (it.state?.flaggedWatched ?: 0) > 0) }.map { it.id }.toSet() + shelves.watched + pmdb
            }.distinctUntilChanged()
                .flowOn(kotlinx.coroutines.Dispatchers.Default)
                .collect { HarborDisplay.watchedIds = it }
        }
        main.launch { repository.providerKeys.collect { app.harbor.android.data.SkipSegments.theIntroDbKey = it[app.harbor.android.data.ProviderKey.THEINTRODB] } }
        main.launch { repository.providerKeys.collect { HarborDisplay.customPosters = it[app.harbor.android.data.ProviderKey.POSTERS] } }
        main.launch { repository.titlePosters.collect { HarborDisplay.titlePosters = it } }
    }
}
