package my.aksara.nativeapp.feature.explore

import android.graphics.Color
import android.media.MediaMetadataRetriever
import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs

/** Two colors, one original sync frame. Actual Android decoder/encoder/muxer,
 * so a mere keyframe copy cannot pass the first-frame or duration assertions. */
@RunWith(AndroidJUnit4::class)
class VideoExportDeviceTest {
    @Test fun renderNonKeyframeCutsInReorderedTimeline()=runBlocking {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val context=instrumentation.targetContext
        val folder=File(context.cacheDir,"studio-editor").apply{mkdirs()}
        val source=File.createTempFile("video-fixture-",".mp4",folder)
        val output=File.createTempFile("video-precise-",".mp4",folder)
        try {
            instrumentation.context.assets.open("explore-video-fixture.mp4").use{input->source.outputStream().use{input.copyTo(it)}}
            val uri=FileProvider.getUriForFile(context,context.packageName+".autonomous.files",source)
            val cuts=listOf(ClipExport.Cut(uri,1100,1800),ClipExport.Cut(uri,200,900))
            val receipt=withTimeout(120_000){PreciseVideoExport.write(context,cuts,null,true,output)}
            assertEquals(1400L,receipt.requestedMs)
            assertTrue("duration ${receipt.actualMs}",abs(receipt.actualMs-1400)<=100)
            assertTrue(receipt.bytes>0)
            val decoded=MediaMetadataRetriever()
            try {
                decoded.setDataSource(output.path)
                assertEquals("yes",decoded.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO))
                assertNotEquals("yes",decoded.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO))
                fun pixel(time:Long):Int {
                    val frame=requireNotNull(decoded.getFrameAtTime(time,MediaMetadataRetriever.OPTION_CLOSEST))
                    return try{frame.getPixel(frame.width/2,frame.height/2)}finally{frame.recycle()}
                }
                val first=pixel(200_000);val second=pixel(900_000)
                assertTrue("first frame is blue: $first",Color.blue(first)>Color.red(first)+80)
                assertTrue("second frame is red: $second",Color.red(second)>Color.blue(second)+80)
            }finally{decoded.release()}
        }finally{source.delete();output.delete()}
    }
    @Test fun configuredMonochromeRenderUsesActualCodecAndProgress()=runBlocking {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val context=instrumentation.targetContext
        val folder=File(context.cacheDir,"studio-editor").apply{mkdirs()}
        val source=File.createTempFile("video-effect-fixture-",".mp4",folder)
        val output=File.createTempFile("video-effect-render-",".mp4",folder)
        try{
            instrumentation.context.assets.open("explore-video-fixture.mp4").use{input->source.outputStream().use{input.copyTo(it)}}
            val uri=FileProvider.getUriForFile(context,context.packageName+".autonomous.files",source)
            val observed=mutableListOf<Int>()
            val receipt=withTimeout(120_000){PreciseVideoExport.write(context,listOf(ClipExport.Cut(uri,200,900)),null,true,output,480,
                VideoEffect.MONOCHROME){if(it!=null)observed.add(it)}}
            assertEquals(700L,receipt.requestedMs)
            assertTrue(abs(receipt.actualMs-700)<=100)
            assertTrue(receipt.bytes>0)
            assertEquals(100,observed.last())
            assertTrue(observed.all{it in 0..100})
            val decoder=MediaMetadataRetriever()
            try{
                decoder.setDataSource(output.path)
                val width=checkNotNull(decoder.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)).toInt()
                val height=checkNotNull(decoder.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)).toInt()
                assertEquals(480,minOf(width,height))
                val frame=checkNotNull(decoder.getFrameAtTime(200_000,MediaMetadataRetriever.OPTION_CLOSEST))
                try{
                    val pixel=frame.getPixel(frame.width/2,frame.height/2)
                    assertTrue(abs(Color.red(pixel)-Color.green(pixel))<=20)
                    assertTrue(abs(Color.green(pixel)-Color.blue(pixel))<=20)
                }finally{frame.recycle()}
            }finally{decoder.release()}
        }finally{source.delete();output.delete()}
    }
}
