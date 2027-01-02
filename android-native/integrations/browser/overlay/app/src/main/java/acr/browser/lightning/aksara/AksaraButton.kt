/*
 * SPDX-License-Identifier: MPL-2.0
 */
package acr.browser.lightning.aksara

import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance

/** Material's button. On a light page it is Aksara's cream with the dark ink. */
@Composable
internal fun Button(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    val scheme = MaterialTheme.colorScheme
    androidx.compose.material3.Button(
        onClick = onClick,
        modifier = modifier,
        colors = if (scheme.background.luminance() > 0.5f) {
            ButtonDefaults.buttonColors(containerColor = scheme.primaryContainer, contentColor = scheme.onPrimaryContainer)
        } else {
            ButtonDefaults.buttonColors()
        },
        content = content,
    )
}
