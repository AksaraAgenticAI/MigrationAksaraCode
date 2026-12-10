package my.aksara.nativeapp.feature.voice

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioDeviceCallback
import android.os.Handler
import android.os.Looper
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.AksaraButton
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import my.aksara.nativeapp.feature.chat.AksaraGlobalSelector
import my.aksara.nativeapp.core.design.AksaraText
import my.aksara.nativeapp.core.design.AksaraSemanticColour

internal object VoiceAudioPreferences {
    private const val PREF="communication_device"
    private fun prefs(context:Context)=context.getSharedPreferences("aksara_voice",Context.MODE_PRIVATE)
    private fun key(device:AudioDeviceInfo)="${device.type}:${device.productName}"
    fun devices(context:Context):List<AudioDeviceInfo> = runCatching {
        context.getSystemService(AudioManager::class.java).availableCommunicationDevices
    }.getOrDefault(emptyList())
    fun selected(context:Context):String?=prefs(context).getString(PREF,null)
    fun resolve(context:Context):Int?=selected(context)?.let { saved ->
        devices(context).filter{key(it)==saved}.singleOrNull()?.id
    }
    fun saveId(context:Context,id:Int?){
        if(id==null){prefs(context).edit().remove(PREF).apply();return}
        val device=devices(context).singleOrNull{it.id==id}?:return
        if(devices(context).count{key(it)==key(device)}==1)
            prefs(context).edit().putString(PREF,key(device)).apply()
        else prefs(context).edit().remove(PREF).apply()
    }
    fun choices(context:Context)=devices(context).groupBy(::key).values.mapNotNull{it.singleOrNull()}
}
@Composable
internal fun VoiceAudioDeviceSettings(){
    val context=LocalContext.current
    var devices by remember{mutableStateOf(VoiceAudioPreferences.choices(context))}
    var saved by remember{mutableStateOf(VoiceAudioPreferences.selected(context))}
    fun refresh(){devices=VoiceAudioPreferences.choices(context);saved=VoiceAudioPreferences.selected(context)}
    var bluetoothGranted by remember{mutableStateOf(context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)==PackageManager.PERMISSION_GRANTED)}
    val bluetooth=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->bluetoothGranted=granted;refresh()}
    val manager=remember(context){context.getSystemService(AudioManager::class.java)}
    DisposableEffect(manager){
        val callback=object:AudioDeviceCallback(){
            override fun onAudioDevicesAdded(addedDevices:Array<out AudioDeviceInfo>){refresh()}
            override fun onAudioDevicesRemoved(removedDevices:Array<out AudioDeviceInfo>){refresh()}
        }
        val registered=runCatching{manager.registerAudioDeviceCallback(callback,Handler(Looper.getMainLooper()))}.isSuccess
        onDispose{if(registered)runCatching{manager.unregisterAudioDeviceCallback(callback)}}
    }
    val options=devices.mapIndexed{index,device->"${device.productName} (${index+1})"}
    val selected=devices.indexOfFirst{it.id==VoiceAudioPreferences.resolve(context)}.let{options.getOrNull(it)?:"Automatic"}
    if(!bluetoothGranted)
        AksaraButton("Allow Bluetooth devices",{bluetooth.launch(Manifest.permission.BLUETOOTH_CONNECT)},Modifier.fillMaxWidth(),height=40.dp)
    AksaraGlobalSelector(listOf("Automatic")+options,selected,vertical=true){choice->
        VoiceAudioPreferences.saveId(context,devices.getOrNull(options.indexOf(choice))?.id);refresh()
    }
    if(saved!=null && VoiceAudioPreferences.resolve(context)==null)
        AksaraText("Saved device unavailable",size=11f,color=AksaraSemanticColour.warning)
}
