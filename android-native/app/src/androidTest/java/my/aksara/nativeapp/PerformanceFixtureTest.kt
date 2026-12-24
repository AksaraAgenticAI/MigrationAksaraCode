package my.aksara.nativeapp

import android.os.Debug
import android.os.Handler
import android.os.HandlerThread
import android.view.FrameMetrics
import android.view.Window
import androidx.compose.runtime.*
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performScrollToIndex
import androidx.test.platform.app.InstrumentationRegistry
import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.feature.chat.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.Collections

/** Deterministic UI workload, not an AI/network latency measurement. */
class PerformanceFixtureTest {
    @get:Rule val compose = createAndroidComposeRule<VisualTestActivity>()

    @Test fun streamingRenderFixture() {
        val frames = Collections.synchronizedList(mutableListOf<Long>())
        val gpu = Collections.synchronizedList(mutableListOf<Long>())
        val handlerThread = HandlerThread("aksara-frame-measurement").apply { start() }
        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            frames.add(metrics.getMetric(FrameMetrics.TOTAL_DURATION))
            gpu.add(metrics.getMetric(FrameMetrics.GPU_DURATION))
        }
        val timestamp = 1794117600000L
        val history = (0 until 100).map { i ->
            Message("history-$i", if (i % 2 == 0) "user" else "assistant",
                "Antara aksara dan cahaya, perbualan $i mengekalkan konteks dan identiti.", timestamp)
        }
        var answer by mutableStateOf("")
        compose.setContent {
            AksaraScreen(ChatState(messages = history + Message("stream", "assistant", answer,
                timestamp, incomplete = true), busy = true, loaded = true), fixedTimestamp = timestamp)
        }
        compose.waitForIdle()
        // Warm text/font/shader resources using the same workload before collecting.
        repeat(20) {
            compose.runOnIdle { answer += " cahaya" }
            Thread.sleep(32)
        }
        compose.runOnIdle { compose.activity.window.addOnFrameMetricsAvailableListener(listener, Handler(handlerThread.looper)) }
        val before = Debug.getRuntimeStats()
        val start = System.nanoTime()
        try {
            repeat(180) {
                compose.runOnIdle { answer += " antara cahaya dan aksara" }
                Thread.sleep(32)
            }
            compose.waitForIdle()
        } finally {
            compose.runOnIdle { compose.activity.window.removeOnFrameMetricsAvailableListener(listener) }
            handlerThread.quitSafely()
            handlerThread.join()
        }
        val after = Debug.getRuntimeStats()
        val sortedFrames=frames.toList().filter{it>0}.sorted()
        check(sortedFrames.isNotEmpty()) { "No valid frame metrics collected" }
        fun percentile(p:Double):Long=sortedFrames[(kotlin.math.ceil(sortedFrames.size*p).toInt()-1).coerceIn(0,sortedFrames.lastIndex)]
        val report = JSONObject()
            .put("fixture", "100-history-180-stream-updates-32ms-debug")
            .put("elapsedNs", System.nanoTime() - start)
            .put("frameTotalNs", JSONArray(frames.toList()))
            .put("frameGpuNs", JSONArray(gpu.toList()))
            .put("frameCount",sortedFrames.size)
            .put("frameP50Ns",percentile(.50))
            .put("frameP95Ns",percentile(.95))
            .put("frameP99Ns",percentile(.99))
            .put("runtimeBefore", JSONObject(before))
            .put("runtimeAfter", JSONObject(after))
            .put("nativeHeapBytes", Debug.getNativeHeapAllocatedSize())
            .put("javaHeapUsedBytes", Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory())
            .put("api", android.os.Build.VERSION.SDK_INT)
            .put("abis", android.os.Build.SUPPORTED_ABIS.joinToString())
        check(frames.isNotEmpty()) { "No frame metrics collected" }
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        File(context.getExternalFilesDir(null), "streaming-render-fixture.json").writeText(report.toString(2))
        println("AKSARA_RENDER_METRICS=" + report)
    }

    /**
     * The reply people actually read: Markdown that grows to several thousand characters above earlier Markdown replies,
     * then a scroll through that history. Reports CPU time of the main thread, which a software GPU cannot distort.
     * With -e aksaraTrace true a second pass writes a sampled method trace instead of timings.
     */
    @Test fun markdownReplyFixture() {
        val timestamp = 1794117600000L
        val block = "## Bahagian\n\nAksara menyimpan **konteks** dan _identiti_ pada peranti, kemudian menyusun jawapan dengan `kod` dan pautan.\n\n" +
            "- Butiran pertama dengan **penekanan**\n- Butiran kedua yang lebih panjang supaya baris ini membalut pada skrin telefon\n\n" +
            "| Perkara | Nilai |\n| --- | --- |\n| Satu | 1 |\n| Dua | 2 |\n\n```kotlin\nval jawapan = listOf(1, 2, 3).sum()\n```\n\n"
        val prose = "Ayat biasa tanpa sebarang tanda, seperti kebanyakan jawapan pendek yang dibaca setiap hari. "
        val history = (0 until 40).map { i ->
            Message("history-$i", if (i % 2 == 0) "user" else "assistant",
                if (i % 2 == 0) "Soalan $i tentang konteks" else if (i % 4 == 1) block.repeat(3) else prose.repeat(8), timestamp)
        }
        fun mainCpu():Long { var value = 0L; compose.runOnUiThread { value = Debug.threadCpuTimeNanos() }; return value }
        var answer by mutableStateOf("")
        compose.setContent {
            AksaraScreen(ChatState(messages = history + Message("stream", "assistant", answer, timestamp, incomplete = true),
                busy = true, loaded = true), fixedTimestamp = timestamp)
        }
        compose.waitForIdle()
        val source = block.repeat(12)
        val step = 24
        val tracing = InstrumentationRegistry.getArguments().getString("aksaraTrace") == "true"
        val output = requireNotNull(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null))
        fun stream(text:String):JSONObject {
            compose.runOnIdle { answer = "" }
            compose.waitForIdle()
            val updates = text.length / step
            val before = mainCpu()
            for (n in 1..updates) {
                compose.runOnUiThread { answer = text.take(n * step) }
                Thread.sleep(32)
            }
            compose.waitForIdle()
            return JSONObject().put("updates", updates).put("mainCpuNsPerUpdate", (mainCpu() - before) / updates)
        }
        stream(source.take(1200)) // Loads fonts, classes and shaders first.
        if (tracing) Debug.startMethodTracingSampling(File(output, "markdown-reply.trace").path, 64 * 1024 * 1024, 1000)
        val report = JSONObject().put("markdown", stream(source)).put("prose", stream(prose.repeat(60)))
        val list = compose.onNode(hasTestTag("messages"))
        val before = mainCpu()
        repeat(2) {
            for (index in 40 downTo 1 step 2) list.performScrollToIndex(index)
            for (index in 1..40 step 2) list.performScrollToIndex(index)
        }
        compose.waitForIdle()
        report.put("scrollMainCpuNs", mainCpu() - before)
        if (tracing) Debug.stopMethodTracing()
        else File(output, "markdown-reply-fixture.json").writeText(report.toString(2))
        println("AKSARA_MARKDOWN_METRICS=" + report)
    }
}
