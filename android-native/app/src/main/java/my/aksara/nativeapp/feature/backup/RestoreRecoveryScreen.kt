package my.aksara.nativeapp.feature.backup

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
@Composable internal fun RestoreRecoveryScreen(state:RestoreRecovery.State,problem:String="",setAside:(()->Unit)?=null,retry:()->Unit) {
    // Recovery runs before persisted appearance can be trusted. This is only
    // the temporary presentation; no theme preference is written.
    SideEffect{my.aksara.nativeapp.core.design.AksaraThemeState.set("dark")}
    var confirming by rememberSaveable{mutableStateOf(false)}
    Column(Modifier.fillMaxSize().background(Color.Black).padding(24.dp),
        verticalArrangement=Arrangement.spacedBy(16.dp,Alignment.CenterVertically),horizontalAlignment=Alignment.CenterHorizontally) {
        AksaraText(if(state==RestoreRecovery.State.FAILED)"Backup recovery is unavailable. Your files are kept." else "Recovering backup…",
            Modifier.semantics{liveRegion=LiveRegionMode.Polite},color=Color.White)
        if(state==RestoreRecovery.State.FAILED) {
            if(problem.isNotBlank())AksaraText(problem,size=11f,color=Color.LightGray)
            AksaraButton("Retry",{confirming=false;retry()},height=46.dp)
            if(setAside==null)AksaraText("If Retry keeps failing, close Aksara completely and open it again for another way in.",color=Color.White)
            else {
                // A second exit besides clearing the app's data, which would destroy the undo copy and everything else.
                if(!confirming)AksaraButton("Start without this data",{confirming=true},height=46.dp)
                else {
                    AksaraText("The parts being restored start empty, so old and new data are never mixed. Nothing is deleted: a copy stays on this phone. Then restore your backup file again.",color=Color.White)
                    AksaraButton("Keep a copy and start",setAside,height=46.dp)
                    AksaraButton("Cancel",{confirming=false},height=46.dp)
                }
            }
        }
    }
}
