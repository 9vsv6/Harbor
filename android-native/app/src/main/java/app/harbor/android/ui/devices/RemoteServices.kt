package app.harbor.android.ui.devices

import app.harbor.android.ui.theme.harborPage
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.StreamingServices
import app.harbor.android.data.devices.RemoteSession
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HarborDisplay
import app.harbor.android.ui.HarborFonts
import app.harbor.android.ui.ServiceMark
import app.harbor.android.ui.theme.HarborGlass
import app.harbor.android.ui.theme.glass
import kotlinx.serialization.json.put

/** Full-screen Services grid overlay (views/mobile/mobile-services.tsx): 3 columns on phones, 5 on tablets. */
@Composable
internal fun RemoteServicesOverlay(
    visible: Boolean,
    onBack: () -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(240)) + slideInVertically(tween(260)) { it / 16 },
        exit = fadeOut(tween(220)) + slideOutVertically(tween(220)) { it / 16 },
    ) {
        val columns = if (LocalConfiguration.current.screenWidthDp >= 600) 5 else 3
        Column(
            Modifier.fillMaxSize()
                .harborPage()
                .clickable(remember { MutableInteractionSource() }, null) {}
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                        I18n.tr("Back"),
                        tint = HarborColors.InkMuted,
                        modifier = Modifier.size(26.dp),
                    )
                }
                Text(
                    "Services",
                    color = HarborColors.Ink,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Medium,
                    fontFamily = HarborFonts.display(HarborDisplay.fontPair),
                )
            }

            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(StreamingServices.all, key = { it.key }) { service ->
                    RemoteServiceTile(service) {
                        RemoteSession.send("openService") { put("service", service.key) }
                        onBack()
                    }
                }
            }
        }
    }
}

@Composable
private fun RemoteServiceTile(
    service: StreamingServices.Service,
    onSelect: () -> Unit,
) {
    val label = I18n.tr("View {title}").replace("{title}", service.name)
    Box(
        Modifier.fillMaxWidth()
            .aspectRatio(16f / 10f)
            .heightIn(min = 44.dp)
            .glass(RoundedCornerShape(16.dp), if (HarborGlass.on) HarborColors.Elevated else HarborColors.ElevatedSolid.copy(alpha = 0.7f), HarborColors.edgeSoft(0.6f))
            .semantics {
                contentDescription = label
                role = Role.Button
            }
            .clickable(onClick = onSelect),
        contentAlignment = Alignment.Center,
    ) {
        ServiceMark(service, 22.dp, Modifier.padding(horizontal = 12.dp))
    }
}
