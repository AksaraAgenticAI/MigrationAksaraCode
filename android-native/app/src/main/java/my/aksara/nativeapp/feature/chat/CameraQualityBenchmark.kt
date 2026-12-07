package my.aksara.nativeapp.feature.chat

import android.content.Context
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

internal data class CameraBenchmarkSample(val width:Int,val height:Int,val metrics:CameraImageMetrics,val elapsedMs:Long)

/** Descriptive reference comparison; never ranks image quality from uncalibrated metrics. */
internal object CameraQualityBenchmark {
    private suspend fun sample(context:Context,uri:Uri):CameraBenchmarkSample {
        val start=SystemClock.elapsedRealtime()
        var width=0; var height=0
        val tiny=ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver,uri)) { decoder,info,_ ->
            width=info.size.width; height=info.size.height
            require(width in 1..32000 && height in 1..32000)
            decoder.setTargetSize(1,1); decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
        }
        tiny.recycle()
        val metrics=CameraImagePipeline.inspect(context,uri)
        return CameraBenchmarkSample(width,height,metrics,SystemClock.elapsedRealtime()-start)
    }
    suspend fun compare(context:Context,first:Uri,second:Uri):String=withContext(Dispatchers.IO) {
        val a=sample(context,first); val b=sample(context,second)
        report(a,b)
    }
    fun report(a:CameraBenchmarkSample,b:CameraBenchmarkSample):String=buildString {
        appendLine("Aksara Camera Reference Benchmark")
        appendLine("A / B")
        appendLine("Resolution: ${a.width}×${a.height} / ${b.width}×${b.height}")
        appendLine("Brightness: ${a.metrics.brightness}% / ${b.metrics.brightness}%")
        appendLine("Contrast: ${a.metrics.contrast}% / ${b.metrics.contrast}%")
        appendLine("Clipped pixels: ${a.metrics.clippedPercent}% / ${b.metrics.clippedPercent}%")
        appendLine("Edge detail: ${a.metrics.detail}% / ${b.metrics.detail}%")
        appendLine("Inspection: ${a.elapsedMs} ms / ${b.elapsedMs} ms")
        append("Descriptive only. Match scene, framing and exposure. No quality ranking or capture-speed claim.")
    }
    fun pruneOldCache(context:Context) {
        val folder=File(context.cacheDir,"camera-vision")
        val cutoff=System.currentTimeMillis()-48L*60*60*1000
        folder.listFiles()?.filter { it.isFile && it.lastModified() in 1 until cutoff &&
            it.name.matches(Regex("(aksara|burst|fusion|edit|raw|develop|cinematic)-[a-fA-F0-9-]+\\.(jpg|mp4|dng)")) }
            ?.forEach { runCatching { it.delete() } }
    }
}
