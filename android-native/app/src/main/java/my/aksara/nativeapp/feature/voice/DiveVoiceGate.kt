package my.aksara.nativeapp.feature.voice

import my.aksara.nativeapp.feature.dive.DivePhase
import my.aksara.nativeapp.feature.dive.DiveSession

/** Background capture can only inherit a user-started foreground Dive session. */
internal object DiveVoiceGate {
    fun admit(session: DiveSession, microphoneGranted: Boolean, ilmuConsent: Boolean): Boolean =
        session.phase == DivePhase.OBSERVING && microphoneGranted && ilmuConsent
}
