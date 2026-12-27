package my.aksara.nativeapp.feature.studio.video

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/** Streams a provider result into [target]; reports real byte progress only. */
internal interface VideoDownloader {
    suspend fun download(url: String, target: File, maxBytes: Long, onProgress: (received: Long, expected: Long?) -> Unit): Long
}

/** Reads actual container metadata and a thumbnail frame from a local file. */
internal interface VideoInspector {
    data class Metadata(val width: Int, val height: Int, val durationMs: Long)
    fun inspect(file: File): Metadata?
    fun thumbnail(file: File, target: File): Boolean
}

/**
 * Provider-independent Generate Video lifecycle owner. Jobs run in an application-scoped coroutine scope so leaving
 * the workspace does not stop them; persisted state lets [recover] resume or settle work after process recreation.
 */
internal class VideoGenerationEngine(
    private val store: VideoJobStore,
    private val scope: CoroutineScope,
    private val downloader: VideoDownloader,
    private val inspector: VideoInspector,
    private val providers: (String) -> VideoGenerationProvider? = VideoProviderRegistry::get,
    private val clock: () -> Long = System::currentTimeMillis,
    private val publish: (String, String) -> Unit = { _, _ -> },
) {
    private val running = java.util.concurrent.ConcurrentHashMap<String, Job>()
    /** Requests whose answer is still open. The provider may already have accepted, and charged for, any of them. */
    private val submitting = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val mutable = MutableStateFlow(store.list())
    val jobs: StateFlow<List<VideoJob>> = mutable.asStateFlow()

    sealed interface SubmitResult {
        data class Started(val job: VideoJob) : SubmitResult
        data class Duplicate(val job: VideoJob) : SubmitResult
        data class Rejected(val reasons: List<String>) : SubmitResult
    }

    private fun refresh() {
        val all = store.list()
        mutable.value = all
        val active = all.firstOrNull { it.state.active }
        publish("video.generate", if (active == null) "idle" else "running")
        publish("video.generate.progress", active?.progressPercent?.toString() ?: "idle")
        publish("video.generate.phase", active?.state?.name?.lowercase() ?: "idle")
    }

    suspend fun submit(request: VideoGenerationRequest): SubmitResult {
        val provider = providers(request.providerId)
        val caps = provider?.let { runCatching { it.capabilities() }.getOrNull() }
        val reasons = VideoRequestValidator.validate(request, caps)
        if (reasons.isNotEmpty() || provider == null) return SubmitResult.Rejected(reasons.ifEmpty { listOf("No compatible video provider is configured") })
        val key = request.idempotencyKey
        synchronized(this) {
            store.list().firstOrNull { it.idempotencyKey == key && it.state.active }?.let { return SubmitResult.Duplicate(it) }
            val now = clock()
            val job = VideoJob(UUID.randomUUID().toString(), key, request.providerId, request.mode, request.prompt.trim(),
                request.referencePath, request.referenceBytes, request.durationSeconds, VideoJobState.QUEUED, now, now)
            store.upsert(job)
            refresh()
            launch(job.id)
            return SubmitResult.Started(job)
        }
    }

    /** Retries a failed or cancelled job with the same request; never duplicates an active one. */
    fun retry(id: String): Boolean {
        val job = store.get(id) ?: return false
        if (job.state !in setOf(VideoJobState.FAILED, VideoJobState.CANCELLED) || id in submitting) return false
        if (store.list().any { it.id != id && it.idempotencyKey == job.idempotencyKey && it.state.active }) return false
        store.update(id) { it.transition(VideoJobState.QUEUED, clock()) { copy(remoteId = null, progressPercent = null, error = null, retryable = false) } }
        refresh()
        launch(id)
        return true
    }

    fun cancel(id: String) {
        val job = store.get(id) ?: return
        if (!job.state.active) return
        running.remove(id)?.cancel()
        scope.launch {
            withContext(NonCancellable) {
                // Settled first: a handle that arrives from here on finds a cancelled job and is cancelled by its own request.
                settle(id, VideoJobState.CANCELLED, null, retryable = true)
                store.get(id)?.remoteId?.let { remote -> runCatching { providers(job.providerId)?.cancel(remote) } }
            }
        }
    }

    /** False when a file of the job could not be removed; the job then stays in the list. */
    fun delete(id: String): Boolean {
        running.remove(id)?.cancel()
        return store.delete(id).also { refresh() }
    }

    /**
     * After process recreation: resume jobs whose provider handle survived; settle jobs that cannot continue.
     * Nothing is resubmitted automatically, so a recreated process can never create a duplicate paid request.
     */
    fun recover() {
        store.list().filter { it.state.active && running[it.id] == null }.forEach { job ->
            when {
                providers(job.providerId) == null -> settle(job.id, VideoJobState.FAILED, "Provider is no longer configured", retryable = true)
                job.remoteId == null -> settle(job.id, VideoJobState.FAILED,
                    if (job.state == VideoJobState.QUEUED) "Interrupted before the request was sent"
                    else "Interrupted while sending. The provider may have accepted it; check your provider account before a retry", retryable = true)
                else -> {
                    // A killed download/validation restarts from the provider status; partial bytes are discarded.
                    if (job.state == VideoJobState.DOWNLOADING || job.state == VideoJobState.VALIDATING) {
                        File(store.mediaDir, "${job.id}.mp4.part").delete()
                        store.update(job.id) { it.copy(state = VideoJobState.RUNNING, progressPercent = null, updatedAt = clock()) }
                    }
                    launch(job.id)
                }
            }
        }
        refresh()
    }

    private fun launch(id: String) {
        if (running[id]?.isActive == true) return
        val job = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            try { execute(id) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { settle(id, VideoJobState.FAILED, e.message ?: "Video generation failed", retryable = true) }
        }
        running[id] = job
        // Only this attempt leaves; a retry may already have taken its place.
        job.invokeOnCompletion { running.remove(id, job) }
        job.start()
    }

    private suspend fun execute(id: String) {
        var job = store.get(id) ?: return
        val provider = providers(job.providerId) ?: return settle(id, VideoJobState.FAILED, "Provider is no longer configured", true)
        if (job.remoteId == null) {
            job = store.update(id) { it.transition(VideoJobState.SUBMITTING, clock()) } ?: return
            refresh()
            val sent = job
            submitting += id
            // Once sent, the answer is always read: a handle nobody keeps is a job nobody can stop.
            val accepted = try { withContext(NonCancellable) {
                val remote = provider.submit(sent.toRequest(), sent.idempotencyKey)
                require(remote.isNotBlank() && remote.length <= 512) { "Provider returned an invalid job handle" }
                store.update(id) {
                    if (it.state.terminal) it.copy(remoteId = remote)
                    else it.transition(VideoJobState.RUNNING, clock()) { copy(remoteId = remote, progressPercent = null) }
                }.also { if (it == null || it.state.terminal) runCatching { provider.cancel(remote) } }
            } } finally { submitting -= id }
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            job = accepted?.takeIf { it.state.active } ?: return
            refresh()
        }
        val remote = job.remoteId ?: return
        val started = clock()
        var attempt = 0
        while (true) {
            when (val status = provider.status(remote)) {
                is VideoProviderStatus.Pending -> {
                    store.update(id) { it.transition(VideoJobState.RUNNING, clock()) { copy(progressPercent = status.progressPercent?.coerceIn(0, 100)) } }
                    refresh()
                    if (clock() - started > VideoPollingPolicy.MAX_TOTAL_MS) return settle(id, VideoJobState.FAILED, "Provider did not finish in time", true)
                    delay(VideoPollingPolicy.delayFor(attempt++))
                }
                is VideoProviderStatus.Ready -> return download(id, status)
                is VideoProviderStatus.Failed -> return settle(id, VideoJobState.FAILED, status.message, status.retryable)
                VideoProviderStatus.Cancelled -> return settle(id, VideoJobState.CANCELLED, null, true)
            }
        }
    }

    private suspend fun download(id: String, ready: VideoProviderStatus.Ready) {
        store.update(id) { it.transition(VideoJobState.DOWNLOADING, clock()) { copy(progressPercent = VideoDownloadPolicy.progressPercent(0, ready.expectedBytes)) } }
        refresh()
        val target = File(store.mediaDir, "$id.mp4")
        val partial = File(store.mediaDir, "$id.mp4.part")
        var lastPercent: Int? = -1
        try {
            val bytes = downloader.download(ready.downloadUrl, partial, VideoDownloadPolicy.MAX_BYTES) { received, expected ->
                val percent = VideoDownloadPolicy.progressPercent(received, expected ?: ready.expectedBytes)
                if (percent != lastPercent) {
                    lastPercent = percent
                    store.update(id) { if (it.state == VideoJobState.DOWNLOADING) it.transition(VideoJobState.DOWNLOADING, clock()) { copy(progressPercent = percent) } else it }
                    refresh()
                }
            }
            store.update(id) { it.transition(VideoJobState.VALIDATING, clock()) { copy(progressPercent = null) } }
            refresh()
            val head = partial.inputStream().use { input -> ByteArray(16).also { val n = input.read(it); require(n >= 12) { "Downloaded file is empty" } } }
            require(VideoDownloadPolicy.looksLikeVideo(head)) { "Downloaded file is not a video" }
            val meta = inspector.inspect(partial) ?: error("Video metadata could not be read")
            VideoOutputPolicy.validate(meta.width, meta.height)?.let { error(it) }
            require(meta.durationMs > 0) { "Video has no playable duration" }
            if (!partial.renameTo(target)) { target.delete(); check(partial.renameTo(target)) { "Could not store video" } }
            val thumb = File(store.thumbnailDir, "$id.jpg")
            val hasThumb = inspector.thumbnail(target, thumb)
            store.update(id) {
                it.transition(VideoJobState.SUCCEEDED, clock()) {
                    copy(outputPath = target.path, thumbnailPath = thumb.path.takeIf { hasThumb }, width = meta.width, height = meta.height,
                        durationMs = meta.durationMs, bytes = bytes, progressPercent = null, error = null)
                }
            }
            refresh()
        } catch (e: CancellationException) {
            partial.delete(); throw e
        } catch (e: Exception) {
            partial.delete(); target.delete()
            settle(id, VideoJobState.FAILED, e.message ?: "Video output is invalid", retryable = true)
        }
    }

    private fun settle(id: String, state: VideoJobState, error: String?, retryable: Boolean) {
        store.update(id) { current ->
            if (current.state.terminal) current
            else current.transition(state, clock()) { copy(error = error, retryable = retryable, progressPercent = null) }
        }
        refresh()
    }
}
