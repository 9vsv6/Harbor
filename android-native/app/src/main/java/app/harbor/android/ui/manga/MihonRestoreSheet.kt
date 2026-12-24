package app.harbor.android.ui.manga

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.SettingsBackupRestore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.manga.MangaLibraryData
import app.harbor.android.data.manga.MangaSources
import app.harbor.android.data.manga.MangaState
import app.harbor.android.data.manga.MihonBackupException
import app.harbor.android.data.manga.MihonBackupReader
import app.harbor.android.data.manga.MihonRestore
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.profile.ProfileModal
import app.harbor.android.ui.profile.ProfileModalButton
import app.harbor.android.ui.profile.ProfileModalEmpty
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The way in: pick a Mihon backup, see what's in it, restore it. */
@Composable
internal fun MihonRestoreRow(
    modifier: Modifier = Modifier,
    title: String = "Restore Mihon backup",
    body: String = "Bring your library, categories and reading progress from a .tachibk file.",
) {
    var picked by rememberSaveable { mutableStateOf<Uri?>(null) }
    // Any file: devices don't know what a .tachibk is, and grey it out when asked for a type.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) picked = uri }
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier.fillMaxWidth().clip(shape).background(HarborColors.Surface).border(1.dp, HarborColors.EdgeSoft, shape)
            .clickable { picker.launch(arrayOf("*/*")) }.padding(14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(HarborColors.Elevated), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.SettingsBackupRestore, null, tint = HarborColors.Accent, modifier = Modifier.size(21.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            app.harbor.android.ui.NewTitle(title) { Text(title, color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
            Text(body, color = HarborColors.InkMuted, fontSize = 12.5.sp, lineHeight = 17.sp)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(20.dp))
    }
    picked?.let { uri -> MihonRestoreSheet(uri) { picked = null } }
}

private sealed interface RestoreStep {
    data object Reading : RestoreStep
    data class Ready(val data: MangaLibraryData, val missing: List<String>) : RestoreStep
    data class Done(val missing: List<String>) : RestoreStep
    data class Failed(val message: String) : RestoreStep
}

@Composable
private fun MihonRestoreSheet(uri: Uri, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var step by remember(uri) { mutableStateOf<RestoreStep>(RestoreStep.Reading) }
    var restoring by remember { mutableStateOf(false) }

    LaunchedEffect(uri) {
        step = try {
            withContext(Dispatchers.IO) {
                val backup = context.contentResolver.openInputStream(uri)?.use { MihonBackupReader.read(it) } ?: throw MihonBackupException(MihonBackupException.Reason.Damaged)
                val installed = MangaSources.allProviders().mapTo(HashSet()) { it.id }
                RestoreStep.Ready(MihonRestore.convert(backup, System.currentTimeMillis()), MihonRestore.missingSources(backup, installed))
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (known: MihonBackupException) {
            RestoreStep.Failed(
                when (known.reason) {
                    MihonBackupException.Reason.NotABackup -> "This isn't a Mihon backup."
                    MihonBackupException.Reason.TooOld -> "This backup is too old. Open it in Mihon and make a new one."
                    MihonBackupException.Reason.Damaged -> "This backup is damaged and can't be read."
                },
            )
        } catch (_: Exception) {
            RestoreStep.Failed("This backup is damaged and can't be read.")
        }
    }

    ProfileModal("Restore Mihon backup", onClose, busy = restoring) {
        when (val now = step) {
            RestoreStep.Reading -> Box(Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(28.dp), color = HarborColors.Accent, strokeWidth = 2.5.dp)
            }
            is RestoreStep.Failed -> {
                ProfileModalEmpty(Icons.Rounded.ErrorOutline, "Could not restore", now.message)
                ProfileModalButton("Close", onClick = onClose)
            }
            is RestoreStep.Ready -> {
                val data = now.data
                if (data.favorites.isEmpty() && data.readChapters.isEmpty() && data.progress.isEmpty() && data.lists.isEmpty()) {
                    ProfileModalEmpty(Icons.AutoMirrored.Rounded.MenuBook, "Nothing to restore", "This backup has no manga in it.")
                    ProfileModalButton("Close", onClick = onClose)
                } else {
                    val shape = RoundedCornerShape(14.dp)
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Column(Modifier.fillMaxWidth().clip(shape).background(HarborColors.Elevated).padding(horizontal = 14.dp, vertical = 6.dp)) {
                            RestoreCount("Manga in your library", data.favorites.size)
                            RestoreCount("Categories", data.lists.size)
                            RestoreCount("Chapters read", data.readChapters.values.sumOf { it.size })
                            RestoreCount("Continue Reading", minOf(data.progress.size, MihonRestore.MAX_PROGRESS))
                            RestoreCount("Bookmarks", minOf(data.bookmarks.size, MihonRestore.MAX_BOOKMARKS))
                            RestoreCount("Tracker links", data.trackerMatches.size)
                        }
                        if (now.missing.isNotEmpty()) MissingExtensions(now.missing)
                        Text("This adds to what you have. Nothing in Harbor is removed.", color = HarborColors.InkMuted, fontSize = 13.sp, lineHeight = 18.sp)
                    }
                    ProfileModalButton("Restore", busy = restoring) {
                        restoring = true
                        scope.launch {
                            val saved = MangaState.addLibrary(data)
                            step = if (saved) RestoreStep.Done(now.missing) else RestoreStep.Failed("Harbor couldn't save it. Check your free storage.")
                            restoring = false
                        }
                    }
                }
            }
            is RestoreStep.Done -> {
                ProfileModalEmpty(Icons.Rounded.Check, "Backup restored", "Your manga is in the Library on the Manga page.")
                if (now.missing.isNotEmpty()) Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) { MissingExtensions(now.missing) }
                ProfileModalButton("Done", onClick = onClose)
            }
        }
    }
}

@Composable
private fun RestoreCount(label: String, count: Int) {
    if (count == 0) return
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = HarborColors.InkMuted, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Text("%,d".format(count), color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun MissingExtensions(names: List<String>) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(HarborColors.Accent.copy(alpha = 0.10f)).border(1.dp, HarborColors.Accent.copy(alpha = 0.35f), shape).padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Rounded.Extension, null, tint = HarborColors.Accent, modifier = Modifier.size(20.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Extensions to install", color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text("Manga from these sources open once their extension is installed.", color = HarborColors.InkMuted, fontSize = 12.5.sp, lineHeight = 17.sp)
            androidx.compose.material3.Text(names.joinToString(", ") { it.ifEmpty { app.harbor.android.i18n.I18n.tr("Unknown source") } }, color = HarborColors.Ink, fontSize = 13.sp, lineHeight = 18.sp)
        }
    }
}
