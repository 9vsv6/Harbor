package app.harbor.android.ui.ebook

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.ebook.str
import app.harbor.android.i18n.I18n
import app.harbor.android.data.manga.languageName
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.manga.ExtensionPills
import app.harbor.android.ui.manga.Pill
import app.harbor.android.ui.manga.SheetSearch
import app.harbor.android.ui.manga.languageChoices
import kotlinx.serialization.json.JsonObject

/** A store with this many extensions or fewer needs no search. */
private const val SHORT = 12

/** Rows drawn at first, and added by each Show more: LNReader's store alone lists hundreds. */
private const val STEP = 30

/** The app's language first, then English, then the rest by name. */
internal fun matchingExtensions(items: List<JsonObject>, query: String, lang: String, mine: String): List<JsonObject> {
    val q = query.trim()
    return items.filter { item ->
        (lang == "any" || item.str("lang") == lang) &&
            (q.isEmpty() || item.str("name").contains(q, true) || languageName(item.str("lang")).contains(q, true))
    }.sortedWith(compareBy({ it.str("lang") != mine }, { it.str("lang") != "en" }, { languageName(it.str("lang")) }, { it.str("name").lowercase() }))
}

/** A store's name: its owner and project when it is a file on GitHub, else its site. */
internal fun repositoryName(url: String): String {
    val parts = url.substringAfter("://").split('/')
    return if (parts[0] == "raw.githubusercontent.com" && parts.size > 2) "${parts[1]}/${parts[2]}" else parts[0]
}

/** "English · v1.2.0" under an extension's name. */
internal fun extensionLine(item: JsonObject): String = listOf(
    item.str("lang").let { if (it.isBlank()) "" else I18n.tr(languageName(it)) },
    item.str("version").let { if (it.isBlank()) "" else "v$it" },
).filter(String::isNotBlank).joinToString(" · ")

/** A store's extensions, with a search and the languages once there are more than fit a glance. */
@Composable
internal fun ExtensionList(items: List<JsonObject>, installed: (JsonObject) -> Boolean, row: @Composable (index: Int, item: JsonObject) -> Unit) {
    if (items.size <= SHORT) {
        items.forEachIndexed { i, item -> row(i, item) }
        return
    }
    var query by rememberSaveable { mutableStateOf("") }
    var lang by rememberSaveable { mutableStateOf("any") }
    var show by rememberSaveable { mutableStateOf("all") }
    var limit by remember(query, lang, show) { mutableIntStateOf(STEP) }
    val languages = remember(items) { items.map { it.str("lang") }.filter(String::isNotBlank).distinct() }
    val mine = I18n.code
    val matching = remember(items, query, lang, mine) { matchingExtensions(items, query, lang, mine) }
        .filter { show == "all" || installed(it) == (show == "installed") }
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SheetSearch(query) { query = it }
        ExtensionPills(languageChoices(languages), lang, { lang = it }, show, { show = it })
    }
    if (matching.isEmpty()) Text("No matches", color = HarborColors.InkSubtle, fontSize = 14.sp, modifier = Modifier.padding(vertical = 20.dp))
    matching.take(limit).forEachIndexed { i, item -> androidx.compose.runtime.key(item.str("id")) { row(i, item) } }
    if (matching.size > limit) Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Pill("Show more", false, { limit += STEP })
    }
}
