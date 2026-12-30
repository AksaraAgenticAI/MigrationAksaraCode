package my.aksara.nativeapp.feature.voice

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first

/** Shared capture arbitration for app voice entry points; release by identity only. */
internal class VoiceCaptureLease(private val onAcquire:()->Unit={}){
    private val busy=MutableStateFlow(false)
    val active:Boolean get()=busy.value
    suspend fun awaitIdle(){busy.first{!it}}
    private var owner:Any?=null
    @Synchronized fun acquire(candidate:Any):Boolean{
        if(owner!=null&&owner!==candidate)return false
        val held=owner
        owner=candidate;busy.value=true
        // The caller never learns that it holds a capture that failed here, so it could not release it either.
        try{onAcquire()}catch(e:Throwable){owner=held;busy.value=held!=null;throw e}
        return true
    }
    /** Continuous Android→Sherpa handover retains exclusive ownership atomically. */
    @Synchronized fun transfer(previous:Any,next:Any):Boolean{
        if(owner!==previous)return false
        owner=next
        return true
    }
    @Synchronized fun release(candidate:Any){if(owner===candidate){owner=null;busy.value=false}}
}
/** Each admitted voice lifetime gets a distinct identity. An old terminal callback
 * cannot free the replacement session; duplicate lifecycle starts are harmless. */
internal class VoiceSessionLease(private val lease:VoiceCaptureLease){
    private var current:Any?=null
    val active:Boolean @Synchronized get()=current!=null
    @Synchronized fun admit():Any?{
        if(current!=null)return null
        val ticket=Any()
        if(!lease.acquire(ticket))return null
        current=ticket
        return ticket
    }
    @Synchronized fun release(ticket:Any){
        if(current===ticket){current=null;lease.release(ticket)}
    }
}
internal object VoiceCaptureOwner{
    // What is read aloud would be heard by the microphone.
    val lease=VoiceCaptureLease{
        my.aksara.nativeapp.feature.library.BookListener.pause()
        my.aksara.nativeapp.feature.chat.ReplyListener.pause()
    }
}
