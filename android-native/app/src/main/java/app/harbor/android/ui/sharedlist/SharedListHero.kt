@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.harbor.android.ui.sharedlist

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.R
import app.harbor.android.data.HarborProfile
import app.harbor.android.data.ProfileAccount
import app.harbor.android.data.Repository
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HarborDisplay
import app.harbor.android.ui.HarborFonts
import coil.compose.AsyncImage

/**
 * Mirrors Harbor PC: src/views/shared-list/shared-list-hero.tsx.
 * Centered maker avatar + alias/@handle, display title, description, count,
 * and action row: ListHeart, ListShareButton, SaveListButton, View all.
 */
@Composable
fun SharedListHero(
    repository: Repository,
    actor: ProfileAccount,
    summary: HarborProfile.Summary,
    list: SharedListData,
    signedIn: Boolean,
    onOpenProfile: ((String) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val openMaker: (() -> Unit)? = onOpenProfile?.let { cb -> { cb(summary.handle) } }
    val count = list.items.size
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    val alias = summary.alias.ifBlank { summary.handle }
    val fallback = painterResource(R.drawable.stremio_default_avatar)

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        // Maker identity button (88dp avatar + alias + @handle).
        Column(
            modifier = Modifier
                .clip(CircleShape)
                .then(if (openMaker != null) Modifier.clickable(onClick = openMaker) else Modifier)
                .padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier
                    .size(88.dp)
                    .clip(CircleShape)
                    .background(HarborColors.Raised),
                contentAlignment = Alignment.Center,
            ) {
                AsyncImage(
                    model = HarborProfile.image(summary.avatarUrl),
                    contentDescription = alias,
                    contentScale = ContentScale.Crop,
                    fallback = fallback,
                    error = fallback,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    alias,
                    color = HarborColors.InkMuted,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    "@${summary.handle}",
                    color = HarborColors.InkSubtle,
                    fontSize = 13.5.sp,
                )
            }
        }

        // List title, optional description, and title count.
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                list.name.ifBlank { "Untitled list" },
                color = HarborColors.Ink,
                fontSize = if (wide) 46.sp else 36.sp,
                lineHeight = if (wide) 48.sp else 38.sp,
                fontFamily = HarborFonts.display(HarborDisplay.settings.fontPair),
                textAlign = TextAlign.Center,
            )
            list.description?.takeIf { it.isNotBlank() }?.let { desc ->
                Text(
                    desc,
                    color = HarborColors.InkMuted,
                    fontSize = 14.sp,
                    lineHeight = 22.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(max = 672.dp),
                )
            }
            Text(
                if (count == 1) "1 title" else "$count titles",
                color = HarborColors.InkSubtle,
                fontSize = 13.sp,
            )
        }

        // Action row: Heart, Share, Save to my lists, View all.
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SharedListHeart(
                actor = actor,
                handle = summary.handle,
                listId = list.id,
                initialCount = list.likeCount,
                initialLiked = list.liked,
                interactive = signedIn && !summary.isOwner,
            )
            SharedListShareButton(
                handle = summary.handle,
                listId = list.id,
                name = list.name,
            )
            if (!summary.isOwner) {
                SaveListButton(
                    repository = repository,
                    actor = actor,
                    list = list,
                )
            }
            if (openMaker != null) {
                Row(
                    Modifier
                        .height(32.dp)
                        .clip(CircleShape)
                        .background(HarborColors.Surface)
                        .border(1.dp, HarborColors.EdgeSoft, CircleShape)
                        .clickable(onClick = openMaker)
                        .padding(start = 14.dp, end = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        "View all",
                        color = HarborColors.Ink,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Icon(
                        Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = HarborColors.Ink,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}
