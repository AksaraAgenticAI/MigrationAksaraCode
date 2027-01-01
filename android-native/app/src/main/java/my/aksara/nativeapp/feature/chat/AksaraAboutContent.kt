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
        Column(Modifier.fillMaxWidth().padding(18.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                Image(painter=painterResource(R.drawable.bisik_brand),contentDescription=null,
                    modifier=Modifier.size(60.dp),contentScale=ContentScale.Fit)
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){
                    AksaraText("AKSARA",size=20f,weight=750,family=AksaraTypography.heading,color=AksaraColors.foregroundInk)
                    AksaraText("ANTARA AKSARA DAN CODE",size=11f,weight=650,color=AksaraColors.muted)
                }
            }
            AksaraText("Built for curious minds and endless ideas.",size=13f,line=19f,color=AksaraUnifiedGlass.secondary)
            AboutFact("Version",BuildConfig.VERSION_NAME)
            AboutFact("Developer","Shaiful Ridhwan")
        }
    }
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=26.dp,border=Color.Transparent,refractionScale=.7f,readable=true){
        Column(Modifier.fillMaxWidth().padding(18.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                Image(painter=painterResource(R.drawable.humanistic_ubuntu),contentDescription=null,
                    modifier=Modifier.size(60.dp),contentScale=ContentScale.Fit)
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){
                    AksaraText("AKSARA CORTEX",size=20f,weight=750,family=AksaraTypography.heading,color=AksaraUnifiedGlass.primary)
                    AksaraText("UNIFIED EXECUTION ENGINE",size=11f,weight=650,color=AksaraColors.muted)
                }
            }
            AksaraText("A native Linux environment for autonomous agents, software development and system execution on Android.",size=13f,line=19f,color=AksaraUnifiedGlass.secondary)
            AboutFact("System","Ubuntu 26.04 LTS · ARM64")
            AboutFact("Runtime","Native ELF Loader")
        }
    }
    AksaraSettingsCluster { AksaraSettingsRow(uiLabel("Open source licences","Lesen sumber terbuka"),"documents",onLicences) }
}

@Composable private fun AboutFact(label:String,value:String){
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.Top){
        AksaraText(label,Modifier.weight(.35f),size=12f,line=17f,color=AksaraColors.muted)
        AksaraText(value,Modifier.weight(.65f),size=12f,line=17f,weight=550,color=AksaraUnifiedGlass.primary,
            textAlign=androidx.compose.ui.text.style.TextAlign.End)
    }
}
