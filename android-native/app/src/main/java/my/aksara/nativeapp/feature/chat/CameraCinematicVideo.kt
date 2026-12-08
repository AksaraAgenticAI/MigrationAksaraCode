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
import androidx.media3.effect.Presentation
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

internal data class CameraFocusKey(val timeUs: Long,val x: Float,val y: Float,val rx: Float,val ry: Float)
internal object CameraCinematicMath {
    fun at(keys: List<CameraFocusKey>,timeUs: Long): CameraFocusKey? {
        if(keys.isEmpty()) return null
        val end=keys.indexOfFirst { it.timeUs>=timeUs }
        if(end==0) return keys.first().takeIf { it.timeUs-timeUs<=1_500_000L }
        if(end<0) return keys.last().takeIf { timeUs-it.timeUs<=1_500_000L }
        val a=keys[end-1]; val b=keys[end]
        if(b.timeUs-a.timeUs>2_000_000L) return null
        val t=((timeUs-a.timeUs).toDouble()/(b.timeUs-a.timeUs).coerceAtLeast(1L)).toFloat().coerceIn(0f,1f)
        fun lerp(x:Float,y:Float)=x+(y-x)*t
        return CameraFocusKey(timeUs,lerp(a.x,b.x),lerp(a.y,b.y),lerp(a.rx,b.rx),lerp(a.ry,b.ry))
    }
}

/** Subject-centered focus for live CameraX/Media3 and optional post-capture export; not metric depth. */
internal object CameraCinematicVideo {
    suspend fun export(context: Context,uri: Uri,output: File,mode: CameraVideoFocusMode = CameraVideoFocusMode.TRACKED) {
        try {
            require((output.parentFile?.usableSpace ?: 0L) >= 512L*1024*1024) { "Storan tidak mencukupi." }
            val effect: GlEffect = if (mode == CameraVideoFocusMode.TRACKED) {
                val keys=withContext(Dispatchers.Default) { scan(context,uri) }
                require(keys.size>=2) { "Subjek video tidak dapat dijejaki." }
                FocusEffect(keys)
            } else CameraDenseDepthVideo.effect(context,uri,mode == CameraVideoFocusMode.DEPTH_MAP)
            val hasAudio=withContext(Dispatchers.IO) {
                val metadata=MediaMetadataRetriever()
                try { metadata.setDataSource(context,uri); metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)=="yes" }
                finally { metadata.release() }
            }
            withContext(Dispatchers.Main.immediate) {
                suspendCancellableCoroutine<Unit> { cont ->
                    val item=EditedMediaItem.Builder(MediaItem.fromUri(uri)).setEffects(
                        Effects(emptyList(),listOf(Presentation.createForHeight(720),effect))).build()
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
        } catch(failure:Throwable){output.delete();throw failure}
    }
    private suspend fun scan(context:Context,uri:Uri):List<CameraFocusKey> {
        val power=context.getSystemService(PowerManager::class.java)
        val retriever=MediaMetadataRetriever()
        try {
            retriever.setDataSource(context,uri)
            val duration=retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            require(duration in 1_000L..30_000L) { "Cinematic Focus: maksimum 30 saat." }
            val w=retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h=retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            require(w in 1..4096 && h in 1..4096) { "Resolusi video tidak disokong." }
            val tracker=CameraRegionTracker()
            var target:Int?=null
            val keys=mutableListOf<CameraFocusKey>()
            CameraObjectVision.open(context).use { detector ->
                for(ms in 0L until duration step 750L) {
                    currentCoroutineContext().ensureActive()
                    require(power.currentThermalStatus<PowerManager.THERMAL_STATUS_SEVERE) { "Peranti terlalu panas." }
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
                check(power.currentThermalStatus<PowerManager.THERMAL_STATUS_SEVERE) { "Peranti terlalu panas." }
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
