package app.harbor.android.data.iptv

/** A channel with what's on it now and next. */
data class NowItem(val channel: IptvChannel, val now: NowNext) {
    /** What to look artwork up by (use-live-home.ts hydrationKey). */
    val artKey: String get() = now.current?.title?.trim()?.ifEmpty { null } ?: channel.name
}

data class ChannelRail(val key: String, val title: String, val group: String? = null, val flag: String? = null, val channels: List<IptvChannel>)

class LiveHomeContent(
    val spotlight: List<NowItem>, val guide: List<NowItem>, val rails: List<ChannelRail>, val categoryRails: List<ChannelRail>, val countries: List<CountryCount>,
)

/** Harbor PC's Live TV start page (live-home/use-live-home.ts), without its sports row. */
object LiveHome {
    private const val MIN_COUNTRY = 4
    private const val MAX_RAILS = 120
    private const val THEME_CAP = 60
    private const val PER_RAIL = 30
    private const val MAX_COUNTRIES = 6
    private val JUNK = Regex("""\b(xxx|adult|adults|porn|ppv|vip|sex|hardcore|nsfw)\b|18\s*\+|\+\s*18|^[\s#*\-=._|~>]+$""", RegexOption.IGNORE_CASE)

    private class Theme(val key: String, val title: String, pattern: String) { val re = Regex(pattern, RegexOption.IGNORE_CASE) }
    private val THEMES = listOf(
        Theme("sports", "Sports", """\b(sports?|espn|bein|sky\s?sport|nfl|nba|mlb|nhl|ufc|wwe|boxing|football|soccer|dazn|fubo|golf|tennis|nascar|motogp|formula)\b"""),
        Theme("news", "News", """\b(news|cnn|bbc|msnbc|cnbc|bloomberg|newsmax|gb\s?news|al\s?jazeera|sky\s?news|fox\s?news)\b"""),
        Theme("movies", "Movies", """\b(movies?|cinema|film|films|hbo|cinemax|starz|showtime|tcm|mgm|paramount)\b"""),
        Theme("kids", "Kids & Family", """\b(kids?|cartoon|disney|nick|nickelodeon|junior|baby|boomerang|cbeebies|pbs\s?kids)\b"""),
        Theme("entertainment", "Entertainment", """\b(entertain\w*|comedy|drama|lifestyle|reality|bravo|tlc|usa\s?network|tnt|fx|amc)\b"""),
        Theme("docs", "Documentary", """\b(document\w*|discovery|history|nat\s?geo|national\s?geographic|science|animal|smithsonian)\b"""),
        Theme("music", "Music", """\b(music|mtv|vevo|vh1|kerrang|stingray|trace|hits)\b"""),
    )

    fun isJunk(group: String) = JUNK.containsMatchIn(group)

    /** What only changes with the playlist: channels by group, theme and country. */
    class Index(
        val channels: List<IptvChannel>, val byId: Map<String, IptvChannel>, val byGroup: Map<String, List<IptvChannel>>,
        val themes: Map<String, List<IptvChannel>>, val topGroups: List<String>, val byCountry: Map<String, List<IptvChannel>>, val countries: List<CountryCount>,
    )

    fun index(lineup: LiveLineup): Index {
        val byGroup = LinkedHashMap<String, MutableList<IptvChannel>>()
        val themes = THEMES.associate { it.key to ArrayList<IptvChannel>() }
        // A group's name is read once per theme, not once per channel in it.
        val groupThemes = HashMap<String, BooleanArray>()
        for (ch in lineup.channels) {
            val g = ch.group ?: IptvLogic.UNCATEGORIZED
            byGroup.getOrPut(g) { ArrayList() }.add(ch)
            val hits = groupThemes.getOrPut(g) { BooleanArray(THEMES.size) { THEMES[it].re.containsMatchIn(g) } }
            THEMES.forEachIndexed { i, theme ->
                val list = themes.getValue(theme.key)
                if (list.size < THEME_CAP && (hits[i] || theme.re.containsMatchIn(ch.name))) list.add(ch)
            }
        }
        val topGroups = byGroup.entries.filter { (g, a) -> a.size >= 4 && !isJunk(g) }.sortedByDescending { it.value.size }.map { it.key }
        val (byCountry, countries) = IptvLogic.byCountry(lineup.channels)
        return Index(lineup.channels, lineup.byId, byGroup, themes, topGroups, byCountry, countries.filter { it.count >= MIN_COUNTRY })
    }

    private fun rail(group: String, channels: List<IptvChannel>, code: String? = null) = ChannelRail(
        if (code != null) "co:$code:$group" else "cat:$group", IptvLogic.stripCountryPrefix(group), group,
        code ?: IptvLogic.countryOfGroup(group)?.code, channels.take(PER_RAIL),
    )

    fun rails(index: Index, sourceId: String, favorites: List<IptvChannel>, recent: List<IptvChannel>, prefs: GroupPrefs, countries: List<String>): Pair<List<ChannelRail>, List<ChannelRail>> {
        val rails = ArrayList<ChannelRail>()
        val used = HashSet<String>()
        if (recent.isNotEmpty()) rails += ChannelRail("recent", "Continue watching", channels = recent)
        if (favorites.isNotEmpty()) rails += ChannelRail("fav", "Your favorites", channels = favorites)
        for (g in prefs.pinned) index.byGroup[g]?.let { if (used.add(g)) rails += rail(g, it) }

        val categories = ArrayList<ChannelRail>()
        val selected = countries.filter { it in index.byCountry }
        if (selected.isNotEmpty()) {
            for (code in selected.take(MAX_COUNTRIES)) {
                index.byCountry.getValue(code).groupBy { it.group ?: IptvLogic.UNCATEGORIZED }.entries
                    .filter { !isJunk(it.key) }.sortedByDescending { it.value.size }
                    .forEach { (g, list) -> if (categories.size < MAX_RAILS) categories += rail(g, list, code) }
            }
        } else {
            for (theme in THEMES) index.themes.getValue(theme.key).takeIf { it.size >= 3 }?.let { categories += ChannelRail("theme:${theme.key}", theme.title, channels = it.take(PER_RAIL)) }
            for (g in index.topGroups) if (categories.size < MAX_RAILS && g !in used) categories += rail(g, index.byGroup.getValue(g))
        }
        return rails to categories
    }

    fun build(
        index: Index, guide: LiveGuide, nowMs: Long, sourceId: String, favorites: List<IptvChannel>, stats: Map<String, ChannelStat>,
        prefs: GroupPrefs, countries: List<String>,
    ): LiveHomeContent {
        fun item(ch: IptvChannel) = NowItem(ch, guide.now(ch, nowMs))
        val mine = stats.values.filter { it.sourceId == sourceId }
        fun played(list: List<ChannelStat>) = list.take(20).map { s -> index.byId[s.id] ?: IptvChannel(s.id, null, s.name, s.logo, s.group, s.url) }
        val recent = played(mine.sortedByDescending { it.lastAt })
        val top = played(mine.sortedByDescending { it.count })

        val onNow = LinkedHashMap<String, NowItem>()
        fun offer(ch: IptvChannel) { if (ch.id !in onNow) item(ch).let { if (it.now.current != null) onNow[ch.id] = it } }
        (recent + favorites + top).forEach(::offer)
        for (ch in index.channels.take(600)) { if (onNow.size >= 16) break; offer(ch) }

        fun score(it: NowItem) = (if (it.now.current != null) 4 else 0) + (if (it.now.current?.iconUrl != null) 2 else 0) + (if (it.channel.logo != null) 1 else 0)
        val spotlight = (favorites + top + recent).distinctBy { it.id }.map(::item).sortedByDescending(::score).take(6)
            .ifEmpty { index.channels.take(6).map(::item) }
        val (rails, categories) = rails(index, sourceId, favorites, recent, prefs, countries)
        return LiveHomeContent(spotlight, onNow.values.toList(), rails, categories, index.countries)
    }
}
