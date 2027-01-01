package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import my.aksara.nativeapp.BuildConfig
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
                painter=painterResource(R.drawable.bisik_brand),
                contentDescription=null,
                modifier=Modifier.size(76.dp),
                contentScale=ContentScale.Fit
            )
            AksaraText("AKSARA",size=24f,weight=750,family=AksaraTypography.heading,color=AksaraColors.foregroundInk)
            AksaraText("ANTARA AKSARA DAN CODE",size=12f,weight=650,tracking=1.1f,color=AksaraColors.muted)
            AksaraText("Built for curious minds and endless ideas.",size=14f,line=21f,color=AksaraUnifiedGlass.secondary)
            Spacer(Modifier.height(2.dp))
            AksaraText("Version ${BuildConfig.VERSION_NAME}",size=12f,color=AksaraColors.muted)
            AksaraText("Developed by Shaiful Ridhwan",size=13f,weight=550,color=AksaraColors.foregroundInk)
        }
    }
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=26.dp,border=Color.Transparent,refractionScale=.7f,readable=true){
        Column(Modifier.fillMaxWidth().padding(horizontal=20.dp,vertical=26.dp),verticalArrangement=Arrangement.spacedBy(9.dp),horizontalAlignment=Alignment.CenterHorizontally){
            Box(Modifier.size(84.dp),contentAlignment=Alignment.Center){
                Image(
                    painter=painterResource(R.drawable.humanistic_ubuntu),
                    contentDescription="Ubuntu mark",
                    contentScale=androidx.compose.ui.layout.ContentScale.Fit,
                    modifier=Modifier.size(72.dp)
                )
            }
            AksaraText("AKSARA CORTEX",size=24f,weight=750,family=AksaraTypography.heading,color=AksaraUnifiedGlass.primary)
            AksaraText("UNIFIED EXECUTION ENGINE",size=12f,weight=650,tracking=1.1f,color=AksaraColors.muted)
            AksaraText("A native Linux environment for autonomous agents, software development and system execution on Android.",size=14f,line=21f,color=AksaraUnifiedGlass.secondary,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
            Spacer(Modifier.height(2.dp))
            AksaraText("Ubuntu 26.04 LTS · ARM64",size=12f,color=AksaraColors.muted)
            AksaraText("Native ELF Loader",size=12f,color=AksaraColors.muted)
            AksaraText("Part of the Aksara ecosystem",size=13f,weight=550,color=AksaraUnifiedGlass.primary)
        }
    }
    AksaraSettingsCluster { AksaraSettingsRow(uiLabel("Open source licences","Lesen sumber terbuka"),"documents",onLicences) }
}
