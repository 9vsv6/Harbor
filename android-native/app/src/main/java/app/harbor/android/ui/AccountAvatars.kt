package app.harbor.android.ui

import app.harbor.android.ui.theme.glass
import app.harbor.android.ui.theme.glassWindow
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Movie
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import app.harbor.android.i18n.Icon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.harbor.android.data.*
import app.harbor.android.i18n.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.*

/** PC: account/avatar-gif.ts. Native Movie preserves animation on API 26+, without a new dependency. */
@Suppress("DEPRECATION")
private class AvatarMovie(private val movie: Movie) : Drawable(), Runnable {
    private val started = android.os.SystemClock.uptimeMillis()
    override fun draw(canvas: Canvas) {
        movie.setTime(((android.os.SystemClock.uptimeMillis() - started) % movie.duration().coerceAtLeast(100)).toInt())
        val saved = canvas.save()
        val scale = maxOf(bounds.width().toFloat() / movie.width().coerceAtLeast(1), bounds.height().toFloat() / movie.height().coerceAtLeast(1))
        canvas.translate(bounds.left + (bounds.width() - movie.width() * scale) / 2, bounds.top + (bounds.height() - movie.height() * scale) / 2)
        canvas.scale(scale, scale)
        movie.draw(canvas, 0f, 0f)
        canvas.restoreToCount(saved)
        scheduleSelf(this, android.os.SystemClock.uptimeMillis() + 33)
    }
    override fun run() = invalidateSelf()
    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Deprecated("Drawable API") override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

@Suppress("DEPRECATION")
@Composable
internal fun AccountAvatarImage(url: String?, name: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var animation by remember(url) { mutableStateOf<Drawable?>(null) }
    val gif = url?.substringBefore('?')?.endsWith(".gif", true) == true || url?.startsWith("data:image/gif") == true
    LaunchedEffect(url) {
        if (gif && url != null) {
            animation = try { withContext(Dispatchers.IO) {
                val bytes = avatarBytes(context, url).first
                Movie.decodeByteArray(bytes, 0, bytes.size)?.let { AvatarMovie(it) }
            } } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled } catch (_: Exception) { null }
        }
    }
    if (animation != null) {
        AndroidView(factory = { android.widget.ImageView(it).apply { scaleType = android.widget.ImageView.ScaleType.CENTER_CROP } },
            modifier = modifier, update = { it.contentDescription = name; it.setImageDrawable(animation) },
            onRelease = { view -> view.setImageDrawable(null) })
    } else {
        val fallback = androidx.compose.ui.res.painterResource(app.harbor.android.R.drawable.stremio_default_avatar)
        coil.compose.AsyncImage(url, name, modifier, contentScale = androidx.compose.ui.layout.ContentScale.Crop, fallback = fallback, error = fallback)
    }
}

@Composable
internal fun PickerWallpaper(url: String?, dim: Int) {
    if (url != null) {
        coil.compose.AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = dim.coerceIn(0, 100) / 100f)))
    }
}

/** PC: avatar-picker/avatar-bg-control.tsx. Star uses the profile color (null); 9 presets + Custom. */
private val AvatarBgPresets = listOf(
    0xFFE4E7ECL, 0xFF94A3B8L, 0xFF6B8CC4L, 0xFF4FA8A0L, 0xFF7FB069L,
    0xFFE6B15AL, 0xFFE0876BL, 0xFFD98AA6L, 0xFF9A8AC4L,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AvatarBackgroundControl(value: Long?, onChange: (Long?) -> Unit) {
    val usingProfile = value == null
    val isPreset = value != null && AvatarBgPresets.any { it == value }
    var customOpen by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        RowText("Avatar background", "Choose the background behind transparent avatars.")
        FlowRow(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("BACKGROUND", color = HarborColors.InkSubtle, fontSize = 10.5.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.95.sp)
            Box(
                Modifier.size(28.dp).clip(RoundedCornerShape(6.dp))
                    .background(if (usingProfile) HarborColors.Accent.copy(alpha = 0.14f) else Color.Transparent)
                    .clickable { customOpen = false; onChange(null) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (usingProfile) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                    "Use your Harbor color",
                    tint = if (usingProfile) HarborColors.Accent else HarborColors.InkSubtle,
                    modifier = Modifier.size(18.dp),
                )
            }
            Box(Modifier.width(1.dp).height(16.dp).background(HarborColors.EdgeSoft))
            AvatarBgPresets.forEach { preset ->
                val active = value == preset
                Box(
                    Modifier.size(24.dp)
                        .border(if (active) 2.dp else 0.dp, if (active) HarborColors.Accent else Color.Transparent, RoundedCornerShape(6.dp))
                        .padding(if (active) 3.dp else 1.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(Color(preset))
                        .border(1.dp, Color.Black.copy(alpha = 0.15f), RoundedCornerShape(5.dp))
                        .clickable { customOpen = false; onChange(preset) },
                )
            }
            HGhostButton(onClick = { customOpen = !customOpen; if (value == null) onChange(AvatarBgPresets.first()) }) {
                Text(if (isPreset || usingProfile) "Custom" else String.format("#%06X", (value ?: 0L) and 0xFFFFFF))
            }
        }
        if (customOpen && value != null) AccountColorPicker(value, onChange)
    }
}

@Serializable
internal data class ImportedAvatar(val name: String, val url: String)
@Serializable
internal data class ImportedAvatarPack(val id: String, val name: String, val items: List<ImportedAvatar>)

/** PC: lib/avatars/pack-json.ts and packs.ts. JSON/ZIP imports are bounded and never extract paths. */
internal object AccountAvatarPacks {
    private val serializer = ListSerializer(ImportedAvatarPack.serializer())
    fun load(context: android.content.Context): List<ImportedAvatarPack> = runCatching {
        Net.json.decodeFromString(serializer, java.io.File(context.filesDir, "avatar-packs.json").readText())
    }.getOrDefault(emptyList())
    fun save(context: android.content.Context, packs: List<ImportedAvatarPack>) {
        val file = android.util.AtomicFile(java.io.File(context.filesDir, "avatar-packs.json"))
        val stream = file.startWrite()
        try { stream.write(Net.json.encodeToString(serializer, packs).toByteArray()); file.finishWrite(stream) }
        catch (e: Exception) { file.failWrite(stream); throw e }
    }
    suspend fun import(context: android.content.Context, uri: android.net.Uri): ImportedAvatarPack = withContext(Dispatchers.IO) {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytesBounded(48 * 1024 * 1024) } ?: error("Could not open pack.")
        val files = mutableMapOf<String, ByteArray>()
        val text = if (bytes.size > 2 && bytes[0] == 80.toByte() && bytes[1] == 75.toByte()) {
            var total = 0
            java.util.zip.ZipInputStream(bytes.inputStream()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entry.isDirectory) continue
                    require(files.size < 512) { "Too many files in pack." }
                    val data = zip.readBytesBounded(8 * 1024 * 1024)
                    total += data.size
                    require(total <= 32 * 1024 * 1024) { "Pack is too large." }
                    files[entry.name.replace('\\', '/')] = data
                }
            }
            files.entries.firstOrNull { it.key.endsWith(".json", true) }?.value?.toString(Charsets.UTF_8) ?: error("Pack is missing its JSON manifest.")
        } else bytes.toString(Charsets.UTF_8)
        val root = Net.json.parseToJsonElement(text) as? JsonObject ?: error("That file is not an avatar pack.")
        require((root["harborAvatarPack"] as? JsonPrimitive)?.intOrNull == 1) { "This pack needs a supported harborAvatarPack version (1)." }
        fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull
        val sets = listOf(root) + (root["sets"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val items = sets.flatMap { set -> (set["items"] as? JsonArray).orEmpty().mapNotNull { raw ->
            val obj = raw as? JsonObject
            val source = (raw as? JsonPrimitive)?.contentOrNull ?: obj?.str("data") ?: obj?.str("url") ?: obj?.str("file") ?: return@mapNotNull null
            val url = when {
                source.startsWith("https://") || source.startsWith("http://") || source.startsWith("data:image/") -> source
                else -> {
                    val data = files[source] ?: files.entries.firstOrNull { it.key.endsWith("/$source") }?.value ?: error("Missing image in pack.")
                    val gif = data.size > 3 && data[0] == 71.toByte() && data[1] == 73.toByte()
                    "data:image/${if (gif) "gif" else "webp"};base64," + android.util.Base64.encodeToString(data, android.util.Base64.NO_WRAP)
                }
            }
            ImportedAvatar(obj?.str("name") ?: source.substringAfterLast('/').substringBeforeLast('.').take(40), url)
        } }
        require(items.isNotEmpty() && items.size <= 512) { "Packs must contain between 1 and 512 images." }
        ImportedAvatarPack(java.util.UUID.randomUUID().toString(), root.str("name") ?: "Imported pack", items)
    }

    /** PC: avatar-picker/avatar-catalog-modal.tsx folder import via Android SAF OpenDocumentTree. */
    suspend fun importFolder(context: android.content.Context, treeUri: android.net.Uri): ImportedAvatarPack = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val treeDocId = android.provider.DocumentsContract.getTreeDocumentId(treeUri)
        val folderName = runCatching {
            val docUri = android.provider.DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId)
            resolver.query(docUri, arrayOf(android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Imported folder"
        val childrenUri = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId)
        val items = mutableListOf<ImportedAvatar>()
        var total = 0
        val cols = arrayOf(
            android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
        resolver.query(childrenUri, cols, null, null, null)?.use { cursor ->
            while (cursor.moveToNext() && items.size < 512) {
                val docId = cursor.getString(0) ?: continue
                val name = cursor.getString(1) ?: "Avatar ${items.size + 1}"
                val mime = cursor.getString(2).orEmpty()
                if (!mime.startsWith("image/")) continue
                val itemUri = android.provider.DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                val data = resolver.openInputStream(itemUri)?.use { it.readBytesBounded(8 * 1024 * 1024) } ?: continue
                total += data.size
                require(total <= 32 * 1024 * 1024) { "Folder is too large (max 32 MB)." }
                val outMime = when {
                    data.size > 3 && data[0] == 71.toByte() && data[1] == 73.toByte() -> "image/gif"
                    data.size > 8 && data[0] == 0x89.toByte() && data[1] == 80.toByte() -> "image/png"
                    data.size > 3 && data[0] == 0xFF.toByte() && data[1] == 0xD8.toByte() -> "image/jpeg"
                    else -> "image/webp"
                }
                val b64 = "data:$outMime;base64," + android.util.Base64.encodeToString(data, android.util.Base64.NO_WRAP)
                val label = name.substringBeforeLast('.').replace(Regex("[_-]+"), " ").trim().take(40).ifEmpty { "Avatar ${items.size + 1}" }
                items += ImportedAvatar(label, b64)
            }
        }
        require(items.isNotEmpty()) { "No images found in that folder." }
        ImportedAvatarPack(java.util.UUID.randomUUID().toString(), folderName.take(40), items)
    }

    /** PC: lib/avatars/pack-json.ts avatarPackToJson & packFileName. */
    fun toJson(pack: ImportedAvatarPack): String {
        val obj = buildJsonObject {
            put("harborAvatarPack", 1)
            put("name", pack.name)
            put("items", buildJsonArray {
                pack.items.forEach { item ->
                    add(buildJsonObject {
                        put("name", item.name)
                        put("data", item.url)
                    })
                }
            })
        }
        return Net.json.encodeToString(JsonObject.serializer(), obj)
    }

    fun fileName(pack: ImportedAvatarPack): String {
        val slug = pack.name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(40).ifEmpty { "avatar-pack" }
        return "$slug.harbor-avatars.json"
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AvatarLibraryDialog(current: String?, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var packs by remember { mutableStateOf(emptyList<ImportedAvatarPack>()) }
    LaunchedEffect(context) { packs = withContext(Dispatchers.IO) { AccountAvatarPacks.load(context) } }
    var selected by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) scope.launch {
        busy = true; error = null
        try {
            val pack = AccountAvatarPacks.import(context, uri)
            val next = packs + pack
            withContext(Dispatchers.IO) { AccountAvatarPacks.save(context, next) }
            packs = next; selected = pack.id
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (e: Exception) { error = e.message ?: "Could not import pack." }
        finally { busy = false }
    } }
    val importFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> if (uri != null) scope.launch {
        busy = true; error = null
        try {
            val pack = AccountAvatarPacks.importFolder(context, uri)
            val next = packs + pack
            withContext(Dispatchers.IO) { AccountAvatarPacks.save(context, next) }
            packs = next; selected = pack.id
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (e: Exception) { error = e.message ?: "Could not import folder." }
        finally { busy = false }
    } }
    var exportingPack by remember { mutableStateOf<ImportedAvatarPack?>(null) }
    val exportPackDoc = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val pack = exportingPack
        exportingPack = null
        if (uri != null && pack != null) scope.launch {
            busy = true; error = null
            try {
                withContext(Dispatchers.IO) {
                    val portable = pack.copy(items = pack.items.map { item ->
                        if (item.url.startsWith("file:") || item.url.startsWith("content:")) {
                            val (bytes, mime) = avatarBytes(context, item.url)
                            item.copy(url = "data:$mime;base64," + android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP))
                        } else item
                    })
                    val json = AccountAvatarPacks.toJson(portable)
                    context.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                        ?: error("Could not write pack file.")
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (e: Exception) { error = e.message ?: "Could not export pack." }
            finally { busy = false }
        }
    }
    val importImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) scope.launch {
        busy = true; error = null
        try {
            val url = accountAvatarFile(context, uri)
            val entry = ImportedAvatar("Upload ${System.currentTimeMillis() % 10000}", url)
            val existing = packs.firstOrNull { it.id == "uploads" }
            val uploads = ImportedAvatarPack("uploads", "Uploads", (existing?.items.orEmpty()) + entry)
            val next = listOf(uploads) + packs.filterNot { it.id == "uploads" }
            withContext(Dispatchers.IO) { AccountAvatarPacks.save(context, next) }
            packs = next; selected = "uploads"
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (e: Exception) { error = e.message ?: "Could not import image." }
        finally { busy = false }
    } }
    val bundled = remember(context) { harborAvatars(context).map { ImportedAvatar(it.substringAfterLast('/').substringBeforeLast('.').replace('_', ' '), it) } }
    val all = if (selected.isEmpty()) bundled else packs.firstOrNull { it.id == selected }?.items.orEmpty()
    val matches = all.filter { it.name.contains(query.trim(), true) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.safeDrawingPadding().imePadding().padding(16.dp).widthIn(max = 680.dp).fillMaxWidth().heightIn(max = 700.dp)
            .glassWindow(RoundedCornerShape(12.dp), HarborColors.Canvas, HarborColors.EdgeSoft).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Choose an avatar", color = HarborColors.Ink, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
            OptionScale(listOf("" to "Harbor (${bundled.size})") + packs.map { it.id to "${it.name} (${it.items.size})" }, { it == selected }) { selected = it }
            HTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Search") }, singleLine = true)
            LazyVerticalGrid(columns = GridCells.Adaptive(64.dp), modifier = Modifier.weight(1f, fill = false).heightIn(max = 400.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(matches.size) { index -> val avatar = matches[index]
                    Box(Modifier.size(64.dp).border(3.dp, if (current == avatar.url) HarborColors.Accent else Color.Transparent, CircleShape).padding(3.dp).glass(CircleShape, HarborColors.Elevated).clickable { onPick(avatar.url) }) {
                        AccountAvatarImage(avatar.url, avatar.name, Modifier.fillMaxSize())
                    }
                }
            }
            if (matches.isEmpty()) Text("No matches.", color = HarborColors.InkSubtle, fontSize = 13.5.sp)
            error?.let { Text(it, color = Color(0xFFE5484D)) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HGhostButton(enabled = !busy, onClick = { import.launch("*/*") }) { Text(if (busy) "Importing…" else "Import pack") }
                HGhostButton(enabled = !busy, onClick = { importFolder.launch(null) }) { Text("Import folder") }
                HGhostButton(enabled = !busy, onClick = { importImage.launch("image/*") }) { Text("Import image") }
                val activePack = packs.firstOrNull { it.id == selected }
                if (activePack != null) {
                    HGhostButton(enabled = !busy, onClick = {
                        exportingPack = activePack
                        exportPackDoc.launch(AccountAvatarPacks.fileName(activePack))
                    }) { Text("Export pack") }
                    HLinkButton(enabled = !busy, onClick = { scope.launch {
                        val next = packs.filterNot { it.id == selected }
                        try { withContext(Dispatchers.IO) { AccountAvatarPacks.save(context, next) }; packs = next; selected = "" }
                        catch (_: Exception) { error = "Could not remove pack." }
                    } }) { Text("Remove pack") }
                }
                HGhostButton(onClick = onDismiss) { Text("Done") }
            }
        }
    }
}
