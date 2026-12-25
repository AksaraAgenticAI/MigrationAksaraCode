package my.aksara.nativeapp.feature.chat

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.sara.*

/** Who gives the voice a body, and where she appears. */
@Composable internal fun SaraPage() {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val choice=SaraCharacter.load(context).choice
    var reading by remember{mutableStateOf(false)}
    var notice by remember{mutableStateOf("")}
    val malay=uiLabel("en","ms")=="ms"
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()){uri->
        if(uri!=null&&!reading){reading=true;scope.launch{try{notice=SaraCharacter.import(context,uri)?.let{if(malay)it.malay else it.english}.orEmpty()}finally{reading=false}}}
    }
    fun save(next:SaraChoice){notice="";AksaraFeedback.play(context,AksaraSound.TOGGLE);SaraCharacter.save(context,next)}
    val own=choice.name.isNotBlank()&&SaraCharacter.file(context).isFile
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)){
        CharacterCard("Sara",SaraSource(null,0),!choice.imported,Modifier.weight(1f)){if(choice.imported)save(choice.copy(imported=false))}
        if(own)CharacterCard(choice.name,SaraSource(SaraCharacter.file(context),choice.revision),choice.imported,Modifier.weight(1f)){if(!choice.imported)save(choice.copy(imported=true))}
        else Spacer(Modifier.weight(1f))
    }
    AksaraSettingsCluster {
        AksaraText(uiLabel("Where She Appears","Tempat Dia Muncul"),size=12f,weight=600)
        Spacer(Modifier.height(8.dp))
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            AksaraCompactSelector("Voice Chat",listOf("On","Off"),if(choice.voice)"On" else "Off"){save(choice.copy(voice=it=="On"))}
            AksaraCompactSelector(uiLabel("Listen","Dengar"),listOf("On","Off"),if(choice.listen)"On" else "Off"){save(choice.copy(listen=it=="On"))}
            AksaraCompactSelector(uiLabel("Sings with Mochy","Menyanyi dengan Mochy"),listOf("On","Off"),if(choice.sing)"On" else "Off"){save(choice.copy(sing=it=="On"))}
            AksaraCompactSelector(uiLabel("Moves to Music","Ikut Muzik"),listOf("On","Off"),if(choice.music)"On" else "Off"){save(choice.copy(music=it=="On"))}
        }
    }
    if(android.os.Build.VERSION.SDK_INT>=33){
        val none=uiLabel("This phone cannot show live wallpapers.","Telefon ini tidak menyokong live wallpaper.")
        AksaraButton(uiLabel("Use on Your Phone","Guna di Telefon"),{notice=if(PhoneWallpaper.offer(context,PhoneWallpaper.SARA))"" else none},Modifier.fillMaxWidth(),icon="phone")
    }
    AksaraButton(if(reading)uiLabel("Importing…","Mengimport…") else uiLabel("Import VRM","Import VRM"),{notice="";picker.launch("*/*")},Modifier.fillMaxWidth(),icon="upload",enabled=!reading)
    if(notice.isNotBlank())AksaraText(notice,size=11f,color=AksaraUnifiedGlass.secondary)
}

@Composable private fun CharacterCard(title:String,source:SaraSource,chosen:Boolean,modifier:Modifier,onClick:()->Unit) {
    val state=uiLabel("Selected","Dipilih")
    val light=remember{saraLight("",true)}
    Column(modifier.aksaraBouncyClick(onClick=onClick).semantics{selected=chosen;contentDescription=title},verticalArrangement=Arrangement.spacedBy(7.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(.8f).clip(RoundedCornerShape(22.dp)).background(AksaraUnifiedGlass.primary.copy(alpha=.08f))) {
            SaraFigure(source,SaraShot.WAIST,0f,light,title,Modifier.fillMaxSize().padding(top=14.dp))
            if(chosen)Box(Modifier.padding(10.dp).clip(CircleShape).background(Color.Black.copy(alpha=.42f)).padding(horizontal=10.dp,vertical=4.dp)){
                AksaraText(state,size=11f,line=15f,weight=600,color=Color.White)
            }
        }
        AksaraText(title,Modifier.padding(horizontal=4.dp),size=13f,line=18f,weight=600,maxLines=2)
    }
}
