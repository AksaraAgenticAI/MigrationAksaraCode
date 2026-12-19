package my.aksara.nativeapp.feature.voice

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first

/** Shared capture arbitration for app voice entry points; release by identity only. */
internal class VoiceCaptureLease{
    private val busy=MutableStateFlow(false)
    val active:Boolean get()=busy.value
    suspend fun awaitIdle(){busy.first{!it}}
    private var owner:Any?=null
    @Synchronized fun acquire(candidate:Any):Boolean{
        if(owner!=null&&owner!==candidate)return false
        owner=candidate;busy.value=true;return true
    }
    @Synchronized fun release(candidate:Any){if(owner===candidate){owner=null;busy.value=false}}
}
internal object VoiceCaptureOwner{
    val lease=VoiceCaptureLease()
}
