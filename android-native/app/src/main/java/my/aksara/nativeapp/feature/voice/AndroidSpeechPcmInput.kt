package my.aksara.nativeapp.feature.voice

import android.annotation.SuppressLint
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.speech.RecognizerIntent
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants

/**
 * An in-memory, app-owned mic stream for Android Speech's API 33 segmented mode.
 * PCM goes only to the already selected recognizer; there is no recording file,
 * replay, or new transport. The worker owns the pipe's write endpoint.
 */
internal class AndroidSpeechPcmInput private constructor(
    private val recorder: AudioRecord,
    private val reader: ParcelFileDescriptor,
    private val writer: ParcelFileDescriptor
) {
    private val lock = Any()
    @Volatile private var ended = false
    private var workerStarted = false

    fun configure(intent: Intent) {
        intent.removeExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS)
        intent.removeExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS)
        intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, reader)
        intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
        intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
        intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, RATE)
        intent.putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE)
    }

    @SuppressLint("MissingPermission") // The owning speech session checked RECORD_AUDIO.
    fun start(onFailure: (Boolean) -> Unit) {
        recorder.startRecording()
        check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING)
        val worker = Thread({
            try {
                pump()
            } catch (e: Exception) {
                if (!ended) onFailure(e is UnreadPipe || (e is ErrnoException && e.errno == OsConstants.EPIPE))
            } finally {
                runCatching { writer.close() }
            }
        }, "aksara-speech-pcm")
        worker.start()
        workerStarted = true
    }

    // Close the producer (EOF) on Confirm/Stop; keep the reader alive for the
    // recognizer to drain queued frames and send a final segment.
    fun finish() = synchronized(lock) {
        if (!ended) {
            ended = true
            runCatching { recorder.stop() }
            runCatching { recorder.release() }
            if (!workerStarted) runCatching { writer.close() }
        }
    }

    fun close() {
        finish()
        runCatching { reader.close() }
    }

    private fun pump() {
        val pcm = ByteArray(640) // Up to 20 ms of mono PCM16.
        while (!ended) {
            val count = synchronized(lock) {
                if (ended) return
                recorder.read(pcm, 0, pcm.size, AudioRecord.READ_NON_BLOCKING)
            }
            check(count >= 0)
            if (count == 0) {
                Thread.sleep(10)
                continue
            }
            var offset = 0
            var lastWrite = SystemClock.elapsedRealtime()
            while (!ended && offset < count) {
                val sent = try {
                    Os.write(writer.fileDescriptor, pcm, offset, count - offset)
                } catch (e: ErrnoException) {
                    if (e.errno != OsConstants.EAGAIN && e.errno != OsConstants.EINTR) throw e
                    0
                }
                if (sent > 0) {
                    offset += sent
                    lastWrite = SystemClock.elapsedRealtime()
                } else {
                    // An OEM may accept the intent but never read its descriptor.
                    if (SystemClock.elapsedRealtime() - lastWrite >= 2_000L) throw UnreadPipe()
                    Thread.sleep(10)
                }
            }
        }
    }

    private class UnreadPipe : Exception()

    companion object {
        private const val RATE = 16_000

        @SuppressLint("MissingPermission") // Checked by AksaraSpeechInput before creating the session.
        fun open(): AndroidSpeechPcmInput? {
            val minimum = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (minimum <= 0) return null
            var recording: AudioRecord? = null
            var pipe: Array<ParcelFileDescriptor>? = null
            return try {
                val recorder = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minimum, 6_400))
                recording = recorder
                check(recorder.state == AudioRecord.STATE_INITIALIZED)
                val endpoints = ParcelFileDescriptor.createPipe()
                pipe = endpoints
                Os.fcntlInt(endpoints[1].fileDescriptor, OsConstants.F_SETFL, OsConstants.O_NONBLOCK)
                AndroidSpeechPcmInput(recorder, endpoints[0], endpoints[1])
            } catch (_: Exception) {
                pipe?.forEach { runCatching { it.close() } }
                recording?.let { runCatching { it.release() } }
                null
            }
        }
    }
}
