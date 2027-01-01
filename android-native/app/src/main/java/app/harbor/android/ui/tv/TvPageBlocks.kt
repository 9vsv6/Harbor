package app.harbor.android.ui.tv

import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.harbor.android.data.PageBlock
import app.harbor.android.data.PageBlocks
import app.harbor.android.data.PageLayout
import app.harbor.android.data.PageRows
import app.harbor.android.data.Repository
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HarborDisplay
import app.harbor.android.ui.HarborFonts

internal data class TvPageTab(val id: String, val label: String)

internal sealed interface BlockEditState {
    data object Idle : BlockEditState
    data class Choices(val blockId: String) : BlockEditState
    data class Moving(val blockId: String) : BlockEditState

    val activeBlockId: String?
        get() = when (this) {
            Idle -> null
            is Choices -> blockId
            is Moving -> blockId
        }
}

internal fun tvPageTabs(hideAnime: Boolean): List<TvPageTab> = buildList {
    add(TvPageTab("home", "Home"))
    add(TvPageTab("movies", "Movies"))
    add(TvPageTab("shows", "Shows"))
    if (!hideAnime) add(TvPageTab("anime", "Anime"))
}

internal fun resolveSelectedPage(selected: String, pages: List<TvPageTab>): String =
    if (pages.any { it.id == selected }) selected else pages.firstOrNull()?.id ?: "home"

/** Blocks shown on TV for a page: in the user's order, without the banner. */
internal fun tvVisibleBlocks(knownBlocks: List<PageBlock>, layout: PageLayout): List<PageBlock> {
    val eligible = knownBlocks.filter { it.id != PageRows.HERO }.distinctBy { it.id }
    if (eligible.isEmpty()) return emptyList()
    val byId = eligible.associateBy { it.id }
    val availableIds = eligible.map { it.id }
    return PageRows.arranged(availableIds, layout).mapNotNull { byId[it] }
}

/** Moves [blockId] one step up (-1) or down (+1) against Harbor's default order for that page. */
internal fun moveBlockStep(
    layout: PageLayout,
    knownBlocks: List<PageBlock>,
    blockId: String,
    delta: Int,
): PageLayout {
    if (delta == 0 || blockId == PageRows.HERO) return layout
    val defaultIds = knownBlocks.filter { it.id != PageRows.HERO }.map { it.id }.distinct()
    val ordered = PageRows.arranged(defaultIds, layout)
    val from = ordered.indexOf(blockId)
    if (from < 0) return layout
    val to = (from + delta).coerceIn(0, ordered.lastIndex)
    if (to == from) return layout
    return PageRows.move(layout, defaultIds, blockId, to)
}

internal fun toggleBlockHidden(layout: PageLayout, blockId: String): PageLayout =
    PageRows.toggle(layout, blockId)

/**
 * Transitions [state] on Back: returns the next state and the block id to refocus, or null when
 * Back should close the pane.
 */
internal fun handleBlockEditBack(state: BlockEditState): Pair<BlockEditState, String>? = when (state) {
    BlockEditState.Idle -> null
    is BlockEditState.Choices -> BlockEditState.Idle to state.blockId
    is BlockEditState.Moving -> BlockEditState.Idle to state.blockId
}

/**
 * Bounds held-down Up/Down repeats while moving a row so a long press steps one place at a time
 * without skipping bursts or overwhelming weak TV boxes.
 */
internal class MoveRepeatGate(
    private val minIntervalMs: Long = 110L,
    private val maxEventAgeMs: Long = 120L,
) {
    private var lastKeyCode: Int = -1
    private var lastDownTime: Long = Long.MIN_VALUE
    private var lastAcceptedAt: Long = 0L

    fun shouldAccept(
        keyCode: Int,
        repeatCount: Int,
        downTime: Long,
        eventTime: Long,
        nowMs: Long,
    ): Boolean {
        if (repeatCount > 0) {
            if (eventTime > 0L && nowMs - eventTime > maxEventAgeMs) return false
            if (keyCode == lastKeyCode && downTime == lastDownTime && nowMs - lastAcceptedAt < minIntervalMs) {
                return false
            }
        }
        lastKeyCode = keyCode
        lastDownTime = downTime
        lastAcceptedAt = nowMs
        return true
    }

    fun reset() {
        lastKeyCode = -1
        lastDownTime = Long.MIN_VALUE
        lastAcceptedAt = 0L
    }
}

/** Pixel delta to bring a visible moving row back inside the comfortable viewport band. */
internal fun scrollDeltaForVisibleItem(
    itemOffset: Int,
    itemSize: Int,
    viewportStart: Int,
    viewportEnd: Int,
    margin: Int,
): Float {
    val viewportHeight = viewportEnd - viewportStart
    if (viewportHeight <= 0) return 0f
    val clampedMargin = margin.coerceIn(0, (viewportHeight - itemSize).coerceAtLeast(0) / 2)
    val topBound = viewportStart + clampedMargin
    val bottomBound = viewportEnd - clampedMargin
    val itemEnd = itemOffset + itemSize
    return when {
        itemOffset < topBound -> (itemOffset - topBound).toFloat()
        itemEnd > bottomBound -> (itemEnd - bottomBound).toFloat()
        else -> 0f
    }
}

/** Number of fixed items above the block list in LazyColumn ("header" and "pages"). */
private const val BLOCK_LIST_OFFSET = 2

private fun isOkKeyCode(keyCode: Int): Boolean =
    keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
        keyCode == KeyEvent.KEYCODE_ENTER ||
        keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER

/**
 * TV Settings -> Home and menu -> Customize pages: reorder or hide rows on Home, Movies, Shows
 * and Anime using only the remote control.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TvPageBlocks(repository: Repository, onBack: () -> Unit) {
    val context = LocalContext.current
    val settings by repository.settings.collectAsState()
    val activeProfile by repository.activeProfile.collectAsState()
    val profileId = activeProfile?.id ?: "default"
    remember(context, profileId) { PageBlocks.open(context, profileId) }
    val knownByPage by PageBlocks.known.collectAsState()

    val pages = remember(settings.hideAnime) { tvPageTabs(settings.hideAnime) }
    var selectedPage by rememberSaveable { mutableStateOf("home") }
    val currentPage = resolveSelectedPage(selectedPage, pages)

    val layout = settings.pageLayout(currentPage)
    val knownBlocks = knownByPage[currentPage].orEmpty()
    val blocks = remember(knownBlocks, layout) { tvVisibleBlocks(knownBlocks, layout) }
    val visibleIds = remember(blocks) { blocks.mapTo(HashSet()) { it.id } }

    var editState by remember(currentPage) { mutableStateOf<BlockEditState>(BlockEditState.Idle) }
    var moveTick by remember(currentPage) { mutableIntStateOf(0) }
    var pendingRowFocus by remember(currentPage) { mutableStateOf<String?>(null) }
    var focusAfterReset by remember(currentPage) { mutableStateOf(false) }
    // Consumes the release (and hold repeats) of the OK press that ended Moving so it never reopens Choices.
    var swallowOk by remember { mutableStateOf(false) }
    val repeatGate = remember { MoveRepeatGate() }

    val listState = rememberLazyListState()
    val pageFocus = remember { mutableMapOf<String, FocusRequester>() }
    val rowFocus = remember(currentPage) { mutableMapOf<String, FocusRequester>() }
    fun pageRequester(id: String): FocusRequester = pageFocus.getOrPut(id) { FocusRequester() }
    fun rowRequester(id: String): FocusRequester = rowFocus.getOrPut(id) { FocusRequester() }

    fun closeChoices() {
        if (editState is BlockEditState.Choices) editState = BlockEditState.Idle
    }

    fun endMoving(blockId: String) {
        repeatGate.reset()
        editState = BlockEditState.Idle
        pendingRowFocus = blockId
    }

    fun stepMove(blockId: String, delta: Int) {
        var moved = false
        repository.updateSettings { current ->
            val before = current.pageLayout(currentPage)
            val after = moveBlockStep(before, knownBlocks, blockId, delta)
            if (after != before) {
                moved = true
                current.withPageLayout(currentPage, after)
            } else {
                current
            }
        }
        if (moved) moveTick++
    }

    // Never leave the pane while a line is moving or its inline choices are open.
    BackHandler(enabled = editState != BlockEditState.Idle) {
        val result = handleBlockEditBack(editState) ?: return@BackHandler
        // Before the choices go, while the ring is still on one of them.
        runCatching { rowRequester(result.second).requestFocus() }
        repeatGate.reset()
        editState = result.first
        pendingRowFocus = result.second
    }

    // Drop stale edit state if the block disappears from known blocks.
    LaunchedEffect(visibleIds, editState) {
        val activeId = editState.activeBlockId
        if (activeId != null && activeId !in visibleIds) {
            repeatGate.reset()
            editState = BlockEditState.Idle
        }
    }

    // Initial focus lands on the selected page tab.
    LaunchedEffect(Unit) {
        withFrameNanos { }; withFrameNanos { }
        runCatching { pageRequester(currentPage).requestFocus() }
    }

    // Restore focus to a specific row after closing Choices or finishing Moving.
    LaunchedEffect(pendingRowFocus) {
        val id = pendingRowFocus ?: return@LaunchedEffect
        pendingRowFocus = null
        withFrameNanos { }
        runCatching { rowRequester(id).requestFocus() }
    }

    // Reset removes the "Reset this page" row; hand focus to the last block or active page tab.
    LaunchedEffect(focusAfterReset, layout.changed) {
        if (!focusAfterReset || layout.changed) return@LaunchedEffect
        focusAfterReset = false
        withFrameNanos { }
        val lastBlock = blocks.lastOrNull()
        if (lastBlock != null) {
            val targetIndex = BLOCK_LIST_OFFSET + blocks.lastIndex
            if (listState.layoutInfo.visibleItemsInfo.none { it.index == targetIndex }) {
                listState.scrollToItem((targetIndex - 2).coerceAtLeast(0))
            }
            withFrameNanos { }
            if (runCatching { rowRequester(lastBlock.id).requestFocus() }.isSuccess) return@LaunchedEffect
        }
        withFrameNanos { }
        runCatching { pageRequester(currentPage).requestFocus() }
    }

    val density = LocalDensity.current
    val marginPx = with(density) { u(70f).toPx() }
    val movingId = (editState as? BlockEditState.Moving)?.blockId

    // Keep the ring on the moved line and scroll the list so it stays comfortably visible.
    LaunchedEffect(movingId, moveTick) {
        val id = movingId ?: return@LaunchedEffect
        val blockIndex = blocks.indexOfFirst { it.id == id }
        if (blockIndex < 0) return@LaunchedEffect
        runCatching { rowRequester(id).requestFocus() }
        withFrameNanos { }
        val itemIndex = BLOCK_LIST_OFFSET + blockIndex
        val info = listState.layoutInfo
        val visible = info.visibleItemsInfo.firstOrNull { it.index == itemIndex }
        if (visible == null) {
            listState.scrollToItem((itemIndex - 2).coerceAtLeast(0))
            withFrameNanos { }
        } else {
            val delta = scrollDeltaForVisibleItem(
                itemOffset = visible.offset,
                itemSize = visible.size,
                viewportStart = info.viewportStartOffset,
                viewportEnd = info.viewportEndOffset,
                margin = marginPx.toInt(),
            )
            if (delta != 0f) {
                listState.scrollBy(delta)
                withFrameNanos { }
            }
        }
        runCatching { rowRequester(id).requestFocus() }
    }

    Box(
        Modifier.fillMaxSize().onPreviewKeyEvent { event ->
            val native = event.nativeKeyEvent
            val code = event.key.nativeKeyCode
            val isDown = event.type == KeyEventType.KeyDown
            val isUp = event.type == KeyEventType.KeyUp

            if (swallowOk && isOkKeyCode(code)) {
                if (isDown && native.repeatCount == 0) {
                    // A brand-new press arrived without the old KeyUp: stop swallowing and let it pass.
                    swallowOk = false
                } else {
                    if (isUp) swallowOk = false
                    return@onPreviewKeyEvent true
                }
            }

            val moving = editState as? BlockEditState.Moving ?: return@onPreviewKeyEvent false
            when (code) {
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (isDown && repeatGate.shouldAccept(
                            keyCode = code,
                            repeatCount = native.repeatCount,
                            downTime = native.downTime,
                            eventTime = native.eventTime,
                            nowMs = SystemClock.uptimeMillis(),
                        )
                    ) {
                        stepMove(moving.blockId, if (code == KeyEvent.KEYCODE_DPAD_UP) -1 else 1)
                    }
                    true
                }
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> true
                else -> if (isOkKeyCode(code)) {
                    if (isDown && native.repeatCount == 0) {
                        swallowOk = true
                        endMoving(moving.blockId)
                    }
                    true
                } else {
                    false
                }
            }
        },
    ) {
        CompositionLocalProvider(LocalBringIntoViewSpec provides remember(marginPx) { tvPageScroll(marginPx, marginPx) }) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().padding(top = u(8f)),
                contentPadding = PaddingValues(start = u(4f), end = u(4f), top = u(2f), bottom = u(56f)),
                verticalArrangement = Arrangement.spacedBy(u(6f)),
            ) {
                item(key = "header") {
                    Column(
                        Modifier.widthIn(max = RowWidth).padding(bottom = u(6f)),
                        verticalArrangement = Arrangement.spacedBy(u(8f)),
                    ) {
                        Box(Modifier.onFocusChanged { if (it.hasFocus) closeChoices() }) {
                            TvSettingsBackButton(onClick = onBack)
                        }
                        Text(
                            "Customize pages",
                            color = HarborColors.Ink,
                            fontSize = s(22f),
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = HarborFonts.display(HarborDisplay.fontPair),
                        )
                        Text(
                            "Move or hide the rows on Home, Movies, Shows and Anime.",
                            color = HarborColors.InkMuted,
                            fontSize = s(9.5f),
                            lineHeight = s(14f),
                        )
                    }
                }

                item(key = "pages") {
                    Row(
                        Modifier.widthIn(max = RowWidth).fillMaxWidth().padding(bottom = u(6f)),
                        horizontalArrangement = Arrangement.spacedBy(u(5f)),
                    ) {
                        pages.forEach { tab ->
                            PageTabCell(
                                label = tab.label,
                                isSelected = tab.id == currentPage,
                                focus = pageRequester(tab.id),
                                modifier = Modifier.weight(1f),
                                onFocused = ::closeChoices,
                                onClick = {
                                    if (selectedPage != tab.id) {
                                        repeatGate.reset()
                                        editState = BlockEditState.Idle
                                        selectedPage = tab.id
                                    }
                                },
                            )
                        }
                    }
                }

                if (blocks.isEmpty()) {
                    item(key = "empty") {
                        Text(
                            "Open this page once and its rows appear here.",
                            color = HarborColors.InkSubtle,
                            fontSize = s(10f),
                            lineHeight = s(14f),
                            modifier = Modifier.widthIn(max = RowWidth).padding(vertical = u(12f)),
                        )
                    }
                } else {
                    itemsIndexed(blocks, key = { _, block -> "block:${block.id}" }) { index, block ->
                        val hidden = block.id in layout.hidden
                        val isChoices = (editState as? BlockEditState.Choices)?.blockId == block.id
                        val isMoving = movingId == block.id
                        PageBlockRow(
                            block = block,
                            hidden = hidden,
                            isChoices = isChoices,
                            isMoving = isMoving,
                            canMoveUp = index > 0,
                            canMoveDown = index < blocks.lastIndex,
                            focus = rowRequester(block.id),
                            onFocused = {
                                val current = editState
                                if (current is BlockEditState.Choices && current.blockId != block.id) {
                                    editState = BlockEditState.Idle
                                }
                            },
                            onOpenChoices = {
                                repeatGate.reset()
                                editState = BlockEditState.Choices(block.id)
                            },
                            onStartMove = {
                                runCatching { rowRequester(block.id).requestFocus() }
                                repeatGate.reset()
                                editState = BlockEditState.Moving(block.id)
                            },
                            onToggleHidden = {
                                repository.updateSettings { current ->
                                    val next = toggleBlockHidden(current.pageLayout(currentPage), block.id)
                                    current.withPageLayout(currentPage, next)
                                }
                            },
                        )
                    }
                }

                if (layout.changed) {
                    item(key = "reset") {
                        Box(
                            Modifier.padding(top = u(6f)).onFocusChanged { if (it.hasFocus) closeChoices() },
                        ) {
                            ActionRow("Reset this page", null, null) {
                                repeatGate.reset()
                                editState = BlockEditState.Idle
                                // Before this button goes: a lost ring opens the side bar.
                                blocks.lastOrNull()?.let { runCatching { rowRequester(it.id).requestFocus() } }
                                focusAfterReset = true
                                repository.updateSettings { it.withPageLayout(currentPage, PageLayout()) }
                            }
                        }
                    }
                }
            }
        }

        val hints = when (editState) {
            BlockEditState.Idle -> listOf("OK" to "Select", "Back" to "Back")
            is BlockEditState.Choices -> listOf("OK" to "Select", "Back" to "Cancel")
            is BlockEditState.Moving -> listOf("Up / Down" to "Move", "OK" to "Done")
        }
        HintBar(Modifier.align(Alignment.BottomEnd), hints = hints)
    }
}

@Composable
private fun PageTabCell(
    label: String,
    isSelected: Boolean,
    focus: FocusRequester,
    modifier: Modifier,
    onFocused: () -> Unit,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(u(5f))
    Box(
        modifier.height(u(32f)).focusRequester(focus)
            .onFocusChanged { if (it.isFocused) onFocused() }
            .semantics { selected = isSelected }
            .clip(shape)
            .background(
                when {
                    focused -> HarborColors.Ink
                    isSelected -> androidx.compose.ui.graphics.lerp(HarborColors.Rail, HarborColors.Ink, 0.22f)
                    else -> Panel
                },
            )
            .then(if (!focused && !isSelected) Modifier.border(1.dp, HarborColors.Ink.copy(alpha = 0.11f), shape) else Modifier)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = u(9f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (focused) HarborColors.Canvas else if (isSelected) HarborColors.Ink else HarborColors.InkSubtle,
            fontSize = s(9.5f),
            fontWeight = if (isSelected || focused) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PageBlockRow(
    block: PageBlock,
    hidden: Boolean,
    isChoices: Boolean,
    isMoving: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    focus: FocusRequester,
    onFocused: () -> Unit,
    onOpenChoices: () -> Unit,
    onStartMove: () -> Unit,
    onToggleHidden: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val radius = u(7f)
    val shape = RoundedCornerShape(radius)
    val density = LocalDensity.current
    val radiusPx = with(density) { radius.toPx() }
    val gapPx = with(density) { 2.dp.toPx() }

    val bg = when {
        isMoving -> HarborColors.Accent
        isChoices -> androidx.compose.ui.graphics.lerp(HarborColors.SurfaceSolid, HarborColors.ElevatedSolid, 0.82f)
        focused -> HarborColors.Ink
        else -> Panel
    }
    val baseInk = when {
        isMoving -> HarborColors.OnAccent
        !isChoices && focused -> HarborColors.Canvas
        else -> HarborColors.Ink
    }
    val titleColor = if (hidden) baseInk.copy(alpha = if (isMoving) 0.65f else 0.52f) else baseInk

    val rowModifier = Modifier
        .widthIn(max = RowWidth)
        .fillMaxWidth()
        .heightIn(min = u(38f))
        .drawBehind {
            if (!isMoving) return@drawBehind
            drawRoundRect(
                FocusStroke,
                Offset(-2 * gapPx, -2 * gapPx),
                Size(size.width + 4 * gapPx, size.height + 4 * gapPx),
                CornerRadius(radiusPx + 2 * gapPx),
            )
            drawRoundRect(
                Void,
                Offset(-gapPx, -gapPx),
                Size(size.width + 2 * gapPx, size.height + 2 * gapPx),
                CornerRadius(radiusPx + gapPx),
            )
        }
        .clip(shape)
        .background(bg)
        .then(
            when {
                isMoving -> Modifier
                isChoices -> Modifier.border(1.dp, FocusStroke.copy(alpha = 0.55f), shape)
                !focused -> Modifier.border(1.dp, HarborColors.Ink.copy(alpha = 0.11f), shape)
                else -> Modifier
            },
        )
        // The same focus target in every state: taking it away would send the ring to the top of the page.
        .focusRequester(focus)
        .onFocusChanged { if (it.isFocused) onFocused() }
        .clickable(interactionSource = source, indication = null, onClick = onOpenChoices)
        .semantics {
            if (hidden) stateDescription = I18n.tr("Hidden")
        }
        .padding(horizontal = u(12f), vertical = u(7f))

    Row(
        rowModifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(u(8f)),
    ) {
        Text(
            block.title,
            color = titleColor,
            fontSize = s(10.5f),
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )

        if (hidden) {
            val badgeBg = when {
                isMoving -> HarborColors.OnAccent.copy(alpha = 0.14f)
                !isChoices && focused -> HarborColors.Canvas.copy(alpha = 0.14f)
                else -> HarborColors.Ink.copy(alpha = 0.10f)
            }
            val badgeInk = when {
                isMoving -> HarborColors.OnAccent.copy(alpha = 0.78f)
                !isChoices && focused -> HarborColors.Canvas.copy(alpha = 0.78f)
                else -> HarborColors.InkSubtle
            }
            Text(
                "Hidden",
                color = badgeInk,
                fontSize = s(8.5f),
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(u(4f)))
                    .background(badgeBg)
                    .padding(horizontal = u(6f), vertical = u(2f)),
            )
        }

        if (isMoving) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(u(2f)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Rounded.KeyboardArrowUp,
                    null,
                    tint = HarborColors.OnAccent.copy(alpha = if (canMoveUp) 1f else 0.28f),
                    modifier = Modifier.size(u(13f)),
                )
                Icon(
                    Icons.Rounded.KeyboardArrowDown,
                    null,
                    tint = HarborColors.OnAccent.copy(alpha = if (canMoveDown) 1f else 0.28f),
                    modifier = Modifier.size(u(13f)),
                )
            }
        } else if (isChoices) {
            val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
            val moveFocus = remember(block.id) { FocusRequester() }
            val hideFocus = remember(block.id) { FocusRequester() }
            LaunchedEffect(Unit) {
                withFrameNanos { }
                runCatching { moveFocus.requestFocus() }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(u(5f)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                InlineChoiceButton(
                    label = "Move",
                    focus = moveFocus,
                    modifier = Modifier.focusProperties {
                        if (rtl) {
                            right = moveFocus
                            left = hideFocus
                        } else {
                            left = moveFocus
                            right = hideFocus
                        }
                    },
                    onClick = onStartMove,
                )
                InlineChoiceButton(
                    label = if (hidden) "Show" else "Hide",
                    focus = hideFocus,
                    modifier = Modifier.focusProperties {
                        if (rtl) {
                            right = moveFocus
                            left = hideFocus
                        } else {
                            left = moveFocus
                            right = hideFocus
                        }
                    },
                    onClick = onToggleHidden,
                )
            }
        }
    }
}

@Composable
private fun InlineChoiceButton(
    label: String,
    focus: FocusRequester,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(u(5f))
    Box(
        modifier.height(u(26f)).focusRequester(focus)
            .clip(shape)
            .background(if (focused) HarborColors.Ink else Panel)
            .then(if (!focused) Modifier.border(1.dp, Edge2, shape) else Modifier)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = u(10f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (focused) HarborColors.Canvas else HarborColors.Ink,
            fontSize = s(9f),
            fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}
