package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import my.aksara.nativeapp.R
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.update.ReleaseIdentity

@Composable internal fun AksaraAboutContent(state:ChatState){
    var notices by rememberSaveable{mutableStateOf(false)}
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=16.dp,border=Color.Transparent){
        Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(9.dp),horizontalAlignment=androidx.compose.ui.Alignment.CenterHorizontally){
            Image(
                painter=painterResource(if(AksaraThemeState.theme=="dark")R.drawable.aksara_logo_dark else R.drawable.aksara_icon_transparent),
                contentDescription=null,
                modifier=Modifier.size(38.dp),
                contentScale=ContentScale.Fit
            )
            AksaraText("AKSARA",size=19f,weight=750,family=AksaraTypography.heading,color=AksaraColors.foregroundInk)
            AksaraText(ReleaseIdentity.name,size=13f,weight=600,color=AksaraColors.foregroundInk)
            AksaraText("ANTARA AKSARA DAN CODE",size=9f,weight=650,tracking=1.1f,color=AksaraColors.muted)
            AksaraText("Built for curious minds and endless ideas.",size=11.5f,line=17f,color=AksaraUnifiedGlass.secondary)
            Spacer(Modifier.height(2.dp))
            AksaraText("Developed by Shaiful Ridhwan",size=10.5f,weight=550,color=AksaraColors.foregroundInk)
        }
    }
    Spacer(Modifier.height(10.dp))
    AksaraButton(uiLabel("Open source licences","Lesen sumber terbuka"),{notices=!notices},Modifier.fillMaxWidth(),height=38.dp)
    if(notices){Spacer(Modifier.height(10.dp));OpenSourceNotices()}
}
