package app.harbor.android.data.profilesync

import app.harbor.android.data.AppSettings
import app.harbor.android.data.Meta
import app.harbor.android.data.Net
import app.harbor.android.data.PlayerPrefs
import app.harbor.android.data.StreamingServices
import app.harbor.android.data.UserList
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Bridge between `ProfileSyncAdapters` and `Repository`'s per-profile stores.
 * Mirrors PC's `LayoutStore` (`src/lib/layout-sync/store.ts`) extended for Android's
 * `AppSettings`, `PlayerPrefs`, `autoPlay`, and `Shelves.lists`.
 */
interface ProfileSyncHost {
    fun readSettings(profileId: String): AppSettings?
    fun writeSettings(profileId: String, change: (AppSettings) -> AppSettings): Boolean
    fun readPlayerPrefs(profileId: String): PlayerPrefs?
    fun writePlayerPrefs(profileId: String, change: (PlayerPrefs) -> PlayerPrefs): Boolean
    fun readAutoPlay(profileId: String): Boolean?
    fun writeAutoPlay(profileId: String, enabled: Boolean): Boolean
    fun readLists(profileId: String): List<UserList>?
    fun writeLists(profileId: String, lists: List<UserList>): Boolean
}

/**
 * Mirrors Harbor PC's section adapters across `src/lib/layout-sync/sections.ts`,
 * `src/views/settings/tv-panel/{model,model-look,mirror,store,theme-section}.ts`,
 * `src/lib/custom-lists.ts`, `src/lib/detail-customization.ts`,
 * `src/lib/pinned-catalogs.ts`, `src/lib/page-collection-rows.ts`, and `src/lib/page-rows.ts`.
 *
 * Registers every section Android has a real feature or settings mapping for:
 * - `services`, `settings`, `theme`, `playerlayout`, `lists`
 * - `home`, `anime`, `nav`, `detail`, `pinned`, `collrows`, `catalogs`
 * - `page.movies`, `page.shows`, `page.discover`
 *
 * Intentionally skipped (Android has no equivalent feature):
 * - `manga` (no manga reader/catalog on Android)
 * - `page.kids` (no dedicated Kids browse page on Android)
 */
class ProfileSyncAdapters(
    private val storage: ProfileSyncStorage,
    private val sections: ProfileSyncSections,
    private val hostProvider: () -> ProfileSyncHost?,
) {
    companion object {
        private const val PASS_PREFIX = "harbor.sync.pass."

        /** PC `tv-panel/model-look.ts` SUB_TINTS: 8 named subtitle tints. */
        private val SUB_TINTS: List<Pair<String, Long>> = listOf(
            "White" to 0xFFFFFFFFL,
            "Warm" to 0xFFF5F0E6L,
            "Grey" to 0xFFD6D6DEL,
            "Yellow" to 0xFFF6D75AL,
            "Amber" to 0xFFF0A63AL,
            "Cyan" to 0xFF7FE3F0L,
            "Green" to 0xFF8CE08CL,
            "Black" to 0xFF000000L,
        )

        /** PC `src/lib/theme.ts` built-in preset accent hex colors. */
        private val BUILTIN_THEME_ACCENTS: Map<String, Long> = mapOf(
            "cool-grey" to 0xFFF0A35EL,
            "nord" to 0xFF88C0D0L,
            "stremio" to 0xFF7B5BF5L,
            "crunch" to 0xFFF47521L,
            "tokyo-night" to 0xFF7AA2F7L,
            "dracula" to 0xFFBD93F9L,
            "forest" to 0xFF6CCB8AL,
            "noir" to 0xFFE5E7EBL,
            "aurora" to 0xFF38BDF8L,
            "minui" to 0xFFE5E5E5L,
            "elegantfin" to 0xFFAA5CC3L,
            "velvet" to 0xFFE0607EL,
            "feishin" to 0xFF3B82F6L,
        )

        private val SUB_EDGE_TO_WIRE = mapOf("shadow" to "Shadow", "outline" to "Outline", "box" to "Box")
        private val SUB_EDGE_FROM_WIRE = mapOf("Shadow" to "shadow", "Outline" to "outline", "Box" to "box")

        private val SUB_ALIGN_TO_WIRE = mapOf("left" to "Left", "center" to "Center", "right" to "Right")
        private val SUB_ALIGN_FROM_WIRE = mapOf("Left" to "left", "Center" to "center", "Right" to "right")

        private val SUB_FONT_TO_WIRE = mapOf("inter" to "Sans", "condensed" to "Condensed", "serif" to "Serif", "mono" to "Mono")
        private val SUB_FONT_FROM_WIRE = mapOf("Sans" to "inter", "Condensed" to "condensed", "Serif" to "serif", "Mono" to "mono")

        /** Returns the list of synced profile sections dirtied by an `AppSettings` update. */
        fun changedSettingsSections(before: AppSettings, after: AppSettings): List<String> {
            val dirty = mutableListOf<String>()
            if (before.streaming != after.streaming) {
                dirty += "services"
                dirty += "settings"
            }
            if (
                before.tvOverscan != after.tvOverscan ||
                before.hideWatched != after.hideWatched ||
                before.heroTrailers != after.heroTrailers ||
                before.autoPlayNextEpisode != after.autoPlayNextEpisode ||
                before.showSkipButton != after.showSkipButton ||
                before.skipButtonHideSec != after.skipButtonHideSec ||
                before.showEpisodeRating != after.showEpisodeRating ||
                before.showEpisodeDescription != after.showEpisodeDescription ||
                before.hideSpoilers != after.hideSpoilers ||
                before.spoilerThumbnails != after.spoilerThumbnails ||
                before.spoilerTitles != after.spoilerTitles ||
                before.spoilerDescriptions != after.spoilerDescriptions ||
                before.audioLanguages != after.audioLanguages ||
                before.subtitleFallbacks != after.subtitleFallbacks
            ) {
                if ("settings" !in dirty) dirty += "settings"
            }
            if (
                before.accent != after.accent ||
                before.fontPair != after.fontPair ||
                before.posterRadius != after.posterRadius ||
                before.posterScale != after.posterScale ||
                before.cardTitleScale != after.cardTitleScale
            ) {
                dirty += "theme"
            }
            if (
                before.subOpacity != after.subOpacity ||
                before.subOutlineColor != after.subOutlineColor ||
                before.subOutlineSize != after.subOutlineSize ||
                before.subBoxColor != after.subBoxColor ||
                before.subBoxOpacity != after.subBoxOpacity ||
                before.subAlignX != after.subAlignX ||
                before.subBold != after.subBold ||
                before.subFont != after.subFont
            ) {
                dirty += "playerlayout"
            }
            if (
                before.showTop10 != after.showTop10 ||
                before.newEpisodesRow != after.newEpisodesRow ||
                before.heroAutoRotate != after.heroAutoRotate ||
                before.libraryGroups != after.libraryGroups
            ) {
                dirty += "home"
            }
            if (
                before.simklHomeRails != after.simklHomeRails ||
                before.simklUpNextRail != after.simklUpNextRail ||
                before.simklTrendingRail != after.simklTrendingRail
            ) {
                dirty += "anime"
            }
            if (before.hideAnime != after.hideAnime || before.libraryHiddenTabs != after.libraryHiddenTabs) {
                dirty += "nav"
            }
            if (
                before.showTraktComments != after.showTraktComments ||
                before.showLetterboxdDetail != after.showLetterboxdDetail ||
                before.showAnilistComments != after.showAnilistComments ||
                before.tvdbSeasonExplorer != after.tvdbSeasonExplorer ||
                before.episodeLayout != after.episodeLayout ||
                before.episodeCardSize != after.episodeCardSize ||
                before.episodesNewestFirst != after.episodesNewestFirst ||
                before.fullDescriptions != after.fullDescriptions
            ) {
                dirty += "detail"
            }
            if (before.libraryGroups != after.libraryGroups) {
                dirty += "pinned"
                dirty += "collrows"
            }
            if (
                before.homeLanguages != after.homeLanguages ||
                before.favourRegion != after.favourRegion ||
                before.region != after.region ||
                before.hideUnreleased != after.hideUnreleased
            ) {
                dirty += "catalogs"
            }
            return dirty
        }

        /** Returns the list of synced profile sections dirtied by a `PlayerPrefs` update. */
        fun changedPlayerPrefsSections(before: PlayerPrefs, after: PlayerPrefs): List<String> {
            val dirty = mutableListOf<String>()
            if (before.stillWatchingAfter != after.stillWatchingAfter || before.subLanguage != after.subLanguage) {
                dirty += "settings"
            }
            if (
                before.subScale != after.subScale ||
                before.subColor != after.subColor ||
                before.subBackground != after.subBackground ||
                before.subBottom != after.subBottom
            ) {
                dirty += "playerlayout"
            }
            return dirty
        }

        private fun snap(value: Int, min: Int, max: Int, step: Int): Int {
            val clamped = value.coerceIn(min, max)
            return min + (((clamped - min).toDouble() / step).roundToInt() * step)
        }

        private fun nearestTintName(argb: Long): String {
            val r = ((argb shr 16) and 0xFF).toInt()
            val g = ((argb shr 8) and 0xFF).toInt()
            val b = (argb and 0xFF).toInt()
            return SUB_TINTS.minByOrNull { (_, hex) ->
                val tr = ((hex shr 16) and 0xFF).toInt()
                val tg = ((hex shr 8) and 0xFF).toInt()
                val tb = (hex and 0xFF).toInt()
                abs(r - tr) + abs(g - tg) + abs(b - tb)
            }?.first ?: "White"
        }

        private fun tintToArgb(name: String?): Long? =
            SUB_TINTS.firstOrNull { it.first.equals(name, ignoreCase = true) }?.second
    }

    fun registerAll() {
        sections.registerSection("services", servicesAdapter())
        sections.registerSection("settings", settingsAdapter())
        sections.registerSection("theme", themeAdapter())
        sections.registerSection("playerlayout", playerLayoutAdapter())
        sections.registerSection("lists", listsAdapter())
        sections.registerSection("home", homeAdapter())
        sections.registerSection("anime", animeAdapter())
        sections.registerSection("nav", navAdapter())
        sections.registerSection("detail", detailAdapter())
        sections.registerSection("pinned", pinnedAdapter())
        sections.registerSection("collrows", collRowsAdapter())
        sections.registerSection("catalogs", catalogsAdapter())
        sections.registerSection("page.movies", pageRowsAdapter("page.movies"))
        sections.registerSection("page.shows", pageRowsAdapter("page.shows"))
        sections.registerSection("page.discover", pageRowsAdapter("page.discover"))
    }

    // ---- Pass-through storage so PC-only fields survive Android pulls & pushes ----

    private fun passKey(profileId: String, section: String): String = "$PASS_PREFIX$profileId.$section"

    private fun readPassObject(profileId: String, section: String): Map<String, JsonElement> {
        val raw = storage.getString(passKey(profileId, section)) ?: return emptyMap()
        val parsed = runCatching { Net.json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return emptyMap()
        return parsed.toMap()
    }

    private fun writePassObject(profileId: String, section: String, obj: JsonObject) {
        storage.putString(passKey(profileId, section), obj.toString())
    }

    private fun readPassElement(profileId: String, section: String): JsonElement? {
        val raw = storage.getString(passKey(profileId, section)) ?: return null
        return runCatching { Net.json.parseToJsonElement(raw) }.getOrNull()
    }

    private fun writePassElement(profileId: String, section: String, value: JsonElement) {
        storage.putString(passKey(profileId, section), value.toString())
    }

    // ---- 1. services (PC layout-sync/sections.ts Settings.streaming) ----

    private fun servicesAdapter(): SectionAdapter = SectionAdapter(
        read = { profileId ->
            val map = hostProvider()?.readSettings(profileId)?.streaming ?: return@SectionAdapter null
            if (map.isEmpty()) return@SectionAdapter null
            buildJsonObject { map.forEach { (k, v) -> put(k, v) } }
        },
        write = { profileId, value ->
            val host = hostProvider() ?: return@SectionAdapter false
            val obj = value as? JsonObject ?: return@SectionAdapter false
            val parsed = buildMap {
                for ((k, v) in obj) {
                    val b = (v as? JsonPrimitive)?.booleanOrNull ?: continue
                    put(k, b)
                }
            }
            host.writeSettings(profileId) { it.copy(streaming = parsed) }
        },
    )

    // ---- 2. settings (PC tv-panel/model.ts & mirror.ts TvDoc) ----

    private fun settingsAdapter(): SectionAdapter = SectionAdapter(
        read = { profileId ->
            val host = hostProvider() ?: return@SectionAdapter null
            val s = host.readSettings(profileId) ?: return@SectionAdapter null
            val p = host.readPlayerPrefs(profileId) ?: PlayerPrefs()
            val autoPlay = host.readAutoPlay(profileId) ?: true
            val base = readPassObject(profileId, "settings").toMutableMap()

            base["overscan"] = JsonPrimitive(
                when {
                    s.tvOverscan <= 0.005f -> "0"
                    s.tvOverscan <= 0.027f -> "0.02"
                    s.tvOverscan <= 0.042f -> "0.035"
                    else -> "0.05"
                },
            )
            base["hideWatched"] = JsonPrimitive(s.hideWatched)
            base["heroPreview"] = JsonPrimitive(s.heroTrailers)
            // "uiLanguage" is the TV's language for titles on PC, never a device's menu language:
            // the menus keep the language chosen on each device, and the field passes through as it was.
            base["instantPlay"] = JsonPrimitive(autoPlay)
            base["autoNext"] = JsonPrimitive(s.autoPlayNextEpisode)
            base["stillWatching"] = JsonPrimitive(p.stillWatchingAfter > 0)
            if (p.stillWatchingAfter > 0) {
                base["stillWatchingAfter"] = JsonPrimitive(p.stillWatchingAfter.toString())
            }
            base["showSkipButton"] = JsonPrimitive(s.showSkipButton)
            base["skipButtonHideSec"] = JsonPrimitive(s.skipButtonHideSec.toString())
            base["showEpisodeRating"] = JsonPrimitive(s.showEpisodeRating)
            base["showEpisodeDescription"] = JsonPrimitive(s.showEpisodeDescription)
            base["hideSpoilers"] = JsonPrimitive(s.hideSpoilers)
            base["spoilerHideThumbnails"] = JsonPrimitive(s.spoilerThumbnails)
            base["spoilerHideTitles"] = JsonPrimitive(s.spoilerTitles)
            base["spoilerHideDescriptions"] = JsonPrimitive(s.spoilerDescriptions)
            if (s.audioLanguages.isNotEmpty()) {
                base["audioLang"] = buildJsonArray { s.audioLanguages.forEach { add(JsonPrimitive(it)) } }
            }
            val subLangs = buildList {
                if (p.subLanguage.isNotBlank()) add(p.subLanguage)
                s.subtitleFallbacks.forEach { if (it.isNotBlank() && it !in this) add(it) }
            }
            if (subLangs.isNotEmpty()) {
                base["subLang"] = buildJsonArray { subLangs.forEach { add(JsonPrimitive(it)) } }
            }
            val enabledServices = StreamingServices.enabled(s).map { it.key }
            if (enabledServices.isNotEmpty()) {
                base["service"] = buildJsonArray { enabledServices.forEach { add(JsonPrimitive(it)) } }
            }
            JsonObject(base)
        },
        write = { profileId, value ->
            val host = hostProvider() ?: return@SectionAdapter false
            val obj = value as? JsonObject ?: return@SectionAdapter false
            if (obj.isEmpty()) return@SectionAdapter false
            writePassObject(profileId, "settings", obj)

            obj.bool("instantPlay")?.let { host.writeAutoPlay(profileId, it) }

            val subLangs = obj.strList("subLang")
            val stillWatching = obj.bool("stillWatching")
            val stillAfter = obj.str("stillWatchingAfter")?.toIntOrNull()
            if (subLangs != null || stillWatching != null || stillAfter != null) {
                host.writePlayerPrefs(profileId) { prev ->
                    val nextStill = when {
                        stillWatching == false -> 0
                        stillAfter != null && stillAfter > 0 -> stillAfter
                        stillWatching == true && prev.stillWatchingAfter <= 0 -> 3
                        else -> prev.stillWatchingAfter
                    }
                    prev.copy(
                        stillWatchingAfter = nextStill,
                        subLanguage = subLangs?.firstOrNull() ?: prev.subLanguage,
                    )
                }
            }

            host.writeSettings(profileId) { prev ->
                val nextStreaming = obj.strList("service")?.let { list ->
                    val onSet = list.toSet()
                    StreamingServices.all.associate { svc -> svc.key to (svc.key in onSet) }
                } ?: prev.streaming
                prev.copy(
                    tvOverscan = obj.str("overscan")?.toFloatOrNull()?.coerceIn(0f, 0.05f) ?: prev.tvOverscan,
                    hideWatched = obj.bool("hideWatched") ?: prev.hideWatched,
                    heroTrailers = obj.bool("heroPreview") ?: prev.heroTrailers,
                    autoPlayNextEpisode = obj.bool("autoNext") ?: prev.autoPlayNextEpisode,
                    showSkipButton = obj.bool("showSkipButton") ?: prev.showSkipButton,
                    skipButtonHideSec = obj.str("skipButtonHideSec")?.toIntOrNull()?.coerceAtLeast(0) ?: prev.skipButtonHideSec,
                    showEpisodeRating = obj.bool("showEpisodeRating") ?: prev.showEpisodeRating,
                    showEpisodeDescription = obj.bool("showEpisodeDescription") ?: prev.showEpisodeDescription,
                    hideSpoilers = obj.bool("hideSpoilers") ?: prev.hideSpoilers,
                    spoilerThumbnails = obj.bool("spoilerHideThumbnails") ?: prev.spoilerThumbnails,
                    spoilerTitles = obj.bool("spoilerHideTitles") ?: prev.spoilerTitles,
                    spoilerDescriptions = obj.bool("spoilerHideDescriptions") ?: prev.spoilerDescriptions,
                    audioLanguages = obj.strList("audioLang") ?: prev.audioLanguages,
                    subtitleFallbacks = subLangs?.drop(1) ?: prev.subtitleFallbacks,
                    streaming = nextStreaming,
                )
            }
        },
    )

    // ---- 3. theme (PC tv-panel/store.ts TvThemeDoc) ----

    private fun themeAdapter(): SectionAdapter = SectionAdapter(
        read = { profileId ->
            val s = hostProvider()?.readSettings(profileId) ?: return@SectionAdapter null
            val prev = readPassObject(profileId, "theme")
            val accentHex = ProfileSyncRoster.colorLongToHex(s.accent)
            val matchedPreset = BUILTIN_THEME_ACCENTS.entries.firstOrNull { (_, c) ->
                (c and 0xFFFFFFL) == (s.accent and 0xFFFFFFL)
            }?.key
            val prevTokens = (prev["tokens"] as? JsonObject)?.toMutableMap() ?: mutableMapOf()
            prevTokens["--color-accent"] = JsonPrimitive(accentHex)
            val id = matchedPreset ?: (prev["id"] as? JsonPrimitive)?.contentOrNull ?: "custom"
            val name = (prev["name"] as? JsonPrimitive)?.contentOrNull ?: if (matchedPreset != null) matchedPreset else "Custom"
            buildJsonObject {
                put("id", id)
                put("name", name)
                put("tokens", JsonObject(prevTokens))
                put("fontPair", s.fontPair)
                put("posterRadius", s.posterRadius)
                put("posterScale", s.posterScale.toDouble())
                put("cardTitleScale", s.cardTitleScale.toDouble())
            }
        },
        write = { profileId, value ->
            val host = hostProvider() ?: return@SectionAdapter false
            val obj = value as? JsonObject ?: return@SectionAdapter false
            val id = obj.str("id") ?: return@SectionAdapter false
            writePassObject(profileId, "theme", obj)
            val tokens = obj["tokens"] as? JsonObject
            val accentFromToken = tokens?.str("--color-accent")?.let { hex ->
                ProfileSyncRoster.hexToColorLong(hex, -1L).takeIf { it != -1L }
            }
            val accentFromPreset = BUILTIN_THEME_ACCENTS[id]
            val resolvedAccent = accentFromToken ?: accentFromPreset
            host.writeSettings(profileId) { prev ->
                prev.copy(
                    accent = resolvedAccent ?: prev.accent,
                    fontPair = obj.str("fontPair")?.takeIf { it.isNotBlank() } ?: prev.fontPair,
                    posterRadius = obj.int("posterRadius")?.coerceIn(0, 24) ?: prev.posterRadius,
                    posterScale = obj.float("posterScale")?.coerceIn(0.75f, 1.4f) ?: prev.posterScale,
                    cardTitleScale = obj.float("cardTitleScale")?.coerceIn(0.8f, 1.4f) ?: prev.cardTitleScale,
                )
            }
        },
    )

    // ---- 4. playerlayout (PC tv-panel/model-look.ts & mirror.ts TvDoc) ----

    private fun playerLayoutAdapter(): SectionAdapter = SectionAdapter(
        read = { profileId ->
            val host = hostProvider() ?: return@SectionAdapter null
            val s = host.readSettings(profileId) ?: return@SectionAdapter null
            val p = host.readPlayerPrefs(profileId) ?: PlayerPrefs()
            val base = readPassObject(profileId, "playerlayout").toMutableMap()

            base["subLookSize"] = JsonPrimitive(snap((p.subScale * 100f).roundToInt(), 60, 260, 10).toString())
            base["subLookTint"] = JsonPrimitive(nearestTintName(p.subColor))
            base["subLookOpacity"] = JsonPrimitive(snap((s.subOpacity * 100f).roundToInt(), 30, 100, 5).toString())
            SUB_EDGE_TO_WIRE[p.subBackground]?.let { base["subLookEdge"] = JsonPrimitive(it) }
            base["subLookEdgeTint"] = JsonPrimitive(nearestTintName(s.subOutlineColor))
            base["subLookOutline"] = JsonPrimitive((s.subOutlineSize * 2f).roundToInt().coerceIn(0, 24).toString())
            base["subLookBoxTint"] = JsonPrimitive(nearestTintName(s.subBoxColor))
            base["subLookBoxOpacity"] = JsonPrimitive(snap((s.subBoxOpacity * 100f).roundToInt(), 0, 100, 5).toString())
            base["subLookBottom"] = JsonPrimitive((p.subBottom * 100f).roundToInt().coerceIn(0, 30).toString())
            SUB_ALIGN_TO_WIRE[s.subAlignX]?.let { base["subLookAlign"] = JsonPrimitive(it) }
            base["subLookBold"] = JsonPrimitive(s.subBold)
            SUB_FONT_TO_WIRE[s.subFont]?.let { base["subLookFamily"] = JsonPrimitive(it) }

            JsonObject(base)
        },
        write = { profileId, value ->
            val host = hostProvider() ?: return@SectionAdapter false
            val obj = value as? JsonObject ?: return@SectionAdapter false
            if (obj.isEmpty()) return@SectionAdapter false
            writePassObject(profileId, "playerlayout", obj)

            host.writePlayerPrefs(profileId) { prev ->
                prev.copy(
                    subScale = obj.str("subLookSize")?.toIntOrNull()?.let { (it.coerceIn(60, 260) / 100f) } ?: prev.subScale,
                    subColor = tintToArgb(obj.str("subLookTint")) ?: prev.subColor,
                    subBackground = SUB_EDGE_FROM_WIRE[obj.str("subLookEdge")] ?: prev.subBackground,
                    subBottom = obj.str("subLookBottom")?.toIntOrNull()?.let { (it.coerceIn(0, 30) / 100f) } ?: prev.subBottom,
                )
            }

            host.writeSettings(profileId) { prev ->
                prev.copy(
                    subOpacity = obj.str("subLookOpacity")?.toIntOrNull()?.let { (it.coerceIn(30, 100) / 100f) } ?: prev.subOpacity,
                    subOutlineColor = tintToArgb(obj.str("subLookEdgeTint")) ?: prev.subOutlineColor,
                    subOutlineSize = obj.str("subLookOutline")?.toIntOrNull()?.let { (it.coerceIn(0, 24) / 2f).coerceIn(0f, 10f) } ?: prev.subOutlineSize,
                    subBoxColor = tintToArgb(obj.str("subLookBoxTint")) ?: prev.subBoxColor,
                    subBoxOpacity = obj.str("subLookBoxOpacity")?.toIntOrNull()?.let { (it.coerceIn(0, 100) / 100f) } ?: prev.subBoxOpacity,
                    subAlignX = SUB_ALIGN_FROM_WIRE[obj.str("subLookAlign")] ?: prev.subAlignX,
                    subBold = obj.bool("subLookBold") ?: prev.subBold,
                    subFont = SUB_FONT_FROM_WIRE[obj.str("subLookFamily")] ?: prev.subFont,
                )
            }
        },
    )

    // ---- 5. lists (PC src/lib/custom-lists.ts CustomList[] ↔ Android Shelves.lists) ----

    private fun listsAdapter(): SectionAdapter = SectionAdapter(
        read = { profileId ->
            val lists = hostProvider()?.readLists(profileId) ?: return@SectionAdapter null
            if (lists.isEmpty()) return@SectionAdapter null
            buildJsonArray {
                lists.take(24).forEachIndexed { index, list ->
                    add(
                        buildJsonObject {
                            put("id", list.id)
                            put("name", list.name)
                            if (list.description.isNotEmpty()) put("description", list.description)
                            put("createdAt", list.updatedAt)
                            put("updatedAt", list.updatedAt)
                            put("order", index)
                            put(
                                "items",
                                buildJsonArray {
                                    list.items.take(100).forEach { meta ->
                                        add(
                                            buildJsonObject {
                                                put("id", meta.id)
                                                put("type", if (meta.type == "series") "series" else "movie")
                                                put("name", meta.name)
                                                meta.poster?.let { put("poster", it) }
                                                put("addedAt", list.updatedAt)
                                            },
                                        )
                                    }
                                },
                            )
                        },
                    )
                }
            }
        },
        write = { profileId, value ->
            val host = hostProvider() ?: return@SectionAdapter false
            val array = when (value) {
                is JsonArray -> value
                is JsonObject -> value["lists"] as? JsonArray
                else -> null
            } ?: return@SectionAdapter false
            val parsed = array.mapNotNull { entry ->
                val obj = entry as? JsonObject ?: return@mapNotNull null
                val id = obj.str("id")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val name = obj.str("name")?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val description = obj.str("description").orEmpty().take(240)
                val updatedAt = obj.long("updatedAt") ?: obj.long("createdAt") ?: 0L
                val items = (obj["items"] as? JsonArray).orEmpty().mapNotNull { rawItem ->
                    val item = rawItem as? JsonObject ?: return@mapNotNull null
                    val itemId = item.str("id")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    val itemType = item.str("type")?.takeIf { it == "movie" || it == "series" } ?: "movie"
                    val itemName = item.str("name").orEmpty()
                    val poster = item.str("poster")
                    Meta(id = itemId, type = itemType, name = itemName, poster = poster)
                }.take(100)
                UserList(
                    id = id,
                    name = name.take(60),
                    items = items,
                    description = description,
                    updatedAt = updatedAt,
                )
            }.take(24)
            host.writeLists(profileId, parsed)
        },
    )

    // ---- 6. home (PC Settings.homeRows) ----

    private fun homeAdapter(): SectionAdapter = SectionAdapter(
        read = { profileId ->
            val s = hostProvider()?.readSettings(profileId) ?: return@SectionAdapter null
            val base = readPassObject(profileId, "home").toMutableMap()
            val hidden = (base["hidden"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.toMutableSet()
                ?: mutableSetOf()
            if (s.newEpisodesRow) hidden.remove("new-episodes") else hidden.add("new-episodes")
            val numerals = (base["numerals"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.toMutableList()
                ?: mutableListOf()
            if (s.showTop10 && numerals.isEmpty()) numerals += "trending-movies"
            else if (!s.showTop10) numerals.clear()
            val pinnedGroupIds = s.libraryGroups.filter { it.pinnedToHome }.map { it.id }

            base.putIfAbsent("order", JsonArray(emptyList()))
            base["hidden"] = buildJsonArray { hidden.forEach { add(JsonPrimitive(it)) } }
            base.putIfAbsent("renamed", JsonObject(emptyMap()))
            base["numerals"] = buildJsonArray { numerals.forEach { add(JsonPrimitive(it)) } }
            base.putIfAbsent("heroSource", JsonNull)
            base.putIfAbsent("customSources", JsonArray(emptyList()))
            if (pinnedGroupIds.isNotEmpty()) {
                base["listRows"] = buildJsonArray { pinnedGroupIds.forEach { add(JsonPrimitive(it)) } }
            }
            JsonObject(base)
        },
        write = { profileId, value ->
            val host = hostProvider() ?: return@SectionAdapter false
            val obj = value as? JsonObject ?: return@SectionAdapter false
            writePassObject(profileId, "home", obj)
            val hidden = obj.strList("hidden")
            val numerals = obj.strList("numerals")
            val listRows = obj.strList("listRows")?.toSet()
            host.writeSettings(profileId) { prev ->
                val updatedGroups = if (listRows != null && prev.libraryGroups.isNotEmpty()) {
                    prev.libraryGroups.map { g -> g.copy(pinnedToHome = g.id in listRows) }
                } else {
                    prev.libraryGroups
                }
                prev.copy(
                    newEpisodesRow = if (hidden != null) "new-episodes" !in hidden else prev.newEpisodesRow,
                    showTop10 = if (numerals != null) numerals.isNotEmpty() else prev.showTop10,
                    libraryGroups = updatedGroups,
                )
            }
        },
    )

    // ---- 7. anime (PC Settings.animeRows) ----

    private fun animeAdapter(): SectionAdapter = SectionAdapter(
        read = { profileId ->
            val s = hostProvider()?.readSettings(profileId) ?: return@SectionAdapter null
            val base = readPassObject(profileId, "anime").toMutableMap()
            val hidden = (base["hidden"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.toMutableSet()
                ?: mutableSetOf()
            if (s.simklHomeRails) hidden.remove("simkl-home") else hidden.add("simkl-home")
            if (s.simklUpNextRail) hidden.remove("simkl-up-next") else hidden.add("simkl-up-next")
            if (s.simklTrendingRail) hidden.remove("simkl-trending") else hidden.add("simkl-trending")
            base.putIfAbsent("order", JsonArray(emptyList()))
            base["hidden"] = buildJsonArray { hidden.forEach { add(JsonPrimitive(it)) } }
            base.putIfAbsent("renamed", JsonObject(emptyMap()))
            JsonObject(base)
        },
        write = { profileId, value ->
            val host = hostProvider() ?: return@SectionAdapter false
            val obj = value as? JsonObject ?: return@SectionAdapter false
            writePassObject(profileId, "anime", obj)
            val hidden = obj.strList("hidden") ?: return@SectionAdapter true
            host.writeSettings(profileId) { prev ->
                prev.copy(
                    simklHomeRails = "simkl-home" !in hidden,
                    simklUpNextRail = "simkl-up-next" !in hidden,
                    simklTrendingRail = "simkl-trending" !in hidden,
                )
            }
        },
    )

    // ---- 8. nav (PC Settings.navCustomization) ----

    /** The PC tab ids Android's Settings > Sections hides on PC too, besides Anime, Manga and eBooks. */
    private val NAV_SWITCHES = listOf("plugins", "live", "calendar", "collections", "downloads")

    private fun navAdapter(): SectionAdapter = SectionAdapter(
        read = { profileId ->
            val s = hostProvider()?.readSettings(profileId) ?: return@SectionAdapter null
            val base = readPassObject(profileId, "nav").toMutableMap()
            val hidden = (base["hidden"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.toMutableSet()
                ?: mutableSetOf()
            if (s.hideAnime) hidden.add("anime") else hidden.remove("anime")
            if (!s.mangaEnabled) hidden.add("manga") else hidden.remove("manga")
            if (!s.ebooksEnabled) hidden.add("ebook") else hidden.remove("ebook")
            NAV_SWITCHES.forEach { id -> if (id in s.navHidden) hidden.add(id) else hidden.remove(id) }
            base.putIfAbsent("order", JsonArray(emptyList()))
            base["hidden"] = buildJsonArray { hidden.forEach { add(JsonPrimitive(it)) } }
            base.putIfAbsent("renamed", JsonObject(emptyMap()))
            if (s.libraryHiddenTabs.isNotEmpty()) {
                base["libraryHiddenTabs"] = buildJsonArray { s.libraryHiddenTabs.forEach { add(JsonPrimitive(it)) } }
            }
            JsonObject(base)
        },
        write = { profileId, value ->
            val host = hostProvider() ?: return@SectionAdapter false
            val obj = value as? JsonObject ?: return@SectionAdapter false
            writePassObject(profileId, "nav", obj)
            val hidden = obj.strList("hidden")
            val libHidden = obj.strList("libraryHiddenTabs")?.toSet()
            host.writeSettings(profileId) { prev ->
                prev.copy(
                    hideAnime = if (hidden != null) "anime" in hidden else prev.hideAnime,
                    mangaGroup = if (hidden == null) prev.mangaGroup else prev.mangaGroup.copy(
                        mangaEnabled = "manga" !in hidden,
                        ebooksEnabled = "ebook" !in hidden,
                        // The others are hidden on this device only.
                        navHidden = prev.mangaGroup.navHidden.filter { it !in NAV_SWITCHES } + NAV_SWITCHES.filter { it in hidden },
                    ),
                    libraryHiddenTabs = libHidden ?: prev.libraryHiddenTabs,
                )
            }
        },
    )

    // ---- 9. detail (PC src/lib/detail-customization.ts) ----

    private fun detailAdapter(): SectionAdapter = SectionAdapter(
        read = { profileId ->
            val s = hostProvider()?.readSettings(profileId) ?: return@SectionAdapter null
            val base = readPassObject(profileId, "detail").toMutableMap()
            val hidden = (base["hidden"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.toMutableSet()
                ?: mutableSetOf()
            if (s.showTraktComments) hidden.remove("trakt-comments") else hidden.add("trakt-comments")
            if (s.showLetterboxdDetail) hidden.remove("letterboxd") else hidden.add("letterboxd")
            if (s.showAnilistComments) hidden.remove("anilist-comments") else hidden.add("anilist-comments")
            if (s.tvdbSeasonExplorer) hidden.remove("season-explorer") else hidden.add("season-explorer")
            base.putIfAbsent("order", JsonArray(emptyList()))
            base["hidden"] = buildJsonArray { hidden.forEach { add(JsonPrimitive(it)) } }
            base["episodeLayout"] = JsonPrimitive(s.episodeLayout)
            base["episodeCardSize"] = JsonPrimitive(s.episodeCardSize)
            base["episodesNewestFirst"] = JsonPrimitive(s.episodesNewestFirst)
            base["fullDescriptions"] = JsonPrimitive(s.fullDescriptions)
            JsonObject(base)
        },
        write = { profileId, value ->
            val host = hostProvider() ?: return@SectionAdapter false
            val obj = value as? JsonObject ?: return@SectionAdapter false
            writePassObject(profileId, "detail", obj)
            val hidden = obj.strList("hidden")
            host.writeSettings(profileId) { prev ->
                prev.copy(
                    showTraktComments = if (hidden != null) "trakt-comments" !in hidden else prev.showTraktComments,
                    showLetterboxdDetail = if (hidden != null) "letterboxd" !in hidden else prev.showLetterboxdDetail,
                    showAnilistComments = if (hidden != null) "anilist-comments" !in hidden else prev.showAnilistComments,
                    tvdbSeasonExplorer = if (hidden != null) "season-explorer" !in hidden else prev.tvdbSeasonExplorer,
                    episodeLayout = obj.str("episodeLayout")?.takeIf { it in setOf("list", "strip", "grid") } ?: prev.episodeLayout,
                    episodeCardSize = obj.int("episodeCardSize")?.coerceIn(0, 2) ?: prev.episodeCardSize,
                    episodesNewestFirst = obj.bool("episodesNewestFirst") ?: prev.episodesNewestFirst,
                    fullDescriptions = obj.bool("fullDescriptions") ?: prev.fullDescriptions,
                )
            }
        },
    )

    // ---- 10. pinned (PC src/lib/pinned-catalogs.ts) ----

    private fun pinnedAdapter(): SectionAdapter = SectionAdapter(
        read = { profileId ->
            val s = hostProvider()?.readSettings(profileId) ?: return@SectionAdapter null
            val existing = (readPassElement(profileId, "pinned") as? JsonArray).orEmpty()
            val groupEntries = s.libraryGroups.filter { it.pinnedToHome }.map { g ->
                buildJsonObject {
                    put("id", "group:${g.id}")
                    put("source", "catalog")
                    put("name", g.name)
                    put("params", buildJsonObject { put("groupId", g.id) })
                    put("sections", buildJsonArray { add(JsonPrimitive("home")) })
                }
            }
            val nonGroup = existing.filter { el ->
                val id = (el as? JsonObject)?.str("id").orEmpty()
                !id.startsWith("group:")
            }
            val combined = (nonGroup + groupEntries).take(12)
            if (combined.isEmpty()) null else JsonArray(combined)
        },
        write = { profileId, value ->
            val host = hostProvider() ?: return@SectionAdapter false
            val arr = value as? JsonArray ?: return@SectionAdapter false
            writePassElement(profileId, "pinned", arr)
            val pinnedGroupIds = arr.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val id = obj.str("id").orEmpty()
                if (id.startsWith("group:")) id.removePrefix("group:") else null
            }.toSet()
            host.writeSettings(profileId) { prev ->
                if (prev.libraryGroups.isEmpty()) prev
                else prev.copy(libraryGroups = prev.libraryGroups.map { g -> g.copy(pinnedToHome = g.id in pinnedGroupIds) })
            }
        },
    )

    // ---- 11. collrows (PC src/lib/page-collection-rows.ts) ----

    private fun collRowsAdapter(): SectionAdapter = SectionAdapter(
        read = { profileId ->
            val s = hostProvider()?.readSettings(profileId) ?: return@SectionAdapter null
            val prev = readPassObject(profileId, "collrows").toMutableMap()
            val homePinned = s.libraryGroups.filter { it.pinnedToHome }.map { it.id }.take(6)
            if (homePinned.isNotEmpty() || prev.isNotEmpty()) {
                if (homePinned.isNotEmpty()) {
                    prev["home"] = buildJsonArray { homePinned.forEach { add(JsonPrimitive(it)) } }
                }
                prev.putIfAbsent("home", JsonArray(emptyList()))
                prev.putIfAbsent("movies", JsonArray(emptyList()))
                prev.putIfAbsent("shows", JsonArray(emptyList()))
                prev.putIfAbsent("anime", JsonArray(emptyList()))
                JsonObject(prev)
            } else {
                null
            }
        },
        write = { profileId, value ->
            val host = hostProvider() ?: return@SectionAdapter false
            val obj = value as? JsonObject ?: return@SectionAdapter false
            writePassObject(profileId, "collrows", obj)
            val homeIds = obj.strList("home")?.toSet() ?: return@SectionAdapter true
            host.writeSettings(profileId) { prev ->
                if (prev.libraryGroups.isEmpty()) prev
                else prev.copy(libraryGroups = prev.libraryGroups.map { g -> g.copy(pinnedToHome = g.id in homeIds) })
            }
        },
    )

    // ---- 12. catalogs (catalog discovery language/region/unreleased prefs) ----

    private fun catalogsAdapter(): SectionAdapter = SectionAdapter(
        read = { profileId ->
            val s = hostProvider()?.readSettings(profileId) ?: return@SectionAdapter null
            val base = readPassObject(profileId, "catalogs").toMutableMap()
            base["homeLanguages"] = buildJsonArray { s.homeLanguages.forEach { add(JsonPrimitive(it)) } }
            base["favourRegion"] = JsonPrimitive(s.favourRegion)
            if (s.region.isNotEmpty()) base["region"] = JsonPrimitive(s.region) else base.remove("region")
            base["hideUnreleased"] = JsonPrimitive(s.hideUnreleased)
            JsonObject(base)
        },
        write = { profileId, value ->
            val host = hostProvider() ?: return@SectionAdapter false
            val obj = value as? JsonObject ?: return@SectionAdapter false
            writePassObject(profileId, "catalogs", obj)
            host.writeSettings(profileId) { prev ->
                prev.copy(
                    homeLanguages = obj.strList("homeLanguages") ?: prev.homeLanguages,
                    favourRegion = obj.bool("favourRegion") ?: prev.favourRegion,
                    region = obj.str("region") ?: prev.region,
                    hideUnreleased = obj.bool("hideUnreleased") ?: prev.hideUnreleased,
                )
            }
        },
    )

    // ---- 13-15. page.movies, page.shows, page.discover (PC src/lib/page-rows.ts) ----

    private fun pageRowsAdapter(section: String): SectionAdapter = SectionAdapter(
        read = { profileId ->
            val held = readPassObject(profileId, section)
            if (held.isEmpty()) null else JsonObject(held)
        },
        write = { profileId, value ->
            val obj = value as? JsonObject ?: return@SectionAdapter false
            writePassObject(profileId, section, obj)
            true
        },
    )

    /** Reads a synced `PageRowCustomization` (`order`, `hidden`, `renamed`) for a page section. */
    fun readPageRows(profileId: String, section: String): JsonObject? {
        val held = readPassObject(profileId, section)
        return if (held.isEmpty()) null else JsonObject(held)
    }

    // ---- JSON helpers ----

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.bool(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull

    private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull

    private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull

    private fun JsonObject.float(key: String): Float? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.toFloatOrNull()

    private fun JsonObject.strList(key: String): List<String>? {
        val arr = this[key] as? JsonArray ?: return null
        return arr.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
    }
}
