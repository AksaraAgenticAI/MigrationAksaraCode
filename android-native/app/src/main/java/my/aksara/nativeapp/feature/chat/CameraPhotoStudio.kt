package my.aksara.nativeapp.feature.chat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.media.FaceDetector
import android.graphics.PointF
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.*

internal enum class CameraStudioTab(val label:String) {
    ENHANCE("Enhance"), ADJUST("Adjust"), FILTERS("Filters"), BEAUTY("Beauty"), CROP("Crop"), AI("AI Tools"), ANALYZE("Analyze")
}
internal data class CameraPhotoAdjustments(val exposure:Float=0f,val contrast:Float=0f,val saturation:Float=0f,val warmth:Float=0f){
    fun matrix():ColorMatrix {
        val gain=2f.pow(exposure.coerceIn(-1f,1f))
        val contrastScale=1f+contrast.coerceIn(-.6f,.6f)
        val shift=128f*(1f-contrastScale)
        val w=warmth.coerceIn(-1f,1f)*.12f
        return ColorMatrix().apply{
            setSaturation(1f+saturation.coerceIn(-1f,1f))
            postConcat(ColorMatrix(floatArrayOf(
                gain*contrastScale*(1f+w),0f,0f,0f,shift,
                0f,gain*contrastScale,0f,0f,shift,
                0f,0f,gain*contrastScale*(1f-w),0f,shift,
                0f,0f,0f,1f,0f)))
        }
    }
}
internal object CameraPhotoStudio {
    suspend fun adjust(context:Context,source:Uri,output:File,settings:CameraPhotoAdjustments)=edit(context,source,output){input->
        val result=Bitmap.createBitmap(input.width,input.height,Bitmap.Config.ARGB_8888)
        Canvas(result).drawBitmap(input,0f,0f,Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply{
            colorFilter=ColorMatrixColorFilter(settings.matrix())
        })
        result
    }

    suspend fun crop(context:Context,source:Uri,output:File,ratio:Float?,rotation:Int,mirror:Boolean)=edit(context,source,output){input->
        val transformed=if(rotation!=0||mirror) Bitmap.createBitmap(input,0,0,input.width,input.height,
            Matrix().apply{if(mirror)postScale(-1f,1f);postRotate(rotation.toFloat())},true) else input
        try{
            if(ratio==null)requireNotNull(transformed.copy(Bitmap.Config.ARGB_8888,false))
            else {
                require(ratio>0f)
                val w=min(transformed.width,(transformed.height*ratio).roundToInt()).coerceAtLeast(1)
                val h=min(transformed.height,(transformed.width/ratio).roundToInt()).coerceAtLeast(1)
                val crop=Bitmap.createBitmap(transformed,(transformed.width-w)/2,(transformed.height-h)/2,w,h)
                if(crop===transformed)requireNotNull(crop.copy(Bitmap.Config.ARGB_8888,false)) else crop
            }
        }finally{if(transformed!==input)transformed.recycle()}
    }

    /** Local frontal-face detection and restrained smoothing; eyes and mouth are protected. */
    suspend fun beauty(context:Context,source:Uri,output:File,smooth:Float,light:Float)=edit(context,source,output){input->
        val scale=min(1f,640f/max(input.width,input.height))
        val w=((input.width*scale).roundToInt().coerceAtLeast(2)/2)*2
        val h=(input.height*scale).roundToInt().coerceAtLeast(2)
        val scaled=Bitmap.createScaledBitmap(input,w,h,true)
        val detectorInput=requireNotNull(scaled.copy(Bitmap.Config.RGB_565,false))
        if(scaled!==input)scaled.recycle()
        val faces=arrayOfNulls<FaceDetector.Face>(8)
        val count=try{FaceDetector(w,h,faces.size).findFaces(detectorInput,faces)}finally{detectorInput.recycle()}
        val regions=faces.take(count).mapNotNull{face->
            if(face==null||face.confidence()<.4f)null else{
                val center=PointF();face.getMidPoint(center)
                val d=face.eyesDistance()
                floatArrayOf(center.x*input.width/w,center.y*input.height/h,d*input.width/w,d*input.height/h)
            }
        }
        require(regions.isNotEmpty()){"No frontal face detected"}
        val strength=smooth.coerceIn(0f,1f)*.6f
        val lift=light.coerceIn(0f,1f)*12f
        val width=input.width;val height=input.height
        val pixels=IntArray(width*height);input.getPixels(pixels,0,width,0,0,width,height)
        val result=requireNotNull(input.copy(Bitmap.Config.ARGB_8888,true))
        val row=IntArray(width)
        try{
            for(y in 0 until height){
                if(y%16==0)currentCoroutineContext().ensureActive()
                for(x in 0 until width){
                    val original=pixels[y*width+x];var mask=0f
                    for(f in regions){
                        val nx=(x-f[0])/(f[2]*1.15f).coerceAtLeast(1f)
                        val ny=(y-f[1]-f[3]*.35f)/(f[3]*1.5f).coerceAtLeast(1f)
                        val oval=(1f-nx*nx-ny*ny).coerceIn(0f,1f)
                        val eyeLine=abs(y-f[1])<f[3]*.22f
                        val mouth=abs(y-f[1]-f[3]*.92f)<f[3]*.24f && abs(x-f[0])<f[2]*.62f
                        if(!eyeLine&&!mouth)mask=max(mask,oval)
                    }
                    if(mask<=0f){row[x]=original;continue}
                    val r=original shr 16 and 255;val g=original shr 8 and 255;val b=original and 255
                    // Edge-aware neighborhood, preserving strong local contrast.
                    var rr=0;var gg=0;var bb=0;var n=0
                    for(dy in -2..2 step 2)for(dx in -2..2 step 2){
                        val p=pixels[(y+dy).coerceIn(0,height-1)*width+(x+dx).coerceIn(0,width-1)]
                        val pr=p shr 16 and 255;val pg=p shr 8 and 255;val pb=p and 255
                        if(abs(pr-r)+abs(pg-g)+abs(pb-b)<65){rr+=pr;gg+=pg;bb+=pb;n++}
                    }
                    fun channel(v:Int,sum:Int)= (v+(sum.toFloat()/n.coerceAtLeast(1)-v)*strength*mask+lift*mask).roundToInt().coerceIn(0,255)
                    row[x]=(original and -0x1000000) or (channel(r,rr) shl 16) or (channel(g,gg) shl 8) or channel(b,bb)
                }
                result.setPixels(row,0,width,0,y,width,1)
            }
            result
        }catch(t:Throwable){result.recycle();throw t}
    }

    private suspend fun edit(context:Context,source:Uri,output:File,transform:suspend (Bitmap)->Bitmap)=withContext(Dispatchers.Default){
        val input=CameraImagePipeline.decodeFullResolution(context,source,bytesPerPixel=24L)
        try{
            currentCoroutineContext().ensureActive()
            val result=transform(input)
            try{
                currentCoroutineContext().ensureActive()
                output.outputStream().use{check(result.compress(Bitmap.CompressFormat.JPEG,95,it))}
                currentCoroutineContext().ensureActive()
            }finally{if(result!==input)result.recycle()}
        }catch(t:Throwable){output.delete();throw t}
        finally{input.recycle()}
    }
}
