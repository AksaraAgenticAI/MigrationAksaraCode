package my.aksara.nativeapp.feature.voice

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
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
    }
    fun choices(context:Context)=devices(context).groupBy(::key).values.mapNotNull{it.singleOrNull()}
}
@Composable
internal fun VoiceAudioDeviceSettings(){
    val context=LocalContext.current
    val devices=remember{VoiceAudioPreferences.choices(context)}
    val options=devices.mapIndexed{index,device->"${device.productName} (${index+1})"}
    var selected by remember{mutableStateOf(devices.indexOfFirst{it.id==VoiceAudioPreferences.resolve(context)}.let{options.getOrNull(it)?:"Automatic"})}
    AksaraGlobalSelector(listOf("Automatic")+options,selected,vertical=true){choice->
        VoiceAudioPreferences.saveId(context,devices.getOrNull(options.indexOf(choice))?.id)
        selected=choice
    }
    if(VoiceAudioPreferences.selected(context)!=null && VoiceAudioPreferences.resolve(context)==null)
        AksaraText("Saved device unavailable",size=11f,color=AksaraSemanticColour.warning)
}
