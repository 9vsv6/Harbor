package app.harbor.android.ui

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.StarHalf
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.CircularProgressIndicator
import app.harbor.android.i18n.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import app.harbor.android.data.Meta
import app.harbor.android.data.Repository
import app.harbor.android.data.TrackerRatings
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** detail/simkl-rating-picker.tsx: amber half stars, with larger touch targets on Android. */
@Composable
private fun TrackerRatingStars(score: Double?, enabled: Boolean, onRate: (Int?) -> Unit) {
    val filled = score?.roundToInt() ?: 0
    val amber = Color(0xFFFBBF24)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (star in 1..5) {
            val full = 2 * star
            val icon = when {
                filled >= full -> Icons.Rounded.Star
                filled == full - 1 -> Icons.AutoMirrored.Rounded.StarHalf
                else -> Icons.Rounded.StarBorder
            }
            Box(Modifier.size(30.dp, 40.dp), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = if (filled >= full - 1) amber else HarborColors.InkMuted.copy(alpha = 0.3f), modifier = Modifier.size(20.dp))
                Row {
                    for (value in full - 1..full) {
                        val selected = score == value.toDouble()
                        val label = if (selected) I18n.tr("Clear rating") else "$value/10"
                        Box(Modifier.weight(1f).fillMaxHeight()
                            .semantics { contentDescription = app.harbor.android.i18n.I18n.tr(label); this.selected = selected }
                            .clickable(enabled = enabled, role = Role.Button) { onRate(if (selected) null else value) })
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TrackerRatingPicker(
    keys: List<Any?>,
    hint: String,
    read: suspend () -> Double?,
    write: suspend (Int?) -> Unit,
    starsOutOfFive: Boolean = false,
    initialScore: Double? = null,
    ready: Boolean = false,
    enabled: Boolean = true,
    onBusyChange: (Boolean) -> Unit = {},
    compact: Boolean = false,
) {
    var current by remember(keys) { mutableStateOf(initialScore) }
    var loaded by remember(keys) { mutableStateOf(ready) }
    var failed by remember(keys) { mutableStateOf(false) }
    var busy by remember(keys) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    LaunchedEffect(keys) {
        if (!ready) {
            try {
                current = read()
                loaded = true
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { failed = true }
        }
    }

    fun save(score: Int?) {
        if (!enabled || !loaded || busy) return
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            busy = true
            onBusyChange(true)
            try {
                write(score)
                current = score?.toDouble()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                app.harbor.android.i18n.I18n.toast(context, I18n.tr("The action could not be completed."), Toast.LENGTH_LONG).show()
            } finally {
                busy = false
                onBusyChange(false)
            }
        }
    }

    if (compact) {
        DetailCommentRatingRow(current?.roundToInt(), enabled && loaded && !busy, ::save)
        if (failed) Text("The action could not be completed.", color = HarborColors.InkSubtle, fontSize = 12.sp)
        return
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        TrackerRatingStars(current, enabled && loaded && !busy, ::save)
        when {
            failed -> Text("The action could not be completed.", color = HarborColors.InkSubtle, fontSize = 12.sp)
            !loaded || busy -> CircularProgressIndicator(Modifier.size(13.dp), color = HarborColors.InkSubtle, strokeWidth = 2.dp)
            else -> {
                val value = current
                val display = value?.let {
                    val number = (if (starsOutOfFive) it / 2 else it).toString().removeSuffix(".0")
                    if (starsOutOfFive) number else "$number/10"
                }
                Text(display ?: hint, color = if (value != null && !starsOutOfFive) Color(0xFFFBBF24) else HarborColors.InkSubtle,
                    fontSize = 13.sp, fontWeight = if (value != null) FontWeight.Bold else FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 10.dp))
            }
        }
    }

    // A score entered directly on AniList can land between the star picker's steps.
    val value = current
    if (value != null) {
        Text(if (starsOutOfFive) "Remove" else "Clear rating", color = HarborColors.InkMuted, fontSize = 12.sp,
            modifier = Modifier.clickable(enabled = enabled && !busy, role = Role.Button) { save(null) }.padding(vertical = 8.dp))
    }
}

@Composable
internal fun TraktPersonalRating(
    repository: Repository, meta: Meta, imdbId: String?, tmdbId: Int? = null, episode: Pair<Int, Int>? = null, compact: Boolean = false,
) {
    val trackers by repository.trackers.collectAsState()
    val profile by repository.activeProfile.collectAsState()
    val auth = trackers.trakt?.takeIf { it.accessToken != null } ?: return
    val version by repository.trackerStatusVersion.collectAsState()
    val keys = listOf(profile, auth, meta.id, imdbId, tmdbId, episode, version)
    var target by remember(keys) { mutableStateOf<Int?>(null) }
    val bucket = when {
        episode != null -> "episodes"
        meta.type == "movie" -> "movies"
        else -> "shows"
    }
    TrackerRatingPicker(
        keys, "Rating", starsOutOfFive = true, compact = compact,
        read = {
            repository.withTrakt { currentAuth ->
                val id = if (episode == null) TrackerRatings.resolveTrakt(currentAuth, meta, imdbId, tmdbId)
                    else imdbId?.let { TrackerRatings.resolveTraktEpisode(currentAuth, it, episode.first, episode.second) }
                checkNotNull(id) { "Trakt identity unavailable." }
                target = id
                TrackerRatings.readTrakt(currentAuth, bucket, id)
            }
        },
        write = { score ->
            val id = target ?: error("Trakt identity unavailable.")
            repository.withTrakt { currentAuth ->
                check(repository.activeProfile.value == profile && repository.trackers.value.trakt?.accessToken == currentAuth.accessToken)
                TrackerRatings.writeTrakt(currentAuth, bucket, id, score)
            }
        },
    )
}
