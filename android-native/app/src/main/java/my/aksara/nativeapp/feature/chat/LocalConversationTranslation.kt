package my.aksara.nativeapp.feature.chat

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.*
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.voice.AksaraSpeechInput
import my.aksara.nativeapp.feature.voice.LocalVoiceTranslation
import java.util.Locale

@Composable internal fun LocalConversationTranslation(speech:AksaraSpeechInput,listen:MessageListenEngine){
    val context=LocalContext.current
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    val scope=rememberCoroutineScope()
    var reversed by remember{mutableStateOf(false)}
    var picker by remember{mutableIntStateOf(0)}
    var original by remember{mutableStateOf("")}
    var translation by remember{mutableStateOf("")}
    var target by remember{mutableStateOf("en")}
    var status by remember{mutableStateOf("")}
    var error by remember{mutableStateOf<String?>(null)}
    var automatic by remember{mutableStateOf(false)}
    var pendingDirection by remember{mutableStateOf<Boolean?>(null)}
    var nextDirection by remember{mutableStateOf<Boolean?>(null)}
    var task by remember{mutableStateOf<Job?>(null)}
    var epoch by remember{mutableLongStateOf(0L)}
    var awaitingPlayback by remember{mutableStateOf(false)}
    val busy=speech.owner!=null||task?.isActive==true||listen.activeId!=null
    fun stop(){
        epoch++;automatic=false;pendingDirection=null;nextDirection=null;awaitingPlayback=false
        task?.cancel();task=null;speech.cancel();listen.stop();status=""
    }
    fun translate(text:String,fromEnglish:Boolean){
        val generation=++epoch
        original=text;translation="";target=if(fromEnglish)"ms" else "en";error=null
        val source=if(fromEnglish)"en" else "ms"
        val outputLanguage=target
        task=scope.launch{
            try{
                val answer=LocalVoiceTranslation.translate(text,source,outputLanguage){status="Preparing language model"}
                if(epoch!=generation)return@launch
                translation=answer;status=""
                if(automatic){
                    nextDirection=!fromEnglish
                    listen.toggle("translation",answer,Locale.forLanguageTag(if(outputLanguage=="ms")"ms-MY" else "en-US"),localOnly=true)
                    if(listen.activeId!=null)awaitingPlayback=true else {automatic=false;nextDirection=null;error=listen.error}
                }
            }catch(e:TimeoutCancellationException){if(epoch==generation){automatic=false;error="Translation timed out";status=""}}
            catch(e:CancellationException){throw e}
            catch(e:Exception){if(epoch==generation){automatic=false;error="Translation unavailable. First model download requires Wi-Fi.";status=""}}
            finally{if(epoch==generation)task=null}
        }
    }
    fun start(fromEnglish:Boolean){
        if(speech.owner!=null||task?.isActive==true||listen.activeId!=null)return
        if(!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)){automatic=false;return}
        error=null;status=""
        if(!speech.start("translation",if(fromEnglish)"en-US" else "ms-MY"){text->translate(text,fromEnglish)})automatic=false
    }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->
        val direction=pendingDirection;pendingDirection=null
        if(granted&&direction!=null)start(direction) else {automatic=false;error="Microphone permission denied"}
    }
    fun request(direction:Boolean){
        if(busy)return
        if(context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)start(direction)
        else{pendingDirection=direction;permission.launch(Manifest.permission.RECORD_AUDIO)}
    }
    RegisterWorkspaceCancellation("Live Translation",busy||automatic,::stop)
    DisposableEffect(lifecycle){
        val observer=LifecycleEventObserver{_,event->if(event==Lifecycle.Event.ON_STOP)stop()}
        lifecycle.addObserver(observer)
        onDispose{lifecycle.removeObserver(observer);stop()}
    }
    LaunchedEffect(speech.error){if(speech.error!=null){automatic=false;nextDirection=null}}
    LaunchedEffect(listen.activeId,awaitingPlayback){
        if(awaitingPlayback&&listen.activeId==null){
            awaitingPlayback=false
            val direction=nextDirection;nextDirection=null
            if(listen.error!=null){automatic=false;error=listen.error}
            else if(automatic&&direction!=null){val generation=epoch;delay(450L);if(automatic&&epoch==generation)start(direction)}
        }
    }
    val left=if(reversed)"English" else "Malay"
    val right=if(reversed)"Malay" else "English"
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
        AksaraButton(left,{picker=if(picker==1)0 else 1},Modifier.weight(1f),height=40.dp,enabled=!busy&&!automatic)
        AksaraButton("",{reversed=!reversed;picker=0},Modifier.width(44.dp).semantics{contentDescription="Swap languages"},icon="repeat",height=44.dp,enabled=!busy&&!automatic)
        AksaraButton(right,{picker=if(picker==2)0 else 2},Modifier.weight(1f),height=40.dp,enabled=!busy&&!automatic)
    }
    if(picker!=0)AksaraGlobalSelector(listOf("Malay","English"),if(picker==1)left else right){choice->
        reversed=if(picker==1)choice=="English" else choice=="Malay";picker=0
    }
    AksaraGlassSurface(Modifier.fillMaxWidth().heightIn(min=72.dp),radius=14.dp,border=Color.Transparent){
        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
            AksaraText("Original",size=12f,weight=550,color=AksaraSemanticColour.secondary)
            AksaraText(if(speech.owner=="translation")speech.partial else original,size=14f)
        }
    }
    AksaraGlassSurface(Modifier.fillMaxWidth().heightIn(min=72.dp),radius=14.dp,border=Color.Transparent){
        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
            AksaraText("Translation",size=12f,weight=550,color=AksaraSemanticColour.secondary)
            AksaraText(translation,size=16f,weight=550)
            if(translation.isNotBlank()){
                AksaraText("Powered by Google Translate",size=10f,color=AksaraSemanticColour.secondary)
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    AksaraButton("Read Aloud",{listen.toggle("translation",translation,Locale.forLanguageTag(if(target=="ms")"ms-MY" else "en-US"),localOnly=true)},Modifier.weight(1f),height=36.dp,enabled=speech.owner==null&&task?.isActive!=true&&!automatic)
                    AksaraButton("Copy",{context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Translation",translation))},height=36.dp)
                }
            }
        }
    }
    if(status.isNotBlank())AksaraText(status,size=11f,color=AksaraSemanticColour.information)
    (error?:speech.error)?.let{AksaraText(it,size=11f,color=AksaraSemanticColour.error)}
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
        AksaraButton(left,{request(reversed)},Modifier.weight(1f),icon="mic",height=40.dp,enabled=!busy&&!automatic)
        AksaraButton(right,{request(!reversed)},Modifier.weight(1f),icon="mic",height=40.dp,enabled=!busy&&!automatic)
    }
    if(speech.owner=="translation")AksaraButton("Done",speech::finish,Modifier.fillMaxWidth(),height=36.dp,enabled=!speech.stopping)
    if(busy||automatic)AksaraButton("Stop",::stop,Modifier.fillMaxWidth(),height=36.dp)
    else AksaraButton("Auto Conversation",{automatic=true;request(reversed)},Modifier.fillMaxWidth(),height=36.dp)
}
