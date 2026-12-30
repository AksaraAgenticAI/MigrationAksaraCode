package my.aksara.nativeapp.feature.voice

import android.app.Application
import android.content.Context
import android.os.Build
import android.os.SystemClock
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import my.aksara.engine.speechlocal.SherpaOnnxNative
import my.aksara.nativeapp.core.network.RuntimeTelemetry
import my.aksara.nativeapp.feature.chat.GlobalModelExecution
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

internal enum class SpeechEngine { ILMU, SHERPA, ANDROID }
internal object SpeechEngineSelection {
    fun fromStored(value:String?):SpeechEngine=when(value){
        "sherpa"->SpeechEngine.SHERPA
        "android"->SpeechEngine.ANDROID
        else->SpeechEngine.ILMU
    }
    fun cloudAllowed(explicit:Boolean?)=explicit==true
}

internal object BundledSpeech {
    private const val ASSET = "speech/scicom-v1"
    private val files = mapOf("encoder.int8.onnx" to 38973506L, "decoder.int8.onnx" to 6672512L,
        "joiner.int8.onnx" to 3584346L, "tokens.txt" to 75767L, "silero_vad.onnx" to 643854L)
    private val installation = Mutex()
    fun engine(context: Context): SpeechEngine =
        SpeechEngineSelection.fromStored(context.getSharedPreferences("aksara_voice", Context.MODE_PRIVATE).getString("asr_engine_v2", null))

    fun select(context: Context, engine: SpeechEngine) {
        context.getSharedPreferences("aksara_voice", Context.MODE_PRIVATE).edit()
            .putString("asr_engine_v2", engine.name.lowercase(java.util.Locale.ROOT)).apply()
        IlmuVoiceConsent.set(context,engine==SpeechEngine.ILMU)
    }

    fun isAvailable(app: Context): Boolean =
        Build.SUPPORTED_ABIS.contains("arm64-v8a") && SherpaOnnxNative.isAvailable() &&
            runCatching { app.assets.list(ASSET)?.let { entries -> files.keys.all { it in entries } } == true }.getOrDefault(false)

    private suspend fun model(app: Context): File = withContext(Dispatchers.IO) {
        installation.withLock {
            check(isAvailable(app)) { "Sherpa is unavailable in this build; choose Android Speech Engine" }
            val dir = File(app.noBackupFilesDir, ASSET)
            check(dir.isDirectory || dir.mkdirs())
            for ((name, size) in files) {
                ensureActive()
                val target = File(dir, name)
                if (target.isFile && target.length() == size) continue
                val temp = File.createTempFile("speech-", ".part", dir)
                try {
                    app.assets.open("$ASSET/$name").use { source ->
                        temp.outputStream().use { sink ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                ensureActive()
                                val n = source.read(buffer)
                                if (n < 0) break
                                sink.write(buffer, 0, n)
                            }
                        }
                    }
                    check(temp.length() == size && temp.renameTo(target)) { "Could not prepare built-in speech model" }
                } finally { temp.delete() }
            }
            dir
        }
    }

    // A recognizer session is expensive to open (about 49 MB of int8 models). Keep one warm between
    // microphone sessions and evict it after a quiet period. Access is serialised by runSpeech.
    private var warm: SherpaOnnxNative.Session? = null
    private var warmPath: String? = null
    private var evictJob: Job? = null
    private val housekeeping = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private const val WARM_IDLE_MS = 90_000L

    /** Make a used session indistinguishable from a freshly opened one, or report that it cannot be. */
    private fun recycle(session: SherpaOnnxNative.Session): Boolean = runCatching {
        // The decoder stream can only be reset once finished; a turn that ended early never finished it.
        if (runCatching { session.resetUtterance() }.isFailure) { session.finish(); session.resetUtterance() }
        // Two seconds of silence outlast the VAD's minimum-silence window, so no speech segment from the
        // previous session can complete inside the next one.
        val silence = FloatArray(16_000)
        repeat(2) { session.voiceActivity(silence, silence.size) }
        true
    }.getOrDefault(false)

    private fun closeWarm() {
        warm?.let { runCatching { it.close() } }
        warm = null; warmPath = null
    }

    /** After whoever is speaking now, never under them. */
    fun releaseWarm() { housekeeping.launch { GlobalModelExecution.runSpeech { closeWarm() } } }

    suspend fun <T> decode(app: Context, block: suspend (SherpaOnnxNative.Session) -> T): T {
        val path = model(app)
        return GlobalModelExecution.runSpeech {
            evictJob?.cancel(); evictJob = null
            withContext(Dispatchers.Default) {
                val reused = warm?.takeIf { warmPath == path.absolutePath }
                if (reused == null) closeWarm()
                val session = reused ?: SherpaOnnxNative.open(path.absolutePath)
                warm = null
                var healthy = false
                try {
                    block(session).also { healthy = true }
                } catch (e: CancellationException) {
                    // Cancelling stops between two decoding steps, so the loaded model is as good as before.
                    healthy = true
                    throw e
                } finally {
                    // A session whose decoding failed is never reused.
                    if (healthy && recycle(session)) {
                        warm = session; warmPath = path.absolutePath
                        evictJob = housekeeping.launch {
                            delay(WARM_IDLE_MS)
                            GlobalModelExecution.runSpeech { closeWarm() }
                        }
                    } else runCatching { session.close() }
                }
            }
        }
    }

    /** [onProgress] gets the share decoded so far (0 to 100) and the words found up to there. */
    suspend fun transcribe(app: Application, file: File, onPreparing: (Boolean) -> Unit,
                           onProgress: (Int, String) -> Unit): String {
        val text = StringBuilder()
        onPreparing(true)
        try {
            decode(app) { decoder ->
                withContext(Dispatchers.Main.immediate) { onPreparing(false) }
                val segmenter = SpeechUtterances(decoder)
                val gain = SpeechGain()
                val began = SystemClock.elapsedRealtime()
                var decoded = 0L
                VoicePcmDecoder.decodeEach(file) { samples, index, total ->
                    var at = 0
                    var reported = 0
                    while (at < samples.size) {
                        currentCoroutineContext().ensureActive()
                        val end = minOf(at + 320, samples.size)
                        val window = samples.copyOfRange(at, end)
                        gain.apply(window, window.size)
                        segmenter.accept(window, window.size)?.let { appendSpeech(text, it) }
                        at = end
                        if (at - reported >= SAMPLE_RATE || at == samples.size) {
                            reported = at
                            val share = SpeechProgress.percent(index, total, at, samples.size)
                            val words = joined(text, segmenter.partial())
                            withContext(Dispatchers.Main.immediate) { onProgress(share, words) }
                        }
                    }
                    decoded += samples.size
                }
                appendSpeech(text, segmenter.finish())
                RuntimeTelemetry.speechPace(decoded * 1000 / SAMPLE_RATE, SystemClock.elapsedRealtime() - began)
            }
        } finally { onPreparing(false) }
        return text.toString().ifBlank { error("No speech recognized") }
    }
}

private const val SAMPLE_RATE = SpeechReplay.SAMPLE_RATE

internal object SpeechProgress {
    /** Chunk [index] (from 1) of [total] is decoded up to [at] of its [size] samples. */
    fun percent(index: Int, total: Int, at: Int, size: Int): Int =
        if (total <= 0 || size <= 0) 0 else (((index - 1) + at.toDouble() / size) / total * 100).toInt().coerceIn(0, 100)
}

private fun joined(text: CharSequence, partial: String) =
    listOf(text.toString(), partial).filter(String::isNotBlank).joinToString(" ")

internal fun appendSpeech(output: StringBuilder, segment: String) {
    if (segment.isBlank()) return
    if (output.isNotEmpty()) output.append(' ')
    output.append(segment.trim())
}

/** Only the decoder stream is rotated. Keep a short audio pre-roll to cover
 * the VAD's decision delay and retain initial words when speech resumes. */
/** The decoder operations utterance segmentation needs; the bundled Sherpa session implements them natively. */
internal interface UtteranceDecoder {
    /** Bit 1: speech is being detected in this window. Bit 2: a speech segment completed. */
    fun voiceActivity(samples: FloatArray, count: Int): Int
    fun feed(samples: FloatArray, count: Int = samples.size)
    fun finish()
    fun text(): String
    fun resetUtterance()
}

private class SherpaUtteranceDecoder(private val session: SherpaOnnxNative.Session) : UtteranceDecoder {
    override fun voiceActivity(samples: FloatArray, count: Int) = session.voiceActivity(samples, count)
    override fun feed(samples: FloatArray, count: Int) { session.feed(samples, count) }
    override fun finish() { session.finish() }
    override fun text() = session.text()
    override fun resetUtterance() { session.resetUtterance() }
}

internal class SpeechUtterances(private val decoder: UtteranceDecoder) {
    constructor(session: SherpaOnnxNative.Session) : this(SherpaUtteranceDecoder(session) as UtteranceDecoder)

    private val preRoll = FloatArray(10240)
    private var buffered = 0
    private var head = 0
    private var active = false

    private fun remember(samples: FloatArray, count: Int) {
        for (i in 0 until count) {
            preRoll[head] = samples[i]
            head = (head + 1) % preRoll.size
            buffered = minOf(buffered + 1, preRoll.size)
        }
    }

    private fun feedPreRoll() {
        if (buffered == 0) return
        val first = (head + preRoll.size - buffered) % preRoll.size
        decoder.feed(FloatArray(buffered) { preRoll[(first + it) % preRoll.size] })
        buffered = 0
    }

    fun accept(samples: FloatArray, count: Int): String? {
        val activity = decoder.voiceActivity(samples, count)
        if (active) decoder.feed(samples, count)
        else {
            remember(samples, count)
            if (activity and 1 != 0 || activity and 2 != 0) {
                active = true
                feedPreRoll()
            }
        }
        if (active && activity and 2 != 0) {
            val final = finish()
            decoder.resetUtterance()
            active = false
            // The window that closed this utterance can already hold the onset of the next one; keep it as pre-roll
            // so the first syllable after a short pause is not clipped.
            remember(samples, count)
            return final
        }
        return null
    }

    fun partial(): String = if (active) decoder.text() else ""
    fun finish(): String {
        if (!active) feedPreRoll()
        decoder.finish()
        return decoder.text()
    }
}

/** The recorder stays open across decoder endpoints; only Stop/Cancel or a
 * completed Auto Conversation turn closes it. No raw recording leaves memory.
 *
 * The microphone opens before the recognizer model is loaded: audio is buffered in the shared ring while a cold
 * model (about 49 MB) is prepared, so the session is live immediately, nothing spoken during preparation is lost
 * and Stop during preparation still transcribes what was captured. */
internal class SherpaMicCapture {
    private val finishRequested = AtomicBoolean()
    @Volatile private var microphone: PcmCapture? = null

    /** Done: the microphone closes now, so decoding ends at the last word instead of chasing new sound. */
    fun finish() { finishRequested.set(true); microphone?.closeMicrophone() }

    /** Cancel: gives the microphone back at once, however long the decoder still needs to notice. */
    fun close() { finishRequested.set(true); microphone?.stop() }

    /** Streams from the shared [PcmCapture]; the same capture feeds the Android engine. */
    suspend fun listen(app: Context, autoTurn: Boolean, ready: suspend () -> Unit,
                       preview: suspend (String) -> Unit, onLevel: (Float) -> Unit = {},
                       shared: PcmCapture? = null, from: Long? = null): String {
        // Finished before it began: with captured audio in hand there is still something to decode.
        val recorded = shared?.takeIf { finishRequested.get() && it.ring.written > 0L }
        if (finishRequested.get() && recorded == null) {
            shared?.let{it.stop();withContext(NonCancellable){it.awaitStopped()}}
            return ""
        }
        val failure = java.util.concurrent.atomic.AtomicReference<String?>(null)
        // A capture handed over by another engine keeps its microphone and everything it has buffered;
        // this session owns it from here and stops it when done.
        val capture = shared?.takeIf { it.isRunning || it === recorded }?.also { it.rebind(onLevel) { message -> failure.set(message) } }
            ?: PcmCapture(bufferSeconds = PREPARATION_BUFFER_SECONDS).also { fresh ->
                shared?.let{it.stop();withContext(NonCancellable){it.awaitStopped()}}
                microphone=fresh
                if(finishRequested.get())fresh.closeMicrophone()
                try{
                    check(withContext(Dispatchers.IO){fresh.start(onLevel=onLevel,onFailure={failure.set(it)})}) { "Microphone unavailable" }
                }catch(e:Throwable){
                    fresh.stop();withContext(NonCancellable){fresh.awaitStopped()};throw e
                }
            }
        microphone = capture
        if(finishRequested.get())capture.closeMicrophone()
        try {
            // Capture is live from here; the model loads while audio accumulates in the ring.
            ready()
            val start = if (capture === shared) from else null
            return BundledSpeech.decode(app) { decoder -> transcribe(decoder, capture, failure, autoTurn, preview, start) }
        } finally {
            capture.stop()
            withContext(NonCancellable){capture.awaitStopped()}
        }
    }

    private suspend fun transcribe(decoder: SherpaOnnxNative.Session, capture: PcmCapture,
                                   failure: java.util.concurrent.atomic.AtomicReference<String?>,
                                   autoTurn: Boolean, preview: suspend (String) -> Unit, from: Long?): String {
        val text = StringBuilder()
        val segmenter = SpeechUtterances(decoder)
        // Start at the oldest buffered sample: speech during model preparation is decoded, not dropped.
        var cursor = maxOf(capture.ring.oldest(), from ?: 0L) and 1L.inv()
        val bytes = ByteArray(640)
        val normalized = FloatArray(bytes.size / 2)
        val gain = SpeechGain()
        val began = SystemClock.elapsedRealtime()
        val first = cursor
        var samplesSincePreview = 0
        var shown = ""
        var lastFrame = SystemClock.elapsedRealtime()
        fun frame(): Int {
            val (next, n) = capture.ring.read(cursor, bytes) { capture.ring.written }
            val even = if (n > 0) n and 1.inv() else 0
            if (even == 0) return 0
            cursor = next - (n - even) // stay sample aligned
            for (i in 0 until even / 2) {
                normalized[i] = ((bytes[2 * i + 1].toInt() shl 8) or (bytes[2 * i].toInt() and 0xff)).toShort() / 32768f
            }
            gain.apply(normalized, even / 2)
            return even / 2
        }
        while (!finishRequested.get()) {
            currentCoroutineContext().ensureActive()
            val n = frame()
            if (n == 0) {
                failure.get()?.let { throw IOException(it) }
                if (SystemClock.elapsedRealtime() - lastFrame >= 4000L) throw IOException("Microphone stopped producing audio")
                delay(10); continue
            }
            lastFrame = SystemClock.elapsedRealtime()
            val completed = segmenter.accept(normalized, n)
            samplesSincePreview += n
            if (completed != null || samplesSincePreview >= 1600) {
                if (completed != null) appendSpeech(text, completed)
                // The decoder waits for the screen here, so it goes there only with new words.
                val words = joined(text, if (completed != null) "" else segmenter.partial())
                if (words != shown) { shown = words; preview(words) }
                if (completed != null) if (autoTurn && text.isNotBlank()) return text.toString()
                samplesSincePreview = 0
            }
        }
        // Drain what was captured before Stop (including audio buffered during preparation) so no words are lost.
        while (true) {
            currentCoroutineContext().ensureActive()
            val n = frame()
            if (n == 0) break
            segmenter.accept(normalized, n)?.let { appendSpeech(text, it) }
        }
        appendSpeech(text, segmenter.finish())
        RuntimeTelemetry.speechPace((cursor - first) / SpeechReplay.BYTES_PER_MS, SystemClock.elapsedRealtime() - began)
        return text.toString()
    }

    internal companion object {
        /** Covers a cold model preparation on slower devices without unbounded memory (16 kHz mono PCM ≈ 0.96 MB). */
        const val PREPARATION_BUFFER_SECONDS = 30
    }
}
