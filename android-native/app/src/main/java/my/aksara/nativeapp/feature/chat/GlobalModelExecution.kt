package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Local generative inference allocates one large model at a time. Speech recognition is a separate,
 * much smaller allocation with its own lane: holding the generative lock for a whole microphone
 * session made dictation wait for a running reply and the reply wait for the microphone.
 */
internal object GlobalModelExecution {
    private val execution=Mutex()
    private val speech=Mutex()
    suspend fun <T> run(block:suspend ()->T):T=execution.withLock{block()}
    /** Serialises speech decoding only against other speech decoding. */
    suspend fun <T> runSpeech(block:suspend ()->T):T=speech.withLock{block()}
}
