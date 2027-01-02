package app.harbor.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import app.harbor.android.i18n.Icon
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.AnimeInfo
import app.harbor.android.data.CardIds
import app.harbor.android.data.ContentAdvisory
import app.harbor.android.data.Meta
import app.harbor.android.data.Repository
import app.harbor.android.i18n.Text
import kotlinx.coroutines.CancellationException

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ContentAdvisorySection(repository: Repository, meta: Meta, modifier: Modifier = Modifier) {
    val settings by repository.settings.collectAsState()
    val tmdbKey by repository.tmdbKey.collectAsState()
    var expanded by rememberSaveable(meta.id) { mutableStateOf(settings.contentAdvisoryKeepExpanded) }
    var guide by remember(meta.id, tmdbKey) { mutableStateOf<List<ContentAdvisory.Category>?>(null) }
    var imdb by remember(meta.id, tmdbKey) { mutableStateOf<String?>(null) }
    var loading by remember(meta.id) { mutableStateOf(false) }
    var failed by remember(meta.id) { mutableStateOf(false) }
    var attempt by remember(meta.id) { mutableIntStateOf(0) }
    val uri = LocalUriHandler.current
    LaunchedEffect(meta.id, tmdbKey, expanded, attempt) {
        if (!expanded || guide != null) return@LaunchedEffect
        loading = true
        failed = false
        try {
            imdb = CardIds.imdbFor(meta, tmdbKey) ?: AnimeInfo.imdbFor(meta.id)
            guide = imdb?.let { ContentAdvisory.details(it) } ?: emptyList()
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
        finally { loading = false }
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Content Advisory", color = HarborColors.Ink, fontSize = 22.sp, fontWeight = FontWeight.Medium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (expanded) PanelPill(onClick = {
                    repository.updateSettings { it.copy(contentAdvisoryKeepExpanded = !it.contentAdvisoryKeepExpanded) }
                }, on = settings.contentAdvisoryKeepExpanded) {
                    Box(
                        Modifier.size(14.dp).clip(RoundedCornerShape(3.dp)).then(
                            if (settings.contentAdvisoryKeepExpanded) Modifier.background(HarborColors.Accent) else Modifier.border(1.dp, HarborColors.Tint.copy(alpha = 0.251f), RoundedCornerShape(3.dp)),
                        ),
                        contentAlignment = Alignment.Center,
                    ) { if (settings.contentAdvisoryKeepExpanded) Icon(Icons.Rounded.Check, null, tint = HarborColors.OnAccent, modifier = Modifier.size(11.dp)) }
                    PillText("Keep expanded")
                }
                PanelPill(onClick = { expanded = !expanded }) {
                    PillText(if (expanded) "Collapse" else "Expand")
                    Icon(Icons.Rounded.KeyboardArrowDown, null, tint = HarborColors.InkMuted, modifier = Modifier.size(16.dp).rotate(if (expanded) 180f else 0f))
                }
            }
        }
        if (expanded) {
            when {
                loading -> Text("Loading Content Advisory…", color = HarborColors.InkMuted)
                failed -> {
                    Text("Failed to load Content Advisory.", color = HarborColors.InkMuted)
                    HButton(onClick = { attempt++ }) { Text("Retry") }
                }
                imdb == null -> Text("Content Advisory is unavailable for this title (no verified IMDb ID).", color = HarborColors.InkMuted)
                guide.isNullOrEmpty() -> Text("No detailed content advisory submitted for this title on IMDb.", color = HarborColors.InkMuted)
                else -> guide.orEmpty().forEach { category -> key(meta.id, category.id, category.label) { AdvisoryCategory(category) } }
            }
            // Under the list, as on PC.
            if (!loading) imdb?.let { id -> PanelPill(onClick = { uri.openUri("https://www.imdb.com/title/$id/parentalguide") }) { PillText("Open on IMDb") } }
        }
    }
}

/** PC's small header buttons: a soft fill, 12.5 px text. */
@Composable
private fun PanelPill(onClick: () -> Unit, on: Boolean = false, content: @Composable () -> Unit) {
    Row(
        Modifier.heightIn(min = 34.dp).clip(RoundedCornerShape(8.dp)).background(if (on) HarborColors.Tint.copy(alpha = 0.122f) else HarborColors.Tint.copy(alpha = 0.059f)).clickable(onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) { content() }
}

@Composable
private fun PillText(text: String) = Text(text, color = HarborColors.InkMuted, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)

@Composable
private fun AdvisoryCategory(category: ContentAdvisory.Category) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var spoilers by rememberSaveable { mutableStateOf(false) }
    val style = app.harbor.android.player.severityStyle(category.severity, HarborDisplay.settings.contentAdvisoryTheme != "colored")
    val rank = app.harbor.android.player.SEVERITY_RANK[category.severity] ?: 0
    val shape = RoundedCornerShape(10.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(HarborColors.Tint.copy(alpha = 0.039f)).border(1.dp, HarborColors.EdgeSoft, shape)) {
        Row(
            Modifier.fillMaxWidth().clickable { expanded = !expanded }.heightIn(min = 50.dp).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(painterResource(app.harbor.android.player.categoryMeta("${category.id} ${category.label}").first), null, tint = style.text, modifier = Modifier.size(16.dp))
            Text(category.label, color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Text(
                if (category.severity == "Unrated") "—" else category.severity, color = style.text, fontSize = 10.5.sp, letterSpacing = 0.5.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(style.bar.copy(alpha = 0.15f)).border(1.dp, style.bar.copy(alpha = 0.3f), RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 2.dp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                for (level in 1..3) Box(Modifier.size(4.dp, 14.dp).clip(RoundedCornerShape(2.dp)).background(if (level <= rank) style.bar else HarborColors.Tint.copy(alpha = 0.078f)))
            }
            Icon(Icons.Rounded.KeyboardArrowDown, null, tint = HarborColors.InkMuted, modifier = Modifier.size(18.dp).rotate(if (expanded) 180f else 0f))
        }
        if (expanded) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(HarborColors.EdgeSoft))
            Column(Modifier.fillMaxWidth().background(HarborColors.Tint.copy(alpha = 0.02f)).padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (category.totalVotes > 0 && category.severity != "Unrated") Text(
                    "${category.severityVotes} of ${category.totalVotes} users rated ${category.severity.lowercase()}", color = HarborColors.InkSubtle, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                category.notes.filterNot { it.spoiler }.forEach { NoteLine(it.text, HarborColors.InkSubtle) }
                val hidden = category.notes.filter { it.spoiler }
                if (hidden.isNotEmpty()) {
                    Text(
                        if (spoilers) "Hide spoilers" else if (hidden.size == 1) "1 spoiler hidden. Show" else "${hidden.size} spoilers hidden. Show", color = Color(0xFFFBBF24).onPage, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clip(RoundedCornerShape(50)).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(50)).clickable { spoilers = !spoilers }.padding(horizontal = 12.dp, vertical = 7.dp),
                    )
                    if (spoilers) hidden.forEach { NoteLine(it.text, Color(0x99FBBF24)) }
                }
                if (category.notes.isEmpty()) Text("No detailed notes submitted for this category.", color = HarborColors.InkSubtle, fontSize = 12.5.sp)
                if (category.totalItems > category.notes.size) Text("Showing ${category.notes.size} of ${category.totalItems} notes", color = HarborColors.InkSubtle, fontSize = 11.5.sp)
            }
        }
    }
}

/** One note, as people wrote it on IMDb: never translated. */
@Composable
private fun NoteLine(text: String, dot: Color) = Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    Box(Modifier.padding(top = 7.dp).size(5.dp).clip(CircleShape).background(dot))
    app.harbor.android.i18n.NameText(text, color = HarborColors.InkMuted, fontSize = 12.5.sp, lineHeight = 19.sp)
}
