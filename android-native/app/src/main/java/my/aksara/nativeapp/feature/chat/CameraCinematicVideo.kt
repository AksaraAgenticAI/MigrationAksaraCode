@file:OptIn(androidx.media3.common.util.UnstableApi::class)
package my.aksara.nativeapp.feature.chat

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.opengl.GLES20
import android.os.PowerManager
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.media3.common.C
import com.google.mediapipe.framework.image.BitmapImageBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal object CameraVideoTimeline {
    fun lowerBound(size:Int,time:Long,at:(Int)->Long):Int {
        var lo=0;var hi=size
        while(lo<hi){
            val mid=lo+(hi-lo)/2
            if(at(mid)<time)lo=mid+1 else hi=mid
        }
        return lo
    }
    fun keyCount(duration:Long,step:Long):Long {
        require(duration>0&&duration<=Long.MAX_VALUE/1000&&step>0)
        val last=duration-1
        return last/step+1+if(last%step==0L)0 else 1
    }
    fun sampleTimes(duration:Long,step:Long):Sequence<Long> = sequence {
        require(duration>0&&duration<=Long.MAX_VALUE/1000&&step>0)
        for(ms in 0L until duration step step)yield(ms)
        if((duration-1)%step!=0L)yield(duration-1)
    }
}
internal data class CameraFocusKey(val timeUs: Long,val x: Float,val y: Float,val rx: Float,val ry: Float)
internal object CameraCinematicMath {
    fun at(keys: List<CameraFocusKey>,timeUs: Long): CameraFocusKey? {
        if(keys.isEmpty()) return null
        val end=CameraVideoTimeline.lowerBound(keys.size,timeUs){keys[it].timeUs}
        if(end==0) return keys.first().takeIf { it.timeUs-timeUs<=1_500_000L }
        if(end==keys.size) return keys.last().takeIf { timeUs-it.timeUs<=1_500_000L }
        val a=keys[end-1]; val b=keys[end]
        if(b.timeUs-a.timeUs>2_000_000L) return null
        val t=((timeUs-a.timeUs).toDouble()/(b.timeUs-a.timeUs).coerceAtLeast(1L)).toFloat().coerceIn(0f,1f)
        fun lerp(x:Float,y:Float)=x+(y-x)*t
        return CameraFocusKey(timeUs,lerp(a.x,b.x),lerp(a.y,b.y),lerp(a.rx,b.rx),lerp(a.ry,b.ry))
    }
}

/** Subject-centered focus for live CameraX/Media3 and optional post-capture export; not metric depth. */
internal object CameraCinematicVideo {
    private data class VideoInfo(val width:Int,val height:Int,val hasAudio:Boolean,val durationMs:Long,val bitRate:Long)
    private fun info(context:Context,uri:Uri):VideoInfo {
        val metadata=MediaMetadataRetriever()
        try {
            metadata.setDataSource(context,uri)
            val w=metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()?:0
            val h=metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()?:0
            val rotation=metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull()?:0
            require(w>0&&h>0){"Invalid video dimensions"}
            val rotated=rotation==90||rotation==270
            return VideoInfo(if(rotated)h else w,if(rotated)w else h,
                metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)=="yes",
                metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?:0L,
                metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull()?:0L)
        }finally{metadata.release()}
    }
    suspend fun export(context: Context,uri: Uri,output: File,mode: CameraVideoFocusMode = CameraVideoFocusMode.TRACKED) {
        try {
            val source=withContext(Dispatchers.IO){info(context,uri)}
            require(source.durationMs>0){"Invalid video duration"}
            val estimatedBytes=if(source.bitRate>0)source.bitRate.toDouble()*source.durationMs/8000.0 else 0.0
            val required=estimatedBytes*2.0+128.0*1024*1024
            require((output.parentFile?.usableSpace?:0L).toDouble()>=required){"Insufficient storage for video export"}
            val effect: GlEffect = if (mode == CameraVideoFocusMode.TRACKED) {
                val keys=withContext(Dispatchers.Default) { scan(context,uri) }
                require(keys.size>=2) { "Video subject could not be tracked." }
                FocusEffect(keys)
            } else CameraDenseDepthVideo.effect(context,uri,mode == CameraVideoFocusMode.DEPTH_MAP)
            val hasAudio=source.hasAudio
            withContext(Dispatchers.Main.immediate) {
                suspendCancellableCoroutine<Unit> { cont ->
                    val item=EditedMediaItem.Builder(MediaItem.fromUri(uri)).setEffects(
                        Effects(emptyList(),listOf(effect))).build()
                    val seq=EditedMediaItemSequence.Builder(if(hasAudio) setOf(C.TRACK_TYPE_VIDEO,C.TRACK_TYPE_AUDIO) else setOf(C.TRACK_TYPE_VIDEO)).addItem(item).build()
                    val composition=Composition.Builder(listOf(seq))
                        .setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL).build()
                    val transformer=Transformer.Builder(context).setVideoMimeType(MimeTypes.VIDEO_H264)
                        .addListener(object:Transformer.Listener {
                            override fun onCompleted(composition:Composition,exportResult:ExportResult) {
                                if(cont.isActive) {
                                    if(output.isFile && output.length()>0) cont.resume(Unit)
                                    else cont.resumeWithException(IllegalStateException("Video kosong."))
                                }
                            }
                            override fun onError(composition:Composition,exportResult:ExportResult,exportException:ExportException) {
                                if(cont.isActive) cont.resumeWithException(exportException)
                            }
                        }).build()
                    cont.invokeOnCancellation {
                        android.os.Handler(android.os.Looper.getMainLooper()).post { transformer.cancel(); output.delete() }
                    }
                    try { transformer.start(composition,output.absolutePath) }
                    catch(failure:Exception){ if(cont.isActive) cont.resumeWithException(failure) }
                }
            }
            val exported=withContext(Dispatchers.IO){info(context,Uri.fromFile(output))}
            check(exported.width==source.width&&exported.height==source.height){"Encoder changed video resolution; original preserved"}
            check(!source.hasAudio||exported.hasAudio){"Encoder omitted source audio; original preserved"}
        } catch(failure:Throwable){output.delete();throw failure}
    }
    private suspend fun scan(context:Context,uri:Uri):List<CameraFocusKey> {
        val power=context.getSystemService(PowerManager::class.java)
        val retriever=MediaMetadataRetriever()
        try {
            retriever.setDataSource(context,uri)
            val duration=retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            require(duration>0&&duration<=Long.MAX_VALUE/1000){"Invalid video duration"}
            CameraWorkingSet.requireBytes(context,CameraVideoTimeline.keyCount(duration,750L)*128L+64L*1024*1024)
            val w=retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h=retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            require(w>0&&h>0){"Invalid video dimensions"}
            val tracker=CameraRegionTracker()
            var target:Int?=null
            val keys=mutableListOf<CameraFocusKey>()
            CameraObjectVision.open(context).use { detector ->
                for(ms in CameraVideoTimeline.sampleTimes(duration,750L)) {
                    currentCoroutineContext().ensureActive()
                    require(power.currentThermalStatus<PowerManager.THERMAL_STATUS_SEVERE) { "The device is too hot." }
                    val ratio=minOf(1f,640f/maxOf(w,h))
                    val bitmap=retriever.getScaledFrameAtTime(ms*1000L,MediaMetadataRetriever.OPTION_CLOSEST,
                        (w*ratio).toInt().coerceAtLeast(1),(h*ratio).toInt().coerceAtLeast(1)) ?: continue
                    try {
                        val image=BitmapImageBuilder(bitmap).build()
                        try {
                            val detections=detector.detect(image).detections().mapNotNull { d ->
                                val cat=d.categories().maxByOrNull { it.score() } ?: return@mapNotNull null
                                val box=d.boundingBox()
                                CameraTrackDetection(cat.categoryName(),CameraTrackBox(
                                    box.left/bitmap.width,box.top/bitmap.height,box.right/bitmap.width,box.bottom/bitmap.height),cat.score())
                            }
                            val current=tracker.update(detections)
                            val selected=if(target==null) current.firstOrNull()?.also { target=it.id } else current.firstOrNull { it.id==target }
                            selected?.box?.let { box ->
                                val x=((box.left+box.right)/2f).coerceIn(0f,1f)
                                val y=(1f-(box.top+box.bottom)/2f).coerceIn(0f,1f)
                                keys.add(CameraFocusKey(ms*1000L,x,y,
                                    ((box.right-box.left)*0.7f).coerceIn(0.06f,0.9f),
                                    ((box.bottom-box.top)*0.7f).coerceIn(0.06f,0.9f)))
                            }
                        } finally { image.close() }
                    } finally { bitmap.recycle() }
                }
            }
            return keys
        } finally { retriever.release() }
    }

    /** Uses the same shader as offline cinematic, with a live tracker snapshot. */
    fun liveFocus(key:()->CameraFocusKey?):GlEffect=object:GlEffect{
        override fun toGlShaderProgram(context:Context,useHdr:Boolean):GlShaderProgram {
            require(!useHdr)
            return FocusShader(emptyList(),context,key)
        }
    }
    private class FocusEffect(private val keys:List<CameraFocusKey>):GlEffect {
        override fun toGlShaderProgram(context:Context,useHdr:Boolean):GlShaderProgram {
            require(!useHdr) { "Cinematic Focus requires SDR." }
            return FocusShader(keys,context)
        }
    }
    private class FocusShader(private val keys:List<CameraFocusKey>,context:Context,private val live:(()->CameraFocusKey?)?=null):BaseGlShaderProgram(false,1) {
        private val power=context.getSystemService(PowerManager::class.java)
        private val program=GlProgram(VERTEX,FRAGMENT)
        private var width=1
        private var height=1
        override fun configure(inputWidth:Int,inputHeight:Int):Size {
            width=inputWidth; height=inputHeight
            return Size(width,height)
        }
        override fun drawFrame(inputTexId:Int,presentationTimeUs:Long) {
            try {
                check(power.currentThermalStatus<PowerManager.THERMAL_STATUS_SEVERE) { "The device is too hot." }
                val k=if(live!=null)live.invoke() else CameraCinematicMath.at(keys,presentationTimeUs)
                program.use()
                program.setBufferAttribute("aPosition",floatArrayOf(-1f,-1f,1f,-1f,-1f,1f,1f,1f),2)
                program.setSamplerTexIdUniform("uTexture",inputTexId,0)
                program.setFloatsUniform("uFocus",if(k==null) floatArrayOf(0.5f,0.5f,1f,1f) else floatArrayOf(k.x,k.y,k.rx,k.ry))
                program.setFloatsUniform("uStep",floatArrayOf(6f/width,6f/height))
                program.setFloatUniform("uEnabled",if(k==null) 0f else 1f)
                program.bindAttributesAndUniforms()
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP,0,4)
                GlUtil.checkGlError()
            } catch(failure:Exception){throw VideoFrameProcessingException(failure)}
        }
        override fun release() {
            try { program.delete() }
            catch(failure:Exception){throw VideoFrameProcessingException(failure)}
            finally { super.release() }
        }
    }
    private const val VERTEX="attribute vec2 aPosition; varying vec2 vUv; void main(){gl_Position=vec4(aPosition,0.,1.);vUv=(aPosition+1.)*.5;}"
    private const val FRAGMENT="""precision mediump float;
        varying vec2 vUv; uniform sampler2D uTexture; uniform vec4 uFocus; uniform vec2 uStep; uniform float uEnabled;
        void main(){
            vec4 source=texture2D(uTexture,vUv); vec4 blur=vec4(0.);
            for(int x=-2;x<=2;x++){for(int y=-2;y<=2;y++){
                blur+=texture2D(uTexture,clamp(vUv+vec2(float(x),float(y))*uStep,0.,1.));
            }}
            vec2 d=(vUv-uFocus.xy)/max(uFocus.zw,vec2(.01));
            float amount=smoothstep(.75,1.35,length(d))*uEnabled;
            gl_FragColor=mix(source,blur/25.,amount);
        }"""
}
