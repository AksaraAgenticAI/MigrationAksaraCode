package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.*

@Composable
internal fun AksaraVaultGate(notice:String,onUnlock:()->Unit){
    val haze=remember{HazeState()}
    CompositionLocalProvider(LocalBackdrop provides haze){
    Box(Modifier.fillMaxSize().hazeSource(haze).background(Color(0xff111216)).safeDrawingPadding().padding(28.dp),contentAlignment=Alignment.Center){
        Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(16.dp)){
            AksaraText("AKSARA VAULT",size=23f,weight=700,color=AksaraColors.gold)
            AksaraText("Akses aplikasi dikunci. Sahkan identiti menggunakan biometrik atau kunci skrin Android.",size=13f,line=19f)
            AksaraButton("Sahkan identiti",onUnlock,Modifier.fillMaxWidth(),height=45.dp)
            if(notice.isNotBlank())AksaraText(notice,size=11f,color=AksaraColors.muted)
        }
    }
    }
}
