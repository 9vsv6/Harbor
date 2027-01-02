package app.harbor.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import app.harbor.android.ui.theme.glass
import app.harbor.android.i18n.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import app.harbor.android.i18n.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.R
import app.harbor.android.data.Profile

/** The phone's sections, in the bottom bar's order unless you arranged them (BarSections). [id] is PC's nav id. */
enum class PhoneSection(val id: String, val label: String, val glyph: Int) {
    Home("home", "Home", R.drawable.nav_home),
    Discover("discover", "Discover", R.drawable.nav_explore),
    Movies("movies", "Movies", R.drawable.nav_movies),
    Shows("shows", "Shows", R.drawable.nav_tv),
    Anime("anime", "Anime", R.drawable.nav_anime),
    Manga("manga", "Manga", R.drawable.nav_manga),
    Ebooks("ebook", "eBooks", R.drawable.nav_ebook),
    Catalogs("catalogs", "Catalogs", R.drawable.nav_catalogs),
    Plugins("plugins", "Plugins", R.drawable.set_puzzle),
    Live("live", "Live TV", R.drawable.nav_live),
    Library("library", "Library", R.drawable.nav_library),
    Calendar("calendar", "Calendar", R.drawable.nav_calendar),
    Collections("collections", "Collections", R.drawable.nav_collections),
    Downloads("downloads", "Downloads", R.drawable.nav_download),
    Devices("devices", "Your Devices", R.drawable.nav_devices),
}

/** The top bar's height under the status bar. */
val PhoneSectionBarHeight = 56.dp

/** A second tap on the open section in the bottom bar: the page scrolls back to its top. */
object PhoneTopTap {
    val taps = kotlinx.coroutines.flow.MutableStateFlow(0)
}

/** What the phone's top bar does: open Search, and open the menu under your picture. */
class PhoneActions(val onSearch: () -> Unit, val onAccount: () -> Unit)

val LocalPhoneActions = androidx.compose.runtime.staticCompositionLocalOf<PhoneActions?> { null }

/** A phone held sideways: the section pill, drawn in the middle of the top bar instead of at the bottom. */
val LocalPhoneTabs = androidx.compose.runtime.staticCompositionLocalOf<(@Composable () -> Unit)?> { null }

/**
 * The phone's top bar: Search and your picture (Library, Downloads, Calendar,
 * Settings) at the right. Over the hero it sits on a soft shade; once the page scrolls past the hero
 * it takes the page colour.
 */
@Composable
fun PhoneTopBar(solid: Boolean, modifier: Modifier = Modifier) {
    val actions = LocalPhoneActions.current
    // An upright tablet has the room: Search and your picture are a little bigger there.
    val tablet = tabletLayout()
    val touch = if (tablet) 48.dp else 44.dp
    val repo = (androidx.compose.ui.platform.LocalContext.current.applicationContext as app.harbor.android.HarborApp).repository
    val profile = repo.activeProfile.collectAsState().value
    // No bar behind them (the user's pick): Search and your picture float over the hero, with no
    // circle behind Search either (the user's pick).
    Box(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().height(PhoneSectionBarHeight).padding(start = 18.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // No "Harbor" word (the user's pick): Search and your picture only, and sideways the sections
            // in the middle (Nuvio's landscape phone), clear of Search on the right.
            val tabs = LocalPhoneTabs.current
            if (tabs != null) Box(Modifier.weight(1f).padding(start = 88.dp, end = 12.dp), contentAlignment = Alignment.Center) { tabs() }
            else Spacer(Modifier.weight(1f))
            // PC gives a kids profile no search.
            if (app.harbor.android.data.KidsFilter.activeKid == null) Box(
                Modifier.size(touch).clip(RoundedCornerShape(50)).clickable { actions?.onSearch?.invoke() },
                contentAlignment = Alignment.Center,
            ) { Icon(painterResource(R.drawable.nav_search), "Search", tint = HarborColors.Ink, modifier = Modifier.size(if (tablet) 28.dp else 23.dp)) }
            Spacer(Modifier.width(8.dp))
            Box {
                Box(
                    Modifier.size(touch).clip(RoundedCornerShape(50)).clickable { actions?.onAccount?.invoke() },
                    contentAlignment = Alignment.Center,
                ) { ProfileAvatar(profile, if (tablet) 38.dp else 30.dp) }
                // Outside the round tap area, which would cut its corner off.
                val waiting = app.harbor.android.data.notifications.NotificationCenter.state.collectAsState().value.waiting
                UnreadBadge(waiting, Modifier.align(Alignment.TopEnd))
                if (waiting <= 0 && SettingsNews.waiting()) NewDot(Modifier.align(Alignment.TopEnd).padding(top = 4.dp, end = 4.dp))
            }
        }
    }
}

/** One of your streaming services, as a tile under Home's banner. */
class ServiceTile(val name: String, val logo: String, val tint: Color, val onOpen: () -> Unit)

/** Your streaming services, three to a row, each opening what's on it. */
@Composable
fun ServiceTiles(tiles: List<ServiceTile>, modifier: Modifier = Modifier) {
    androidx.compose.foundation.layout.Column(modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        tiles.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { t ->
                    Box(
                        Modifier.weight(1f).height(54.dp).clip(RoundedCornerShape(12.dp))
                            .background((if (t.tint == Color.White) HarborColors.Tint.copy(alpha = 0.16f) else t.tint.copy(alpha = 0.55f)).compositeOver(HarborColors.Surface))
                            .border(1.dp, HarborColors.Ink.copy(alpha = 0.10f), RoundedCornerShape(12.dp))
                            .clickable(onClick = t.onOpen),
                        contentAlignment = Alignment.Center,
                    ) {
                        coil.compose.AsyncImage(
                            "file:///android_asset/${t.logo}", t.name, contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                            colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(if (t.tint == Color.White) HarborColors.Tint else Color.White),
                            modifier = Modifier.fillMaxWidth(0.62f).height(22.dp),
                        )
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}


/** One row of the account menu. */
class AccountItem(val label: String, val glyph: Int, val count: Int = 0, val isNew: Boolean = false, val onClick: () -> Unit)

/**
 * The menu that drops from your picture in the top bar: who's watching, which opens your profile page ([onProfile];
 * none for a kids profile), with Switch beside it, then Library,
 * Downloads, Calendar and Settings. The page dims behind it; a tap outside or Back closes it.
 */
@Composable
fun AccountMenu(profile: Profile?, items: List<AccountItem>, onProfile: (() -> Unit)?, onSwitch: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    BackHandler(onBack = onDismiss)
    // A phone held sideways: the rows in two columns, so they all show without scrolling.
    val sideways = androidx.compose.ui.platform.LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp && it.screenHeightDp < 600 }
    Box(
        modifier.fillMaxSize().background(Color(0x73000000))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
    ) {
        Column(
            // It ends above the floating tab bar, so the bar never covers its last rows (a phone held sideways).
            Modifier.align(Alignment.TopEnd).statusBarsPadding().displayCutoutPadding().navigationBarsPadding()
                .padding(end = 12.dp, top = PhoneSectionBarHeight - 4.dp, bottom = LocalBarInset.current + 8.dp).width(if (sideways) 440.dp else 236.dp)
                .glass(RoundedCornerShape(18.dp), HarborColors.Elevated, HarborColors.EdgeSoft, floats = true)
                // Taps on the card stay on the card.
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                // Scrolls when it doesn't fit (a phone held sideways cut Settings off at the bottom).
                .verticalScroll(androidx.compose.foundation.rememberScrollState())
                .padding(vertical = 6.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().height(56.dp).clickable(onClickLabel = app.harbor.android.i18n.I18n.tr(if (onProfile != null) "View my profile" else "Switch")) { onDismiss(); (onProfile ?: onSwitch)() }.padding(start = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ProfileAvatar(profile, 32.dp)
                Text(profile?.name ?: "Profile", color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Box(Modifier.fillMaxHeight().clickable { onDismiss(); onSwitch() }.padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                    Text("Switch", color = HarborColors.InkSubtle, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(HarborColors.EdgeSoft))
            @Composable fun Item(item: AccountItem, modifier: Modifier) {
                Row(
                    modifier.clickable { onDismiss(); item.onClick() }.padding(horizontal = 16.dp, vertical = if (sideways) 11.dp else 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Icon(painterResource(item.glyph), null, tint = HarborColors.InkMuted, modifier = Modifier.size(21.dp))
                    Text(item.label, color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, modifier = Modifier.weight(1f))
                    if (item.isNew) NewTag()
                    UnreadBadge(item.count)
                }
            }
            if (sideways) items.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth()) {
                    pair.forEach { Item(it, Modifier.weight(1f)) }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            } else items.forEach { Item(it, Modifier.fillMaxWidth()) }
        }
    }
}

/** How tall the phone's floating tab bar is (0 where it isn't shown): lists leave this much room at their end. */
val LocalBarInset = androidx.compose.runtime.compositionLocalOf { 0.dp }

/** What the radio's bar takes from the screen's foot, for pages the tab bar doesn't float over: 0 while it's off. */
val LocalRadioRoom = androidx.compose.runtime.compositionLocalOf { 0.dp }
