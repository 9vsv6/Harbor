package app.harbor.android.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.SheetState
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.PopupProperties

/*
 * Material's menus, sheets and questions as Harbor uses them: the same as ever, and made of glass under the glass theme.
 * Import these rather than Material's own, so none is left behind as a painted box.
 */

@Composable
fun DropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset(0.dp, 0.dp),
    scrollState: ScrollState = rememberScrollState(),
    properties: PopupProperties = PopupProperties(focusable = true),
    shape: Shape = MenuDefaults.shape,
    containerColor: Color = MenuDefaults.containerColor,
    tonalElevation: Dp = MenuDefaults.TonalElevation,
    shadowElevation: Dp = MenuDefaults.ShadowElevation,
    border: BorderStroke? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val glass = HarborGlass.on
    androidx.compose.material3.DropdownMenu(
        expanded, onDismissRequest, if (glass) Modifier.glassWindow(shape, containerColor).then(modifier) else modifier, offset, scrollState, properties, shape,
        if (glass) Color.Transparent else containerColor, if (glass) 0.dp else tonalElevation, if (glass) 0.dp else shadowElevation, border.takeIf { !glass }, content,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModalBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(),
    shape: Shape = BottomSheetDefaults.ExpandedShape,
    containerColor: Color = BottomSheetDefaults.ContainerColor,
    contentColor: Color = contentColorFor(containerColor),
    scrimColor: Color = BottomSheetDefaults.ScrimColor,
    dragHandle: @Composable (() -> Unit)? = { BottomSheetDefaults.DragHandle() },
    content: @Composable ColumnScope.() -> Unit,
) {
    if (!HarborGlass.on) return androidx.compose.material3.ModalBottomSheet(
        onDismissRequest, modifier, sheetState, shape = shape, containerColor = containerColor, contentColor = contentColor, scrimColor = scrimColor, dragHandle = dragHandle, content = content,
    )
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest, modifier, sheetState, shape = shape, containerColor = Color.Transparent, contentColor = contentColor, scrimColor = scrimColor.copy(alpha = scrimColor.alpha * 0.7f),
        // The pane holds the handle and runs on under the navigation bar.
        dragHandle = null, contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
    ) {
        Column(Modifier.fillMaxWidth().glassWindow(shape, containerColor).windowInsetsPadding(BottomSheetDefaults.windowInsets)) {
            dragHandle?.let { handle -> Column(Modifier.align(Alignment.CenterHorizontally)) { handle() } }
            content()
        }
    }
}

@Composable
fun AlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: @Composable (() -> Unit)? = null,
    icon: @Composable (() -> Unit)? = null,
    title: @Composable (() -> Unit)? = null,
    text: @Composable (() -> Unit)? = null,
    shape: Shape = AlertDialogDefaults.shape,
    containerColor: Color = AlertDialogDefaults.containerColor,
    iconContentColor: Color = AlertDialogDefaults.iconContentColor,
    titleContentColor: Color = AlertDialogDefaults.titleContentColor,
    textContentColor: Color = AlertDialogDefaults.textContentColor,
    tonalElevation: Dp = AlertDialogDefaults.TonalElevation,
    properties: DialogProperties = DialogProperties(),
) {
    val glass = HarborGlass.on
    androidx.compose.material3.AlertDialog(
        onDismissRequest, confirmButton, if (glass) modifier.glassWindow(shape, containerColor) else modifier, dismissButton, icon, title, text, shape,
        if (glass) Color.Transparent else containerColor, iconContentColor, titleContentColor, textContentColor, if (glass) 0.dp else tonalElevation, properties,
    )
}
