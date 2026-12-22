package app.harbor.android.player

import java.io.File

/**
 * Fontconfig's settings for libass. Android has none, so plain "sans-serif" was whatever face was
 * found first: on Xiaomi, Harbor's Arabic face with the letters from a hairline lock-screen clock font.
 */
internal object SubtitleFontConfig {
    private val FACES = listOf(
        "sans-serif" to listOf("Roboto", "Roboto Static", "Droid Sans", "Noto Sans"),
        "serif" to listOf("Noto Serif", "Droid Serif", "Roboto"),
        "monospace" to listOf("Droid Sans Mono", "Cutive Mono", "Roboto Mono", "Roboto"),
        "sans-serif-condensed" to listOf("Roboto Condensed", "Roboto"),
    )

    fun xml(fonts: File, cache: File): String = buildString {
        append("<?xml version=\"1.0\"?>\n<!DOCTYPE fontconfig SYSTEM \"fonts.dtd\">\n<fontconfig>\n")
        for (dir in listOf(fonts.path, "/system/fonts", "/product/fonts")) append("<dir>${escape(dir)}</dir>\n")
        append("<cachedir>${escape(File(cache, "fontconfig").path)}</cachedir>\n")
        // Clock faces have thin letters and odd digits, and are never meant for text.
        append("<selectfont><rejectfont><glob>*Clock*</glob></rejectfont></selectfont>\n")
        for ((family, faces) in FACES) {
            append("<match target=\"pattern\"><test name=\"family\"><string>$family</string></test>")
            append("<edit name=\"family\" mode=\"prepend\" binding=\"strong\">")
            faces.forEach { append("<string>$it</string>") }
            append("</edit></match>\n")
        }
        append("</fontconfig>\n")
    }

    /** Written only when it differs, so fontconfig's own cache stays valid. */
    fun write(target: File, fonts: File, cache: File): File {
        val text = xml(fonts, cache)
        if (!target.exists() || target.readText() != text) target.writeText(text)
        return target
    }

    private fun escape(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
