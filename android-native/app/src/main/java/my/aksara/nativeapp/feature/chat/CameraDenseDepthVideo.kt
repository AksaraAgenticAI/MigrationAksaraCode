@file:OptIn(androidx.media3.common.util.UnstableApi::class)
package my.aksara.nativeapp.feature.chat

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.TensorInfo
import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.opengl.GLES20
import android.os.PowerManager
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.*

internal enum class CameraVideoFocusMode(val label:String) {
    TRACKED("Cinematic Focus"), DEPTH_FOCUS("Depth Focus"), DEPTH_MAP("Depth Map")
}
internal data class CameraDepthKey(val timeUs:Long,val pixels:ByteArray,val focus:Float)
internal data class CameraDepthBracket(val a:Int,val b:Int,val mix:Float)

internal object CameraDepthMath {
    fun bracket(times:List<Long>,time:Long):CameraDepthBracket {
        require(times.isNotEmpty())
        val b=CameraVideoTimeline.lowerBound(times.size,time){times[it]}
        if(b==0)return CameraDepthBracket(0,0,0f)
        if(b==times.size)return CameraDepthBracket(times.lastIndex,times.lastIndex,0f)
        return CameraDepthBracket(b-1,b,((time-times[b-1]).toDouble()/(times[b]-times[b-1]).coerceAtLeast(1)).toFloat().coerceIn(0f,1f))
    }
    fun outputDimensions(shape:LongArray):Pair<Int,Int> {
        val pair=when {
            shape.size==2 -> shape[0] to shape[1]
            shape.size==3 && shape[0]==1L -> shape[1] to shape[2]
            shape.size==4 && shape[0]==1L && shape[1]==1L -> shape[2] to shape[3]
            shape.size==4 && shape[0]==1L && shape[3]==1L -> shape[1] to shape[2]
            else -> error("Depth output must contain a single map")
        }
        require(pair.first in 1L..1024L && pair.second in 1L..1024L)
        return pair.first.toInt() to pair.second.toInt()
    }
    fun range(data:FloatArray):Pair<Float,Float> {
        require(data.isNotEmpty() && data.all{it.isFinite()})
        val sorted=FloatArray((data.size+3)/4){data[it*4]}.apply{sort()}
        val low=sorted[(sorted.lastIndex*0.02f).toInt()]
        val high=sorted[(sorted.lastIndex*0.98f).toInt()]
        return if(high-low>1e-6f) low to high else low to (low+1e-5f)
    }
    fun normalized(value:Float,low:Float,high:Float):Int =
        (((value-low)/(high-low).coerceAtLeast(1e-6f)).coerceIn(0f,1f)*255).roundToInt()
}

/** Sampled monocular dense relative depth. No claim of metric depth, stereo, or temporal neural model. */
internal object CameraDenseDepthVideo {
    private const val MODEL="camera-neural/Depth-Anything-V2.onnx"
    private const val HASH="fcd4fe05c792a3c2dd455618e69a9b2ec123b51c20125398b7dd2c03f916cbda"
    private const val INPUT=518
    private const val MAP=160
    private fun guard(context:Context) {
        val power=context.getSystemService(PowerManager::class.java)
        val mem=ActivityManager.MemoryInfo().also{context.getSystemService(ActivityManager::class.java).getMemoryInfo(it)}
        require(!mem.lowMemory && mem.availMem>=1024L*1024*1024){"Depth memerlukan RAM tersedia 1 GiB."}
        require(power.currentThermalStatus<PowerManager.THERMAL_STATUS_SEVERE){"The device is too hot."}
    }
    suspend fun effect(context:Context,uri:Uri,mapOnly:Boolean):GlEffect=withContext(Dispatchers.Default){
        guard(context)
        val model=context.assets.open(MODEL).use{it.readBytes()}
        check(model.size in 1..110_000_000 && MessageDigest.getInstance("SHA-256").digest(model).joinToString(""){"%02x".format(it.toInt() and 255)}==HASH){"Depth model checksum mismatch"}
        val retriever=MediaMetadataRetriever()
        try {
            retriever.setDataSource(context,uri)
            val duration=retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
            require(duration>0&&duration<=Long.MAX_VALUE/1000){"Invalid video duration"}
            val keyBytes=CameraVideoTimeline.keyCount(duration,500L)* (MAP*MAP+128L)
            CameraWorkingSet.requireBytes(context,keyBytes+1024L*1024*1024)
            val width=retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val height=retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            require(width>0&&height>0)
            val env=OrtEnvironment.getEnvironment()
            val keys=CameraNeuralExecution.run(env,model){session->
                val estimator=DepthEstimator(env,session)
                val keys=mutableListOf<CameraDepthKey>()
                for(ms in CameraVideoTimeline.sampleTimes(duration,500L)){
                    currentCoroutineContext().ensureActive();guard(context)
                    val frame=retriever.getScaledFrameAtTime(ms*1000,MediaMetadataRetriever.OPTION_CLOSEST,INPUT,INPUT)
                        ?: error("Depth frame unavailable")
                    try{keys.add(estimator.estimate(frame,ms*1000))}finally{frame.recycle()}
                }
                keys.toList()
            }
            require(keys.isNotEmpty())
            DepthEffect(keys,mapOnly)
        }finally{retriever.release()}
    }
    private class DepthEstimator(private val env:OrtEnvironment,private val session:ai.onnxruntime.OrtSession){
        private val name=session.inputNames.single()
        private val shape=(session.inputInfo[name]?.info as? TensorInfo)?.shape ?: error("Depth input missing")
        private val nhwc=shape.contentEquals(longArrayOf(1,INPUT.toLong(),INPUT.toLong(),3))
        private val tensorData=ByteBuffer.allocateDirect(3*INPUT*INPUT*Float.SIZE_BYTES).order(ByteOrder.nativeOrder()).asFloatBuffer()
        private var outputData=FloatArray(0)
        private val central=IntArray(21*21)
        private val pixels=IntArray(INPUT*INPUT)
        private var low:Float?=null
        private var high:Float?=null
        private var prevFocus:Float?=null
        init{require(nhwc||shape.contentEquals(longArrayOf(1,3,INPUT.toLong(),INPUT.toLong())))}
        fun estimate(frame:Bitmap,timeUs:Long):CameraDepthKey{
            val resized=if(frame.width==INPUT&&frame.height==INPUT)frame else Bitmap.createScaledBitmap(frame,INPUT,INPUT,true)
            try{
                resized.getPixels(pixels,0,INPUT,0,0,INPUT,INPUT)
                for(i in pixels.indices)for(ch in 0..2){
                    val value=(pixels[i] ushr (16-8*ch) and 255)/255f
                    tensorData.put(if(nhwc)i*3+ch else ch*INPUT*INPUT+i,value)
                }
            }finally{if(resized!==frame)resized.recycle()}
            tensorData.rewind()
            OnnxTensor.createTensor(env,tensorData,shape).use{input->
                session.run(mapOf(name to input)).use{output->
                    val result=output[0] as? OnnxTensor ?: error("Depth output missing")
                    val (oh,ow)=CameraDepthMath.outputDimensions((result.info as TensorInfo).shape)
                    val buffer=result.floatBuffer
                    require(buffer.remaining()==ow*oh){"Depth output contract mismatch"}
                    if(outputData.size!=ow*oh)outputData=FloatArray(ow*oh)
                    val data=outputData;buffer.get(data)
                    val bounds=CameraDepthMath.range(data)
                    val l=low?.let{it*.7f+bounds.first*.3f}?:bounds.first
                    val u=high?.let{it*.7f+bounds.second*.3f}?:bounds.second
                    low=l;high=u
                    val map=ByteArray(MAP*MAP)
                    for(y in 0 until MAP)for(x in 0 until MAP){
                        val sy=(MAP-1-y)*oh/MAP;val sx=x*ow/MAP
                        map[y*MAP+x]=CameraDepthMath.normalized(data[sy*ow+sx],l,u).toByte()
                    }
                    var index=0
                    for(y in 70..90)for(x in 70..90)central[index++]=map[y*MAP+x].toInt() and 255
                    central.sort()
                    val raw=central[central.size/2]/255f
                    val focus=prevFocus?.let{it*.65f+raw*.35f}?:raw
                    prevFocus=focus
                    return CameraDepthKey(timeUs,map,focus)
                }
            }
        }
    }

    /** Single persistent inference session; a conflated channel never queues stale video frames. */
    suspend fun live(context:Context,frames:kotlinx.coroutines.channels.ReceiveChannel<Bitmap>,publish:(CameraDepthKey)->Unit)=withContext(Dispatchers.Default){
        guard(context)
        val model=context.assets.open(MODEL).use{it.readBytes()}
        check(model.size in 1..110_000_000&&MessageDigest.getInstance("SHA-256").digest(model).joinToString(""){"%02x".format(it.toInt() and 255)}==HASH)
        val env=OrtEnvironment.getEnvironment()
        CameraNeuralExecution.run(env,model){session->
            val estimator=DepthEstimator(env,session)
            for(frame in frames){
                try{
                    currentCoroutineContext().ensureActive();guard(context)
                    val sampled=android.os.SystemClock.elapsedRealtime()*1000L
                    val key=estimator.estimate(frame,sampled)
                    currentCoroutineContext().ensureActive()
                    publish(key)
                }finally{frame.recycle()}
            }
        }
    }

    fun liveEffect(mapOnly:Boolean,key:()->CameraDepthKey?):GlEffect=object:GlEffect{
        override fun toGlShaderProgram(context:Context,useHdr:Boolean):GlShaderProgram{
            require(!useHdr)
            return DepthShader(context,emptyList(),mapOnly,key)
        }
    }
    private class DepthEffect(private val keys:List<CameraDepthKey>,private val mapOnly:Boolean):GlEffect{
        override fun toGlShaderProgram(context:Context,useHdr:Boolean):GlShaderProgram{
            require(!useHdr)
            return DepthShader(context,keys,mapOnly)
        }
    }
    private class DepthShader(context:Context,private val keys:List<CameraDepthKey>,private val mapOnly:Boolean,private val live:(()->CameraDepthKey?)?=null):BaseGlShaderProgram(false,1){
        private val power=context.getSystemService(PowerManager::class.java)
        private val program=GlProgram(VERTEX,FRAGMENT)
        private val textures=IntArray(2)
        private val uploadBuffer=ByteBuffer.allocateDirect(MAP*MAP*4)
        private val quad=floatArrayOf(-1f,-1f,1f,-1f,-1f,1f,1f,1f)
        private val loaded=longArrayOf(-1,-1)
        private val times=keys.map{it.timeUs}
        private var width=1
        private var height=1
        init{
            GLES20.glGenTextures(2,textures,0)
            for(id in textures){
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,id)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_MIN_FILTER,GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_MAG_FILTER,GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_WRAP_S,GLES20.GL_CLAMP_TO_EDGE)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_WRAP_T,GLES20.GL_CLAMP_TO_EDGE)
                GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D,0,GLES20.GL_RGBA,1,1,0,GLES20.GL_RGBA,GLES20.GL_UNSIGNED_BYTE,ByteBuffer.allocateDirect(4))
            }
        }
        private fun upload(slot:Int,key:CameraDepthKey){
            if(loaded[slot]==key.timeUs)return
            val buffer=uploadBuffer.apply{
                clear()
                key.pixels.forEach { p -> put(p);put(p);put(p);put(255.toByte()) }
                position(0)
            }
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,textures[slot])
            GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT,1)
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D,0,GLES20.GL_RGBA,MAP,MAP,0,GLES20.GL_RGBA,GLES20.GL_UNSIGNED_BYTE,buffer)
            GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT,4)
            loaded[slot]=key.timeUs
        }
        override fun configure(inputWidth:Int,inputHeight:Int):Size{
            width=inputWidth;height=inputHeight;return Size(width,height)
        }
        override fun drawFrame(inputTexId:Int,presentationTimeUs:Long){
            try{
                check(power.currentThermalStatus<PowerManager.THERMAL_STATUS_SEVERE){"The device is too hot."}
                val current=live?.invoke()
                val k=if(live==null)CameraDepthMath.bracket(times,presentationTimeUs) else CameraDepthBracket(0,0,0f)
                val a=if(live==null)keys[k.a] else current
                val b=if(live==null)keys[k.b] else current
                if(a!=null&&b!=null){upload(0,a);upload(1,b)}
                val focus=if(a!=null&&b!=null)a.focus+(b.focus-a.focus)*k.mix else .5f
                program.use()
                program.setBufferAttribute("aPosition",quad,2)
                program.setSamplerTexIdUniform("uTexture",inputTexId,0)
                program.setSamplerTexIdUniform("uDepthA",textures[0],1)
                program.setSamplerTexIdUniform("uDepthB",textures[1],2)
                program.setFloatUniform("uBlend",k.mix)
                program.setFloatUniform("uEnabled",if(a!=null&&b!=null)1f else 0f)
                program.setFloatUniform("uFocus",focus)
                program.setFloatUniform("uMapOnly",if(mapOnly)1f else 0f)
                program.setFloatsUniform("uStep",floatArrayOf(8f/width,8f/height))
                program.bindAttributesAndUniforms()
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP,0,4)
                GlUtil.checkGlError()
            }catch(failure:Exception){throw VideoFrameProcessingException(failure)}
        }
        override fun release(){
            try{GLES20.glDeleteTextures(2,textures,0);program.delete()}
            catch(failure:Exception){throw VideoFrameProcessingException(failure)}
            finally{super.release()}
        }
    }
    private const val VERTEX="attribute vec2 aPosition; varying vec2 vUv; void main(){gl_Position=vec4(aPosition,0.,1.);vUv=(aPosition+1.)*.5;}"
    private const val FRAGMENT="""precision mediump float;
        varying vec2 vUv;
        uniform sampler2D uTexture,uDepthA,uDepthB;
        uniform float uBlend,uFocus,uMapOnly,uEnabled;
        uniform vec2 uStep;
        float depth(vec2 uv){return mix(texture2D(uDepthA,uv).r,texture2D(uDepthB,uv).r,uBlend);}
        void main(){
            if(uEnabled<.5){gl_FragColor=texture2D(uTexture,vUv);return;}
            float d=depth(vUv);
            if(uMapOnly>.5){gl_FragColor=vec4(vec3(d),1.);return;}
            vec4 source=texture2D(uTexture,vUv);vec4 sum=source;float weight=1.;
            float amount=smoothstep(.07,.35,abs(d-uFocus));
            for(int x=-2;x<=2;x++)for(int y=-2;y<=2;y++){
                vec2 uv=clamp(vUv+vec2(float(x),float(y))*uStep*amount,0.,1.);
                float w=1.-smoothstep(.08,.25,abs(depth(uv)-d));
                sum+=texture2D(uTexture,uv)*w;weight+=w;
            }
            gl_FragColor=mix(source,sum/weight,amount);
        }"""
}
