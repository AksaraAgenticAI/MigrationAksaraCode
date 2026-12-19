package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.flow.first
import my.aksara.nativeapp.core.network.NativeInferenceScheduler
import my.aksara.nativeapp.feature.voice.VoiceCaptureOwner

/** Observe existing owners. Never reserve a foreground slot or microphone for
 * background work. Recheck both after suspension, as the other can start first. */
internal object DreamingAvailability {
    val idle:Boolean get()=!VoiceCaptureOwner.lease.active&&NativeInferenceScheduler.activeCount.value==0

    suspend fun awaitIdle(){
        while(!idle){
            VoiceCaptureOwner.lease.awaitIdle()
            NativeInferenceScheduler.activeCount.first{it==0}
        }
    }
}
