/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package my.aksara.look

import android.app.Dialog
import android.graphics.drawable.InsetDrawable
import android.view.View
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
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

/** Material's short message at the bottom of a page, made of Aksara's glass. */
@Composable
fun AksaraSnackbarHost(
    hostState: SnackbarHostState,
    modifier: Modifier = Modifier,
    flat: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
) = SnackbarHost(hostState, modifier) { data ->
    val ink = MaterialTheme.colorScheme.onSurface
    Row(
        Modifier
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .widthIn(max = 560.dp)
            .fillMaxWidth()
            .aksaraGlass(24.dp, flat)
            .heightIn(min = 52.dp)
            .padding(start = 20.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            data.visuals.message,
            Modifier.weight(1f).padding(vertical = 12.dp),
            color = ink,
            style = MaterialTheme.typography.bodyMedium,
        )
        data.visuals.actionLabel?.let { label ->
            TextButton(onClick = data::performAction) { Text(label, color = ink) }
        }
    }
}

/** Keep Material motion, semantics and input handling. Only replace the visible thumb. */
@Composable
fun aksaraSwitchThumb(): (@Composable () -> Unit)? {
    if (!AksaraLook.isGlass) return null
    return { Box(Modifier.size(24.dp).aksaraGlass(12.dp, Color.Transparent, selected = true)) }
}

/** Let the shared lens behind adaptive switches show through the Material track. */
@Composable
fun aksaraSwitchColors(): SwitchColors = if (!AksaraLook.isGlass) {
    // On a light page a switch that is on is the shared cream with the dark ink.
    if (MaterialTheme.colorScheme.background.luminance() > 0.5f) SwitchDefaults.colors(
        checkedTrackColor = AksaraPalette.lightSelectedSurface,
        checkedThumbColor = AksaraPalette.lightPrimary,
    ) else SwitchDefaults.colors()
} else SwitchDefaults.colors(
    checkedThumbColor = Color.Transparent,
    checkedTrackColor = Color(0x20FFFFFF),
    checkedBorderColor = Color.Transparent,
    uncheckedThumbColor = Color.Transparent,
    uncheckedTrackColor = Color(0x10FFFFFF),
    uncheckedBorderColor = Color.Transparent,
)

/** The same glass for a dialog of Android's own views. Light and Dark keep the dialog of their theme. */
fun Dialog.useAksaraGlass(radiusDp: Float = 26f, marginDp: Float = 0f) {
    if (!AksaraLook.isGlass) return
    val density = context.resources.displayMetrics.density
    window?.setBackgroundDrawable(
        InsetDrawable(GlassSurface(radiusDp * density, density = density), (marginDp * density).roundToInt())
    )
}

/** The same glass for one of Android's own views, such as a Snackbar. Light and Dark keep the view's own ground. */
fun View.useAksaraGlass(radiusDp: Float) {
    if (!AksaraLook.isGlass) return
    val density = resources.displayMetrics.density
    background = GlassSurface(radiusDp * density, density = density)
}
