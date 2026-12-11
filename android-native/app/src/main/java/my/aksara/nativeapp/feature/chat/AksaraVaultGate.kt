package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import my.aksara.nativeapp.core.design.*

@Composable
internal fun AksaraVaultGate(notice:String,onUnlock:()->Unit){
    val context=LocalContext.current
    val appearance=remember(context.applicationContext){AksaraAppearanceController(context)}
    val photo=rememberAksaraWallpaperPhoto(appearance)
    val haze=remember{HazeState()}
    CompositionLocalProvider(LocalAksaraAppearance provides appearance,LocalAksaraWallpaperPhoto provides photo,
        LocalBackdrop provides haze,LocalFluidityEnabled provides true){
        Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){
            ChatWallpaper(Modifier.fillMaxSize().hazeSource(haze),ocean=true)
            AksaraGlassSurface(Modifier.safeDrawingPadding().padding(horizontal=21.dp).widthIn(max=600.dp).fillMaxWidth()
                .aksaraModalEntrance(),radius=AksaraModalStyle.radius,blur=AksaraModalStyle.blur,
                role=LiquidGlassRole.Modal,border=Color.Transparent){
                Column(Modifier.fillMaxWidth().padding(AksaraSpacing.dialogPadding),
                    horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(12.dp)){
                    AksaraIcon("shield",Modifier.size(32.dp),AksaraUnifiedGlass.primary)
                    AksaraRoleText("Aksara Vault",AksaraTypeRole.DIALOG_TITLE)
                    AksaraText(uiLabel("Unlock with biometrics or device credentials.","Buka kunci dengan biometrik atau kunci skrin."),
                        size=12f,color=AksaraSemanticColour.secondary,textAlign=TextAlign.Center)
                    AksaraButton(uiLabel("Unlock","Buka kunci"),onUnlock,Modifier.fillMaxWidth(),height=AksaraGlassTokens.controlHeight)
                    if(notice.isNotBlank())AksaraText(notice,size=11f,color=AksaraSemanticColour.error,textAlign=TextAlign.Center)
                }
            }
        }
    }
}
