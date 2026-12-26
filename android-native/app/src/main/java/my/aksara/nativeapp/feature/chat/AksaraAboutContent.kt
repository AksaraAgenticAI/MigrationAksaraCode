package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import my.aksara.nativeapp.R
import my.aksara.nativeapp.core.design.*

@Composable internal fun AksaraAboutContent(onLicences:()->Unit){
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=26.dp,border=Color.Transparent,readable=true){
        Column(Modifier.fillMaxWidth().padding(horizontal=20.dp,vertical=26.dp),verticalArrangement=Arrangement.spacedBy(9.dp),horizontalAlignment=androidx.compose.ui.Alignment.CenterHorizontally){
            Image(
                painter=painterResource(if(AksaraThemeState.theme=="dark")R.drawable.aksara_logo_dark else R.drawable.aksara_icon_transparent),
                contentDescription=null,
                modifier=Modifier.size(76.dp),
                contentScale=ContentScale.Fit
            )
            AksaraText("AKSARA",size=24f,weight=750,family=AksaraTypography.heading,color=AksaraColors.foregroundInk)
            AksaraText("ANTARA AKSARA DAN CODE",size=12f,weight=650,tracking=1.1f,color=AksaraColors.muted)
            AksaraText("Built for curious minds and endless ideas.",size=14f,line=21f,color=AksaraUnifiedGlass.secondary)
            Spacer(Modifier.height(2.dp))
            AksaraText("Developed by Shaiful Ridhwan",size=13f,weight=550,color=AksaraColors.foregroundInk)
        }
    }
    AksaraSettingsCluster { AksaraSettingsRow(uiLabel("Open source licences","Lesen sumber terbuka"),"documents",onLicences) }
}
