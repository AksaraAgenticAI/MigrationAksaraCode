package my.aksara.nativeapp.feature.voice

import my.aksara.nativeapp.AksaraPermission
import my.aksara.nativeapp.rememberAksaraPermission
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioDeviceCallback
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.AksaraButton
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import my.aksara.nativeapp.feature.chat.AksaraGlobalSelector
import my.aksara.nativeapp.feature.chat.AksaraCompactSelector
import my.aksara.nativeapp.core.design.uiLabel
import my.aksara.nativeapp.core.design.AksaraText
import my.aksara.nativeapp.core.design.AksaraSemanticColour

internal object VoiceAudioPreferences {
    private const val PREF="communication_device"
    private fun prefs(context:Context)=context.getSharedPreferences("aksara_voice",Context.MODE_PRIVATE)
    private fun key(device:AudioDeviceInfo)="${device.type}:${device.productName}"
    fun devices(context:Context):List<AudioDeviceInfo> = runCatching {
        context.getSystemService(AudioManager::class.java).availableCommunicationDevices
    }.getOrDefault(emptyList())
    private const val MODE="communication_manual"
    fun manual(context:Context):Boolean=prefs(context).getBoolean(MODE,prefs(context).contains(PREF))
    fun setManual(context:Context,manual:Boolean){
        prefs(context).edit().putBoolean(MODE,manual).apply()
    }
    fun selected(context:Context):String?=if(manual(context))prefs(context).getString(PREF,null) else null
    fun resolve(context:Context):Int?=selected(context)?.let { saved ->
        devices(context).filter{key(it)==saved}.singleOrNull()?.id
    }
    fun saveId(context:Context,id:Int?){
        if(id==null){setManual(context,false);return}
        val device=devices(context).singleOrNull{it.id==id}?:return
        if(devices(context).count{key(it)==key(device)}==1)
            prefs(context).edit().putString(PREF,key(device)).putBoolean(MODE,true).apply()
        else prefs(context).edit().remove(PREF).apply()
    }
    /** Connected headsets are visible without BLUETOOTH_CONNECT; using one for a call is not. */
    fun bluetoothConnected(context:Context):Boolean = runCatching {
        context.getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
            it.type in setOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,AudioDeviceInfo.TYPE_BLUETOOTH_SCO,AudioDeviceInfo.TYPE_BLE_HEADSET)
        }
    }.getOrDefault(false)
    fun choices(context:Context)=devices(context).groupBy(::key).values.mapNotNull{it.singleOrNull()}
}
@Composable
internal fun VoiceAudioDeviceSettings(){
    val context=LocalContext.current
    var devices by remember{mutableStateOf(VoiceAudioPreferences.choices(context))}
    var saved by remember{mutableStateOf(VoiceAudioPreferences.selected(context))}
    var manual by remember{mutableStateOf(VoiceAudioPreferences.manual(context))}
    fun refresh(){devices=VoiceAudioPreferences.choices(context);saved=VoiceAudioPreferences.selected(context);manual=VoiceAudioPreferences.manual(context)}
    val bluetooth=rememberAksaraPermission(AksaraPermission.BLUETOOTH)
    val manager=remember(context){context.getSystemService(AudioManager::class.java)}
    DisposableEffect(manager){
        val callback=object:AudioDeviceCallback(){
            override fun onAudioDevicesAdded(addedDevices:Array<out AudioDeviceInfo>){refresh()}
            override fun onAudioDevicesRemoved(removedDevices:Array<out AudioDeviceInfo>){refresh()}
        }
        val registered=runCatching{manager.registerAudioDeviceCallback(callback,Handler(Looper.getMainLooper()))}.isSuccess
        onDispose{if(registered)runCatching{manager.unregisterAudioDeviceCallback(callback)}}
    }
    AksaraCompactSelector(uiLabel("Audio Devices","Peranti Audio"),listOf("Automatic","Manual"),if(manual)"Manual" else "Automatic"){choice->
        VoiceAudioPreferences.setManual(context,choice=="Manual");refresh()
    }
    if(manual){
        val options=devices.mapIndexed{index,device->"${device.productName} (${index+1})"}
        val selected=devices.indexOfFirst{it.id==VoiceAudioPreferences.resolve(context)}.let{options.getOrNull(it).orEmpty()}
        if(!bluetooth.granted)
            AksaraButton("Allow Bluetooth devices",{bluetooth.request(true){refresh()}},Modifier.fillMaxWidth(),height=40.dp)
        if(options.isNotEmpty())AksaraGlobalSelector(options,selected,vertical=true){choice->
            devices.getOrNull(options.indexOf(choice))?.let{VoiceAudioPreferences.saveId(context,it.id)};refresh()
        }
        if(saved!=null && VoiceAudioPreferences.resolve(context)==null)
            AksaraText("Saved device unavailable · Automatic routing",size=11f,color=AksaraSemanticColour.warning)
        else if(options.isEmpty())AksaraText("No communication device available",size=11f,color=AksaraSemanticColour.warning)
    }
}
