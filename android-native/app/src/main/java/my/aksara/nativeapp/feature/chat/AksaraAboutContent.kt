package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import my.aksara.nativeapp.R
import my.aksara.nativeapp.core.design.*

@Composable internal fun AksaraAboutContent(state:ChatState){
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=16.dp,border=Color.Transparent){
        Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(9.dp),horizontalAlignment=androidx.compose.ui.Alignment.CenterHorizontally){
            Image(
                painter=painterResource(R.drawable.aksara_icon_transparent),
                contentDescription=null,
                modifier=Modifier.size(38.dp),
                contentScale=ContentScale.Fit
            )
            AksaraText("AKSARA A.I",size=19f,weight=750,family=AksaraTypography.heading,color=AksaraColors.gold)
            AksaraText("ANTARA AKSARA DAN CODE",size=9f,weight=650,tracking=1.1f,color=AksaraColors.muted)
            AksaraText("Intelligence with Identity.",size=14f,weight=650)
            AksaraText("An adaptive intelligence ecosystem built around creativity, technology and human thinking.",size=11.5f,line=17f,color=AksaraUnifiedGlass.secondary)
            Spacer(Modifier.height(2.dp))
            AksaraText("Developed by Shaiful Ridhwan",size=10.5f,weight=550,color=AksaraColors.gold)
        }
    }
}
