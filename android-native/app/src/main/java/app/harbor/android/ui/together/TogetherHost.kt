package app.harbor.android.ui.together

import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.harbor.android.data.AddonClient
import app.harbor.android.data.Meta
import app.harbor.android.data.Repository
import app.harbor.android.data.together.Together
import app.harbor.android.data.together.invitedEpisode
import app.harbor.android.ui.SettingsJump
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Watch Together over Harbor's own pages: its panel, the host's invites, and opening what they play. */
@Composable
internal fun TogetherHost(
    repository: Repository,
    modifier: Modifier = Modifier,
    resolve: (Meta, (Meta) -> Unit) -> Unit,
    onPlay: (type: String, metaId: String, videoId: String, title: String) -> Unit,
    onTitle: (Meta) -> Unit,
    onSettings: () -> Unit,
) {
    val sheet by Together.sheet.collectAsState()
    if (sheet) TogetherSheet(onSettings = { Together.sheet.value = false; SettingsJump.value = "Relay"; onSettings() }) { Together.sheet.value = false; Together.link.value = null }
    else InviteToast(modifier.navigationBarsPadding().padding(bottom = 64.dp)) { Together.opening.value = Together.accept() }

    val opening by Together.opening.collectAsState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(opening) {
        val invite = opening ?: return@LaunchedEffect
        Together.opening.value = null
        val episode = invite.episode
        fun play(meta: Meta, videoId: String) {
            Together.opensAs(meta.id, videoId)
            onPlay(meta.type, meta.id, videoId, meta.name)
        }
        resolve(Meta(id = invite.mediaId, type = if (invite.series) "series" else "movie", name = invite.mediaTitle, poster = invite.posterUrl)) { meta ->
            if (episode == null) { if (invite.series) onTitle(meta) else play(meta, meta.id) }
            else scope.launch {
                val videos = withTimeoutOrNull(10_000) { runCatching { AddonClient.meta(repository.metaAddons(), meta.type, meta.id)?.videos }.getOrNull() }.orEmpty()
                // An IMDb title's episodes are named the same everywhere; any other needs its own list.
                val id = invitedEpisode(videos, episode)?.id ?: "${meta.id}:${episode.season}:${episode.episode}".takeIf { meta.id.startsWith("tt") }
                if (id == null) onTitle(meta) else play(meta, id)
            }
        }
    }
}
