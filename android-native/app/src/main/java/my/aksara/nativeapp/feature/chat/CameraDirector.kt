@file:OptIn(androidx.media3.common.util.UnstableApi::class)
package my.aksara.nativeapp.feature.chat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PointF
import android.media.FaceDetector
import android.opengl.GLES20
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import kotlin.math.*

/** Framing and opt-in beauty use anonymous, session-local geometry, never face identity. */
internal data class CameraFaceRegion(val timeUs:Long,val x:Float,val y:Float,val rx:Float,val ry:Float)
internal object CameraDirector {
    fun detect(bitmap:Bitmap,timeUs:Long):CameraFaceRegion? {
        val scale=min(1f,480f/max(bitmap.width,bitmap.height))
        val w=((bitmap.width*scale).roundToInt().coerceAtLeast(2)/2)*2
        val h=(bitmap.height*scale).roundToInt().coerceAtLeast(2)
        val scaled=Bitmap.createScaledBitmap(bitmap,w,h,true)
        val rgb=try{requireNotNull(scaled.copy(Bitmap.Config.RGB_565,false))}finally{if(scaled!==bitmap)scaled.recycle()}
        try{
            val faces=arrayOfNulls<FaceDetector.Face>(6)
            val count=FaceDetector(w,h,faces.size).findFaces(rgb,faces)
            val face=faces.take(count).filterNotNull().filter{it.confidence()>=.4f}.maxByOrNull{it.eyesDistance()}?:return null
            val point=PointF();face.getMidPoint(point)
            val d=face.eyesDistance()
            if(d<=0f)return null
            return CameraFaceRegion(timeUs,(point.x/w).coerceIn(0f,1f),(1f-point.y/h-d*.35f/h).coerceIn(0f,1f),
                (d*1.15f/w).coerceIn(.03f,.6f),(d*1.5f/h).coerceIn(.04f,.7f))
        }finally{rgb.recycle()}
    }

    fun guidance(sample:CameraLiveQuality,face:CameraFaceRegion?,selfie:Boolean):String=when{
        sample.light<24->"Find more light"
        sample.light>84->"Reduce harsh light"
        selfie&&face==null->"Face the camera"
        face!=null&&face.rx<.075f->"Move closer"
        face!=null&&face.rx>.36f->"Move back slightly"
        face!=null&&(abs(face.x-.5f)>.23f||face.y<.2f||face.y>.84f)->"Center your face"
        sample.detail<3->"Hold steady"
        else->"Ready"
    }
}

/** Same effect is delivered to preview and the encoder; no face means passthrough. */
internal object CameraLiveBeauty {
    fun effect(face:()->CameraFaceRegion?,strength:()->Float,light:()->Float):GlEffect=object:GlEffect{
        override fun toGlShaderProgram(context:Context,useHdr:Boolean):GlShaderProgram{
            require(!useHdr)
            return object:BaseGlShaderProgram(false,1){
                private val program=GlProgram(VERTEX,FRAGMENT)
                private var w=1
                private var h=1
                override fun configure(inputWidth:Int,inputHeight:Int):Size{w=inputWidth;h=inputHeight;return Size(w,h)}
                override fun drawFrame(inputTexId:Int,presentationTimeUs:Long){
                    try{
                        val region=face()
                        program.use()
                        program.setBufferAttribute("aPosition",floatArrayOf(-1f,-1f,1f,-1f,-1f,1f,1f,1f),2)
                        program.setSamplerTexIdUniform("uTexture",inputTexId,0)
                        program.setFloatsUniform("uFace",if(region==null)floatArrayOf(.5f,.5f,.1f,.1f)else floatArrayOf(region.x,region.y,region.rx,region.ry))
                        program.setFloatsUniform("uStep",floatArrayOf(2f/w,2f/h))
                        program.setFloatUniform("uSmooth",if(region==null)0f else strength().coerceIn(0f,1f)*.55f)
                        program.setFloatUniform("uLight",if(region==null)0f else light().coerceIn(0f,1f)*.04f)
                        program.bindAttributesAndUniforms()
                        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP,0,4)
                        GlUtil.checkGlError()
                    }catch(failure:Exception){throw VideoFrameProcessingException(failure)}
                }
                override fun release(){try{program.delete()}finally{super.release()}}
            }
        }
    }
    private const val VERTEX="attribute vec2 aPosition;varying vec2 vUv;void main(){gl_Position=vec4(aPosition,0.,1.);vUv=(aPosition+1.)*.5;}"
    private const val FRAGMENT="""precision mediump float;
        varying vec2 vUv;uniform sampler2D uTexture;uniform vec4 uFace;
        uniform vec2 uStep;uniform float uSmooth,uLight;
        void main(){
            vec4 src=texture2D(uTexture,vUv);
            if(uSmooth+uLight<.0001){gl_FragColor=src;return;}
            vec2 d=(vUv-uFace.xy)/max(uFace.zw,vec2(.001));
            float mask=1.-smoothstep(.2,1.,dot(d,d));
            // Avoid the approximate eye and mouth bands.
            mask*=smoothstep(.12,.24,abs(d.y-.23));
            mask*=mix(1.,smoothstep(.14,.25,abs(d.y+.38)),1.-smoothstep(.42,.65,abs(d.x)));
            vec3 sum=src.rgb;float weights=1.;
            for(int x=-1;x<=1;x++)for(int y=-1;y<=1;y++){
                vec3 c=texture2D(uTexture,clamp(vUv+vec2(float(x),float(y))*uStep,0.,1.)).rgb;
                float weight=1.-smoothstep(.025,.18,length(c-src.rgb));
                sum+=c*weight;weights+=weight;
            }
            gl_FragColor=vec4(clamp(mix(src.rgb,sum/weights,mask*uSmooth)+vec3(mask*uLight),0.,1.),src.a);
        }"""
}
