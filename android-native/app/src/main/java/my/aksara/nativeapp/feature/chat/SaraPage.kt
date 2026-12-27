package my.aksara.nativeapp.feature.chat

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
    fun save(next:SaraChoice){notice="";AksaraFeedback.play(context,AksaraSound.TOGGLE)
        if(!SaraCharacter.save(context,next))notice=if(malay)"Pilihan itu tidak dapat disimpan. Storan telefon mungkin penuh." else "The choice could not be saved. The phone may be out of storage."}
    val own=choice.name.isNotBlank()&&SaraCharacter.file(context).isFile
    // One character has the whole width; a second one stands beside her.
    if(own)Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(AksaraSpacing.pageGroupGap)){
        CharacterCard("Sara",SaraSource(null,0),!choice.imported,Modifier.weight(1f)){if(choice.imported)save(choice.copy(imported=false))}
        CharacterCard(choice.name,SaraSource(SaraCharacter.file(context),choice.revision),choice.imported,Modifier.weight(1f)){if(!choice.imported)save(choice.copy(imported=true))}
    } else CharacterCard("Sara",SaraSource(null,0),null,Modifier.fillMaxWidth()){}
    AksaraGroupLabel(uiLabel("Where She Appears","Tempat Dia Muncul"))
    AksaraSettingsCluster {
        AksaraCompactSelector("Voice Chat",listOf("On","Off"),if(choice.voice)"On" else "Off",icon="voice"){save(choice.copy(voice=it=="On"))}
        AksaraCompactSelector(uiLabel("Listen","Dengar"),listOf("On","Off"),if(choice.listen)"On" else "Off",icon="headphones"){save(choice.copy(listen=it=="On"))}
        AksaraCompactSelector(uiLabel("Sings with Mochy","Menyanyi dengan Mochy"),listOf("On","Off"),if(choice.sing)"On" else "Off",icon="music"){save(choice.copy(sing=it=="On"))}
        AksaraCompactSelector(uiLabel("Moves to Music","Ikut Muzik"),listOf("On","Off"),if(choice.music)"On" else "Off",icon="activity"){save(choice.copy(music=it=="On"))}
    }
    AksaraSettingsCluster {
        if(android.os.Build.VERSION.SDK_INT>=33){
            val none=uiLabel("This phone cannot show living wallpapers.","Telefon ini tidak menyokong wallpaper hidup.")
            AksaraSettingsRow(uiLabel("Use on Your Phone","Guna di Telefon"),"phone",{notice=if(PhoneWallpaper.offer(context,PhoneWallpaper.SARA))"" else none})
        }
        AksaraSettingsRow(if(reading)uiLabel("Importing…","Mengimport…") else uiLabel("Import VRM","Import VRM"),"upload",{if(!reading){notice="";picker.launch("*/*")}})
    }
    if(notice.isNotBlank())AksaraText(notice,size=11f,color=AksaraUnifiedGlass.secondary)
}

/** [chosen] is null when there is nothing to choose between. */
@Composable private fun CharacterCard(title:String,source:SaraSource,chosen:Boolean?,modifier:Modifier,onClick:()->Unit) {
    val world=remember{SaraWorld(SaraWorld.Scene.PLAIN)}
    AksaraGlassSurface(modifier.height(236.dp).then(if(chosen==null)Modifier else Modifier.aksaraBouncyClick(onClick=onClick)).semantics{selected=chosen!=false;contentDescription=title},
        radius=26.dp,border=Color.Transparent,refractionScale=.7f,readable=true) {
        SaraFigure(source,SaraShot.WAIST,0f,world,title,Modifier.align(Alignment.BottomCenter).fillMaxHeight().aspectRatio(.8f,matchHeightConstraintsFirst=true).padding(top=14.dp))
        AksaraText(title,Modifier.align(Alignment.BottomStart).padding(16.dp),size=18f,line=24f,weight=650,maxLines=1)
        if(chosen==true)PictureMark()
    }
}
