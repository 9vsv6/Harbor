package app.harbor.android.ui

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Scale

/** Behind the sources, as the release's play-picker/backdrop-layer.tsx: the episode's or title's picture, blurred into the page. */
@Composable
internal fun SourcesBackdrop(image: String?) {
    val canvas = HarborColors.Canvas
    Box(Modifier.fillMaxSize().clipToBounds()) {
        if (image != null) {
            val blurs = Build.VERSION.SDK_INT >= 31
            AsyncImage(
                // Older Androids can't blur a layer; a tiny copy stretched over the page is as soft.
                ImageRequest.Builder(LocalContext.current).data(image).size(if (blurs) 640 else 24, if (blurs) 360 else 14).scale(Scale.FILL).build(),
                null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().scale(1.05f).alpha(0.5f).then(if (blurs) Modifier.blur(40.dp) else Modifier),
            )
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to canvas.copy(alpha = 0.3f), 0.5f to canvas.copy(alpha = 0.85f), 1f to canvas)))
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to canvas.copy(alpha = 0.55f), 0.5f to Color.Transparent, 1f to canvas.copy(alpha = 0.55f))))
    }
}
