package app.harbor.android.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backspace
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Shield
import app.harbor.android.i18n.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.harbor.android.data.*
import app.harbor.android.i18n.Text
import app.harbor.android.ui.theme.HarborGlass
import app.harbor.android.ui.theme.glass
import app.harbor.android.ui.theme.glassWindow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle

internal val KID_AVATARS = (1..5).map { "file:///android_asset/kids/avatars/kid-$it.webp" }
private val KID_AGES = listOf(3, 5, 7, 9, 12)
private val KID_CURFEWS = listOf(
    "No limit" to null,
    "30 min" to 30,
    "1 hour" to 60,
    "1½ hr" to 90,
    "2 hr" to 120,
    "3 hr" to 180,
)
private val OceanTop = Color(0xFF42AECB)
private val OceanMid = Color(0xFF1F7FA6)
private val OceanDeep = Color(0xFF0D4F73)
private val OceanBorder = Color(0xFF6BC5CA)

/** PC: profile-picker/kid-toggle.tsx. Ocean gradient card + pill switch. */
@Composable
internal fun KidToggle(value: KidConfig?, onChange: (KidConfig?) -> Unit) {
    val on = value != null
    val border by animateColorAsState(if (on) OceanBorder.copy(alpha = 0.6f) else HarborColors.EdgeSoft, tween(300), label = "kid border")
    Box(
        Modifier.fillMaxWidth()
            .then(
                if (on) Modifier.clip(RoundedCornerShape(16.dp)).background(Brush.verticalGradient(listOf(OceanTop, OceanMid, OceanDeep))).border(1.dp, border, RoundedCornerShape(16.dp))
                else Modifier.glass(RoundedCornerShape(16.dp), if (HarborGlass.on) HarborColors.Surface else HarborColors.Canvas.copy(alpha = 0.4f), border),
            )
            .clickable { onChange(if (on) null else KidConfig()) }
            .padding(16.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Kids profile", color = if (on) Color.White else HarborColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "A safe, simple space: kid-friendly titles, big art, one-tap play, and a watch-time limit.",
                    color = if (on) Color.White.copy(alpha = 0.85f) else HarborColors.InkMuted,
                    fontSize = 14.sp, lineHeight = 20.sp,
                )
            }
            Box(
                Modifier.width(48.dp).height(28.dp).clip(CircleShape)
                    .background(if (on) Color.White.copy(alpha = 0.9f) else HarborColors.Ink.copy(alpha = 0.2f))
                    .padding(4.dp),
            ) {
                Box(
                    Modifier.size(20.dp).align(if (on) Alignment.CenterEnd else Alignment.CenterStart)
                        .clip(CircleShape).background(if (on) OceanDeep else HarborColors.Ink.copy(alpha = 0.55f)),
                )
            }
        }
    }
}

/** PC: profile-picker/kids-setup-panel.tsx. Bundled kids avatars, age level, daily curfew, parent PIN. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KidsSetupPanel(
    avatar: String?,
    onAvatar: (String) -> Unit,
    kid: KidConfig,
    onKid: (KidConfig) -> Unit,
    parentPin: String,
    onParentPin: (String) -> Unit,
    hasExistingPin: Boolean,
) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(Brush.verticalGradient(listOf(Color(0xFF2F9EC0), Color(0xFF1C789F), Color(0xFF0C4A6E))))
            .border(1.dp, OceanBorder.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("PICK AN AVATAR", color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                KID_AVATARS.forEachIndexed { idx, src ->
                    val on = avatar == src
                    Box(Modifier.size(64.dp).clickable { onAvatar(src) }) {
                        Box(
                            Modifier.fillMaxSize().clip(CircleShape).background(Color.White.copy(alpha = 0.2f))
                                .border(if (on) 3.5.dp else 2.dp, if (on) Color.White else Color.White.copy(alpha = 0.4f), CircleShape),
                        ) {
                            AccountAvatarImage(src, app.harbor.android.i18n.I18n.tr("Kids avatar ${idx + 1}"), Modifier.fillMaxSize())
                        }
                        if (on) Box(
                            Modifier.align(Alignment.BottomEnd).size(24.dp).clip(CircleShape).background(Color.White),
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Rounded.Check, null, tint = Color(0xFF0C4A6E), modifier = Modifier.size(14.dp)) }
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("AGE LEVEL", color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                KID_AGES.forEach { age ->
                    KidSetupPill(label = "$age", selected = kid.age == age) { onKid(kid.copy(age = age)) }
                }
            }
            Text("Sets the age level for the kids space.", color = Color.White.copy(alpha = 0.9f), fontSize = 14.sp)
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.Schedule, null, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(15.dp))
                Text("DAILY WATCH TIME", color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                KID_CURFEWS.forEach { (label, mins) ->
                    KidSetupPill(label = label, selected = kid.curfewMinutes == mins) { onKid(kid.copy(curfewMinutes = mins)) }
                }
            }
            Text(
                "Stops playback when the daily limit is reached. A parent PIN lets you allow more time.",
                color = Color.White.copy(alpha = 0.9f), fontSize = 14.sp, lineHeight = 20.sp,
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.Lock, null, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(15.dp))
                Text("PARENT PIN", color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
            }
            HTextField(
                value = parentPin,
                onValueChange = { onParentPin(it.filter(Char::isDigit).take(4)) },
                modifier = Modifier.width(180.dp),
                label = { Text(if (hasExistingPin) "New PIN (optional)" else "4-digit PIN") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                visualTransformation = PasswordVisualTransformation(),
            )
            Text(
                if (hasExistingPin) "Leave blank to keep your existing parent PIN, or enter 4 digits to change it."
                else "Required to leave this kids profile or allow more watch time.",
                color = Color.White.copy(alpha = 0.9f), fontSize = 13.5.sp, lineHeight = 19.sp,
            )
        }
    }
}

@Composable
private fun KidSetupPill(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(10.dp))
            .background(if (selected) Color.White else Color.White.copy(alpha = 0.16f))
            .border(1.dp, if (selected) Color.White else Color.White.copy(alpha = 0.3f), RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (selected) Color(0xFF0C4A6E) else Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** PC: components/parental-pin-modal.tsx (kids = true ocean theme). */
@Composable
internal fun ParentalPinDialog(
    title: String = "Grown-ups only",
    subtitle: String = "Ask a grown-up to enter the parent PIN.",
    onDismiss: () -> Unit,
    onVerify: suspend (String) -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val shake = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()

    fun submit(code: String) {
        if (busy || code.length != 4) return
        scope.launch {
            busy = true; error = null
            try { onVerify(code); onDismiss() }
            catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (e: Exception) {
                error = e.message ?: "Wrong PIN"
                pin = ""
                for (offset in listOf(-12f, 12f, -8f, 8f, 0f)) shake.animateTo(offset, tween(55))
            } finally { busy = false }
        }
    }

    fun tap(digit: String) {
        if (busy || pin.length >= 4) return
        error = null
        val next = pin + digit
        pin = next
        if (next.length == 4) submit(next)
    }

    Dialog(onDismissRequest = { if (!busy) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.safeDrawingPadding().padding(20.dp).widthIn(max = 380.dp).fillMaxWidth()
                .then(
                    if (HarborGlass.on) Modifier.glassWindow(RoundedCornerShape(24.dp), Color.Transparent)
                    else Modifier.clip(RoundedCornerShape(24.dp))
                        .background(Brush.verticalGradient(listOf(OceanTop, OceanMid, OceanDeep)))
                        .border(1.dp, OceanBorder.copy(alpha = 0.6f), RoundedCornerShape(24.dp)),
                )
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("PARENTAL CONTROLS", color = Color.White.copy(alpha = 0.78f), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.8.sp)
                Text(title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                Text(subtitle, color = Color.White.copy(alpha = 0.88f), fontSize = 13.5.sp, textAlign = TextAlign.Center)
            }
            Column(
                Modifier.graphicsLayer { translationX = shake.value },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    repeat(4) { i ->
                        val filled = pin.length > i
                        Box(
                            Modifier.size(if (filled) 15.dp else 14.dp).clip(CircleShape)
                                .background(if (filled) Color.White else Color.Transparent)
                                .border(1.5.dp, if (filled) Color.White else Color.White.copy(alpha = 0.45f), CircleShape),
                        )
                    }
                }
                error?.let { Text(it, color = Color(0xFFFDE68A), fontSize = 12.5.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center) }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9")).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            row.forEach { d ->
                                Box(
                                    Modifier.size(54.dp).clip(CircleShape)
                                        .background(Color.White.copy(alpha = if (!busy) 0.16f else 0.08f))
                                        .border(1.dp, Color.White.copy(alpha = 0.3f), CircleShape)
                                        .clickable(enabled = !busy) { tap(d) },
                                    contentAlignment = Alignment.Center,
                                ) { Text(d, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold) }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Spacer(Modifier.size(54.dp))
                        Box(
                            Modifier.size(54.dp).clip(CircleShape)
                                .background(Color.White.copy(alpha = if (!busy) 0.16f else 0.08f))
                                .border(1.dp, Color.White.copy(alpha = 0.3f), CircleShape)
                                .clickable(enabled = !busy) { tap("0") },
                            contentAlignment = Alignment.Center,
                        ) { Text("0", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold) }
                        Box(
                            Modifier.size(54.dp).clip(CircleShape)
                                .background(Color.White.copy(alpha = if (!busy && pin.isNotEmpty()) 0.16f else 0.08f))
                                .border(1.dp, Color.White.copy(alpha = 0.3f), CircleShape)
                                .clickable(enabled = !busy && pin.isNotEmpty()) { error = null; pin = pin.dropLast(1) },
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Rounded.Backspace, "Delete", tint = Color.White, modifier = Modifier.size(18.dp)) }
                    }
                }
            }
            Box(
                Modifier.clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.14f))
                    .clickable(enabled = !busy, onClick = onDismiss).padding(horizontal = 20.dp, vertical = 10.dp),
            ) { Text(if (busy) "Verifying…" else "Cancel", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium) }
        }
    }
}

/** Detail page maturity gate when a kids profile attempts to open a blocked title. */
@Composable
internal fun KidsDetailGate(age: Int, onBack: () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(OceanTop, OceanMid, OceanDeep)))
            .clickable {},
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.safeDrawingPadding().padding(32.dp).widthIn(max = 420.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(Modifier.size(64.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Shield, null, tint = Color.White, modifier = Modifier.size(32.dp))
            }
            Text("Grown-ups only", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            Text(
                "This title is outside the age $age+ limit for this kids profile.",
                color = Color.White.copy(alpha = 0.9f), fontSize = 15.sp, lineHeight = 22.sp, textAlign = TextAlign.Center,
            )
            Box(
                Modifier.clip(RoundedCornerShape(12.dp)).background(Color.White)
                    .clickable(onClick = onBack).padding(horizontal = 24.dp, vertical = 12.dp),
            ) { Text("Go back", color = OceanDeep, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
        }
    }
}

/** PC: views/player.tsx daily watch-time curfew guard for kids profiles. */
@Composable
internal fun KidsCurfewOverlay(repository: Repository, playing: Boolean, onPause: () -> Unit, onResume: () -> Unit, onExit: () -> Unit) {
    val context = LocalContext.current
    val kid = KidsFilter.activeKid ?: return
    val limitMin = kid.curfewMinutes ?: return
    val key = KidsFilter.activeKidKey
    val shared by repository.accounts.shared.collectAsState()
    var exceeded by remember(key, limitMin) { mutableStateOf(false) }
    var askPin by remember(key) { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val isPlaying by rememberUpdatedState(playing)
    LaunchedEffect(key, limitMin, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            exceeded = withContext(Dispatchers.IO) { KidsCurfew.isExceeded(context, key, kid) }
            while (true) {
                val count = isPlaying && !exceeded
                delay(1_000L)
                val rec = withContext(Dispatchers.IO) {
                    if (count && isPlaying) KidsCurfew.addSeconds(context, key, 1) else KidsCurfew.load(context, key)
                }
                exceeded = !rec.unlocked && rec.seconds >= limitMin * 60
            }
        }
    }
    LaunchedEffect(exceeded, playing) { if (exceeded) onPause() }

    if (exceeded) {
        Box(
            Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(OceanTop, OceanMid, OceanDeep)))
                .clickable {},
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier.safeDrawingPadding().padding(32.dp).widthIn(max = 420.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Box(Modifier.size(64.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Schedule, null, tint = Color.White, modifier = Modifier.size(32.dp))
                }
                Text("Time's up for today!", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                Text(
                    "The daily watch-time limit ($limitMin min) has been reached. Ask a grown-up to allow more time.",
                    color = Color.White.copy(alpha = 0.9f), fontSize = 15.sp, lineHeight = 22.sp, textAlign = TextAlign.Center,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(
                        Modifier.clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.18f))
                            .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                            .clickable(onClick = onExit).padding(horizontal = 20.dp, vertical = 12.dp),
                    ) { Text("Exit", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
                    if (shared.kidParentPinHash != null) Box(
                        Modifier.clip(RoundedCornerShape(12.dp)).background(Color.White)
                            .clickable { askPin = true }.padding(horizontal = 20.dp, vertical = 12.dp),
                    ) { Text("Allow more time", color = OceanDeep, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
                }
            }
        }
    }

    if (askPin) {
        val hasParentPin = repository.accounts.shared.collectAsState().value.kidParentPinHash != null
        if (hasParentPin) {
            ParentalPinDialog(
                title = "Allow more time",
                subtitle = "Enter the parent PIN to unlock playback for today.",
                onDismiss = { askPin = false },
            ) { pin ->
                repository.verifyKidParentPin(pin)
                withContext(Dispatchers.IO) { KidsCurfew.unlockToday(context, key) }
                exceeded = false
                onResume()
            }
        } else {
            LaunchedEffect(key) { askPin = false }
        }
    }
}
