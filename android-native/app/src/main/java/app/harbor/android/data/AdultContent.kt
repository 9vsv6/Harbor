package app.harbor.android.data

import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.text.Normalizer

/**
 * One switch for adult content everywhere (PC lib/addons-store/adult-filter.ts): addons, plugins and
 * manga sources marked adult are neither listed nor asked while it is hidden.
 */
object AdultContent {
    const val HIDE = "hide"
    const val SHOW = "show"
    /** Saved before the switch existed: what is installed keeps working, and stores still leave adult addons out. */
    const val BEFORE = "before"

    @Volatile var choice: String = HIDE

    /** Adult addons, plugins and sources don't run. */
    val hidden: Boolean get() = choice == HIDE
    /** The addon store may list adult addons. */
    val listed: Boolean get() = choice == SHOW && KidsFilter.activeKid == null

    private val category = Regex("^(?:adult|adult[-_ ]content|nsfw|xxx|hentai|erotica|18\\+)$", RegexOption.IGNORE_CASE)
    private val joined = Regex("porn|xhamster|xnxx|xvideos|redtube|spankbang|brazzers|bangbros|realitykings|playboy|penthouse|rule34|hentai|doujin|ecchi|futanari|milf|femdom|bdsm|softcore|chaturbate|stripchat|bongacams|livejasmin|camgirl|onlyfans|fansly|manyvids|blowjob|cumshot|creampie|striptease|javhd|gangbang|threesome")
    private val words = Regex("(?:^| )(?:xxx|nsfw|sex|sexy|sexual|erotic|erotica|nude|nudes|nudity|naked|topless|jav|milf|lewd|smut|escorts?|whores?)(?:$| )")

    fun category(value: String?): Boolean = value != null && category.matches(value.trim())

    fun text(vararg fields: String?): Boolean = fields.filterNotNull().any { field ->
        val plain = Normalizer.normalize(field, Normalizer.Form.NFKD).lowercase().replace(Regex("\\p{M}+"), "")
        joined.containsMatchIn(plain.replace(Regex("[^a-z0-9]+"), "")) || words.containsMatchIn(plain.replace(Regex("[^a-z0-9]+"), " "))
    }

    // Asked for every addon of every request; an addon's manifest rarely changes.
    private val known = java.util.Collections.synchronizedMap(java.util.WeakHashMap<Manifest, Boolean>())

    fun addon(manifest: Manifest): Boolean = known.getOrPut(manifest) {
        manifest.behaviorHints?.get("adult")?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() } == "true" ||
            (manifest.types.isNotEmpty() && manifest.types.all(::category)) ||
            text(manifest.id, manifest.name) || manifest.id.split('.').any(::category) || category(manifest.name)
    }

    fun catalog(def: CatalogDef): Boolean = category(def.type) || category(def.id) || category(def.name)

    fun blocks(manifest: Manifest): Boolean = hidden && addon(manifest)
}
