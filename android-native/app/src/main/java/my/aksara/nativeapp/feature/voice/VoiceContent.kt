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
import my.aksara.nativeapp.core.design.*

internal val VoiceSpokenLanguages=listOf("ms-MY","en","zh")
internal fun restoreVoiceSpokenLanguage(saved:String?):String = saved?.takeIf{it in VoiceSpokenLanguages} ?: "ms-MY"
internal fun ilmuVoiceLanguage(value:String):String=when(restoreVoiceSpokenLanguage(value)){
    "ms-MY"->"ms"
    "en"->"en"
    "zh"->"zh"
    else->"ms"
}
internal fun selectedIlmuVoice(context:android.content.Context):String=
    VoicePreferences.voice(VoicePreferences.of(context).getString("ilmu_voice",null))

/** The page of the voice conversation. [VoiceConversation] owns the microphone and the sound, and outlives it. */
@Composable fun VoiceContent(onClose:()->Unit,mode:String="cahaya",onMode:(String)->Unit={},initialRoutePicker:Boolean=false) {
    val context=LocalContext.current
    val preferences=remember(context){VoicePreferences.of(context)}
    // Persist only an explicit selection; absent preference follows the product default.
    var spokenLanguage by rememberSaveable {mutableStateOf(restoreVoiceSpokenLanguage(preferences.getString("spoken_language",null)))}
    var captionsVisible by rememberSaveable {mutableStateOf(preferences.getBoolean("captions_visible",false))}
    var selectedVoice by rememberSaveable{mutableStateOf(selectedIlmuVoice(context))}
    var speed by remember{mutableIntStateOf(VoicePreferences.speed(context))}
    val client=remember(context){VoiceConversation.client(context)}
    LaunchedEffect(client,spokenLanguage){client.setSpokenLanguage(ilmuVoiceLanguage(spokenLanguage))}
    LaunchedEffect(client,selectedVoice){client.setVoice(selectedVoice)}
    val state by client.state.collectAsStateWithLifecycle()
    var permissionError by remember {mutableStateOf<String?>(null)}
    var ended by remember(client){mutableStateOf(false)}
    val latestClose by rememberUpdatedState(onClose)
    // Stop in the island or the notification, and the limit of silence, close the page too.
    LaunchedEffect(client){VoiceConversation.ended.collect{if(!ended){ended=true;latestClose()}}}
    fun startVoice():Boolean = try{
        VoiceConversation.start(context).also{if(!it)permissionError="Microphone is in use"}
    }catch(_:Exception){permissionError="Could not start voice session";false}
    val microphone=rememberAksaraPermission(AksaraPermission.MICROPHONE)
    val bluetooth=rememberAksaraPermission(AksaraPermission.BLUETOOTH)
    fun requestVoice(explicit:Boolean) {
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
        val page=Any()
        fun allowed()=context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED
        val observer=LifecycleEventObserver{_,event->
            when(event){
                Lifecycle.Event.ON_STOP -> VoiceConversation.visible(page,false)
                Lifecycle.Event.ON_START -> {
                    VoiceConversation.visible(page,true)
                    if(!ended&&allowed())startVoice()
                }
                Lifecycle.Event.ON_RESUME -> if(!allowed())permissionError=my.aksara.nativeapp.core.design.backgroundUiLabel(context,"Microphone permission required.","Kebenaran mikrofon diperlukan.")
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose{owner.lifecycle.removeObserver(observer);VoiceConversation.visible(page,false)}
    }
    LaunchedEffect(client){if(!ended)requestVoice(false)}
    VoiceScreen(state,actionableError=permissionError,onMic={if(!microphone.granted||state.phase=="error")requestVoice(true) else if(state.parked||state.mic&&state.phase=="paused")startVoice() else client.setMic(!state.mic)},onSpeaker={client.setSpeaker(!state.speaker)},onVolume=client::setVolume,onAudioRoute={id->VoiceAudioPreferences.saveId(context,id);client.selectAudioDevice(id)},initialRoutePicker=initialRoutePicker,
        onPushToTalk={enabled->
            client.setPushToTalk(enabled)
            preferences.edit().putBoolean("push_to_talk",enabled).apply()
        },onTalkHeld=client::setTalkHeld,mouth=client::mouth,
        onCorrectCaption=client::sendCaptionCorrection,
        captionsEnabled=captionsVisible,onCaptions={ enabled->
            captionsVisible=enabled
            preferences.edit().putBoolean("captions_visible",enabled).apply()
        },mode=mode,onMode=onMode,
        selectedVoice=selectedVoice,onVoice={next->if(next in VoicePreferences.voices){selectedVoice=next;preferences.edit().putString("ilmu_voice",next).apply()}},
        speed=speed,onSpeed={next->speed=VoicePreferences.speed(next);VoicePreferences.setSpeed(context,speed);client.setVoiceSpeed(speed/100.0)},
        spokenLanguage=spokenLanguage,onSpokenLanguage={next->if(next in VoiceSpokenLanguages){spokenLanguage=next;preferences.edit().putString("spoken_language",next).apply()}})
}
