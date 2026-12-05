package app.harbor.android.ui.profile

import androidx.compose.foundation.layout.displayCutoutPadding

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.HarborProfile
import app.harbor.android.data.ProfileAccount
import app.harbor.android.data.profileResult
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import coil.compose.AsyncImage

@Composable
internal fun ProfileActivityScreen(actor: ProfileAccount, handle: String, onBack: () -> Unit) {
    var activity by remember(handle) { mutableStateOf<List<HarborProfile.Activity>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(actor, handle, reload) {
        loading = true; error = null
        profileResult { actor.read { HarborProfile.activity(handle, it) } }.onSuccess { activity = it }.onFailure { error = it.message }
        loading = false
    }
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().background(HarborColors.Canvas).systemBarsPadding().displayCutoutPadding()) {
        ProfileBar("Activity", onBack)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            items(activity, key = { it.id }) { item -> ProfileCard(item.kind.replaceFirstChar { it.uppercase() }) {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    AsyncImage(HarborProfile.image(item.posterUrl), null, contentScale = ContentScale.Crop, modifier = Modifier.size(60.dp, 90.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(item.title, color = HarborColors.Ink, fontSize = 16.sp)
                        item.subtitle?.let { Text(it, color = HarborColors.InkMuted, fontSize = 13.sp) }
                        item.rating?.let { Text("★ $it/10", color = HarborColors.Accent, fontSize = 13.sp) }
                        Text(profileDate(item.at), color = HarborColors.InkSubtle, fontSize = 12.sp)
                    }
                }
            } }
            item {
                if (loading) CircularProgressIndicator()
                else if (activity.isEmpty() && error == null) Text("No recent activity yet", color = HarborColors.InkSubtle)
                ProfileError(error)
                if (error != null) ProfileAction("Retry") { reload++ }
            }
        }
    }
}
