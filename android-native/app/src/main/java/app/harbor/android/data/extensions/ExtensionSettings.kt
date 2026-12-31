package app.harbor.android.data.extensions

import android.annotation.SuppressLint
import android.content.Context
import androidx.preference.EditTextPreference
import androidx.preference.ListPreference
import androidx.preference.MultiSelectListPreference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceGroup
import androidx.preference.PreferenceManager
import androidx.preference.TwoStatePreference
import eu.kanade.tachiyomi.source.ConfigurableSource
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** One line of an extension's own settings, whichever app the extension was made for. */
class ExtensionSetting(
    val key: String,
    val kind: Kind,
    val title: String,
    val summary: String = "",
    val checked: Boolean = false,
    /** What was typed, or the value of the one that's picked. */
    val text: String = "",
    val chosen: Set<String> = emptySet(),
    /** Each choice's value and its name. */
    val options: List<Pair<String, String>> = emptyList(),
    val hint: String = "",
    val secret: Boolean = false,
    val enabled: Boolean = true,
    /** Goes back to the extension's own value; null while it has that. */
    val reset: (() -> Unit)? = null,
    /** Takes a Boolean, a String or a Set of them, by [kind]. */
    val change: (Any) -> Unit = {},
) {
    enum class Kind { Header, Info, Toggle, Choice, Choices, Text, Action }
}

/**
 * A Mihon source's settings. The extension fills in Android's own preference screen, which keeps each value
 * where the extension reads it; Harbor draws that screen's rows itself. Main thread only.
 */
class MihonSettings(context: Context, source: ConfigurableSource) {
    @SuppressLint("RestrictedApi")
    private val screen = PreferenceManager(context).run {
        sharedPreferencesName = "source_${source.id}"
        createPreferenceScreen(context).also {
            setPreferences(it)
            source.setupPreferenceScreen(it)
        }
    }

    /** The rows as they are now: changing one may change what another says. */
    fun rows(): List<ExtensionSetting> = rowsOf(screen, "")

    private fun rowsOf(group: PreferenceGroup, path: String): List<ExtensionSetting> = (0 until group.preferenceCount).flatMap { i ->
        val p = group.getPreference(i)
        val key = p.key ?: "$path$i"
        val title = p.title?.toString().orEmpty()
        val summary = runCatching { p.summary?.toString() }.getOrNull().orEmpty()
        fun row(kind: ExtensionSetting.Kind, checked: Boolean = false, text: String = "", chosen: Set<String> = emptySet(), options: List<Pair<String, String>> = emptyList(), about: String = summary, reset: (() -> Unit)? = null, change: (Any) -> Unit) =
            listOf(ExtensionSetting(key, kind, title.ifBlank { about }, if (title.isBlank()) "" else about, checked, text, chosen, options, enabled = p.isEnabled, reset = reset) { value ->
                // An extension may refuse a value, or throw at one it can't use.
                if (runCatching { p.callChangeListener(value) }.getOrDefault(false)) change(value)
            })
        when {
            !p.isVisible -> emptyList()
            p is PreferenceGroup -> (if (p is PreferenceCategory && title.isNotBlank()) listOf(ExtensionSetting(key, ExtensionSetting.Kind.Header, title)) else emptyList()) + rowsOf(p, "$path$i.")
            p is TwoStatePreference -> row(ExtensionSetting.Kind.Toggle, checked = p.isChecked, about = (if (p.isChecked) p.summaryOn else p.summaryOff)?.toString() ?: summary) { p.isChecked = it as Boolean }
            p is ListPreference -> row(ExtensionSetting.Kind.Choice, text = p.value.orEmpty(), options = pairs(p.entryValues, p.entries)) { p.value = it as String }
            p is MultiSelectListPreference -> row(ExtensionSetting.Kind.Choices, chosen = p.values.orEmpty(), options = pairs(p.entryValues, p.entries)) { new -> p.values = (new as Set<*>).map { it.toString() }.toSet() }
            p is EditTextPreference -> {
                val kept = p.sharedPreferences?.takeIf { p.hasKey() && it.contains(p.key) }
                // Forgotten rather than emptied: the extension then reads its own default again.
                val forget = kept?.let { { p.text = ""; it.edit().remove(p.key).apply() } }
                row(ExtensionSetting.Kind.Text, text = p.text.orEmpty(), reset = forget) { p.text = it as String }
            }
            p.onPreferenceClickListener != null -> listOf(ExtensionSetting(key, ExtensionSetting.Kind.Action, title, summary, enabled = p.isEnabled) { runCatching { p.onPreferenceClickListener?.onPreferenceClick(p) } })
            else -> listOf(ExtensionSetting(key, ExtensionSetting.Kind.Info, title.ifBlank { summary }, if (title.isBlank()) "" else summary))
        }
    }

    private fun pairs(values: Array<CharSequence>?, names: Array<CharSequence>?) =
        values.orEmpty().mapIndexed { i, v -> v.toString() to (names?.getOrNull(i) ?: v).toString() }
}

private val SITE = Regex("""(https?://)?([\w-]+\.)+[a-zA-Z]{2,}(:\d+)?/?""")
private val SITE_WORDS = Regex("""base.?url|domain|mirror|site.?(url|link|address)|(override|custom|server|source).?(url|link|address)|^(url|address)$""", RegexOption.IGNORE_CASE)

/**
 * The setting an extension has for its own address, if it has one: a list of its mirrors, or a field to type
 * one in. Told by what it holds as well as its name, since every extension names it its own way.
 */
fun siteSetting(rows: List<ExtensionSetting>): ExtensionSetting? {
    val named = { row: ExtensionSetting -> SITE_WORDS.containsMatchIn(row.key) || SITE_WORDS.containsMatchIn(row.title) }
    return rows.filter { it.enabled }.firstOrNull { row ->
        row.kind == ExtensionSetting.Kind.Choice && row.options.size > 1 && row.options.all { SITE.matches(it.second.trim()) || SITE.matches(it.first.trim()) }
    } ?: rows.firstOrNull { row -> row.enabled && row.kind == ExtensionSetting.Kind.Text && named(row) && !row.secret && (row.text.isBlank() || "://" in row.text || SITE.matches(row.text.trim())) }
}

/** The settings a script extension declares, as its host lists them: Mangayomi's, LNReader's and Harbor's. */
object ScriptSettings {
    private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

    /** [saved] with every setting that has none yet at the extension's own default. */
    fun withDefaults(schema: JsonArray, saved: Map<String, JsonElement>): Map<String, JsonElement> = saved + schema.mapNotNull { it as? JsonObject }.mapNotNull { field ->
        val key = keyOf(field)
        if (key in saved) return@mapNotNull null
        when (field.text("type").ifBlank { "text" }) {
            "header", "info" -> null
            "toggle" -> key to JsonPrimitive(field.text("defaultValue") == "true")
            "multi" -> key to (field["defaultValue"] as? JsonArray ?: JsonArray(emptyList()))
            "select" -> key to JsonPrimitive(field.text("defaultValue").ifBlank { options(field).firstOrNull()?.first.orEmpty() })
            else -> key to JsonPrimitive(field.text("defaultValue"))
        }
    }

    fun rows(schema: JsonArray, values: Map<String, JsonElement>, set: (String, JsonElement) -> Unit): List<ExtensionSetting> = schema.mapNotNull { it as? JsonObject }.map { field ->
        val key = keyOf(field)
        val title = field.text("label").ifBlank { key }
        val about = field.text("description")
        val value = values[key]
        val text = (value as? JsonPrimitive)?.contentOrNull.orEmpty()
        when (field.text("type")) {
            "header" -> ExtensionSetting(title, ExtensionSetting.Kind.Header, title)
            "info" -> ExtensionSetting(title, ExtensionSetting.Kind.Info, title, about)
            "toggle" -> ExtensionSetting(key, ExtensionSetting.Kind.Toggle, title, about, checked = text == "true") { set(key, JsonPrimitive(it as Boolean)) }
            "select" -> ExtensionSetting(key, ExtensionSetting.Kind.Choice, title, about, text = text, options = options(field)) { set(key, JsonPrimitive(it as String)) }
            "multi" -> ExtensionSetting(
                key, ExtensionSetting.Kind.Choices, title, about, options = options(field),
                chosen = (value as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.toSet(),
            ) { new -> set(key, JsonArray((new as Set<*>).map { JsonPrimitive(it.toString()) })) }
            else -> ExtensionSetting(
                key, ExtensionSetting.Kind.Text, title, about, text = text, hint = field.text("placeholder"),
                reset = if (text == field.text("defaultValue")) null else ({ set(key, JsonPrimitive(field.text("defaultValue"))) }),
                secret = field.text("isPassword") == "true" || field.text("type") == "password",
            ) { set(key, JsonPrimitive(it as String)) }
        }
    }

    private fun keyOf(field: JsonObject) = field.text("key").ifBlank { field.text("label") }

    private fun options(field: JsonObject) = (field["options"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        .map { it.text("value") to it.text("label").ifBlank { it.text("value") } }
}
