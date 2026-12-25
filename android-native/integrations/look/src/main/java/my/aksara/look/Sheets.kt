/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package my.aksara.look

import android.app.Dialog
import android.graphics.drawable.InsetDrawable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** Material's bottom sheet, made of Aksara's glass. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AksaraBottomSheet(
    onDismissRequest: () -> Unit,
    sheetState: SheetState = rememberModalBottomSheetState(),
    modifier: Modifier = Modifier,
    sheetGesturesEnabled: Boolean = true,
    flat: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    content: @Composable ColumnScope.() -> Unit,
) = ModalBottomSheet(
    onDismissRequest = onDismissRequest,
    modifier = modifier,
    sheetState = sheetState,
    sheetGesturesEnabled = sheetGesturesEnabled,
    shape = RectangleShape,
    containerColor = Color.Transparent,
    contentColor = MaterialTheme.colorScheme.onSurface,
    dragHandle = null,
    contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
) {
    Box(Modifier.fillMaxWidth().aksaraGlass(28.dp, flat, sheet = true)) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding(), content = content)
    }
}

/** Material's menu, made of Aksara's glass. */
@Composable
fun AksaraDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    radius: Dp = 24.dp,
    flat: Color = MaterialTheme.colorScheme.surfaceContainer,
    content: @Composable ColumnScope.() -> Unit,
) = DropdownMenu(
    expanded = expanded,
    onDismissRequest = onDismissRequest,
    modifier = modifier.aksaraGlass(radius, flat),
    shape = RoundedCornerShape(radius),
    containerColor = Color.Transparent,
    tonalElevation = 0.dp,
    // A shadow under clear glass would show through it as a dark patch.
    shadowElevation = 0.dp,
    content = content,
)

/** Material's dialog, made of Aksara's glass. */
@Composable
fun AksaraAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable (() -> Unit)? = null,
    title: @Composable (() -> Unit)? = null,
    text: @Composable (() -> Unit)? = null,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
) = AlertDialog(
    onDismissRequest = onDismissRequest,
    confirmButton = confirmButton,
    modifier = Modifier.aksaraGlass(28.dp, containerColor),
    dismissButton = dismissButton,
    title = title,
    text = text,
    shape = RoundedCornerShape(28.dp),
    containerColor = Color.Transparent,
    titleContentColor = MaterialTheme.colorScheme.onSurface,
    textContentColor = MaterialTheme.colorScheme.onSurface,
    tonalElevation = 0.dp,
)

/** The same glass for a dialog of Android's own views. Light and Dark keep the dialog of their theme. */
fun Dialog.useAksaraGlass(radiusDp: Float = 26f, marginDp: Float = 0f) {
    if (!AksaraLook.isGlass) return
    val density = context.resources.displayMetrics.density
    window?.setBackgroundDrawable(
        InsetDrawable(GlassSurface(radiusDp * density, density = density), (marginDp * density).roundToInt())
    )
}
