package app.harbor.android.data.iptv

/**
 * Some playlists name a guide per country, a hundred of them, and reading them all would take hundreds of
 * megabytes. These are the ones worth reading.
 */
internal object GuidePicker {
    /** A country's code as the last part of the file's name, like "epg_ripper_IT1.xml.gz". */
    private val COUNTRY = Regex("(?:^|[_\\-.])([A-Za-z]{2})\\d{0,2}\\.xml(?:\\.gz)?$")

    fun countryOf(url: String): String? =
        COUNTRY.find(url.substringBefore('?').substringAfterLast('/'))?.let { CountryDetect.codeOf(it.groupValues[1]) }

    /** [chosen] countries first, then the user's own [region], then those with the most channels. */
    fun pick(guides: List<String>, channels: List<IptvChannel>, chosen: List<String>, region: String, limit: Int): List<String> {
        if (guides.size <= limit) return guides
        val byCountry = guides.groupBy { countryOf(it) }
        val counts = CountryDetect.byCountry(channels).second
        val order = (chosen + counts.map { it.country.code }.filter { it == region } + counts.map { it.country.code }).distinct()
        val picked = order.mapNotNull { byCountry[it] }
        // One guide for each country before a second for any.
        val ranked = picked.map { it.first() } + picked.flatMap { it.drop(1) }
        return ranked.ifEmpty { guides }.take(limit)
    }
}
