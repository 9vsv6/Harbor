package app.harbor.android.ui.reviews

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.HarborReviews
import app.harbor.android.data.Repository
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HTextField
import coil.compose.AsyncImage
import kotlinx.coroutines.launch

@Composable
internal fun HarborRatingDialog(repository: Repository, target: HarborReviews.Target, onClose: () -> Unit, onSaved: () -> Unit, startReviewing: Boolean = false) {
    val account by repository.accounts.harbor.collectAsState()
    // Keyed by the title, not the whole target: its aliases and poster fill in after the form opens.
    key(target.itemKey, target.mediaType, repository.loadedProfileId, account?.user?.id) {
        RatingContent(repository, target, account != null, onClose, onSaved, startReviewing)
    }
}

@Composable
private fun RatingContent(repository: Repository, target: HarborReviews.Target, signedIn: Boolean, onClose: () -> Unit, onSaved: () -> Unit, startReviewing: Boolean) {
    var existing by remember { mutableStateOf<HarborReviews.OwnRating?>(null) }
    var score by remember { mutableDoubleStateOf(0.0) }
    var reviewing by remember { mutableStateOf(startReviewing) }
    var draft by remember { mutableStateOf("") }
    var spoiler by remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf(!signedIn) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(target, attempt) {
        if (!signedIn) return@LaunchedEffect
        error = null
        HarborReviews.attempt { HarborReviews.own(repository, target) }.onSuccess { own ->
            // A reload after the title's aliases arrive keeps what you've already changed.
            val edited = loaded && (score != (existing?.score ?: 0.0) || draft != existing?.review.orEmpty() || spoiler != (existing?.spoiler ?: false))
            existing = own
            if (!edited) {
                score = own?.score ?: 0.0; draft = own?.review.orEmpty(); spoiler = own?.spoiler ?: false
                // An editor you opened (Add a review) stays open.
                reviewing = (loaded && reviewing) || draft.isNotBlank()
            }
            loaded = true
        }.onFailure { error = HarborReviews.error(it) }
    }
    val dirty = score != (existing?.score ?: 0.0) || draft != existing?.review.orEmpty() || spoiler != (existing?.spoiler ?: false)
    ReviewWindow(onClose) {
        Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).padding(start = 24.dp, top = 12.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            target.poster?.let {
                AsyncImage(it, null, contentScale = ContentScale.Crop,
                    modifier = Modifier.padding(end = 12.dp).width(48.dp).height(72.dp).clip(RoundedCornerShape(8.dp)))
            }
            Column(Modifier.weight(1f)) {
                Text("YOUR RATING", color = HarborColors.InkSubtle, fontSize = 11.sp, letterSpacing = 1.4.sp)
                NameText(target.title, color = HarborColors.Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            }
            IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, "Close rating", tint = HarborColors.InkSubtle) }
        }
        Column(Modifier.weight(1f).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (!signedIn) {
                Text("Ratings need a Harbor account", color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text("Your Harbor account is separate from your Stremio sign in. Create one free or sign in from Settings.", color = HarborColors.InkMuted)
            } else if (!loaded) {
                if (error == null) CircularProgressIndicator(Modifier.size(24.dp), color = HarborColors.InkMuted)
                else TextButton(onClick = { attempt++ }) { Text("Try again") }
            } else {
                Text("${if (score == 0.0) "–" else scoreText(score)}/10", color = HarborColors.Ink, fontSize = 40.sp, fontWeight = FontWeight.Bold)
                ReviewStars(score, onChange = { value -> if (!busy) score = value })
                Text("Tap the left half of a star for a half point, then save", color = HarborColors.InkSubtle, fontSize = 12.sp)
                if (!reviewing) TextButton(onClick = { reviewing = true }, enabled = !busy) { Text("Add a review") }
                else {
                    HTextField(draft, { if (!busy) draft = it.take(HarborReviews.REVIEW_MAX) }, Modifier.fillMaxWidth(),
                        label = { Text("Share your thoughts (optional)") }, minLines = 4)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        ReviewChip(spoiler, onClick = { if (!busy) spoiler = !spoiler }, label = { Text("Contains spoilers") }, enabled = !busy)
                        Spacer(Modifier.weight(1f))
                        Text("${draft.length}/${HarborReviews.REVIEW_MAX}", color = HarborColors.InkSubtle, fontSize = 11.sp)
                    }
                }
                Button(enabled = !busy && score > 0 && dirty, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), onClick = {
                    busy = true; error = null
                    scope.launch {
                        HarborReviews.attempt { HarborReviews.save(repository, target, existing?.itemKey ?: target.itemKey, score, draft, spoiler) }
                            .onSuccess { onSaved(); onClose() }.onFailure { error = HarborReviews.error(it) }
                        busy = false
                    }
                }, colors = ButtonDefaults.buttonColors(containerColor = HarborColors.Solid, contentColor = HarborColors.OnSolid)) {
                    Text(if (busy) "Saving…" else if (existing != null) "Save changes" else "Save rating")
                }
                existing?.let { own ->
                    TextButton(enabled = !busy, onClick = {
                        busy = true; error = null
                        scope.launch {
                            HarborReviews.attempt { HarborReviews.remove(repository, own.itemKey) }
                                .onSuccess { onSaved(); onClose() }.onFailure { error = HarborReviews.error(it) }
                            busy = false
                        }
                    }) { Text("Remove rating", color = HarborColors.InkSubtle) }
                }
            }
            error?.let { Text(it, color = HarborColors.InkMuted, fontSize = 13.sp) }
        }
    }
}
