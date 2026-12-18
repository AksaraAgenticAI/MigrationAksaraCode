package my.aksara.engine.localinference

import java.io.File
import java.nio.ByteBuffer
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Single process-wide native owner, no detached jobs. This module is not yet
 * packaged in Main Chat; its caller must own the private root and model approval. */
object CpuLocalInferenceEngine : LocalInferenceEngine {
    private val lock = Mutex()
    private data class Configuration(val root: File, val resources: () -> LocalResourceSnapshot,val chatTrial:Boolean)
    private var configuration: Configuration? = null
    private var active: Pair<Long, Int>? = null

    suspend fun configure(privateModelRoot: File,chatTrial:Boolean=false, resources: () -> LocalResourceSnapshot) = lock.withLock {
        check(active == null) { "Unload the model before changing the private root." }
        configuration = Configuration(privateModelRoot.canonicalFile, resources,chatTrial)
    }

    override fun capabilities() = LocalInferenceCapabilities(
        setOf("arm64-v8a"), if (LlamaCppNative.isAvailable()) setOf("cpu") else emptySet(),
        true, 2048
    )

    private fun failure(code: LocalInferenceError) = LocalInferenceResult.Failure(code)
    private fun status(value: Int): LocalInferenceResult<Unit> = when (value) {
        0 -> LocalInferenceResult.Success(Unit)
        1 -> failure(LocalInferenceError.INVALID_MODEL)
        2 -> failure(LocalInferenceError.MODEL_NOT_LOADED)
        3 -> failure(LocalInferenceError.INVALID_REQUEST)
        4 -> failure(LocalInferenceError.CANCELLED)
        else -> failure(LocalInferenceError.INTERNAL)
    }

    // A cancelled waiter signals the native operation, then structured scope
    // joins the worker before releasing the serialized owner/ticket.
    private suspend fun <T> nativeCall(block: (Long) -> T): T {
        val ticket = LlamaCppNative.begin()
        check(ticket != 0L) { "Native owner unavailable." }
        try {
            return coroutineScope {
                val worker = async(Dispatchers.IO) { block(ticket) }
                try { worker.await() }
                finally { if (!worker.isCompleted) LlamaCppNative.cancel(ticket) }
            }
        } finally { LlamaCppNative.end(ticket) }
    }

    override suspend fun loadModel(model: LocalModelDescriptor): LocalInferenceResult<Unit> = lock.withLock {
        if (!LlamaCppNative.isAvailable()) return@withLock failure(LocalInferenceError.RUNTIME_UNAVAILABLE)
        val config = configuration ?: return@withLock failure(LocalInferenceError.INVALID_MODEL)
        val verified = withContext(Dispatchers.IO) {
            LocalModelAdmission.verify(config.root, model) { ensureActive() }
        } ?: return@withLock failure(LocalInferenceError.INVALID_MODEL)
        // Native replacement unloads the previous model before allocating another.
        val resourceSnapshot=config.resources()
        val context = LocalResourceAdmission.admittedContext(verified.bytes, model.contextTokens, resourceSnapshot,config.chatTrial)
            ?: return@withLock LocalInferenceResult.Failure(LocalInferenceError.INSUFFICIENT_MEMORY,
                "Available RAM: "+resourceSnapshot.availableBytes/1048576L+" MiB; estimated required: "+(LocalResourceAdmission.requiredBytes(verified.bytes,model.contextTokens,config.chatTrial)?:0L)/1048576L+" MiB; low memory: "+resourceSnapshot.lowMemory+"; thermal: "+resourceSnapshot.thermalStatus)
        val threads=LocalResourceAdmission.admit(verified.bytes,context,resourceSnapshot,config.chatTrial)?:return@withLock failure(LocalInferenceError.INSUFFICIENT_MEMORY)
        active = null
        try {
            val result = status(nativeCall { LlamaCppNative.load(it,
                verified.file.path.toByteArray(Charsets.UTF_8), context, threads) })
            if (result is LocalInferenceResult.Success) {
                active = verified.bytes to context
                android.util.Log.i("AksaraLocalMemory","admittedContext="+context+" requestedContext="+model.contextTokens)
            }
            result
        } catch (e: CancellationException) {
            // If native finished load just before cancellation, retire that model too.
            withContext(NonCancellable) { runCatching { nativeCall { LlamaCppNative.unload(it) } } }
            throw e
        } catch (e: LinkageError) { failure(LocalInferenceError.RUNTIME_UNAVAILABLE) }
          catch (e: Exception) { failure(LocalInferenceError.INTERNAL) }
    }

    suspend fun currentContextTokens():Int?=lock.withLock{active?.second}

    override suspend fun generate(request: LocalInferenceRequest): LocalInferenceResult<LocalInferenceOutput> =
        generateStreaming(request) { }

    override suspend fun generateStreaming(request: LocalInferenceRequest, onDelta: (String) -> Unit): LocalInferenceResult<LocalInferenceOutput> =
        generateStreaming(request, { _, _, _ -> }, onDelta)

    /** Native phase callbacks are observational; no prompt contents or invented timings. */
    suspend fun generateStreaming(request: LocalInferenceRequest, onProgress:(Int,Int,Int)->Unit, onDelta:(String)->Unit): LocalInferenceResult<LocalInferenceOutput> = lock.withLock {
        if (!LlamaCppNative.isAvailable()) return@withLock failure(LocalInferenceError.RUNTIME_UNAVAILABLE)
        val loaded = active ?: return@withLock failure(LocalInferenceError.MODEL_NOT_LOADED)
        val config = configuration ?: return@withLock failure(LocalInferenceError.RUNTIME_UNAVAILABLE)
        val prompt = request.prompt.toByteArray(Charsets.UTF_8)
        if (prompt.size !in 1..16384 || request.prompt.isBlank() || '\u0000' in request.prompt ||
            request.maxOutputTokens !in 1..512 || !request.temperature.isFinite() || request.temperature !in 0f..2f)
            return@withLock failure(LocalInferenceError.INVALID_REQUEST)
        // Fresh pressure check: model weights are already resident/mapped, but
        // still reserve space for the new per-request context and Android.
        val snapshot = config.resources()
        val contextReserve = (LocalResourceAdmission.requiredBytes(loaded.first, loaded.second,config.chatTrial)
            ?: return@withLock failure(LocalInferenceError.INVALID_MODEL)) - loaded.first
        val threads = LocalResourceAdmission.threads(snapshot)
        if (threads == null || snapshot.availableBytes < contextReserve)
            return@withLock failure(LocalInferenceError.INSUFFICIENT_MEMORY)
        try {
            val stream = LocalUtf8Stream()
            val requestJob = currentCoroutineContext()[Job]
            val bytes = nativeCall { ticket ->
                LlamaCppNative.generate(ticket, prompt, request.maxOutputTokens, request.temperature, threads,
                    object : NativeTokenReceiver {
                        override fun onBytes(bytes:ByteArray):Boolean {
                            if (requestJob?.isActive == false) return false
                            val delta = stream.append(bytes)
                            if (delta.isNotEmpty()) onDelta(delta)
                            return true
                        }
                        override fun onProgress(stage:Int,promptTokens:Int,processedTokens:Int) {
                            if(requestJob?.isActive != false) onProgress.invoke(stage,promptTokens,processedTokens)
                        }
                    }, request.applyChatTemplate)
            } ?: return@withLock failure(LocalInferenceError.INTERNAL)
            val result = decode(bytes, request.maxOutputTokens, loaded.second)
            if (result is LocalInferenceResult.Success) {
                val tail = stream.finish()
                if (tail.isNotEmpty()) onDelta(tail)
                if (stream.text != result.value.text) return@withLock failure(LocalInferenceError.INTERNAL)
            }
            result
        } catch (e: CancellationException) { throw e }
          catch (e: LinkageError) { failure(LocalInferenceError.RUNTIME_UNAVAILABLE) }
          catch (e: Exception) { failure(LocalInferenceError.INTERNAL) }
    }

    internal fun decode(bytes: ByteArray, maxOutput: Int, context: Int): LocalInferenceResult<LocalInferenceOutput> {
        if (bytes.size !in 12..65548) return failure(LocalInferenceError.INTERNAL)
        val data = ByteBuffer.wrap(bytes)
        val result = status(data.int)
        if (result is LocalInferenceResult.Failure) return result
        val input = data.int
        val output = data.int
        if (input !in 1..context || output !in 1..maxOutput || input + output > context)
            return failure(LocalInferenceError.INTERNAL)
        val text = try { Charsets.UTF_8.newDecoder().decode(data).toString() }
                   catch (e: java.nio.charset.CharacterCodingException) { return failure(LocalInferenceError.INTERNAL) }
        if (text.isBlank()) return failure(LocalInferenceError.INTERNAL)
        return LocalInferenceResult.Success(LocalInferenceOutput(text, input, output))
    }

    override suspend fun unloadModel(): LocalInferenceResult<Unit> = lock.withLock {
        if (!LlamaCppNative.isAvailable()) return@withLock failure(LocalInferenceError.RUNTIME_UNAVAILABLE)
        withContext(NonCancellable) {
            try {
                val result = status(nativeCall { LlamaCppNative.unload(it) })
                if (result is LocalInferenceResult.Success) active = null
                result
            } catch (e: LinkageError) { failure(LocalInferenceError.RUNTIME_UNAVAILABLE) }
              catch (e: Exception) { failure(LocalInferenceError.INTERNAL) }
        }
    }
}
