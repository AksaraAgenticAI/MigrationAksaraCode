package my.aksara.nativeapp.feature.studio.video

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Test-only fakes exercise the provider-independent lifecycle; nothing here ships in the APK. */
@OptIn(ExperimentalCoroutinesApi::class)
class VideoGenerationTest {
    private val caps = VideoProviderCapabilities("fixture", "Fixture", setOf(VideoMode.TEXT_TO_VIDEO, VideoMode.IMAGE_TO_VIDEO),
        listOf(5, 8), 2000, 10L * 1024 * 1024, true, 720, 1280, true)

    private class FakeProvider(val caps: VideoProviderCapabilities, val statuses: ArrayDeque<VideoProviderStatus>) : VideoGenerationProvider {
        override val id = caps.providerId
        var submits = 0
        var cancels = 0
        override suspend fun capabilities() = caps
        override suspend fun submit(request: VideoGenerationRequest, idempotencyKey: String): String { submits++; return "remote-$submits" }
        override suspend fun status(remoteId: String) = statuses.removeFirstOrNull() ?: VideoProviderStatus.Pending(null)
        override suspend fun cancel(remoteId: String) { cancels++ }
    }

    private class FakeDownloader(val bytes: ByteArray) : VideoDownloader {
        val progress = mutableListOf<Long>()
        override suspend fun download(url: String, target: File, maxBytes: Long, onProgress: (Long, Long?) -> Unit): Long {
            target.writeBytes(bytes)
            onProgress(bytes.size / 2L, bytes.size.toLong()); progress += bytes.size / 2L
            onProgress(bytes.size.toLong(), bytes.size.toLong()); progress += bytes.size.toLong()
            return bytes.size.toLong()
        }
    }

    private class FakeInspector(val meta: VideoInspector.Metadata?) : VideoInspector {
        override fun inspect(file: File) = meta
        override fun thumbnail(file: File, target: File): Boolean { target.writeBytes(byteArrayOf(1)); return true }
    }

    private val mp4 = ByteArray(64).also { "ftyp".toByteArray().copyInto(it, 4) }

    private fun TestScope.engine(root: File, provider: FakeProvider?, meta: VideoInspector.Metadata? = VideoInspector.Metadata(720, 1280, 5000)) =
        VideoGenerationEngine(VideoJobStore(root), this, FakeDownloader(mp4), FakeInspector(meta), { id -> provider?.takeIf { it.id == id } }, { testScheduler.currentTime })

    private fun request(mode: VideoMode = VideoMode.TEXT_TO_VIDEO, ref: String? = null, bytes: Long = 0, duration: Int = 5) =
        VideoGenerationRequest("A quiet harbour at dawn", mode, ref, bytes, duration, "fixture")

    @Test fun outputIsLockedToPortraitNineSixteenAtMost720x1280() {
        assertNull(VideoOutputPolicy.validate(720, 1280))
        assertNull(VideoOutputPolicy.validate(576, 1024))
        assertNotNull(VideoOutputPolicy.validate(1080, 1920))
        assertNotNull(VideoOutputPolicy.validate(1280, 720))
        assertNotNull(VideoOutputPolicy.validate(720, 720))
        assertNotNull(VideoOutputPolicy.validate(0, 0))
        assertEquals(720 to 1280, VideoOutputPolicy.requested)
        assertFalse(caps.copy(supportsPortraitNineSixteen = false).compatible)
        assertEquals(720, caps.copy(maxWidth = 1080, maxHeight = 1920).outputWidth)
    }

    @Test fun validationFollowsProviderCapabilitiesAndRequiresAProvider() {
        assertEquals(listOf("No compatible video provider is configured"), VideoRequestValidator.validate(request(), null))
        assertTrue(VideoRequestValidator.validate(request(), caps).isEmpty())
        assertTrue(VideoRequestValidator.validate(request(duration = 6), caps).contains("Duration is not offered by the provider"))
        assertTrue(VideoRequestValidator.validate(request(VideoMode.IMAGE_TO_VIDEO), caps).contains("Select a reference image"))
        assertTrue(VideoRequestValidator.validate(request(VideoMode.IMAGE_TO_VIDEO, "/r.jpg", 1024), caps).isEmpty())
        assertTrue(VideoRequestValidator.validate(request(VideoMode.IMAGE_TO_VIDEO, "/r.jpg", 1024), caps.copy(modes = setOf(VideoMode.TEXT_TO_VIDEO)))
            .contains("Provider does not support image-to-video"))
        assertEquals(request().idempotencyKey, request().idempotencyKey)
        assertNotEquals(request().idempotencyKey, request(duration = 8).idempotencyKey)
    }

    @Test fun lifecycleTransitionsAreExplicit() {
        assertTrue(VideoJobState.canTransition(VideoJobState.QUEUED, VideoJobState.SUBMITTING))
        assertFalse(VideoJobState.canTransition(VideoJobState.QUEUED, VideoJobState.SUCCEEDED))
        assertFalse(VideoJobState.canTransition(VideoJobState.SUCCEEDED, VideoJobState.QUEUED))
        assertTrue(VideoJobState.canTransition(VideoJobState.FAILED, VideoJobState.QUEUED))
        assertTrue(VideoJobState.SUCCEEDED.terminal && VideoJobState.RUNNING.active)
    }

    @Test fun codecRoundTripsJobs() {
        val job = VideoJob("id", "key", "fixture", VideoMode.IMAGE_TO_VIDEO, "prompt", "/ref.jpg", 10, 5, VideoJobState.RUNNING, 1, 2,
            remoteId = "r", progressPercent = 40)
        assertEquals(listOf(job), VideoJobCodec.decode(VideoJobCodec.encode(listOf(job))))
    }

    @Test fun withoutAProviderNothingIsSubmitted() = runTest {
        val root = Files.createTempDirectory("video").toFile()
        val result = engine(root, null).submit(request())
        assertTrue(result is VideoGenerationEngine.SubmitResult.Rejected)
        assertTrue(VideoJobStore(root).list().isEmpty())
        root.deleteRecursively()
    }

    @Test fun successfulJobReportsOnlyRealProgressAndValidatesOutput() = runTest {
        val root = Files.createTempDirectory("video").toFile()
        val provider = FakeProvider(caps, ArrayDeque(listOf(VideoProviderStatus.Pending(null), VideoProviderStatus.Pending(50),
            VideoProviderStatus.Ready("https://example.invalid/v.mp4", mp4.size.toLong()))))
        val engine = engine(root, provider)
        val started = engine.submit(request()) as VideoGenerationEngine.SubmitResult.Started
        assertTrue(engine.submit(request()) is VideoGenerationEngine.SubmitResult.Duplicate)
        advanceUntilIdle()
        val done = VideoJobStore(root).get(started.job.id)!!
        assertEquals(VideoJobState.SUCCEEDED, done.state)
        assertEquals(1, provider.submits)
        assertEquals(720, done.width); assertEquals(1280, done.height)
        assertTrue(File(done.outputPath!!).exists())
        assertNull(done.progressPercent)
        root.deleteRecursively()
    }

    @Test fun landscapeOrUnreadableOutputFailsAndIsDiscarded() = runTest {
        val root = Files.createTempDirectory("video").toFile()
        val provider = FakeProvider(caps, ArrayDeque(listOf(VideoProviderStatus.Ready("https://example.invalid/v.mp4", null))))
        val started = engine(root, provider, VideoInspector.Metadata(1280, 720, 5000)).submit(request()) as VideoGenerationEngine.SubmitResult.Started
        advanceUntilIdle()
        val failed = VideoJobStore(root).get(started.job.id)!!
        assertEquals(VideoJobState.FAILED, failed.state)
        assertTrue(failed.error!!.contains("9:16"))
        assertTrue(VideoJobStore(root).mediaDir.listFiles()!!.isEmpty())
        root.deleteRecursively()
    }

    @Test fun cancelReachesTheProviderAndRetryReusesTheJob() = runTest {
        val root = Files.createTempDirectory("video").toFile()
        val provider = FakeProvider(caps, ArrayDeque())
        val engine = engine(root, provider)
        val started = engine.submit(request()) as VideoGenerationEngine.SubmitResult.Started
        testScheduler.advanceTimeBy(1)
        testScheduler.runCurrent()
        engine.cancel(started.job.id)
        testScheduler.runCurrent()
        assertEquals(VideoJobState.CANCELLED, VideoJobStore(root).get(started.job.id)!!.state)
        assertEquals(1, provider.cancels)
        assertTrue(engine.retry(started.job.id))
        assertEquals(1, VideoJobStore(root).list().size)
        engine.cancel(started.job.id)
        testScheduler.runCurrent()
        root.deleteRecursively()
    }

    @Test fun recoveryNeverResubmitsWithoutAProviderHandle() = runTest {
        val root = Files.createTempDirectory("video").toFile()
        val store = VideoJobStore(root)
        store.upsert(VideoJob("lost", "k", "fixture", VideoMode.TEXT_TO_VIDEO, "prompt", null, 0, 5, VideoJobState.SUBMITTING, 1, 1))
        val provider = FakeProvider(caps, ArrayDeque())
        engine(root, provider).recover()
        advanceUntilIdle()
        val job = store.get("lost")!!
        assertEquals(VideoJobState.FAILED, job.state)
        assertTrue(job.retryable)
        assertEquals(0, provider.submits)
        root.deleteRecursively()
    }
}
