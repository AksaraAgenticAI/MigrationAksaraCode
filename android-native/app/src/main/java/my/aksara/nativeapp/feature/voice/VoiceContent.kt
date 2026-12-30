package my.aksara.nativeapp.feature.voice

import my.aksara.nativeapp.AksaraPermission
import my.aksara.nativeapp.rememberAksaraPermission
import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import my.aksara.nativeapp.BuildConfig
import my.aksara.nativeapp.core.design.*
import my.aksara.engine.voice.LiveVoiceClient
import my.aksara.engine.voice.IlmuVoiceTransport
import my.aksara.engine.voice.VoiceContextTurn
import my.aksara.nativeapp.core.storage.Message

internal val VoiceSpokenLanguages=listOf("ms-MY","en","zh")
internal fun restoreVoiceSpokenLanguage(saved:String?):String = saved?.takeIf{it in VoiceSpokenLanguages} ?: "ms-MY"
internal fun restoreVoicePersonality(saved:String?,legacy:String?):String = "Aksara"
internal fun ilmuVoiceLanguage(value:String):String=when(restoreVoiceSpokenLanguage(value)){
    "ms-MY"->"ms"
    "en"->"en"
    "zh"->"zh"
    else->"ms"
}
internal fun selectedIlmuVoice(context:android.content.Context):String=
    context.getSharedPreferences("aksara_voice",android.content.Context.MODE_PRIVATE)
        .getString("ilmu_voice",null)?.takeIf{it in IlmuVoiceTransport.VOICES}?: "voice_1"

@Composable fun VoiceContent(onClose:()->Unit,mode:String="cahaya",onMode:(String)->Unit={},
    chatHistory:List<Message> = emptyList(), memoryEnabled:Boolean=false, memoryNotes:String="",
    onCompletedTurns:(List<VoiceContextTurn>)->Unit = {},
    onStatus:(String,Boolean)->Unit={_,_->},initialRoutePicker:Boolean=false,
    factStamps:List<my.aksara.nativeapp.core.storage.FactStamp> = emptyList()) {
    val context=LocalContext.current
    val preferences=remember(context){context.getSharedPreferences("aksara_voice",android.content.Context.MODE_PRIVATE)}
    val style=restoreVoicePersonality(preferences.getString("personality",null),preferences.getString("language_style",null))
    LaunchedEffect(preferences){preferences.edit().putString("personality",style).remove("language_style").apply()}
    // Persist only an explicit selection; absent preference follows the product default.
    var spokenLanguage by rememberSaveable {mutableStateOf(restoreVoiceSpokenLanguage(preferences.getString("spoken_language",null)))}
    var captionsVisible by rememberSaveable {mutableStateOf(preferences.getBoolean("captions_visible",false))}
    val startPtt=remember(context) {preferences.getBoolean("push_to_talk",false)}
    var selectedVoice by rememberSaveable{mutableStateOf(selectedIlmuVoice(context))}
    // Current ChatState and mode are read at the start of each turn; a mode
    // change does not interrupt an admitted model or reopen the next ASR socket.
    val latestHistory by rememberUpdatedState(chatHistory)
    val latestNotes by rememberUpdatedState(memoryNotes)
    val latestMemoryEnabled by rememberUpdatedState(memoryEnabled)
    val latestFactStamps by rememberUpdatedState(factStamps)
    val latestMode by rememberUpdatedState(mode)
    val currentCompletedTurns by rememberUpdatedState(onCompletedTurns)
    val client=remember(context){
        val adapter=VoiceChatTurnAdapter(context.applicationContext)
        LiveVoiceClient(context,BuildConfig.API_ORIGIN,
            my.aksara.nativeapp.core.network.SharedHttp.base,
            my.aksara.nativeapp.core.network.InstallationToken::current,
            {sent->my.aksara.nativeapp.core.network.InstallationToken.invalidate(sent);my.aksara.nativeapp.core.network.InstallationToken.refreshAsync()}) { currentCompletedTurns(it) }.also{live->
            live.setCaptureConsent{IlmuVoiceConsent.allowed(context)}
            live.setLocalFallbackAllowed{SpeechFallbackConsent.allowed(context)}
            live.setTurnHandler{question,voiceHistory,turnLanguage,onText,onCommittedText->
                adapter.answer(question,latestHistory,voiceHistory,latestMode,turnLanguage,
                    latestMemoryEnabled,latestNotes,latestFactStamps,onText,onCommittedText)
            }
            live.setSpokenLanguage(ilmuVoiceLanguage(spokenLanguage))
            live.setVoice(selectedVoice)
            live.setPushToTalk(startPtt)
        }
    }
    LaunchedEffect(client,spokenLanguage){client.setSpokenLanguage(ilmuVoiceLanguage(spokenLanguage))}
    LaunchedEffect(client,selectedVoice){client.setVoice(selectedVoice)}
    val state by client.state.collectAsStateWithLifecycle()
    var permissionError by remember {mutableStateOf<String?>(null)}
    val admission=remember(client){VoiceSessionLease(VoiceCaptureOwner.lease)}
    fun closeLive(){client.close()}
    fun cloudVoiceAllowed():Boolean {
        if(IlmuVoiceConsent.allowed(context))return true
        permissionError=backgroundUiLabel(context,"ILMU Voice Data is off. Enable it in Settings > Privacy to start Voice Chat.","Data Suara ILMU dimatikan. Aktifkan di Tetapan > Privasi untuk Voice Chat.")
        return false
    }
    fun startVoice():Boolean{
        if(!cloudVoiceAllowed())return false
        val ticket=admission.admit()
        if(ticket==null){
            if(admission.active)return true
            permissionError="Microphone is in use";return false
        }
        return try{
            if(client.state.value.phase=="idle")client.selectAudioDevice(VoiceAudioPreferences.resolve(context))
            client.start{admission.release(ticket)}
            client.state.value.phase!="error"
        }catch(e:Exception){try{closeLive()}finally{admission.release(ticket)};permissionError="Could not start voice session";false}
    }
    LaunchedEffect(state.phase,state.ready) { onStatus(state.phase,state.ready) }
    val islandPhase=voiceWorkspacePhase(state)
    LaunchedEffect(islandPhase,style) {
        my.aksara.nativeapp.feature.chat.NativeRuntimeBus.publish("voice.live",islandPhase)
    }
    var ended by remember(client){mutableStateOf(false)}
    val latestClose by rememberUpdatedState(onClose)
    val endSession:()->Unit={if(!ended){ended=true;closeLive();my.aksara.nativeapp.feature.chat.NativeRuntimeBus.publish("voice.live","idle");latestClose()}}
    my.aksara.nativeapp.feature.chat.RegisterWorkspaceCancellation("Voice",!ended&&state.phase in setOf("connecting","reconnecting","listening","thinking","speaking","paused"),endSession)
    val microphone=rememberAksaraPermission(AksaraPermission.MICROPHONE)
    val bluetooth=rememberAksaraPermission(AksaraPermission.BLUETOOTH)
    fun requestVoice(explicit:Boolean) {
        if(!cloudVoiceAllowed())return
        microphone.request(explicit) { granted ->
            if(ended)return@request
            if(!granted) {
                permissionError=my.aksara.nativeapp.core.design.backgroundUiLabel(context,"Microphone permission denied. No audio is sent.","Kebenaran mikrofon ditolak. Tiada audio dihantar.")
                return@request
            }
            permissionError=null
            if(!startVoice())return@request
            // Only a connected Bluetooth headset, or the route picker, needs the Nearby devices permission.
            if(!bluetooth.granted&&(initialRoutePicker||(VoiceAudioPreferences.bluetoothConnected(context)&&
                    !preferences.getBoolean("bluetooth_permission_requested",false)))) {
                preferences.edit().putBoolean("bluetooth_permission_requested",true).apply()
                bluetooth.request(false) { allowed ->
                    if(ended)return@request
                    if(allowed)client.refreshAudioRoute()
                    else permissionError=my.aksara.nativeapp.core.design.backgroundUiLabel(context,"Bluetooth permission denied. A Bluetooth headset may not work for Voice.","Kebenaran Bluetooth ditolak. Fon kepala Bluetooth mungkin tidak berfungsi untuk Voice.")
                }
            }
        }
    }
    val owner=LocalLifecycleOwner.current
    DisposableEffect(owner,client){
        val observer=LifecycleEventObserver{_,event->
            when(event){
                Lifecycle.Event.ON_STOP -> {closeLive();my.aksara.nativeapp.feature.chat.NativeRuntimeBus.publish("voice.live","idle")}
                Lifecycle.Event.ON_START -> if(!ended && context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)startVoice()
                Lifecycle.Event.ON_RESUME -> if(!cloudVoiceAllowed()){closeLive()}else if(context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){closeLive();permissionError=my.aksara.nativeapp.core.design.backgroundUiLabel(context,"Microphone permission required.","Kebenaran mikrofon diperlukan.")}
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose{owner.lifecycle.removeObserver(observer);closeLive();my.aksara.nativeapp.feature.chat.NativeRuntimeBus.publish("voice.live","idle")}
    }
    LaunchedEffect(client){if(!ended)requestVoice(false)}
    VoiceScreen(state,onClose=endSession,actionableError=permissionError,onMic={if(microphone.granted)client.setMic(!state.mic) else requestVoice(true)},onSpeaker={client.setSpeaker(!state.speaker)},onVolume=client::setVolume,onAudioRoute={id->VoiceAudioPreferences.saveId(context,id);client.selectAudioDevice(id)},initialRoutePicker=initialRoutePicker,
        onPushToTalk={enabled->
            client.setPushToTalk(enabled)
            preferences.edit().putBoolean("push_to_talk",enabled).apply()
        },onTalkHeld=client::setTalkHeld,mouth=client::mouth,
        onCorrectCaption=client::sendCaptionCorrection,
        captionsEnabled=captionsVisible,onCaptions={ enabled->
            captionsVisible=enabled
            preferences.edit().putBoolean("captions_visible",enabled).apply()
        },mode=mode,onMode=onMode,style=style,
        selectedVoice=selectedVoice,onVoice={next->if(next in IlmuVoiceTransport.VOICES){selectedVoice=next;preferences.edit().putString("ilmu_voice",next).apply()}},
        spokenLanguage=spokenLanguage,onSpokenLanguage={next->if(next in VoiceSpokenLanguages){spokenLanguage=next;preferences.edit().putString("spoken_language",next).apply()}})
}
