/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package my.aksara.look

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

/** The last button of an app's header: Aksara's Dashboard, from any app. */
@Composable
fun DashboardButton(modifier: Modifier = Modifier, tint: Color) {
    val activity = LocalActivity.current ?: return
    IconButton(onClick = { AksaraHome.dashboard(activity) }, modifier = modifier.size(48.dp)) {
        Icon(painterResource(R.drawable.aksara_dashboard), stringResource(R.string.aksara_dashboard), Modifier.size(23.dp), tint)
    }
}
