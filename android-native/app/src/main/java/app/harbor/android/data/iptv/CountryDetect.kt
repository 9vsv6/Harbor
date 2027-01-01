// Mirrors PC src/lib/iptv/country-detect.ts.
package app.harbor.android.data.iptv

import java.util.Locale

internal object CountryDetect {
    private val NAME: Map<String, String> = mapOf(
        "US" to "United States",
        "GB" to "United Kingdom",
        "CA" to "Canada",
        "AU" to "Australia",
        "IE" to "Ireland",
        "NZ" to "New Zealand",
        "FR" to "France",
        "DE" to "Germany",
        "ES" to "Spain",
        "IT" to "Italy",
        "PT" to "Portugal",
        "NL" to "Netherlands",
        "BE" to "Belgium",
        "CH" to "Switzerland",
        "AT" to "Austria",
        "SE" to "Sweden",
        "NO" to "Norway",
        "DK" to "Denmark",
        "FI" to "Finland",
        "PL" to "Poland",
        "CZ" to "Czechia",
        "SK" to "Slovakia",
        "HU" to "Hungary",
        "RO" to "Romania",
        "BG" to "Bulgaria",
        "GR" to "Greece",
        "TR" to "Turkey",
        "RU" to "Russia",
        "UA" to "Ukraine",
        "RS" to "Serbia",
        "HR" to "Croatia",
        "BR" to "Brazil",
        "MX" to "Mexico",
        "AR" to "Argentina",
        "CO" to "Colombia",
        "CL" to "Chile",
        "PE" to "Peru",
        "VE" to "Venezuela",
        "IN" to "India",
        "PK" to "Pakistan",
        "BD" to "Bangladesh",
        "PH" to "Philippines",
        "ID" to "Indonesia",
        "MY" to "Malaysia",
        "TH" to "Thailand",
        "VN" to "Vietnam",
        "CN" to "China",
        "JP" to "Japan",
        "KR" to "South Korea",
        "SA" to "Saudi Arabia",
        "AE" to "UAE",
        "EG" to "Egypt",
        "MA" to "Morocco",
        "IL" to "Israel",
        "ZA" to "South Africa",
        "NG" to "Nigeria",
        "DZ" to "Algeria",
        "LATINO" to "Latino",
        "EXYU" to "Ex-Yugoslavia",
        "ARABIC" to "Arabic",
        "NORDIC" to "Nordic",
        "AFRICA" to "Africa",
    )

    private val SHORT: Map<String, String> = mapOf(
        "GB" to "UK",
        "LATINO" to "LAT",
        "EXYU" to "YU",
        "ARABIC" to "ARB",
        "NORDIC" to "NOR",
        "AFRICA" to "AFR",
    )

    private val ALIAS: Map<String, String> = mapOf(
        "US" to "US",
        "USA" to "US",
        "UNITEDSTATES" to "US",
        "AMERICA" to "US",
        "AMERICAN" to "US",
        "UK" to "GB",
        "GB" to "GB",
        "UNITEDKINGDOM" to "GB",
        "ENGLAND" to "GB",
        "BRITAIN" to "GB",
        "BRITISH" to "GB",
        "CA" to "CA",
        "CAN" to "CA",
        "CANADA" to "CA",
        "CANADIAN" to "CA",
        "AU" to "AU",
        "AUS" to "AU",
        "AUSTRALIA" to "AU",
        "IE" to "IE",
        "IRELAND" to "IE",
        "IRISH" to "IE",
        "NZ" to "NZ",
        "NEWZEALAND" to "NZ",
        "FR" to "FR",
        "FRA" to "FR",
        "FRANCE" to "FR",
        "FRENCH" to "FR",
        "DE" to "DE",
        "GER" to "DE",
        "DEU" to "DE",
        "GERMANY" to "DE",
        "GERMAN" to "DE",
        "DEUTSCHLAND" to "DE",
        "ES" to "ES",
        "ESP" to "ES",
        "SPAIN" to "ES",
        "SPANISH" to "ES",
        "ESPANA" to "ES",
        "IT" to "IT",
        "ITA" to "IT",
        "ITALY" to "IT",
        "ITALIAN" to "IT",
        "ITALIA" to "IT",
        "PT" to "PT",
        "POR" to "PT",
        "PORTUGAL" to "PT",
        "PORTUGUESE" to "PT",
        "NL" to "NL",
        "NED" to "NL",
        "NETHERLANDS" to "NL",
        "DUTCH" to "NL",
        "HOLLAND" to "NL",
        "BE" to "BE",
        "BELGIUM" to "BE",
        "BELGIE" to "BE",
        "BELGIQUE" to "BE",
        "CH" to "CH",
        "SWISS" to "CH",
        "SWITZERLAND" to "CH",
        "AT" to "AT",
        "AUSTRIA" to "AT",
        "OSTERREICH" to "AT",
        "SE" to "SE",
        "SWE" to "SE",
        "SWEDEN" to "SE",
        "SWEDISH" to "SE",
        "NO" to "NO",
        "NOR" to "NO",
        "NORWAY" to "NO",
        "NORWEGIAN" to "NO",
        "DK" to "DK",
        "DEN" to "DK",
        "DENMARK" to "DK",
        "DANISH" to "DK",
        "FI" to "FI",
        "FIN" to "FI",
        "FINLAND" to "FI",
        "PL" to "PL",
        "POL" to "PL",
        "POLAND" to "PL",
        "POLISH" to "PL",
        "POLSKA" to "PL",
        "CZ" to "CZ",
        "CZECH" to "CZ",
        "CESKO" to "CZ",
        "SK" to "SK",
        "SLOVAKIA" to "SK",
        "HU" to "HU",
        "HUN" to "HU",
        "HUNGARY" to "HU",
        "RO" to "RO",
        "ROM" to "RO",
        "ROMANIA" to "RO",
        "ROMANIAN" to "RO",
        "BG" to "BG",
        "BULGARIA" to "BG",
        "GR" to "GR",
        "GRE" to "GR",
        "GREECE" to "GR",
        "GREEK" to "GR",
        "HELLAS" to "GR",
        "TR" to "TR",
        "TUR" to "TR",
        "TURKEY" to "TR",
        "TURKISH" to "TR",
        "TURKIYE" to "TR",
        "RU" to "RU",
        "RUS" to "RU",
        "RUSSIA" to "RU",
        "RUSSIAN" to "RU",
        "UA" to "UA",
        "UKR" to "UA",
        "UKRAINE" to "UA",
        "RS" to "RS",
        "SERBIA" to "RS",
        "SRBIJA" to "RS",
        "HR" to "HR",
        "CROATIA" to "HR",
        "HRVATSKA" to "HR",
        "BR" to "BR",
        "BRA" to "BR",
        "BRAZIL" to "BR",
        "BRASIL" to "BR",
        "BRAZILIAN" to "BR",
        "MX" to "MX",
        "MEX" to "MX",
        "MEXICO" to "MX",
        "MEXICAN" to "MX",
        "ARG" to "AR",
        "ARGENTINA" to "AR",
        "CO" to "CO",
        "COL" to "CO",
        "COLOMBIA" to "CO",
        "CL" to "CL",
        "CHILE" to "CL",
        "PE" to "PE",
        "PERU" to "PE",
        "VE" to "VE",
        "VENEZUELA" to "VE",
        "IN" to "IN",
        "IND" to "IN",
        "INDIA" to "IN",
        "INDIAN" to "IN",
        "HINDI" to "IN",
        "PK" to "PK",
        "PAK" to "PK",
        "PAKISTAN" to "PK",
        "BD" to "BD",
        "BANGLADESH" to "BD",
        "BANGLA" to "BD",
        "PH" to "PH",
        "PHIL" to "PH",
        "PHILIPPINES" to "PH",
        "FILIPINO" to "PH",
        "ID" to "ID",
        "INDONESIA" to "ID",
        "MY" to "MY",
        "MALAYSIA" to "MY",
        "TH" to "TH",
        "THAILAND" to "TH",
        "VN" to "VN",
        "VIETNAM" to "VN",
        "CN" to "CN",
        "CHINA" to "CN",
        "CHINESE" to "CN",
        "JP" to "JP",
        "JAPAN" to "JP",
        "JAPANESE" to "JP",
        "KR" to "KR",
        "KOREA" to "KR",
        "KOREAN" to "KR",
        "SOUTHKOREA" to "KR",
        "SA" to "SA",
        "KSA" to "SA",
        "SAUDI" to "SA",
        "SAUDIARABIA" to "SA",
        "AE" to "AE",
        "UAE" to "AE",
        "EMIRATES" to "AE",
        "DUBAI" to "AE",
        "EG" to "EG",
        "EGYPT" to "EG",
        "DZ" to "DZ",
        "ALGERIA" to "DZ",
        "ALGERIE" to "DZ",
        "ALGERIAN" to "DZ",
        "MA" to "MA",
        "MOROCCO" to "MA",
        "MAROC" to "MA",
        "IL" to "IL",
        "ISRAEL" to "IL",
        "ZA" to "ZA",
        "SOUTHAFRICA" to "ZA",
        "NG" to "NG",
        "NIGERIA" to "NG",
        "LATINO" to "LATINO",
        "LATIN" to "LATINO",
        "LATAM" to "LATINO",
        "EXYU" to "EXYU",
        "YU" to "EXYU",
        "YUGO" to "EXYU",
        "YUGOSLAVIA" to "EXYU",
        "BALKAN" to "EXYU",
        "BALKANS" to "EXYU",
        "AR" to "ARABIC",
        "ARABIC" to "ARABIC",
        "ARAB" to "ARABIC",
        "ARABIA" to "ARABIC",
        "NORDIC" to "NORDIC",
        "SCANDINAVIA" to "NORDIC",
        "SCANDINAVIAN" to "NORDIC",
        "AFRICA" to "AFRICA",
        "AFRICAN" to "AFRICA",
    )

    private val SEP = Regex("[|/:►▶▷»>\\[\\]\\{\\}()]+")
    private val NON_ALNUM = Regex("[^A-Z0-9]")
    private val ISO_2 = Regex("^[A-Z]{2}$")
    private val STRIP_REST_PREFIX = Regex("^[\\s|/:►▶▷»>\\-–—]+")
    private val SPACES = Regex("\\s+")
    private val TVG_SEP = Regex("[;,\\s]")
    private val FIRST_WORD_REST = Regex("^(\\S+)\\s+(.+)$")

    private fun lookup(raw: String): String? {
        val k = raw.uppercase(Locale.ROOT).replace(NON_ALNUM, "")
        if (k.isEmpty()) return null
        return ALIAS[k]
    }

    /** The code Harbor uses for a country written as [raw]: "UK" is GB. */
    fun codeOf(raw: String): String? = lookup(raw)

    private fun flagToCode(s: String): String? {
        val letters = StringBuilder(2)
        var i = 0
        var seen = 0
        while (i < s.length && seen < 4) {
            val cp = s.codePointAt(i)
            i += Character.charCount(cp)
            seen += 1
            if (cp in 0x1F1E6..0x1F1FF && letters.length < 2) {
                letters.append(('A'.code + (cp - 0x1F1E6)).toChar())
            }
        }
        return if (letters.length == 2) ALIAS[letters.toString()] else null
    }

    private fun mk(code: String): Country = Country(
        code = code,
        name = NAME[code] ?: code,
        short = SHORT[code] ?: code,
    )

    fun flagUrl(code: String): String? =
        if (ISO_2.matches(code)) "https://flagcdn.com/w40/${code.lowercase(Locale.ROOT)}.png" else null

    fun countryOfGroup(group: String?): Country? {
        if (group.isNullOrEmpty()) return null
        flagToCode(group)?.let { return mk(it) }
        val segs = group.split(SEP).map { it.trim() }.filter { it.isNotEmpty() }
        val cands = ArrayList<String>(3)
        if (segs.isNotEmpty()) {
            cands.add(segs[0])
            segs[0].split(SPACES).firstOrNull()?.let { cands.add(it) }
        }
        group.trim().split(SPACES).firstOrNull()?.let { cands.add(it) }
        for (c in cands) {
            lookup(c)?.let { return mk(it) }
        }
        return null
    }

    fun countryOf(channel: IptvChannel): Country? {
        return countryOfGroup(channel.group) ?: countryOfTvg(channel)
    }

    private fun countryOfTvg(channel: IptvChannel): Country? {
        val tvg = channel.attrs["tvg-country"]
        if (!tvg.isNullOrEmpty()) {
            val first = tvg.split(TVG_SEP).firstOrNull().orEmpty()
            lookup(first)?.let { return mk(it) }
        }
        return null
    }

    fun stripCountryPrefix(group: String): String {
        val match = SEP.find(group)
        if (match != null) {
            val head = group.substring(0, match.range.first)
            if (lookup(head) != null || flagToCode(head) != null) {
                val rest = group.substring(match.range.last + 1).replace(STRIP_REST_PREFIX, "").trim()
                return rest.ifEmpty { group.trim() }
            }
        }
        val m = FIRST_WORD_REST.matchEntire(group.trim())
        if (m != null && lookup(m.groupValues[1]) != null) {
            return m.groupValues[2].trim()
        }
        return group.trim()
    }

    fun byCountry(channels: List<IptvChannel>): Pair<Map<String, List<IptvChannel>>, List<CountryCount>> {
        val groupCache = HashMap<String, Country?>()
        val channelsByCountry = LinkedHashMap<String, MutableList<IptvChannel>>()
        val meta = HashMap<String, Country>()
        for (ch in channels) {
            val gk = ch.group ?: ""
            var c = if (groupCache.containsKey(gk)) groupCache[gk] else {
                countryOfGroup(ch.group).also { groupCache[gk] = it }
            }
            if (c == null) c = countryOfTvg(ch)
            if (c == null) continue
            meta[c.code] = c
            channelsByCountry.getOrPut(c.code) { mutableListOf() }.add(ch)
        }
        val countries = channelsByCountry.entries
            .map { (code, list) -> CountryCount(meta.getValue(code), list.size) }
            .sortedByDescending { it.count }
        return channelsByCountry to countries
    }
}
