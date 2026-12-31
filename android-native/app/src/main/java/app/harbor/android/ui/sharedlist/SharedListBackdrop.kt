package app.harbor.android.ui.sharedlist

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import app.harbor.android.data.HarborProfile
import app.harbor.android.ui.HarborColors
import coil.compose.AsyncImage

/**
 * Mirrors Harbor PC: src/views/shared-list/shared-list-backdrop.tsx.
 * 65vh atmospheric backdrop: blurred banner image (scale 1.1, opacity 0.45) or diagonal
 * Elevated -> Surface -> Canvas gradient, overlaid with a vertical Canvas fade.
 */
@Composable
fun SharedListBackdrop(
    bannerUrl: String?,
    modifier: Modifier = Modifier,
) {
    val heightDp = (LocalConfiguration.current.screenHeightDp * 0.65f).dp
    val resolved = HarborProfile.image(bannerUrl)

    Box(
        modifier
            .fillMaxWidth()
            .height(heightDp)
            .clipToBounds(),
    ) {
        if (resolved != null) {
            val blurModifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Modifier.blur(48.dp)
            } else {
                Modifier
            }
            AsyncImage(
                model = resolved,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = 1.1f
                        scaleY = 1.1f
                    }
                    .then(blurModifier)
                    .alpha(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) 0.45f else 0.28f),
            )
        } else {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.linearGradient(
                            colors = listOf(
                                HarborColors.Elevated,
                                HarborColors.Surface,
                                HarborColors.Canvas,
                            ),
                        ),
                    ),
            )
        }

        // Vertical fade into Canvas (PC: from-canvas/25 via-canvas/40 to-canvas).
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to HarborColors.Canvas.copy(alpha = 0.25f),
                        0.5f to HarborColors.Canvas.copy(alpha = 0.40f),
                        1.0f to HarborColors.Canvas,
                    ),
                ),
        )
    }
}
