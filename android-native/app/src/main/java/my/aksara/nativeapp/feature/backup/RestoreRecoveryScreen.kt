package my.aksara.nativeapp.feature.backup

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import my.aksara.nativeapp.core.design.AksaraButton
import my.aksara.nativeapp.core.design.AksaraText

/** No restored content is composed until the old generation is whole again. */
@Composable internal fun RestoreRecoveryScreen(state:RestoreRecovery.State,retry:()->Unit) {
    // Recovery runs before persisted appearance can be trusted. This is only
    // the temporary presentation; no theme preference is written.
    SideEffect{my.aksara.nativeapp.core.design.AksaraThemeState.set("dark")}
    Column(Modifier.fillMaxSize().background(Color.Black).padding(24.dp),
        verticalArrangement=Arrangement.spacedBy(16.dp,Alignment.CenterVertically),horizontalAlignment=Alignment.CenterHorizontally) {
        AksaraText(if(state==RestoreRecovery.State.FAILED)"Backup recovery is unavailable. Your files are kept." else "Recovering backup…",
            Modifier.semantics{liveRegion=LiveRegionMode.Polite},color=Color.White)
        if(state==RestoreRecovery.State.FAILED)AksaraButton("Retry",retry,height=46.dp)
    }
}
