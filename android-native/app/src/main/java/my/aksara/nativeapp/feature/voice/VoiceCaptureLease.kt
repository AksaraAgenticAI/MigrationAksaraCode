package my.aksara.nativeapp.feature.voice

/** Shared capture arbitration for app voice entry points; release by identity only. */
internal class VoiceCaptureLease{
    private var owner:Any?=null
    @Synchronized fun acquire(candidate:Any):Boolean{
        if(owner!=null&&owner!==candidate)return false
        owner=candidate;return true
    }
    @Synchronized fun release(candidate:Any){if(owner===candidate)owner=null}
}
internal object VoiceCaptureOwner{
    val lease=VoiceCaptureLease()
}
