package app.harbor.android.ui

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import app.harbor.android.R
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import app.harbor.android.data.HarborSocial
import app.harbor.android.data.IMDB_IMPORT_HINT
import app.harbor.android.data.LETTERBOXD_IMPORT_HINT
import app.harbor.android.data.Net
import app.harbor.android.data.RatingImportProblem
import app.harbor.android.data.RatingImportSource
import app.harbor.android.data.RatingPreview
import app.harbor.android.data.RatingWriteProgress
import app.harbor.android.data.Repository
import app.harbor.android.data.TmdbImportCredentials
import app.harbor.android.data.WatchlistDirection
import app.harbor.android.data.WatchlistPreview
import app.harbor.android.data.WatchlistTransfer
import app.harbor.android.data.WatchlistWriteResult
import app.harbor.android.data.fetchRatingRows
import app.harbor.android.data.ratingPreview
import app.harbor.android.data.readHarborRatingScores
import app.harbor.android.data.readRatingFile
import app.harbor.android.data.resolveImportRatings
import app.harbor.android.data.traktTransferError
import app.harbor.android.data.writeImportedRatings
import app.harbor.android.i18n.Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun ImportRatingsSettings(repository: Repository) {
    val profile by repository.activeProfile.collectAsState()
    val harbor by repository.accounts.harbor.collectAsState()
    var open by remember(profile?.id, harbor?.user?.id) { mutableStateOf(false) }
    SettingsSection("Import ratings", "Imported ratings are saved to your profile.") {
        HButton(onClick = { open = true }) { Text("Import ratings") }
    }
    if (open) key(profile?.id, harbor?.user?.id) { RatingsImportDialog(repository, harbor?.user?.id) { open = false } }
}

private enum class RatingImportStep { Input, Read, Match, Preview, Write, Done, Cancelled, Error }

@Composable
internal fun RatingsImportDialog(repository: Repository, userId: String?, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val trackers by repository.trackers.collectAsState()
    val tmdbKey by repository.tmdbKey.collectAsState()
    val owner = remember(repository) { repository.loadedProfileId }
    var source by remember { mutableStateOf<RatingImportSource?>(null) }
    var step by remember { mutableStateOf(RatingImportStep.Input) }
    var job by remember { mutableStateOf<Job?>(null) }
    var stop by remember { mutableStateOf(false) }
    var file by remember { mutableStateOf<Uri?>(null) }
    var fileName by remember { mutableStateOf<String?>(null) }
    var firstKey by remember { mutableStateOf("") }
    var secondKey by remember { mutableStateOf("") }
    var fetched by remember { mutableStateOf(0) }
    var rated by remember { mutableStateOf(0) }
    var matched by remember { mutableStateOf(0) }
    var processed by remember { mutableStateOf(0) }
    var preview by remember { mutableStateOf<RatingPreview?>(null) }
    var write by remember { mutableStateOf(RatingWriteProgress()) }
    var replace by remember { mutableStateOf(true) }
    var kept by remember { mutableStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            file = uri
            fileName = "Export selected"
            scope.launch {
                val name = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                            ?.use { if (it.moveToFirst()) it.getString(0) else null }
                    }.getOrNull()
                }
                if (file == uri && !name.isNullOrBlank()) fileName = name
            }
        }
    }

    fun guard() {
        if (repository.loadedProfileId != owner || repository.accounts.harbor.value?.user?.id != userId) {
            throw CancellationException("Harbor profile changed")
        }
    }

    fun reset() {
        source = null
        file = null
        fileName = null
        firstKey = ""
        secondKey = ""
        stop = false
        preview = null
        replace = true
        kept = 0
        write = RatingWriteProgress()
        step = RatingImportStep.Input
    }

    fun read(selected: RatingImportSource) {
        if (job?.isActive == true) return
        val document = file
        val apiKey = firstKey
        val credentials = secondKey
        val metadataKey = tmdbKey
        fetched = 0
        rated = 0
        matched = 0
        processed = 0
        error = null
        stop = false
        step = RatingImportStep.Read
        job = scope.launch {
            try {
                guard()
                val tmdb = if (selected == RatingImportSource.Tmdb) TmdbImportCredentials.parse(apiKey, credentials) else null
                val rows = if (selected.fromFile) {
                    withContext(Dispatchers.IO) {
                        val uri = document ?: throw RatingImportProblem("Choose your export first.")
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            readRatingFile(selected, input) { coroutineContext.ensureActive() }
                        } ?: throw RatingImportProblem("Couldn't read that export. Choose the file again.")
                    }
                } else {
                    fetchRatingRows(selected, repository, apiKey, tmdb, ::guard) { fetched = it }
                }
                fetched = rows.scanned
                rated = rows.ratings.size
                guard()
                step = RatingImportStep.Match
                val matches = resolveImportRatings(rows.ratings, metadataKey, tmdb) { count, done ->
                    guard()
                    matched = count
                    processed = done
                }
                val local = repository.shelves.value.ratings
                val remote = if (matched == 0) emptyMap() else readHarborRatingScores(repository, ::guard)
                guard()
                preview = withContext(Net.parseDispatcher) { ratingPreview(rows, matches, local, remote) }
                firstKey = ""
                secondKey = ""
                step = RatingImportStep.Preview
            } catch (cancelled: CancellationException) {
                step = RatingImportStep.Cancelled
                throw cancelled
            } catch (failure: Exception) {
                error = importError(selected, failure)
                step = RatingImportStep.Error
            }
        }
    }

    fun save(plan: RatingPreview) {
        if (step != RatingImportStep.Preview || job?.isActive == true) return
        stop = false
        step = RatingImportStep.Write
        job = scope.launch {
            try {
                guard()
                val local = repository.shelves.value.ratings
                val items = plan.selected(replace).filter { item -> replace || item.aliases.none { it in local } }
                kept = plan.items.size - items.size
                write = writeImportedRatings(repository, items, ::guard, { stop }) { write = it }
                step = if (stop) RatingImportStep.Cancelled else RatingImportStep.Done
            } catch (cancelled: CancellationException) {
                step = RatingImportStep.Cancelled
                throw cancelled
            } catch (_: Exception) {
                write = write.copy(note = "That import did not go through. Try again.")
                step = RatingImportStep.Done
            }
        }
    }

    fun cancel() {
        when (step) {
            RatingImportStep.Read, RatingImportStep.Match -> {
                step = RatingImportStep.Cancelled
                job?.cancel()
            }
            RatingImportStep.Write -> stop = true
            else -> close()
        }
    }

    val selected = source
    val plan = preview
    TransferDialog(selected?.let { "Import from ${it.label}" } ?: "Import ratings", ::cancel) {
        when {
            userId == null -> {
                TransferText("Sign in to your Harbor account first. Imported ratings are saved to your profile.")
                HGhostButton(onClick = close) { Text("Done") }
            }
            step == RatingImportStep.Read || step == RatingImportStep.Match || step == RatingImportStep.Write -> {
                TransferText(when (step) {
                    RatingImportStep.Read -> "Reading your ratings from ${selected?.label.orEmpty()}"
                    RatingImportStep.Match -> "Matching titles to Harbor"
                    else -> "Saving to your profile"
                })
                val total = if (step == RatingImportStep.Write) write.total else rated
                val done = if (step == RatingImportStep.Write) write.written + write.failed else processed
                if (step == RatingImportStep.Read || total == 0) LinearProgressIndicator(Modifier.fillMaxWidth())
                else LinearProgressIndicator(progress = { (done.toFloat() / total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                TransferText("Found $fetched · Matched $matched · Saved ${write.written}")
                write.note?.let { TransferText(it) }
                HGhostButton(onClick = ::cancel, enabled = !stop) { Text(if (stop) "Cancelling" else "Cancel import") }
            }
            step == RatingImportStep.Preview && plan != null -> {
                TransferText("Found ${plan.scanned} · Matched ${plan.items.size}")
                TransferText("New ratings · ${plan.additions}")
                if (plan.unchanged.isNotEmpty()) TransferText("Already rated the same · ${plan.unchanged.size}")
                if (plan.conflicts.isNotEmpty()) {
                    ToggleRow("Replace existing ratings", "If you already rated a title, the imported score replaces it.", replace) { replace = it }
                    val conflicts = remember(plan) { plan.items.filter { it.key in plan.conflicts } }
                    TransferPreviewGroup(if (replace) "Existing ratings to replace" else "Existing ratings to keep", conflicts.size) { index ->
                        val item = conflicts[index]
                        "${item.rating.title} · ${plan.conflicts[item.key]} → ${item.rating.score}"
                    }
                }
                RatingBreakdown(plan)
                TransferActions {
                    HButton(onClick = { save(plan) }, enabled = plan.additions > 0 || (replace && plan.conflicts.isNotEmpty())) { Text("Continue") }
                    HGhostButton(onClick = ::reset) { Text(if (plan.items.isEmpty()) "Pick another source" else "Cancel") }
                }
            }
            step == RatingImportStep.Done || step == RatingImportStep.Cancelled -> {
                val cancelled = step == RatingImportStep.Cancelled
                TransferText(when {
                    cancelled -> "Import cancelled"
                    write.written > 0 -> "Imported ${write.written} ratings from ${selected?.label.orEmpty()}"
                    else -> "Nothing was imported"
                })
                if (cancelled) TransferText(if (write.written > 0) "${write.written} ratings were saved before you stopped." else "No ratings were saved to your account.")
                if (write.local > write.written) TransferText("${write.local - write.written} ratings were saved on this device only.")
                if (kept > 0) TransferText("Existing ratings kept · $kept")
                if (plan != null && !cancelled) RatingBreakdown(plan)
                if (write.failed > 0) TransferText("Failed to save · ${write.failed}")
                write.failedTitles.forEach { TransferText(it) }
                write.note?.let { TransferText(it) }
                TransferActions {
                    HButton(onClick = close) { Text("Done") }
                    HGhostButton(onClick = ::reset) { Text("Import from another source") }
                }
            }
            step == RatingImportStep.Error -> {
                TransferText(error ?: "That import did not go through. Try again.")
                TransferActions {
                    if (selected != null) HButton(onClick = { read(selected) }) { Text("Try again") }
                    HGhostButton(onClick = ::reset) { Text("Pick another source") }
                }
            }
            selected == null -> {
                TransferText("If you already rated a title, the imported score replaces it.")
                for (option in RatingImportSource.entries) {
                    val blocked = option.blocked(trackers, tmdbKey)
                    // views/ratings/import/source-list.tsx: logo and coverage share one hit target.
                    Row(
                        Modifier.fillMaxWidth().alpha(if (blocked == null) 1f else 0.45f)
                            .clip(RoundedCornerShape(8.dp)).background(HarborColors.Canvas.copy(alpha = 0.4f))
                            .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(8.dp))
                            .clickable(enabled = blocked == null) { source = option; if (option.fromSession) read(option) }
                            .heightIn(min = 60.dp).padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        val logo = when (option) {
                            RatingImportSource.Trakt -> R.drawable.logo_trakt
                            RatingImportSource.Simkl -> R.drawable.logo_simkl
                            RatingImportSource.AniList -> R.drawable.logo_anilist
                            RatingImportSource.Mal -> R.drawable.logo_mal
                            RatingImportSource.Letterboxd -> R.drawable.logo_letterboxd
                            RatingImportSource.Tmdb -> R.drawable.logo_tmdb
                            RatingImportSource.MdbList -> R.drawable.logo_mdblist_card
                            else -> null
                        }
                        Box(Modifier.size(36.dp).clip(androidx.compose.foundation.shape.CircleShape).background(HarborColors.Surface), contentAlignment = Alignment.Center) {
                            if (logo != null) Image(painterResource(logo), null, Modifier.size(22.dp))
                            else Text("IMDb", color = androidx.compose.ui.graphics.Color.Black, fontSize = 9.sp, fontWeight = FontWeight.Black,
                                modifier = Modifier.clip(RoundedCornerShape(2.dp)).background(androidx.compose.ui.graphics.Color(0xFFF5C518)).padding(horizontal = 3.dp, vertical = 2.dp))
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(option.label, color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text(blocked ?: option.description, color = HarborColors.InkSubtle, fontSize = 12.sp)
                        }
                        if (blocked == null) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(16.dp))
                    }
                }
            }
            else -> {
                if (selected.fromFile) {
                    HGhostButton(onClick = { picker.launch(arrayOf("text/*", "application/zip", "application/octet-stream")) }) {
                        Text(fileName ?: "Choose export")
                    }
                    TransferText(if (selected == RatingImportSource.Imdb) IMDB_IMPORT_HINT else LETTERBOXD_IMPORT_HINT)
                } else {
                    val tmdb = selected == RatingImportSource.Tmdb
                    SecretField(if (tmdb) "TMDB API key (v3)" else "MDBList API key", firstKey) { firstKey = it }
                    if (tmdb) SecretField("Session ID or v4 access token", secondKey) { secondKey = it }
                    TransferText(if (tmdb) {
                        "Both come from your TMDB account settings. The read only token on the API page cannot see your ratings."
                    } else {
                        "Copy it from mdblist.com/preferences. It is used for this import only, never stored."
                    })
                }
                TransferActions {
                    HButton(
                        onClick = { read(selected) },
                        enabled = if (selected.fromFile) file != null else firstKey.isNotBlank() || secondKey.isNotBlank(),
                    ) { Text("Start import") }
                    HGhostButton(onClick = ::reset) { Text("Back") }
                }
            }
        }
    }
}

private fun importError(source: RatingImportSource, error: Exception): String {
    if (error is RatingImportProblem) return error.message.orEmpty()
    return when ((error as? Net.HttpError)?.code ?: (error as? HarborSocial.ApiError)?.status) {
        401, 403 -> if (source.fromSession && error !is HarborSocial.ApiError) "Sign-in expired. Reconnect ${source.label} in Settings and try again."
            else "Harbor rejected the session. Sign in again and retry."
        429 -> "The service is rate limiting Harbor. Wait a minute and try again."
        else -> "That import did not go through. Try again."
    }
}

@Composable
private fun RatingBreakdown(plan: RatingPreview) {
    if (plan.skipped > 0) TransferText("Skipped, not rated or not supported · ${plan.skipped}")
    if (plan.unmatched > 0) TransferText("Could not be matched · ${plan.unmatched}")
    if (plan.manga > 0) TransferText("Manga cannot be matched to a Harbor title yet, so ${plan.manga} were left out.")
    if (plan.unmatchedTitles.isNotEmpty()) {
        TransferText("Harbor could not find these")
        plan.unmatchedTitles.forEach { TransferText(it) }
        if (plan.unmatched > plan.unmatchedTitles.size) TransferText("and ${plan.unmatched - plan.unmatchedTitles.size} more")
    }
}

@Composable
private fun SecretField(label: String, value: String, update: (String) -> Unit) {
    TransferText(label)
    HTextField(value, update, modifier = Modifier.fillMaxWidth(), singleLine = true, visualTransformation = PasswordVisualTransformation())
}

@Composable
internal fun WatchlistTransferSettings(repository: Repository) {
    val profile by repository.activeProfile.collectAsState()
    val provider by repository.accounts.shared.collectAsState()
    val stremio by repository.account.collectAsState()
    val nuvio by repository.accounts.nuvio.collectAsState()
    val slot by repository.accounts.nuvioSlot.collectAsState()
    val isNuvio = provider.provider == "nuvio"
    val signIn = when {
        isNuvio && nuvio.session == null -> "Sign in to Nuvio first so Harbor knows which watchlist to sync."
        !isNuvio && stremio == null -> "Sign in to Stremio first so Harbor knows which watchlist to sync."
        else -> null
    }
    key(profile?.id, provider.provider, if (isNuvio) nuvio.session?.userId to slot else stremio) {
        WatchlistTransferControls(repository, signIn)
    }
}

@Composable
private fun WatchlistTransferControls(repository: Repository, signIn: String?) {
    val scope = rememberCoroutineScope()
    var transfer by remember { mutableStateOf<WatchlistTransfer?>(null) }
    var loading by remember { mutableStateOf<WatchlistDirection?>(null) }
    var plan by remember { mutableStateOf<WatchlistPreview?>(null) }
    var running by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(WatchlistWriteResult()) }
    var result by remember { mutableStateOf<String?>(null) }

    fun prepare(direction: WatchlistDirection) {
        if (loading != null || plan != null || running || signIn != null) return
        loading = direction
        progress = WatchlistWriteResult()
        result = null
        scope.launch {
            try {
                val current = WatchlistTransfer(repository)
                plan = current.preview(direction)
                transfer = current
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                result = if (direction == WatchlistDirection.Export && error !is Net.HttpError) "Couldn't read your watchlist. Try again."
                else traktTransferError(error)
            } finally {
                loading = null
            }
        }
    }

    fun apply(preview: WatchlistPreview, writer: WatchlistTransfer) {
        if (running || plan !== preview || transfer !== writer || signIn != null) return
        running = true
        scope.launch {
            try {
                val outcome = writer.write(preview) { progress = it }
                val bits = buildList {
                    add(if (preview.direction == WatchlistDirection.Export) "Sent ${outcome.added} to Trakt" else "Added ${outcome.added} to your Harbor watchlist")
                    if (preview.skippedAnime > 0) add("skipped ${preview.skippedAnime} anime")
                    val alreadyThere = preview.existing.size + outcome.existing
                    val otherSkipped = preview.skipped.size - preview.skippedAnime
                    if (alreadyThere > 0) add("$alreadyThere already there")
                    if (otherSkipped > 0) add("skipped $otherSkipped other titles")
                    if (outcome.unmatched > 0) add("${outcome.unmatched} not matched")
                    if (outcome.failed > 0) add("${outcome.failed} failed to save")
                }
                result = bits.joinToString(" · ")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                result = "The active account or profile changed. Start the transfer again."
            } finally {
                running = false
                plan = null
                transfer = null
            }
        }
    }

    SettingsSection("Move your watchlist", "Copy your Harbor watchlist over to Trakt, or pull your Trakt watchlist into Harbor.") {
        val ready = signIn == null && loading == null && plan == null && !running
        // settings/trakt-panel/watchlist-sync.tsx: two described rows with trailing actions.
        WatchlistTransferRow("Export to Trakt", "Send every title in your Harbor watchlist up to Trakt. Safe to run again, Trakt skips anything it already has.") {
            HButton(enabled = ready, onClick = { prepare(WatchlistDirection.Export) }) {
                Icon(Icons.Rounded.Upload, null, Modifier.size(18.dp))
                Text("Export")
            }
        }
        WatchlistTransferRow("Import from Trakt", "Pull every title on your Trakt watchlist into Harbor. Anything already saved is left alone.") {
            HGhostButton(enabled = ready, onClick = { prepare(WatchlistDirection.Import) }) {
                Icon(Icons.Rounded.Download, null, Modifier.size(18.dp))
                Text("Import")
            }
        }
        if (signIn != null || loading != null || plan != null || result != null) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(HarborColors.Elevated).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                signIn?.let { TransferText(it) }
                if (loading != null) TransferText("Reading watchlists…")
                val preview = plan
                val writer = transfer
                if (preview != null && writer != null) {
                    if (running) {
                        TransferText(if (preview.direction == WatchlistDirection.Export) "Sending to Trakt…" else "Importing ${progress.processed} / ${preview.additions.size}")
                    } else {
                        val count = preview.additions.size
                        TransferText(when {
                            count == 0 && preview.existing.isEmpty() && preview.skipped.isEmpty() ->
                                if (preview.direction == WatchlistDirection.Export) "Your watchlist is empty, nothing to send."
                                else "Your Trakt watchlist is empty, nothing to import."
                            preview.direction == WatchlistDirection.Export -> "Add $count titles from your Harbor watchlist to Trakt? Trakt skips any it already has."
                            else -> "Add $count titles from your Trakt watchlist to Harbor?"
                        })
                        if (preview.skippedAnime > 0) TransferText("${preview.skippedAnime} anime titles will be left out (Trakt has no IDs for them).")
                        TransferPreviewGroup("Will be added", preview.additions.size) { preview.additions[it].name }
                        TransferPreviewGroup("Already there", preview.existing.size) { preview.existing[it] }
                        TransferPreviewGroup("Skipped", preview.skipped.size) { preview.skipped[it] }
                        TransferActions {
                            if (count > 0) HButton(onClick = { apply(preview, writer) }) { Text("Continue") }
                            HGhostButton(onClick = { plan = null; transfer = null }) { Text(if (count > 0) "Cancel" else "Done") }
                        }
                    }
                }
                result?.let {
                    TransferText(it)
                    progress.issue?.let { issue -> TransferText(issue) }
                    progress.failedTitles.forEach { title -> TransferText(title) }
                    HGhostButton(onClick = { result = null }) { Text("Done") }
                }
            }
        }
    }
}

@Composable
private fun TransferPreviewGroup(label: String, count: Int, titleAt: (Int) -> String) {
    var expanded by remember { mutableStateOf(false) }
    TransferText("$label · $count")
    for (index in 0 until minOf(count, 5)) TransferText(titleAt(index).ifBlank { "Unknown title" })
    if (count > 5) HGhostButton(onClick = { expanded = true }) { Text("View all $count") }
    if (expanded) {
        Dialog(onDismissRequest = { expanded = false }) {
            Column(
                Modifier.fillMaxWidth().background(HarborColors.Canvas, RoundedCornerShape(16.dp)).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(label, color = HarborColors.Ink, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                LazyColumn(
                    Modifier.heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.55f).dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(count) { index -> TransferText(titleAt(index).ifBlank { "Unknown title" }) }
                }
                HGhostButton(onClick = { expanded = false }) { Text("Done") }
            }
        }
    }
}

@Composable
private fun TransferDialog(title: String, dismiss: () -> Unit, content: @Composable () -> Unit) {
    // views/ratings/import/import-modal.tsx: elevated 520 px sheet with an explicit close action.
    TrackerModal(title, dismiss, importStyle = true, content = content)
}

@Composable
private fun WatchlistTransferRow(title: String, body: String, action: @Composable () -> Unit) {
    Column {
        RowRule()
        BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 16.dp)) {
            if (maxWidth < 500.dp) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                RowText(title, body)
                action()
            } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                RowText(title, body, Modifier.weight(1f))
                action()
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TransferActions(content: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

@Composable
private fun TransferText(text: String) {
    Text(text, color = HarborColors.InkMuted, fontSize = 14.sp)
}
