package app.harbor.android.data.profilesync

import app.harbor.android.data.AppSettings
import app.harbor.android.data.LanguageCodes
import app.harbor.android.data.Languages
import app.harbor.android.data.LetterboxdSettings
import app.harbor.android.data.LibraryGroups
import app.harbor.android.data.LibraryGroupSection
import app.harbor.android.data.LibraryTabs
import app.harbor.android.data.PlaybackSteps
import app.harbor.android.data.PlayerPrefs
import app.harbor.android.data.Moonshine
import app.harbor.android.data.Ranking
import app.harbor.android.data.profilesync.ProfileSyncMerge.same
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Everything a profile's synced settings are read from and written to. */
data class SyncPrefs(val settings: AppSettings, val player: PlayerPrefs, val autoPlay: Boolean)

/**
 * The settings that travel with the Harbor account, under Harbor PC's own names
 * (`src/lib/settings-sync/{scopes,fields,prefs-sections}.ts`): `prefs.shared` is one set for every device,
 * `prefs.phone` and `prefs.tv` one each per kind of device.
 *
 * Only what Harbor PC syncs is in here: what this app adds of its own (its accent and fonts, how you arranged
 * the pages and the sections) stays on the device.
 *
 * What this app doesn't know keeps the account's value. Sign-ins and debrid keys are never put in here; the
 * free lookup keys are added by [ProfileSyncKeys]. The menu language and whether Manga is on stay
 * each device's own, though PC shares them.
 */
object ProfileSyncPrefs {
    const val SHARED = "prefs.shared"
    const val PHONE = "prefs.phone"
    const val TV = "prefs.tv"
    private const val MAX_FIELD_CHARS = 24_000

    /**
     * One setting. [get] is its value in PC's form, null when there is nothing to say; [set] applies a
     * received one, null when this app can't show it.
     */
    class Field(
        val name: String, val shared: Boolean, val get: (SyncPrefs) -> JsonElement?, val set: (SyncPrefs, JsonElement) -> SyncPrefs?,
        /** PC's whole value, for a setting this app has only some switches of: PC takes a received value as it is. */
        val whole: JsonObject? = null,
    )

    // ---- The two documents ----

    fun fields(raw: JsonElement?): Map<String, JsonElement>? =
        ((raw as? JsonObject)?.get("fields") as? JsonObject)?.filterKeys { it !in NEVER }

    private fun doc(fields: Map<String, JsonElement>) = JsonObject(mapOf("v" to JsonPrimitive(1), "fields" to JsonObject(fields)))

    /** This device's document, given what the account last held ([base]). */
    fun read(state: SyncPrefs, shared: Boolean, base: JsonElement?): JsonObject {
        val received = fields(base).orEmpty()
        val out = LinkedHashMap(received)
        for (field in FIELDS) {
            if (field.shared != shared) continue
            val value = outgoing(field, state, received[field.name]) ?: continue
            if (value.toString().length <= MAX_FIELD_CHARS) out[field.name] = value
        }
        return doc(out)
    }

    /** A received value that says what this device already has goes back exactly as it came. */
    private fun outgoing(field: Field, state: SyncPrefs, received: JsonElement?): JsonElement? {
        if (received != null && received !is JsonNull) {
            val applied = field.set(state, received)
            if (applied == null || applied == state) return received
        }
        val own = field.get(state)?.let { mine ->
            if (field.whole != null && mine is JsonObject) JsonObject((received as? JsonObject ?: field.whole) + mine) else mine
        } ?: return received
        return if (same(own, received)) received else own
    }

    fun merge(local: JsonElement?, incoming: JsonElement?, base: JsonElement?): JsonElement? {
        val theirs = fields(incoming) ?: return local
        val mine = fields(local) ?: return doc(theirs)
        val before = fields(base)
        return doc(ProfileSyncKeys.settle(ProfileSyncMerge.records(before, mine, theirs), mine, before))
    }

    fun apply(state: SyncPrefs, value: JsonElement?, shared: Boolean): SyncPrefs {
        val fields = fields(value) ?: return state
        return FIELDS.filter { it.shared == shared }.fold(state) { now, field ->
            val next = fields[field.name]?.takeIf { it !is JsonNull } ?: return@fold now
            if (same(field.get(now), next)) now else field.set(now, next) ?: now
        }
    }

    /** Whether settings of this device were replaced by the account's. */
    fun replaced(before: JsonElement, next: JsonElement): Boolean {
        val after = fields(next).orEmpty()
        return (fields(before).orEmpty() - KEYS - ProfileSyncKeys.SWITCH).any { (name, value) -> after[name]?.let { !same(it, value) } ?: false }
    }

    /** The documents a settings change belongs to. */
    fun changed(before: SyncPrefs, after: SyncPrefs, platform: String): List<String> = FIELDS
        .filter { !same(it.get(before), it.get(after)) }.map { if (it.shared) SHARED else platform }.distinct()

    // ---- PC's fields that must never be in a settings document, and the free lookup keys that may ----

    private val NEVER = setOf(
        "rdKey", "tbKey", "adKey", "pmKey", "dlKey", "tvdbPin", "auddKey", "auddApiKey", "songIdAiKey", "aiSearchKey", "aiGroqKey",
        "jinaKey", "keenableKey", "traktClientSecret", "traktAccessToken", "traktRefreshToken", "togetherCfToken",
    )
    internal val KEYS = setOf(
        "tmdbKey", "omdbKey", "rpdbKey", "fanartKey", "tvdbKey", "seekrApiKey", "mdblistKey", "opensubtitlesApiKey", "wyzieApiKey",
        "theIntroDbKey", "jimakuToken", "subdlApiKey", "subsourceApiKey", "nytKey", "sportsApiKey",
    )

    // ---- Kinds of value ----

    private fun JsonElement.bool() = (this as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull
    private fun JsonElement.text() = (this as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
    private fun JsonElement.number() = (this as? JsonPrimitive)?.takeIf { !it.isString }?.contentOrNull?.toDoubleOrNull()?.takeIf { it.isFinite() }
    private fun JsonElement.texts() = (this as? JsonArray)?.map { it.text() ?: return null }

    private fun json(value: Float) = JsonPrimitive(value.toString().toBigDecimal().stripTrailingZeros())
    private fun json(values: Collection<String>) = buildJsonArray { values.forEach { add(JsonPrimitive(it)) } }
    private fun json(argb: Long) = JsonPrimitive("#%06X".format(Locale.ROOT, argb and 0xFFFFFF))

    private fun color(value: String): Long? {
        val hex = value.trim().removePrefix("#").takeIf { it.length == 6 || it.length == 8 } ?: return null
        return hex.takeLast(6).toLongOrNull(16)?.let { 0xFF000000 or it }
    }

    /** PC keeps languages by their English name, this app by code. */
    private fun languageName(code: String): String = when (code) {
        "original" -> "Original"
        else -> Languages.all.firstOrNull { it.code == code.lowercase(Locale.ROOT) }?.name
            ?: Locale.forLanguageTag(code).getDisplayLanguage(Locale.ENGLISH).ifBlank { code }
    }

    private fun languageCode(name: String): String =
        if (name == "Original") "original" else Languages.byName(name)?.code ?: LanguageCodes.code(name)

    private class Builder(val shared: Boolean) {
        val fields = mutableListOf<Field>()

        fun raw(name: String, get: (SyncPrefs) -> JsonElement?, set: (SyncPrefs, JsonElement) -> SyncPrefs?) {
            fields += Field(name, shared, get, set)
        }

        fun of(name: String, get: (AppSettings) -> JsonElement?, set: (AppSettings, JsonElement) -> AppSettings?) =
            raw(name, { get(it.settings) }) { s, v -> set(s.settings, v)?.let { s.copy(settings = it) } }

        fun bool(name: String, get: (AppSettings) -> Boolean, set: AppSettings.(Boolean) -> AppSettings) =
            of(name, { JsonPrimitive(get(it)) }) { s, v -> v.bool()?.let { s.set(it) } }

        fun int(name: String, range: IntRange, get: (AppSettings) -> Int, set: AppSettings.(Int) -> AppSettings) =
            of(name, { JsonPrimitive(get(it)) }) { s, v -> v.number()?.roundToInt()?.takeIf { it in range }?.let { s.set(it) } }

        fun float(name: String, range: ClosedFloatingPointRange<Float>, get: (AppSettings) -> Float, set: AppSettings.(Float) -> AppSettings) =
            of(name, { json(get(it)) }) { s, v -> v.number()?.toFloat()?.takeIf { it in range }?.let { s.set(it) } }

        fun choice(name: String, vararg values: String, get: (AppSettings) -> String?, set: AppSettings.(String) -> AppSettings) =
            of(name, { s -> get(s)?.takeIf { it in values }?.let(::JsonPrimitive) }) { s, v -> v.text()?.takeIf { it in values }?.let { s.set(it) } }

        fun color(name: String, get: (AppSettings) -> Long, set: AppSettings.(Long) -> AppSettings) =
            of(name, { json(get(it)) }) { s, v -> v.text()?.let(ProfileSyncPrefs::color)?.let { s.set(it) } }

        /** Blank here means "not chosen", which must not clear the choice of the other devices. */
        fun text(name: String, get: (AppSettings) -> String, set: AppSettings.(String) -> AppSettings) =
            of(name, { s -> get(s).takeIf { it.isNotBlank() }?.let(::JsonPrimitive) }) { s, v -> v.text()?.takeIf { it.isNotBlank() }?.let { s.set(it) } }

        /** Some of a group of switches, by PC's names. */
        fun switches(name: String, whole: Map<String, Boolean>, get: (AppSettings) -> Map<String, Boolean>, set: AppSettings.(Map<String, Boolean>) -> AppSettings) {
            fields += Field(
                name, shared, { s -> JsonObject(get(s.settings).mapValues { JsonPrimitive(it.value) }) },
                { s, v -> (v as? JsonObject)?.let { o -> s.copy(settings = s.settings.set(get(s.settings) + o.mapNotNull { (k, on) -> on.bool()?.let { k to it } })) } },
                JsonObject(whole.mapValues { JsonPrimitive(it.value) }),
            )
        }

        fun player(name: String, get: (PlayerPrefs) -> JsonElement?, set: (PlayerPrefs, JsonElement) -> PlayerPrefs?) =
            raw(name, { get(it.player) }) { s, v -> set(s.player, v)?.let { s.copy(player = it) } }
    }

    private fun shared() = Builder(shared = true).apply {
        raw("preferredSubLangs", { s ->
            // Subtitles off here isn't a wish to forget the languages everywhere.
            if (s.player.subLanguage.isBlank()) null
            else json((listOf(s.player.subLanguage) + s.settings.subtitleFallbacks).filter { it.isNotBlank() }.map(::languageName).distinct())
        }) { s, v ->
            v.texts()?.map(::languageCode)?.filter { it.isNotBlank() }?.distinct()?.takeIf { it.isNotEmpty() }?.let { codes ->
                s.copy(player = s.player.copy(subLanguage = codes.first()), settings = s.settings.copy(subtitleFallbacks = codes.drop(1)))
            }
        }
        of("preferredAudioLangs", { s -> s.audioLanguages.takeIf { it.isNotEmpty() }?.let { json(it.map(::languageName).distinct()) } }) { s, v ->
            v.texts()?.map(::languageCode)?.filter { it.isNotBlank() }?.distinct()?.let { s.copy(audioLanguages = it) }
        }
        of("secondarySubLang", { s -> JsonPrimitive(s.secondarySubLanguage.takeIf { it.isNotBlank() }?.let(::languageName).orEmpty()) }) { s, v ->
            v.text()?.let { s.copy(secondarySubLanguage = if (it.isBlank()) "" else languageCode(it)) }
        }
        of("preferredLanguages", { s -> json(s.streamLanguages) }) { s, v ->
            v.texts()?.map { Languages.byName(it)?.name ?: it }?.distinct()?.let { s.copy(streamLanguages = it) }
        }
        bool("requirePreferredLanguage", { it.requireStreamLanguage }) { copy(requireStreamLanguage = it) }
        of("trackBlockWords", { json(it.skipTrackWords) }) { s, v -> v.texts()?.let { s.copy(skipTrackWords = it) } }
        text("tmdbLanguage", { it.metadataLanguage }) { copy(metadataLanguage = it) }
        bool("translateTitles", { it.translateTitles }) { copy(translateTitles = it) }
        bool("translateDescriptions", { it.translateOverviews }) { copy(translateOverviews = it) }
        text("region", { it.region }) { copy(region = it) }
        of("homeLanguages", { json(it.homeLanguages) }) { s, v -> v.texts()?.let { s.copy(homeLanguages = it) } }
        of("streaming", { s -> s.streaming.takeIf { it.isNotEmpty() }?.let { map -> JsonObject(map.mapValues { JsonPrimitive(it.value) }) } }) { s, v ->
            (v as? JsonObject)?.let { o -> s.copy(streaming = o.mapNotNull { (k, on) -> on.bool()?.let { k to it } }.toMap()) }
        }
        bool("hideSpoilers", { it.hideSpoilers }) { copy(hideSpoilers = it) }
        bool("spoilerHideThumbnails", { it.spoilerThumbnails }) { copy(spoilerThumbnails = it) }
        bool("spoilerHideTitles", { it.spoilerTitles }) { copy(spoilerTitles = it) }
        bool("spoilerHideDescriptions", { it.spoilerDescriptions }) { copy(spoilerDescriptions = it) }
        bool("blurComments", { it.blurComments }) { copy(blurComments = it) }
        bool("anilistBlurComments", { it.anilistBlurComments }) { copy(anilistBlurComments = it) }
        bool("anilistAutoSync", { it.anilistAutoSync }) { copy(anilistAutoSync = it) }
        bool("malAutoSync", { it.malAutoSync }) { copy(malAutoSync = it) }
        bool("anilistCountRewatches", { it.anilistCountRewatches }) { copy(anilistCountRewatches = it) }
        bool("malCountRewatches", { it.malCountRewatches }) { copy(malCountRewatches = it) }
        bool("simklScrobbleEnabled", { it.simklScrobble }) { copy(simklScrobble = it) }
        bool("publicmetadbScrobbleEnabled", { it.pmdbScrobble }) { copy(pmdbScrobble = it) }
        // Trakt stays out: PC has it off until asked for, this app shows it as soon as you sign in.
        switches(
            "cwSources", mapOf("library" to true, "trakt" to false, "simkl" to false, "local" to true, "publicmetadb" to false),
            { mapOf("publicmetadb" to it.pmdbInContinueWatching) },
        ) { copy(pmdbInContinueWatching = it.getValue("publicmetadb")) }
        choice("tvdbSeasonType", "aired", "official", "dvd", "absolute", "alternate", get = { it.tvdbSeasonType }) { copy(tvdbSeasonType = it) }
        bool("contentAdvisoryToast", { it.contentAdvisoryToast }) { copy(contentAdvisoryToast = it) }
        of("simklGranularFilters", { s ->
            buildJsonObject {
                put("movies", buildJsonObject { put("plantowatch", s.simklMoviesPlan) })
                put("shows", buildJsonObject { put("watching", s.simklShowsWatching); put("plantowatch", s.simklShowsPlan) })
                put("anime", buildJsonObject { put("watching", s.simklAnimeWatching); put("plantowatch", s.simklAnimePlan) })
            }
        }) { s, v ->
            (v as? JsonObject)?.let { o ->
                fun flag(kind: String, name: String) = (o[kind] as? JsonObject)?.get(name)?.bool()
                s.copy(
                    simklMoviesPlan = flag("movies", "plantowatch") ?: s.simklMoviesPlan,
                    simklShowsWatching = flag("shows", "watching") ?: s.simklShowsWatching,
                    simklShowsPlan = flag("shows", "plantowatch") ?: s.simklShowsPlan,
                    simklAnimeWatching = flag("anime", "watching") ?: s.simklAnimeWatching,
                    simklAnimePlan = flag("anime", "plantowatch") ?: s.simklAnimePlan,
                )
            }
        }
        of("letterboxd", { s -> buildJsonObject { put("enabled", s.letterboxd.enabled); put("username", s.letterboxd.username) } }) { s, v ->
            (v as? JsonObject)?.let { o ->
                s.copy(letterboxd = LetterboxdSettings(o["enabled"]?.bool() ?: s.letterboxd.enabled, o["username"]?.text() ?: s.letterboxd.username))
            }
        }
        of("libraryGroups", { s ->
            buildJsonArray {
                s.libraryGroups.forEach { g ->
                    add(
                        buildJsonObject {
                            put("id", g.id)
                            put("name", g.name)
                            ProfileSyncMerge.portableImage(g.image)?.let { put("image", it) }
                            put("lists", buildJsonArray { g.lists.forEach { l -> add(buildJsonObject { put("id", l.id); put("name", l.name); put("url", l.url) }) } })
                            put("pinnedToHome", g.pinnedToHome)
                            put("hideHomeTitle", g.hideHomeTitle)
                            g.homeSectionId?.let { put("homeSectionId", it) }
                        },
                    )
                }
            }
        }) { s, v ->
            // A picture that can't travel stays with the device that has it.
            (v as? JsonArray)?.let { array ->
                val own = s.libraryGroups.associateBy { it.id }
                s.copy(libraryGroups = LibraryGroups.normalize(array).map { g ->
                    val mine = own[g.id]?.image
                    if (g.image == null && mine != null && ProfileSyncMerge.portableImage(mine) == null) g.copy(image = mine) else g
                })
            }
        }
        of("libraryGroupSections", { s ->
            buildJsonArray { s.libraryGroupSections.forEach { add(buildJsonObject { put("id", it.id); put("name", it.name) }) } }
        }) { s, v ->
            (v as? JsonArray)?.let { array ->
                s.copy(
                    libraryGroupSections = array.mapNotNull { raw ->
                        val o = raw as? JsonObject ?: return@mapNotNull null
                        val id = o["id"]?.text() ?: return@mapNotNull null
                        val name = o["name"]?.text()?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                        LibraryGroupSection(id, name.take(100))
                    }.distinctBy { it.id },
                )
            }
        }
    }.fields

    private fun platform() = Builder(shared = false).apply {
        // Home and cards
        bool("feedLocaleBias", { it.favourRegion }) { copy(favourRegion = it) }
        bool("showImdbBadge", { it.showRatingBadge }) { copy(showRatingBadge = it) }
        bool("showCardBadges", { it.showCardBadges }) { copy(showCardBadges = it) }
        bool("showDubBadge", { it.showDubBadge }) { copy(showDubBadge = it) }
        bool("showQualityBadge", { it.showQualityBadge }) { copy(showQualityBadge = it) }
        // Two switches here, on posters and on a title's page; PC's one is both.
        bool("showSimklBadge", { it.showSimklBadge && "simkl" in it.tvScoreSources }) { on ->
            copy(showSimklBadge = on, tvScoreSources = if (on) tvScoreSources + "simkl" else tvScoreSources - "simkl")
        }
        bool("simklEnableUserRatings", { it.simklEnableUserRatings }) { copy(simklEnableUserRatings = it) }
        bool("simklHomeRailsEnabled", { it.simklHomeRails }) { copy(simklHomeRails = it) }
        bool("simklUpNextRailEnabled", { it.simklUpNextRail }) { copy(simklUpNextRail = it) }
        bool("simklTrendingRailEnabled", { it.simklTrendingRail }) { copy(simklTrendingRail = it) }
        of("cardAwardDisplay", { s -> s.awardOnCards?.let { JsonPrimitive(if (it) "badge" else "none") } }) { s, v -> v.text()?.let { s.copy(awardOnCards = it != "none") } }
        int("posterRadius", 0..64, { it.posterRadius }) { copy(posterRadius = it) }
        float("posterScale", 0.5f..2f, { it.posterScale }) { copy(posterScale = it) }
        float("cardTitleScale", 0.5f..2f, { it.cardTitleScale }) { copy(cardTitleScale = it) }
        bool("hidePosterTitles", { it.hidePosterTitles }) { copy(hidePosterTitles = it) }
        bool("top10Ribbon", { it.showTop10 }) { copy(showTop10 = it) }
        // PC also says which corner; this app has one.
        of("watchlistBadge", { JsonPrimitive(if (it.watchlistBookmark) "topEnd" else "off") }) { s, v -> v.text()?.let { s.copy(watchlistBookmark = it != "off") } }
        score("showTmdbBadge", "tmdb"); score("showRtBadge", "rt"); score("showPopcornBadge", "audience"); score("showMalBadge", "mal")
        score("showMetacriticBadge", "metacritic"); score("showLetterboxdBadge", "letterboxd"); score("showMdblistBadge", "mdblist"); score("showTraktBadge", "trakt")
        bool("showSimklCard", { it.showSimklCard }) { copy(showSimklCard = it) }
        bool("showLetterboxdCard", { it.showLetterboxdCard }) { copy(showLetterboxdCard = it) }
        bool("animeIdentityEnabled", { it.animeIdentityEnabled }) { copy(animeIdentityEnabled = it) }
        bool("animeIdentityRepairEnabled", { it.animeIdentityRepairEnabled }) { copy(animeIdentityRepairEnabled = it) }
        bool("animeIdentityLiveScrobbleEnabled", { it.animeIdentityLiveScrobbleEnabled }) { copy(animeIdentityLiveScrobbleEnabled = it) }
        bool("showWatchedBadge", { it.watchedBadge }) { copy(watchedBadge = it) }
        bool("hideUnreleased", { it.hideUnreleased }) { copy(hideUnreleased = it) }
        bool("hideWatchedInCatalogs", { it.hideWatched }) { copy(hideWatched = it) }
        bool("hideWatchedInMoreLikeThis", { it.hideWatchedRecommendations }) { copy(hideWatchedRecommendations = it) }
        bool("moreLikeThisOnAiringSeries", { it.moreLikeThisOnAiringSeries }) { copy(moreLikeThisOnAiringSeries = it) }
        bool("homeNewEpisodes", { it.newEpisodesRow }) { copy(newEpisodesRow = it) }
        bool("libraryBookmarkedOnly", { it.libraryBookmarkedOnly }) { copy(homeGroup = homeGroup.copy(libraryBookmarkedOnly = it)) }
        bool("cwPreferEpisodeStill", { it.cwPreferEpisodeStill }) { copy(homeGroup = homeGroup.copy(cwPreferEpisodeStill = it)) }
        bool("cwAdvanceNext", { it.cwAdvanceNext }) { copy(cwAdvanceNext = it) }
        bool("cwHideCaughtUp", { it.cwHideCaughtUp }) { copy(cwHideCaughtUp = it) }
        bool("cwPlayUnreleased", { it.cwPlayUnreleased }) { copy(cwPlayUnreleased = it) }
        bool("cwClearProviderProgress", { it.cwClearProviderProgress }) { copy(cwClearProviderProgress = it) }
        choice("animeCwEnd", "hide", "timer", get = { it.cwEnd }) { copy(cwEnd = it) }
        bool("animeOnlyInAnimeRoom", { it.animeRoomOnly }) { copy(animeRoomOnly = it) }
        bool("heroTrailers", { it.heroTrailers }) { copy(heroTrailers = it) }
        choice("spooktoberBanner", "disabled", "small", "below-hero", get = { it.spooktoberBanner }) { copy(spooktoberBanner = it) }
        choice("christmasBanner", "disabled", "small", "below-hero", get = { it.christmasBanner }) { copy(seasonalGroup = seasonalGroup.copy(christmasBanner = it)) }
        of("libraryHiddenTabs", { json(it.libraryHiddenTabs.sorted()) }) { s, v -> v.texts()?.let { s.copy(libraryHiddenTabs = LibraryTabs.hidden(it)) } }
        bool("searchTmdbTopMatch", { it.searchTmdbTopMatch }) { copy(searchTmdbTopMatch = it) }
        choice("nuvioAddonMode", "separate", "combined", get = { it.nuvioAddonMode }) { copy(nuvioAddonMode = it) }

        // Title pages
        bool("showTraktComments", { it.showTraktComments }) { copy(showTraktComments = it) }
        bool("showLetterboxdDetail", { it.showLetterboxdDetail }) { copy(showLetterboxdDetail = it) }
        bool("showAnilistComments", { it.showAnilistComments }) { copy(showAnilistComments = it) }
        bool("tvdbSeasonExplorer", { it.tvdbSeasonExplorer }) { copy(tvdbSeasonExplorer = it) }
        bool("showEpisodeRating", { it.showEpisodeRating }) { copy(showEpisodeRating = it) }
        bool("showEpisodeDescription", { it.showEpisodeDescription }) { copy(showEpisodeDescription = it) }
        choice("episodeLayout", "list", "strip", "grid", get = { it.episodeLayout }) { copy(episodeLayout = it) }
        choice("episodeSort", "oldest", "newest", get = { if (it.episodesNewestFirst) "newest" else "oldest" }) { copy(episodesNewestFirst = it == "newest") }
        of("episodeCardScale", { JsonPrimitive(EPISODE_SCALES[it.episodeCardSize.coerceIn(0, 2)]) }) { s, v ->
            v.number()?.let { n -> s.copy(episodeCardSize = EPISODE_SCALES.indices.minBy { abs(EPISODE_SCALES[it] - n) }) }
        }
        choice("trailerQuality", "auto", "360p", "720p", "1080p", get = { it.trailerQuality }) { copy(trailerQuality = it) }
        bool("detailTrailerAudio", { it.trailerAudio }) { copy(trailerAudio = it) }
        bool("detailTrailerAutoplay", { it.detailTrailerAutoplay }) { copy(detailTrailerAutoplay = it) }

        // Playing
        raw("instantPlay", { JsonPrimitive(it.autoPlay) }) { s, v -> v.bool()?.let { s.copy(autoPlay = it) } }
        bool("autoPlayNextEpisode", { it.autoPlayNextEpisode }) { copy(autoPlayNextEpisode = it) }
        int("nextEpisodeLeadSec", -1..600, { it.nextEpisodeLeadSec }) { copy(nextEpisodeLeadSec = it) }
        int("endScreenLeadSec", -1..600, { it.endScreenLeadSec }) { copy(endScreenLeadSec = it) }
        int("endScreenCountdownSec", 0..120, { it.endScreenCountdownSec }) { copy(endScreenCountdownSec = it) }
        choice("endScreenOnZero", "close", "play", get = { it.endScreenOnZero }) { copy(endScreenOnZero = it) }
        // PC has a switch and a count, this app one number with 0 for off.
        player("stillWatching", { JsonPrimitive(it.stillWatchingAfter > 0) }) { p, v ->
            v.bool()?.let { on -> if (!on) p.copy(stillWatchingAfter = 0) else if (p.stillWatchingAfter > 0) p else p.copy(stillWatchingAfter = 3) }
        }
        player("stillWatchingAfter", { p -> p.stillWatchingAfter.takeIf { it > 0 }?.let { JsonPrimitive(it) } }) { p, v ->
            v.number()?.roundToInt()?.takeIf { it in 1..50 }?.let { if (p.stillWatchingAfter > 0) p.copy(stillWatchingAfter = it) else p }
        }
        player("autoSkipIntro", { JsonPrimitive(it.autoSkipIntro) }) { p, v -> v.bool()?.let { p.copy(autoSkipIntro = it) } }
        bool("autoSkipRecap", { it.autoSkipRecap }) { copy(autoSkipRecap = it) }
        bool("autoSkipOutro", { it.autoSkipOutro }) { copy(autoSkipOutro = it) }
        bool("autoSkipAd", { it.autoSkipAd }) { copy(autoSkipAd = it) }
        bool("adSkipEnabled", { it.adSkipEnabled }) { copy(adSkipEnabled = it) }
        bool("adReportAlwaysShow", { it.adReportAlwaysShow }) { copy(adReportAlwaysShow = it) }
        bool("showSkipButton", { it.showSkipButton }) { copy(showSkipButton = it) }
        int("skipButtonHideSec", 0..600, { it.skipButtonHideSec }) { copy(skipButtonHideSec = it) }
        bool("autoNextStreamOnStall", { it.autoNextStreamOnStall }) { copy(autoNextStreamOnStall = it) }
        int("autoNextStreamOnStallSec", 1..600, { it.stallSec }) { copy(stallSec = it) }
        bool("seasonSourceLock", { it.seasonSourceLock }) { copy(loadingGroup = loadingGroup.copy(seasonSourceLock = it)) }
        bool("resumePlayback", { it.resumePlayback }) { copy(resumePlayback = it) }
        step("seekBackStepSec", PlaybackSteps::seek, { it.seekBackSec }) { copy(seekBackSec = it) }
        step("seekForwardStepSec", PlaybackSteps::seek, { it.seekForwardSec }) { copy(seekForwardSec = it) }
        step("seekBackStepLongSec", PlaybackSteps::seek, { it.seekBackLongSec }) { copy(seekBackLongSec = it) }
        step("seekForwardStepLongSec", PlaybackSteps::seek, { it.seekForwardLongSec }) { copy(seekForwardLongSec = it) }
        float("halfSpeedRate", 0.1f..0.99f, { it.slowSpeed }) { copy(slowSpeed = it) }
        float("speedDownStep", 0.01f..1f, { it.speedDownStep }) { copy(speedDownStep = it) }
        float("speedUpStep", 0.01f..1f, { it.speedUpStep }) { copy(speedUpStep = it) }
        of("customPlaybackSpeeds", { s -> JsonArray(s.playbackSpeeds.map(::json)) }) { s, v ->
            (v as? JsonArray)?.mapNotNull { it.number()?.toFloat()?.takeIf { x -> x in 0.05f..10f } }?.takeIf { it.isNotEmpty() }?.let { s.copy(playbackSpeeds = it) }
        }
        of("customSleepMinutes", { s -> JsonArray(s.sleepMinutes.map { JsonPrimitive(it) }) }) { s, v ->
            (v as? JsonArray)?.mapNotNull { it.number()?.roundToInt()?.takeIf { x -> x in 1..1440 } }?.takeIf { it.isNotEmpty() }?.let { s.copy(sleepMinutes = it) }
        }
        int("volumeBoostMax", 1..10, { it.volumeBoostMax }) { copy(volumeBoostMax = it) }
        choice("cropMode", *CROPS.keys.toTypedArray(), get = { s -> CROPS.entries.firstOrNull { it.value == s.defaultFit }?.key }) { copy(defaultFit = CROPS.getValue(it)) }
        bool("playerScreenLockEnabled", { it.screenLock }) { copy(screenLock = it) }
        bool("playerVolumeHud", { it.volumePopup }) { copy(volumePopup = it) }
        bool("playerTitleLogo", { it.playerTitleArtwork }) { copy(playerTitleArtwork = it) }
        bool("showQualityInfo", { it.qualityInPlayer }) { copy(qualityInPlayer = it) }
        bool("playerAnime4kIndicator", { it.anime4kIndicator }) { copy(anime4kIndicator = it) }
        bool("playerP2pChip", { it.torrentGroup.playerP2pChip }) { copy(torrentGroup = torrentGroup.copy(playerP2pChip = it)) }
        bool("audioNormalize", { it.audioNormalize }) { copy(audioNormalize = it) }
        choice("audioProfile", "off", "bass", "voice", "bass-reduce", "night", get = { it.audioProfile }) { copy(audioProfile = it) }
        bool("seekBarChapters", { it.seekBarChapters }) { copy(seekBarChapters = it) }
        choice("contentAdvisoryTheme", "colored", "monochrome", get = { it.contentAdvisoryTheme }) { copy(contentAdvisoryTheme = it) }
        bool("contentAdvisoryShowIgnore", { it.contentAdvisoryShowIgnore }) { copy(contentAdvisoryShowIgnore = it) }
        bool("xrayEnabled", { it.xrayEnabled }) { copy(xrayEnabled = it) }
        bool("anilistSyncIndicator", { it.anilistSyncIndicator }) { copy(anilistSyncIndicator = it) }
        bool("malSyncIndicator", { it.malSyncIndicator }) { copy(malSyncIndicator = it) }
        text("syncIndicatorPosition", { it.syncIndicatorPosition }) { copy(syncIndicatorPosition = it) }

        // Picking a stream
        choice("pickerLayout", "stremio", "condensed", get = { it.pickerLayout }) { copy(pickerLayout = it) }
        choice("streamSort", "harbor", "addon", get = { it.streamSort }) { copy(streamSort = it) }
        // PC keeps its order and a sort over it apart; here they're one choice.
        choice("sourceSort", *(Ranking.sourceSorts.keys + "default").toTypedArray(), get = { s -> s.streamSort.takeIf { it in Ranking.sourceSorts } ?: "default" }) {
            if (it != "default") copy(streamSort = it) else if (streamSort in Ranking.sourceSorts) copy(streamSort = "addon") else this
        }
        choice("streamFilterLevel", "strict", "balanced", "off", get = { it.safetyFilter }) { copy(safetyFilter = it) }
        bool("animePreferImdbStreams", { it.animePreferImdbStreams }) { copy(animePreferImdbStreams = it) }
        bool("pickerShowFilename", { it.showFilename }) { copy(showFilename = it) }
        bool("pickerRefreshNextToBack", { it.pickerRefreshNextToBack }) { copy(pickerRefreshNextToBack = it) }
        bool("fullStreamDescription", { it.pickerFullDescription }) { copy(pickerFullDescription = it) }
        int("addonTimeoutSec", 1..300, { it.addonTimeoutSec }) { copy(addonTimeoutSec = it) }

        // Subtitles
        player("subFontSize", { JsonPrimitive((it.subScale * 46).roundToInt()) }) { p, v -> v.number()?.let { p.copy(subScale = (it / 46.0).toFloat().coerceIn(0.6f, 1.8f)) } }
        player("subFontColor", { json(it.subColor) }) { p, v -> v.text()?.let(ProfileSyncPrefs::color)?.let { p.copy(subColor = it) } }
        player("subStyle", { JsonPrimitive(it.subBackground) }) { p, v -> v.text()?.takeIf { it in listOf("shadow", "outline", "box") }?.let { p.copy(subBackground = it) } }
        player("subMarginY", { JsonPrimitive((it.subBottom * 100).roundToInt()) }) { p, v -> v.number()?.let { p.copy(subBottom = (it / 100.0).toFloat().coerceIn(0.02f, 0.4f)) } }
        color("subBorderColor", { it.subOutlineColor }) { copy(subOutlineColor = it) }
        float("subBorderSize", 0f..20f, { it.subOutlineSize }) { copy(subOutlineSize = it) }
        color("subBoxColor", { it.subBoxColor }) { copy(subBoxColor = it) }
        float("subBoxOpacity", 0f..1f, { it.subBoxOpacity }) { copy(subBoxOpacity = it) }
        float("subOpacity", 0f..1f, { it.subOpacity }) { copy(subOpacity = it) }
        choice("subAlignX", "left", "center", "right", get = { it.subAlignX }) { copy(subAlignX = it) }
        choice("subAssOverride", "no", "yes", "force", "scale", "strip", "font", get = { it.assOverride }) { copy(assOverride = it) }
        bool("subBold", { it.subBold }) { copy(subBold = it) }
        float("subSecondaryScale", 0.2f..3f, { it.secondSubScale }) { copy(secondSubScale = it) }
        bool("subHideSdh", { it.hideSdh }) { copy(hideSdh = it) }
        bool("subShowInPip", { it.subsInPip }) { copy(subsInPip = it) }
        bool("subOffsetIndicatorEnabled", { it.subSyncIndicator }) { copy(subSyncIndicator = it) }
        bool("showSubtitleIndicator", { it.subIndicatorDot }) { copy(subIndicatorDot = it) }
        bool("subtitlesOffByDefault", { it.subtitlesOffByDefault }) { copy(subtitlesOffByDefault = it) }
        bool("preferEmbeddedSubs", { it.preferEmbeddedSubs }) { copy(preferEmbeddedSubs = it) }
        bool("subtitleAutoUpgrade", { it.upgradeSubtitles }) { copy(upgradeSubtitles = it) }
        bool("subtitlePreselect", { it.chooseSubsBeforePlayback }) { copy(chooseSubsBeforePlayback = it) }
        bool("forcedSubsWhenNativeAudio", { it.forcedSubsNativeAudio }) { copy(forcedSubsNativeAudio = it) }
        switches(
            "subProvidersEnabled",
            mapOf("wyzie" to false, "opensubtitles" to true, "jimaku" to false, "addons" to true, "subdl" to false, "subsource" to false),
            {
                mapOf("wyzie" to it.wyzieEnabled, "opensubtitles" to it.openSubtitlesEnabled, "addons" to it.subtitleAddons,
                    "subdl" to it.subdlEnabled, "subsource" to it.subsourceEnabled)
            },
        ) {
            copy(wyzieEnabled = it.getValue("wyzie"), openSubtitlesEnabled = it.getValue("opensubtitles"), subtitleAddons = it.getValue("addons"),
                subdlEnabled = it.getValue("subdl"), subsourceEnabled = it.getValue("subsource"))
        }
        bool("subtitleAutoSync", { it.subtitleAutoSync }) { copy(subtitleAutoSync = it) }
        bool("subtitleAutoSyncAsr", { it.subtitleAutoSyncAsr }) { copy(subtitleAutoSyncAsr = it) }
        bool("autoSyncApplyStructural", { it.autoSyncApplyCorrections }) { copy(autoSyncApplyCorrections = it) }
        choice("subtitleMoonshineLanguage", "auto", *Moonshine.LANGUAGES.map { it.first }.toTypedArray(), get = { it.subtitleMoonshineLanguage }) {
            copy(subtitleMoonshineLanguage = it)
        }

        // Big Picture's screensaver
        bool("screensaver", { it.screenGroup.screensaver }) { copy(screenGroup = screenGroup.copy(screensaver = it)) }
        choice("screensaverStyle", "ambient", "dark", "custom", get = { it.screenGroup.screensaverStyle }) { copy(screenGroup = screenGroup.copy(screensaverStyle = it)) }
        int("screensaverDelayMin", 1..240, { it.screenGroup.screensaverDelayMin }) { copy(screenGroup = screenGroup.copy(screensaverDelayMin = it)) }
        bool("screensaverShuffle", { it.screenGroup.screensaverShuffle }) { copy(screenGroup = screenGroup.copy(screensaverShuffle = it)) }

    }.fields

    /** PC's "Card size" for episodes, by this app's three sizes. */
    private val EPISODE_SCALES = listOf(1.0, 1.2, 1.45)

    /** PC's crop modes (use-video-fill.ts) and the player's Fit that is the same shape. */
    private val CROPS = mapOf(
        "fit" to "Fit", "fill" to "Fill", "stretch" to "Stretch", "16:9" to "Wide", "4:3" to "Classic", "21:9" to "Ultrawide", "1.85:1" to "Flat", "original" to "Scope",
    )

    /** One rating on posters: PC has a switch for each, this app a set of them. */
    private fun Builder.score(name: String, key: String) =
        bool(name, { key in it.tvScoreSources }) { on -> copy(tvScoreSources = if (on) tvScoreSources + key else tvScoreSources - key) }

    private fun Builder.step(name: String, parse: (String) -> Float?, get: (AppSettings) -> Float, set: AppSettings.(Float) -> AppSettings) =
        of(name, { json(get(it)) }) { s, v -> v.number()?.toString()?.let(parse)?.let { s.set(it) } }

    val FIELDS: List<Field> by lazy { shared() + platform() }
}
