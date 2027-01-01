package app.harbor.android.data.theme

import app.harbor.android.data.Net
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull

/** A theme's colours (theme.ts tokens without "--color-"), as CSS writes them. */
@Serializable
data class ThemeTokens(
    val canvas: String, val surface: String, val elevated: String, val raised: String,
    val ink: String, val inkMuted: String, val inkSubtle: String,
    val edge: String, val edgeSoft: String,
    val accent: String, val accentSoft: String, val danger: String,
) {
    fun named(): Map<String, String> = linkedMapOf(
        "canvas" to canvas, "surface" to surface, "elevated" to elevated, "raised" to raised,
        "ink" to ink, "ink-muted" to inkMuted, "ink-subtle" to inkSubtle, "edge" to edge, "edge-soft" to edgeSoft,
        "accent" to accent, "accent-soft" to accentSoft, "danger" to danger,
    )

    companion object {
        fun of(name: (String) -> String): ThemeTokens = ThemeTokens(
            name("canvas"), name("surface"), name("elevated"), name("raised"), name("ink"), name("ink-muted"), name("ink-subtle"),
            name("edge"), name("edge-soft"), name("accent"), name("accent-soft"), name("danger"),
        )
    }
}

/** The palette you make in Custom (theme.ts CustomColors). */
@Serializable
data class CustomColors(
    val canvas: String = "#1f2128", val surface: String = "#292c34", val elevated: String = "#34373f", val raised: String = "#3f424b",
    val ink: String = "#f6f6f8", val inkMuted: String = "#aaadb6", val inkSubtle: String = "#6e7079",
    val edge: String = "#70727b", val accent: String = "#d3a064", val danger: String = "#d35a3a",
) {
    fun tokens() = ThemeTokens(canvas, surface, elevated, raised, ink, inkMuted, inkSubtle, "${edge}8c", "${edge}40", accent, "${accent}2e", danger)
}

/**
 * A look for the whole app: one of Harbor's own, or one from a theme file. Theme files are written for
 * Harbor on a computer; their colours, font, background and logo work here, their page code does not.
 */
@Serializable
data class HarborTheme(
    val id: String,
    val name: String,
    val blurb: String,
    val swatch: List<String>,
    val tokens: ThemeTokens,
    /** A CSS gradient, an https address or a data: picture. */
    val background: String? = null,
    val backgroundDim: Float? = null,
    val fontPair: String? = null,
    val wordmark: String? = null,
    val mark: String? = null,
    /** An address (https or file) of its picture, or null. */
    val preview: String? = null,
    /** The community theme it was downloaded from, and the version it had then. */
    val storeId: String? = null,
    val storeVersion: Int = 0,
    /** Rearranges or animates Harbor's desktop pages too, which this app leaves out. */
    val hasCode: Boolean = false,
) {
    val isUser: Boolean get() = id.startsWith(USER_PREFIX)
    /** Its panels are see-through (ui/theme/Glass.kt). */
    val glass: Boolean get() = id == GLASS_ID

    companion object {
        const val USER_PREFIX = "user:"
        const val DEFAULT_ID = "cool-grey"
        const val CUSTOM_ID = "custom"
        const val GLASS_ID = "liquid-glass"
    }
}

class ThemeFileException(message: String) : Exception(message)

/** Theme files: Harbor's JSON (custom-themes.ts parseThemeJson, exportThemeJson) and .harborstyle (harborstyle.ts). */
object ThemeFiles {
    const val MAX_BYTES = 12 * 1024 * 1024
    private val fonts = setOf("sentient-switzer", "inter-tight", "fraunces-inter", "general-sans", "cabinet-switzer", "plex", "plus-jakarta", "system")
    private val hexColor = Regex("^#[0-9a-f]{6,8}$", RegexOption.IGNORE_CASE)

    /** The theme in [text], whichever of the two formats it is. */
    fun parse(text: String, now: Long = System.currentTimeMillis()): HarborTheme {
        val clean = text.removePrefix("\uFEFF")
        val raw = if (clean.trimStart().startsWith("{")) {
            runCatching { Net.json.parseToJsonElement(clean) as? JsonObject }.getOrNull() ?: throw ThemeFileException("This file isn't a readable theme.")
        } else {
            harborStyle(clean) ?: throw ThemeFileException("This file isn't a readable theme.")
        }
        val name = raw.text("name")?.trim().orEmpty()
        if (name.isEmpty()) throw ThemeFileException("Theme is missing a name.")
        val swatch = (raw["swatch"] as? JsonArray)?.map { (it as? JsonPrimitive)?.contentOrNull.orEmpty() }.orEmpty()
        if (swatch.size != 3 || !swatch.all(hexColor::matches)) throw ThemeFileException("This theme's preview colors look invalid.")
        val tokens = raw["tokens"] as? JsonObject ?: throw ThemeFileException("This theme is missing its colors.")
        val background = raw["background"] as? JsonObject
        val logo = raw["logo"] as? JsonObject
        val slug = name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(40)
        return HarborTheme(
            id = "${HarborTheme.USER_PREFIX}$slug-${now.toString(36)}",
            name = name.take(60),
            blurb = raw.text("blurb").orEmpty().take(160),
            swatch = swatch,
            tokens = ThemeTokens.of { key ->
                tokens.text("--color-$key")?.trim()?.takeIf { CssColor.parse(it) != null }
                    ?: throw ThemeFileException("This theme is missing a color (--color-$key).")
            },
            background = background?.text("image")?.trim()?.takeIf { it.isNotEmpty() && it != "none" },
            backgroundDim = (background?.get("dim") as? JsonPrimitive)?.floatOrNull?.takeIf { it in 0f..1f },
            fontPair = raw.text("fontPair")?.takeIf { it in fonts },
            wordmark = logo?.text("wordmark")?.trim()?.ifEmpty { null },
            mark = logo?.text("mark")?.trim()?.ifEmpty { null },
            hasCode = listOf("css", "js", "html").any { !raw.text(it).isNullOrBlank() } || raw.text("layout").let { it != null && it != "sidebar" },
        )
    }

    /** A theme file Harbor on a computer can import too. */
    fun export(theme: HarborTheme): String = Net.json.encodeToString(
        JsonObject.serializer(),
        buildJsonObject {
            put("name", JsonPrimitive(theme.name))
            put("blurb", JsonPrimitive(theme.blurb))
            put("swatch", JsonArray(theme.swatch.map(::JsonPrimitive)))
            put("tokens", JsonObject(theme.tokens.named().entries.associate { (k, v) -> "--color-$k" to JsonPrimitive(v) }))
            theme.background?.let { image ->
                put("background", buildJsonObject {
                    put("image", JsonPrimitive(image))
                    theme.backgroundDim?.let { put("dim", JsonPrimitive(it)) }
                })
            }
            if (theme.wordmark != null || theme.mark != null) put("logo", buildJsonObject {
                theme.wordmark?.let { put("wordmark", JsonPrimitive(it)) }
                theme.mark?.let { put("mark", JsonPrimitive(it)) }
            })
            theme.fontPair?.let { put("fontPair", JsonPrimitive(it)) }
        },
    )

    private fun JsonObject.text(key: String): String? = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

    /** harborstyle.ts: "key: value" lines, then @tokens and code blocks. */
    private fun harborStyle(text: String): JsonObject? {
        val head = mutableMapOf<String, String>()
        val blocks = mutableMapOf<String, StringBuilder>()
        var block: StringBuilder? = null
        for (line in text.replace("\r\n", "\n").split("\n")) {
            val marker = Regex("^@([a-zA-Z]+)$").find(line.trim())?.groupValues?.get(1)?.lowercase()
            if (marker in setOf("tokens", "css", "html", "js")) { block = StringBuilder().also { blocks[marker!!] = it }; continue }
            block?.let { it.append(line).append('\n'); return@let } ?: run {
                val at = line.indexOf(':')
                if (at > 0 && !line.trim().startsWith("#")) head[line.substring(0, at).trim().lowercase()] = line.substring(at + 1).trim()
            }
        }
        if (head["name"] == null && blocks["tokens"] == null) return null
        val tokens = blocks["tokens"]?.lines().orEmpty().mapNotNull { line ->
            val at = line.indexOf(':')
            if (at <= 0 || line.trim().startsWith("#")) return@mapNotNull null
            val key = line.substring(0, at).trim().removePrefix("--").removePrefix("color-")
            "--color-$key" to JsonPrimitive(line.substring(at + 1).trim().removeSuffix(";").trim())
        }.toMap()
        return buildJsonObject {
            head["name"]?.let { put("name", JsonPrimitive(it)) }
            head["blurb"]?.let { put("blurb", JsonPrimitive(it)) }
            head["layout"]?.let { put("layout", JsonPrimitive(it)) }
            head["font"]?.let { put("fontPair", JsonPrimitive(it)) }
            head["swatch"]?.let { s -> put("swatch", JsonArray(s.split(",").map { JsonPrimitive(it.trim()) }.filter { it.content.isNotEmpty() })) }
            put("tokens", JsonObject(tokens))
            head["bg-image"]?.let { image ->
                put("background", buildJsonObject {
                    put("image", JsonPrimitive(image))
                    head["bg-dim"]?.toFloatOrNull()?.let { put("dim", JsonPrimitive(it)) }
                })
            }
            if (head["logo-wordmark"] != null || head["logo-mark"] != null) put("logo", buildJsonObject {
                head["logo-wordmark"]?.let { put("wordmark", JsonPrimitive(it)) }
                head["logo-mark"]?.let { put("mark", JsonPrimitive(it)) }
            })
            for (code in listOf("css", "js", "html")) blocks[code]?.let { put(code, JsonPrimitive(it.toString())) }
        }
    }
}
