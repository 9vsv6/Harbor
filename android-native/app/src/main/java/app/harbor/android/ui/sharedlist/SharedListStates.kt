package app.harbor.android.ui.sharedlist

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LayersClear
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HarborDisplay
import app.harbor.android.ui.HarborFonts

/**
 * Mirrors Harbor PC: src/views/shared-list/shared-list-states.tsx (SharedListLoading).
 */
@Composable
fun SharedListLoading(modifier: Modifier = Modifier) {
    val pulse = rememberInfiniteTransition(label = "shared-list-loading")
    val alpha by pulse.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.75f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "pulse",
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(40.dp),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(
                Modifier
                    .size(88.dp)
                    .alpha(alpha)
                    .clip(CircleShape)
                    .background(HarborColors.Elevated),
            )
            Box(
                Modifier
                    .width(160.dp)
                    .height(14.dp)
                    .alpha(alpha)
                    .clip(RoundedCornerShape(4.dp))
                    .background(HarborColors.Elevated),
            )
            Box(
                Modifier
                    .width(256.dp)
                    .height(36.dp)
                    .alpha(alpha)
                    .clip(RoundedCornerShape(8.dp))
                    .background(HarborColors.Elevated),
            )
            Box(
                Modifier
                    .width(96.dp)
                    .height(12.dp)
                    .alpha(alpha)
                    .clip(RoundedCornerShape(4.dp))
                    .background(HarborColors.Elevated),
            )
        }

        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = when {
                maxWidth >= 960.dp -> 5
                maxWidth >= 720.dp -> 4
                maxWidth >= 520.dp -> 3
                else -> 2
            }
            Column(
                Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(28.dp),
            ) {
                List(10) { it }.chunked(columns).forEach { row ->
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        row.forEach { _ ->
                            Box(
                                Modifier
                                    .weight(1f)
                                    .aspectRatio(2f / 3f)
                                    .alpha(alpha)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(HarborColors.Elevated),
                            )
                        }
                        repeat(columns - row.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

/**
 * Mirrors Harbor PC: src/views/shared-list/shared-list-states.tsx (SharedListMissing).
 */
@Composable
fun SharedListMissing(
    isError: Boolean,
    onBack: () -> Unit,
    onRetry: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val minHeight = (LocalConfiguration.current.screenHeightDp * 0.55f).dp
    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = minHeight),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Box(
            Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(HarborColors.Surface)
                .border(1.dp, HarborColors.EdgeSoft, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.LayersClear,
                contentDescription = null,
                tint = HarborColors.InkSubtle,
                modifier = Modifier.size(26.dp),
            )
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                if (isError) "Could not load this list" else "List not found",
                color = HarborColors.Ink,
                fontSize = 22.sp,
                fontFamily = HarborFonts.display(HarborDisplay.settings.fontPair),
                textAlign = TextAlign.Center,
            )
            Text(
                if (isError) "Something went wrong reaching Harbor. Check your connection and try again."
                else "This list may be private, unlisted, or no longer shared by its maker.",
                color = HarborColors.InkMuted,
                fontSize = 13.5.sp,
                lineHeight = 21.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 384.dp),
            )
        }

        Row(
            modifier = Modifier.padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .heightIn(min = 44.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(HarborColors.Surface)
                    .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(6.dp))
                    .clickable(onClick = onBack)
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("Go back", color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
            if (isError && onRetry != null) {
                Box(
                    Modifier
                        .heightIn(min = 44.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(HarborColors.Ink)
                        .clickable(onClick = onRetry)
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("Try again", color = HarborColors.Canvas, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
