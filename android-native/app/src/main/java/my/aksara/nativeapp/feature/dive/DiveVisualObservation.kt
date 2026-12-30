package my.aksara.nativeapp.feature.dive

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.os.Build
import android.view.accessibility.AccessibilityWindowInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.network.ChatEvent
import my.aksara.nativeapp.core.network.NativeCognitivePlan
import my.aksara.nativeapp.core.network.NativeSensitiveInput
import my.aksara.nativeapp.core.platform.NativeLocalOcr
import my.aksara.nativeapp.feature.chat.OneQuestion
import java.io.ByteArrayOutputStream
import java.io.IOException

/** Optional read-only observation owned by the current service/session. No files, continuous capture or action output. */
internal class DiveVisualObservation(private val service: DiveAccessibilityService, private val scope: CoroutineScope) {
    data class State(val status: String = "", val busy: Boolean = false,
        val preview: Bitmap? = null, val ocr: String = "", val answer: String = "",
        val candidate: DiveVisualPolicy.Ticket? = null)

    private val mutable = MutableStateFlow(State())
    val state = mutable.asStateFlow()
    private var ticket: DiveVisualPolicy.Ticket? = null
    private var job: Job? = null

    /** Bound to a service owner and the actual active app window; no display screenshot fallback. */
    private fun current(grant: DiveVisualPolicy.Ticket): Boolean {
        if (ticket != grant || !DiveRuntime.ownsDevice(service)) return false
        val snapshot = DiveRuntime.state.value
        val live = service.currentScreen()
        return DiveVisualPolicy.mayDeliver(grant, ticket, snapshot, live) &&
            runCatching { service.windows.any { it.id == grant.windowId && it.type == AccessibilityWindowInfo.TYPE_APPLICATION } }
                .getOrDefault(false)
    }

    /** Called only by the explicit local-only capture button. Android enforces protected windows. */
    fun capture(snapshot: DiveRuntime.Snapshot) {
        if (ticket != null || mutable.value.busy) return
        val grant = DiveVisualPolicy.bind(snapshot, Build.VERSION.SDK_INT) ?: run {
            mutable.value = State(status = "Visual reading unavailable for this window.")
            return
        }
        ticket = grant
        if (!current(grant)) { cancel(); return }
        mutable.value = State(status = "Reading this window on the device…", busy = true)
        if (Build.VERSION.SDK_INT < 34) { fail(grant, "Window screenshots require Android 14 or newer."); return }
        try {
            service.takeScreenshotOfWindow(grant.windowId, service.mainExecutor,
                object : AccessibilityService.TakeScreenshotCallback {
                    override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                        val buffer = result.hardwareBuffer
                        try {
                            if (!current(grant)) { if (ticket == grant) cancel(); return }
                            val hardware = Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)
                                ?: error("Window image unavailable")
                            val preview = try { softwarePreview(hardware) } finally { hardware.recycle() }
                            if (!current(grant)) { preview.recycle(); if (ticket == grant) cancel(); return }
                            readLocal(grant, preview)
                        } catch (_: Exception) { fail(grant, "Window image could not be read on this device.") }
                        catch (_: OutOfMemoryError) { fail(grant, "Window image exceeds available device memory.") }
                        finally { buffer.close() }
                    }
                    override fun onFailure(errorCode: Int) {
                        // Never fall back to a full display capture or try to bypass FLAG_SECURE.
                        fail(grant, if (errorCode == AccessibilityService.ERROR_TAKE_SCREENSHOT_SECURE_WINDOW)
                            "Android protects this window. No image was captured."
                            else "Android did not provide this window image.")
                    }
                })
        } catch (_: Exception) { fail(grant, "Android did not authorize this window image.") }
    }

    private fun softwarePreview(source: Bitmap): Bitmap {
        val longest = maxOf(source.width, source.height)
        require(source.width > 0 && source.height > 0 && source.width.toLong() * source.height <= 16_000_000L)
        val copy = requireNotNull(source.copy(Bitmap.Config.ARGB_8888, false))
        if (longest <= 1600) return copy
        val scale = 1600f / longest
        return try {
            Bitmap.createScaledBitmap(copy, (copy.width * scale).toInt().coerceAtLeast(1),
                (copy.height * scale).toInt().coerceAtLeast(1), true)
        } finally { copy.recycle() }
    }

    private fun readLocal(grant: DiveVisualPolicy.Ticket, preview: Bitmap) {
        job = scope.launch {
            var handedToPreview = false
            try {
                val words = NativeLocalOcr.readBitmap(service, requireNotNull(preview.copy(Bitmap.Config.ARGB_8888, false)))
                currentCoroutineContext().ensureActive()
                if (!current(grant)) { if (ticket == grant) cancel(); return@launch }
                if (DiveVisualPolicy.protectsImage(words)) {
                    fail(grant, "Potentially protected content found. Image and text discarded.")
                    return@launch
                }
                // The user sees the frozen, bounded image before a separate cloud choice.
                mutable.value = State(status = "Local OCR finished (Malay/English Latin). Check the image.",
                    preview = preview, ocr = words.take(2000), candidate = grant)
                handedToPreview = true
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { fail(grant, "Local OCR unavailable. No image was sent.") }
            catch (_: OutOfMemoryError) { fail(grant, "Local OCR ran out of available memory. No image was sent.") }
            finally { if (!handedToPreview) preview.recycle() }
        }
    }

    /** Second explicit user choice. The displayed frozen image is the only image sent. No automatic replay. */
    fun sendToVision(grant: DiveVisualPolicy.Ticket) {
        val shown = mutable.value
        val image = shown.preview ?: return
        if (!DiveVisualPolicy.mayShare(grant, ticket, shown.candidate, shown.busy, DiveRuntime.state.value, service.currentScreen()) ||
            !current(grant)) { cancel(); return }
        // Consume the UI candidate before suspending; a duplicate tap cannot dispatch.
        mutable.value = State(status = "Reading the approved image with Adaptive Vision…", busy = true)
        job = scope.launch {
            try {
                val encoded = withContext(Dispatchers.IO) {
                    val bytes = ByteArrayOutputStream().use { out ->
                        check(image.compress(Bitmap.CompressFormat.JPEG, 85, out))
                        out.toByteArray()
                    }
                    try {
                        check(bytes.size in 1..3_000_000)
                        android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
                    } finally { bytes.fill(0) }
                }
                currentCoroutineContext().ensureActive()
                if (!current(grant)) { if (ticket == grant) cancel(); return@launch }
                val body = DiveVisualPayload.create(encoded, NativeCognitivePlan.savedMode(service))
                var terminal: ChatEvent.Done? = null
                OneQuestion.api(service.applicationContext).chat(body).collect { event ->
                    if (event is ChatEvent.Done) terminal = event
                }
                currentCoroutineContext().ensureActive()
                if (!current(grant)) { if (ticket == grant) cancel(); return@launch }
                val done = terminal ?: throw IOException("Vision reply missing")
                if (done.partial || done.nativeAction != null || done.actionTurn?.calls?.isNotEmpty() == true ||
                    NativeSensitiveInput.detected(done.reply)) throw IOException("Vision observation not safe or complete")
                // No planner input, native tool, chat history, or action receipt is created from pixels.
                mutable.value = State(status = "Visual observation only", answer = done.reply.take(2500))
                // Keep grant to invalidate the visible read-only answer on window/session changes.
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { fail(grant, "No eligible complete visual answer was available. No device action was executed.") }
        }
    }

    fun sync(snapshot: DiveRuntime.Snapshot) {
        ticket?.let { if (!DiveVisualPolicy.matches(it, snapshot, snapshot.screen)) cancel() }
    }

    /** Discard all references. A native OCR call already admitted may unwind, but cannot publish/send after cancellation. */
    fun cancel() {
        ticket = null
        job?.cancel(); job = null
        mutable.value = State()
        // A previously composed preview may still be rendered this frame; remove references rather than recycling under Compose.
    }

    private fun fail(grant: DiveVisualPolicy.Ticket, message: String) {
        if (ticket != grant) return
        ticket = null
        mutable.value = State(status = message)
    }
}
