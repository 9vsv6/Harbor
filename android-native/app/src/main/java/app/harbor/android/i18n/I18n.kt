package app.harbor.android.i18n

import android.content.Context
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** One of Harbor's display languages (PC src/lib/i18n/languages.ts). */
data class UiLanguage(val code: String, val name: String, val native: String, val greeting: String, val rtl: Boolean = false, val flag: String)

object UiLanguages {
    val all = listOf(
        UiLanguage("en", "English", "English", "Hello", flag = "🇺🇸"),
        UiLanguage("ar", "Arabic", "العربية", "مرحبا", rtl = true, flag = "🇸🇦"),
        UiLanguage("zh", "Chinese (Simplified)", "简体中文", "你好", flag = "🇨🇳"),
        UiLanguage("fr", "French", "Français", "Bonjour", flag = "🇫🇷"),
        UiLanguage("de", "German", "Deutsch", "Hallo", flag = "🇩🇪"),
        UiLanguage("hi", "Hindi", "हिन्दी", "नमस्ते", flag = "🇮🇳"),
        UiLanguage("id", "Indonesian", "Bahasa Indonesia", "Halo", flag = "🇮🇩"),
        UiLanguage("it", "Italian", "Italiano", "Ciao", flag = "🇮🇹"),
        UiLanguage("ja", "Japanese", "日本語", "こんにちは", flag = "🇯🇵"),
        UiLanguage("ko", "Korean", "한국어", "안녕하세요", flag = "🇰🇷"),
        UiLanguage("pl", "Polish", "Polski", "Cześć", flag = "🇵🇱"),
        UiLanguage("pt", "Portuguese (Brazil)", "Português", "Olá", flag = "🇧🇷"),
        UiLanguage("ru", "Russian", "Русский", "Привет", flag = "🇷🇺"),
        UiLanguage("es", "Spanish", "Español", "Hola", flag = "🇪🇸"),
        UiLanguage("tr", "Turkish", "Türkçe", "Merhaba", flag = "🇹🇷"),
        UiLanguage("vi", "Vietnamese", "Tiếng Việt", "Xin chào", flag = "🇻🇳"),
    )

    fun of(code: String): UiLanguage = all.firstOrNull { it.code == code } ?: all.first()

    fun isRtl(code: String): Boolean {
        val parts = code.lowercase(java.util.Locale.ROOT).replace('_', '-').split('-')
        val script = parts.drop(1).firstOrNull { it.length == 4 }
        if (script != null) return script in setOf("arab", "hebr", "thaa", "nkoo", "adlm")
        return parts.firstOrNull() in setOf("ar", "he", "iw", "fa", "ur", "ps", "dv", "yi", "ug", "sd", "ckb")
    }
}

/**
 * Harbor's display language: Harbor PC's own translations (src/lib/i18n/locales), keyed by the
 * English text, for the strings Harbor native shares with it (assets/i18n/<code>.json). What has no
 * translation yet stays in English, as on PC.
 */
object I18n {
    var code by mutableStateOf("en")
        private set
    private var table by mutableStateOf<Map<String, String>>(emptyMap())

    val rtl: Boolean get() = UiLanguages.isRtl(code)

    /** The locale for dates and month names: Harbor's display language, or the device's for English. */
    val locale: java.util.Locale get() = if (code == "en") java.util.Locale.getDefault() else java.util.Locale.forLanguageTag(code)

    /** Each language's name for itself and its greeting stay as they are, whatever the display language. */
    private val ownNames: Set<String> = UiLanguages.all.flatMap { listOf(it.native, it.greeting) }.toSet()

    /** Arabic letters join: spacing them apart breaks the words (and their measured width). */
    // Checked for every Text on screen, so a plain scan rather than a regex.
    fun joinsLetters(text: String) = text.any { c ->
        c in '\u0600'..'\u06FF' || c in '\u0750'..'\u077F' || c in '\uFB50'..'\uFDFF' || c in '\uFE70'..'\uFEFF'
    }
    private val count = Regex("""^\d[\d.,]*(?= \D)""")

    /** "12 titles" is kept as "{n} titles" (PC's key), with its number put back. */
    private fun counted(key: String): String? {
        if (key.firstOrNull()?.isDigit() != true) return null
        val number = count.find(key)?.value ?: return null
        return table["{n}" + key.substring(number.length)]?.replace("{n}", number)
    }
    private val seasonNumber = Regex("""^season (\d+)$""")
    private val pageNumber = Regex("""^page (\d+)$""")
    private val counter = Regex("""^(.+) (\(\d+\))$""")
    private val playEpisode = Regex("""^play (s\d+:e\d+)$""")

    /** "Season 2", "Page 3", "Lists (5)" and "Play S1:E4": the words come from the table, the numbers stay. */
    private fun numbered(key: String): String? =
        if (key.startsWith("season ")) seasonNumber.find(key)?.let { m -> table["season {n}"]?.replace("{n}", m.groupValues[1]) }
        else if (key.startsWith("page ")) pageNumber.find(key)?.let { m -> table["page"]?.let { "$it ${m.groupValues[1]}" } }
        else if (key.startsWith("play s")) playEpisode.find(key)?.let { m -> table["play"]?.let { "$it ${m.groupValues[1].uppercase(java.util.Locale.ROOT)}" } }
        else if (key.endsWith(")")) counter.find(key)?.let { m -> table[m.groupValues[1]]?.let { "$it ${m.groupValues[2]}" } }
        else null

    private val spaces = Regex("""\s+""")

    /** A language's table read ahead by [preload], for [load] to take instead of reading it again. */
    @Volatile private var preloaded: Pair<String, Map<String, String>>? = null

    private fun read(context: Context, language: String): Map<String, String> = runCatching {
        val text = context.assets.open("i18n/$language.json").bufferedReader().use { it.readText() }
        (app.harbor.android.data.Net.json.parseToJsonElement(text) as JsonObject)
            .mapValues { (_, v) -> (v as JsonPrimitive).content }
    }.getOrDefault(emptyMap())

    /**
     * Reads and parses a language's table (about 100 KB of JSON) on the calling thread, a
     * background one at launch, so the [load] that follows on the main thread finds it ready.
     */
    fun preload(context: Context, language: String) {
        if (language == "en" || preloaded?.first == language || (language == code && table.isNotEmpty())) return
        preloaded = language to read(context, language)
    }

    fun load(context: Context, language: String) {
        if (language == code && (language == "en" || table.isNotEmpty())) return
        val next = if (language == "en") emptyMap() else preloaded?.takeIf { it.first == language }?.second ?: read(context, language)
        preloaded = null
        table = next
        code = language
    }

    /**
     * The text in the display language, or as it is when there's no translation. Looked up as the
     * table is keyed (lower case, "..." as "…"); a label shown in capitals stays in capitals.
     */
    fun tr(text: String): String {
        if (table.isEmpty() || text.length < 2 || text in ownNames) return text
        val key = text.replace("...", "…").replace(spaces, " ").trim().lowercase()
        val found = table[key] ?: counted(key) ?: numbered(key) ?: return text
        val caps = text.any { it.isLetter() } && text.none { it.isLowerCase() } && text.count { it.isLetter() } > 1
        val shown = if (caps) found.uppercase(java.util.Locale.forLanguageTag(code)) else found
        // "Sign in to " runs on into the name after it.
        return if (text.last() == ' ') "$shown " else shown
    }
}

/** The app's chosen typeface, for text styles built from scratch: a bare TextStyle falls back to the system's. */
@Composable
fun appFont(): FontFamily? = LocalTextStyle.current.fontFamily ?: androidx.compose.material3.MaterialTheme.typography.bodyMedium.fontFamily

/** Material's Text, in Harbor's display language. */
@Composable
fun Text(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    style: TextStyle = LocalTextStyle.current,
) {
    // Remembered: a long list asks again for every row that scrolls in.
    val shown = androidx.compose.runtime.remember(text, I18n.code) { I18n.tr(text) }
    val joined = androidx.compose.runtime.remember(shown) { I18n.joinsLetters(shown) }
    var align = textAlign ?: style.textAlign.takeUnless { it == TextAlign.Unspecified } ?: TextAlign.Start
    var shownStyle = if (joined) style.copy(letterSpacing = 0.sp) else style
    // Right to left: text with no translation yet is English, and laid out as a right-to-left
    // paragraph its full stop lands at the start (".The profiles on this device"). Its own
    // direction comes from its letters instead, kept on the same side as the rest of the screen.
    if (androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl &&
        shownStyle.textDirection == androidx.compose.ui.text.style.TextDirection.Unspecified
    ) {
        shownStyle = shownStyle.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Content)
        align = when (align) {
            TextAlign.Start -> TextAlign.Right
            TextAlign.End -> TextAlign.Left
            else -> align
        }
    }
    androidx.compose.material3.Text(
        shown, modifier, color, fontSize, fontStyle, fontWeight, fontFamily ?: style.fontFamily ?: appFont(), if (joined) 0.sp else letterSpacing, textDecoration, align,
        lineHeight, overflow, softWrap, maxLines, minLines, onTextLayout, shownStyle,
    )
}

@Composable
fun Text(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    inlineContent: Map<String, InlineTextContent> = mapOf(),
    onTextLayout: (TextLayoutResult) -> Unit = {},
    style: TextStyle = LocalTextStyle.current,
) = androidx.compose.material3.Text(
    text, modifier, color, fontSize, fontStyle, fontWeight, fontFamily ?: style.fontFamily ?: appFont(), letterSpacing, textDecoration, textAlign ?: style.textAlign.takeUnless { it == TextAlign.Unspecified } ?: TextAlign.Start,
    lineHeight, overflow, softWrap, maxLines, minLines, inlineContent, onTextLayout, style,
)
