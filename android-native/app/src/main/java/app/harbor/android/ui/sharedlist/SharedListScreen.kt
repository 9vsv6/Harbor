package app.harbor.android.ui.sharedlist

import app.harbor.android.ui.theme.harborPage
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import app.harbor.android.i18n.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import app.harbor.android.data.Meta
import app.harbor.android.data.ProfileAccount
import app.harbor.android.data.Repository
import app.harbor.android.ui.HarborColors

/**
 * Full-screen Shared List view.
 * Mirrors Harbor PC: src/views/shared-list.tsx.
 */
@Composable
fun SharedListScreen(
    repository: Repository,
    handle: String,
    listId: String,
    onBack: () -> Unit,
    onOpenProfile: ((String) -> Unit)? = null,
    onOpenMeta: ((Meta) -> Unit)? = null,
) {
    BackHandler(onBack = onBack)
    val harbor by repository.accounts.harbor.collectAsState()
    val viewerId = harbor?.user?.id
    val signedIn = harbor != null
    val actor = remember(repository, viewerId, repository.loadedProfileId) { ProfileAccount(repository) }
    val bundle = rememberSharedList(repository, handle, listId, viewerId)
    val topSpacer = (LocalConfiguration.current.screenHeightDp * 0.12f).dp.coerceIn(64.dp, 136.dp)

    Box(
        Modifier
            .fillMaxSize()
            .harborPage(),
    ) {
        SharedListBackdrop(bannerUrl = bundle.summary?.bannerUrl)

        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                .navigationBarsPadding()
                .displayCutoutPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                Modifier
                    .widthIn(max = 1024.dp)
                    .fillMaxWidth()
                    .padding(start = 24.dp, end = 24.dp, top = topSpacer, bottom = 96.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(48.dp),
            ) {
                when (bundle.status) {
                    SharedListStatus.Loading -> SharedListLoading()
                    SharedListStatus.Error -> SharedListMissing(
                        isError = true,
                        onBack = onBack,
                        onRetry = bundle.reload,
                    )
                    SharedListStatus.Missing -> SharedListMissing(
                        isError = false,
                        onBack = onBack,
                    )
                    SharedListStatus.Ready -> {
                        val summary = bundle.summary
                        val list = bundle.list
                        if (summary != null && list != null) {
                            SharedListHero(
                                repository = repository,
                                actor = actor,
                                summary = summary,
                                list = list,
                                signedIn = signedIn,
                                onOpenProfile = onOpenProfile,
                            )
                            SharedListPosters(
                                items = list.items,
                                onOpenMeta = onOpenMeta,
                            )
                        }
                    }
                }
            }
        }

        // Floating back button over the atmospheric backdrop.
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .displayCutoutPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(HarborColors.Canvas.copy(alpha = 0.55f)),
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = HarborColors.Ink,
                )
            }
        }
    }
}
