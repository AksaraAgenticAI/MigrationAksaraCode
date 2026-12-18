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
    var leftCode by remember{mutableStateOf("ms")}
    var rightCode by remember{mutableStateOf("en")}
    var languageChoices by remember{mutableStateOf(listOf("ms","en"))}
    LaunchedEffect(Unit){try{val installed=LocalVoiceTranslation.installed();languageChoices=LocalVoiceTranslation.languages.keys.filter{it in installed||it=="ms"||it=="en"}}catch(e:CancellationException){throw e}catch(_:Exception){}}
    var picker by remember{mutableIntStateOf(0)}
    var original by remember{mutableStateOf("")}
    var translation by remember{mutableStateOf("")}
    var target by remember{mutableStateOf("en")}
    var status by remember{mutableStateOf("")}
    var error by remember{mutableStateOf<String?>(null)}
    var automatic by remember{mutableStateOf(false)}
    var pendingDirection by remember{mutableStateOf<Boolean?>(null)}
    var nextDirection by remember{mutableStateOf<Boolean?>(null)}
    var capturingFromRight by remember{mutableStateOf(false)}
    var task by remember{mutableStateOf<Job?>(null)}
    var epoch by remember{mutableLongStateOf(0L)}
    var awaitingPlayback by remember{mutableStateOf(false)}
    var silentRetries by remember{mutableIntStateOf(0)}
    val busy=speech.owner!=null||task?.isActive==true||listen.activeId!=null||pendingDirection!=null
    fun stop(){
        epoch++;automatic=false;pendingDirection=null;nextDirection=null;awaitingPlayback=false;silentRetries=0
        task?.cancel();task=null;speech.cancel();listen.stop();status=""
    }
    fun translate(text:String,fromRight:Boolean){
        if(automatic)speech.cancel() // Release the microphone before opposite-side playback.
        val generation=++epoch
        silentRetries=0;original=text;translation="";target=if(fromRight)leftCode else rightCode;error=null;status="Translating"
        val source=if(fromRight)rightCode else leftCode
        val outputLanguage=target
        task=scope.launch{
            try{
                val answer=LocalVoiceTranslation.translate(context,text,source,outputLanguage){status="Preparing language model"}
                if(epoch!=generation)return@launch
                translation=answer;status=""
                if(automatic){
                    nextDirection=!fromRight
                    listen.toggle("translation",answer,voiceLocale(outputLanguage),localOnly=true)
                    if(listen.activeId!=null)awaitingPlayback=true else {automatic=false;nextDirection=null;error=listen.error}
                }
            }catch(e:TimeoutCancellationException){if(epoch==generation){automatic=false;error="Translation timed out";status=""}}
            catch(e:CancellationException){throw e}
            catch(e:Exception){if(epoch==generation){automatic=false;error="Translation failed; original text retained. Retry translation.";status=""}}
            finally{if(epoch==generation)task=null}
        }
    }
    fun start(fromRight:Boolean){
        if(speech.owner!=null||task?.isActive==true||listen.activeId!=null)return
        if(!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)){automatic=false;return}
        error=null;status="";capturingFromRight=fromRight
        val source=if(fromRight)rightCode else leftCode
        val required=LocalVoiceTranslation.requiredDownloads(leftCode,rightCode)
        val usesMalay="ms" in setOf(leftCode,rightCode)
        val app=context.applicationContext as android.app.Application
        val generation=++epoch
        task=scope.launch{
            try{
                if(usesMalay){status="Preparing language model";LocalVoiceTranslation.prepareMalay(context)}
                val missing=if(required.isEmpty())emptySet() else required-LocalVoiceTranslation.installed()
                for(code in missing){
                    status="Preparing language model"
                    LocalModelOperationOwner.provision(app,"translation:$code"){LocalVoiceTranslation.download(code);null}
                }
                if(epoch!=generation||!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))return@launch
                status=""
                if(!speech.start("translation",voiceLocale(source).toLanguageTag()){text->translate(text,fromRight)}){
                    if(speech.recoveryPurpose!="translation")automatic=false
                }
            }catch(e:TimeoutCancellationException){if(epoch==generation){automatic=false;status="";error="Language model preparation timed out"}}
            catch(e:CancellationException){throw e}
            catch(e:Exception){if(epoch==generation){automatic=false;status="";error=e.message?.take(120)?:"Language model unavailable"}}
            finally{if(epoch==generation)task=null}
        }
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
    val islandActive=busy||automatic
    LaunchedEffect(islandActive){NativeRuntimeBus.publish("voice.translation",if(islandActive)"running" else "idle")}
    DisposableEffect(Unit){onDispose{NativeRuntimeBus.publish("voice.translation","idle")}}
    DisposableEffect(lifecycle){
        val observer=LifecycleEventObserver{_,event->if(event==Lifecycle.Event.ON_STOP)stop()}
        lifecycle.addObserver(observer)
        onDispose{lifecycle.removeObserver(observer);stop()}
    }
    LaunchedEffect(speech.error,speech.recoveryPurpose){
        val failure=speech.error
        if(failure!=null&&speech.recoveryPurpose!="translation"){
            if(automatic&&failure=="No speech recognized"&&silentRetries<1){
                silentRetries++;val generation=epoch;delay(600L)
                if(automatic&&epoch==generation&&speech.owner==null)start(capturingFromRight)
            }else{automatic=false;nextDirection=null}
        }
    }
    LaunchedEffect(listen.activeId,awaitingPlayback){
        if(awaitingPlayback&&listen.activeId==null){
            awaitingPlayback=false
            val direction=nextDirection;nextDirection=null
            if(listen.error!=null){automatic=false;error=listen.error}
            else if(automatic&&direction!=null){val generation=epoch;delay(450L);if(automatic&&epoch==generation)start(direction)}
        }
    }
    val swapDescription=uiLabel("Swap languages","Tukar bahasa")
    val left=LocalVoiceTranslation.languages.getValue(leftCode)
    val right=LocalVoiceTranslation.languages.getValue(rightCode)
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
        AksaraButton(left,{picker=if(picker==1)0 else 1},Modifier.weight(1f),height=40.dp,enabled=!busy&&!automatic)
        AksaraButton("",{val old=leftCode;leftCode=rightCode;rightCode=old;picker=0;original="";translation="";error=null},Modifier.width(44.dp).semantics{contentDescription=swapDescription},icon="repeat",height=44.dp,enabled=!busy&&!automatic)
        AksaraButton(right,{picker=if(picker==2)0 else 2},Modifier.weight(1f),height=40.dp,enabled=!busy&&!automatic)
    }
    if(picker!=0)AksaraGlobalSelector(languageChoices.filter{it!=(if(picker==1)rightCode else leftCode)}.map{LocalVoiceTranslation.languages.getValue(it)},if(picker==1)left else right){choice->
        val code=LocalVoiceTranslation.languages.entries.firstOrNull{it.value==choice}?.key
        if(code!=null){if(picker==1)leftCode=code else rightCode=code;original="";translation="";error=null};picker=0
    }
    AksaraGlassSurface(Modifier.fillMaxWidth().heightIn(min=72.dp),radius=14.dp,border=Color.Transparent){
        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
            AksaraText(uiLabel("Original","Asal"),size=12f,weight=550,color=AksaraSemanticColour.secondary)
            AksaraText(if(speech.owner=="translation")speech.partial else original,size=14f)
        }
    }
    AksaraGlassSurface(Modifier.fillMaxWidth().heightIn(min=72.dp),radius=14.dp,border=Color.Transparent){
        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
            AksaraText(uiLabel("Translation","Terjemahan"),size=12f,weight=550,color=AksaraSemanticColour.secondary)
            AksaraText(translation,size=16f,weight=550)
            if(translation.isNotBlank()){
                val attribution=when{
                    setOf(leftCode,rightCode)==setOf("ms","en")->"Bergamot"
                    "ms" in setOf(leftCode,rightCode)->"Bergamot · Google Translate"
                    else->"Google Translate"
                }
                AksaraText(uiLabel("Powered by","Dikuasakan oleh")+" "+attribution,size=10f,color=AksaraSemanticColour.secondary)
            }
        }
    }
    if(status.isNotBlank())AksaraText(uiStatusLabel(status),Modifier.fillMaxWidth(),size=11f,color=AksaraSemanticColour.information,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
    (error?:speech.error)?.let{AksaraText(uiStatusLabel(it),Modifier.fillMaxWidth(),size=11f,color=AksaraSemanticColour.error,textAlign=androidx.compose.ui.text.style.TextAlign.Center)}
    SpeechRecoveryControl(speech,"translation")
    if(error!=null&&original.isNotBlank()&&translation.isBlank()&&!busy&&!automatic)AksaraButton(uiLabel("Retry translation","Cuba terjemahan semula"),{translate(original,capturingFromRight)},Modifier.fillMaxWidth(),height=36.dp)
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(18.dp,Alignment.CenterHorizontally),verticalAlignment=Alignment.CenterVertically){
        AudioControl("copy",uiLabel("Copy translation","Salin terjemahan"),{context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Translation",translation))},enabled=translation.isNotBlank())
        val capturing=speech.owner=="translation"
        AudioControl(if(capturing)"audio-confirm" else "mic",if(capturing)uiLabel("Done","Selesai") else uiLabel("Speak","Cakap")+" · "+left,
            {if(capturing)speech.finish() else request(false)},enabled=if(capturing)!speech.stopping else !busy&&!automatic&&speech.recoveryPurpose==null,diameter=52.dp,emphasized=true)
        AudioControl(if(listen.activeId=="translation")"stop" else "audio-play",if(listen.activeId=="translation")uiLabel("Stop playback","Henti audio") else uiLabel("Read aloud","Baca kuat"),{listen.toggle("translation",translation,voiceLocale(target),localOnly=true)},enabled=translation.isNotBlank()&&speech.owner==null&&task?.isActive!=true&&!automatic)
    }
    if(busy||automatic||speech.recoveryPurpose=="translation")AksaraButton(uiLabel("Stop","Henti"),::stop,Modifier.fillMaxWidth(),height=36.dp)
    else AksaraButton(uiLabel("Auto Conversation","Perbualan Automatik"),{automatic=true;request(false)},Modifier.fillMaxWidth(),height=36.dp)
}

private fun voiceLocale(code:String)=Locale.forLanguageTag(when(code){"ms"->"ms-MY";"en"->"en-US";"zh"->"zh-CN";"ta"->"ta-IN";else->code})
