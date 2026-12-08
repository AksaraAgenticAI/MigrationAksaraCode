package my.aksara.nativeapp.feature.chat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RenderEffect
import android.net.Uri
import android.os.Build
import android.view.View
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File

/** Shared preview and still-image color transform. No face geometry manipulation. */
internal enum class CameraLiveFilter(val label:String,val saturation:Float,val red:Float,val green:Float,val blue:Float,val lift:Float) {
    ORIGINAL("Original",1f,1f,1f,1f,0f),
    NATURAL("Natural",1.06f,1f,1f,1f,2f),
    SOFT_GLOW("Soft Glow",.82f,.94f,.94f,.94f,15f),
    KOREAN("Korean",.78f,1.03f,1f,.98f,12f),
    WARM("Warm",1.06f,1.08f,1f,.9f,2f),
    VINTAGE("Vintage",.68f,1.04f,.98f,.85f,12f),
    FILM("Film",.9f,1.05f,.99f,.92f,-4f),
    CINEMATIC("Cinematic",.83f,1.06f,1f,1.09f,-7f),
    NOIR("Noir",0f,1.12f,1.12f,1.12f,-12f),
    DREAMY("Dreamy",.72f,.9f,.94f,1.04f,20f);

    private fun colorMatrix():ColorMatrix {
        val matrix=ColorMatrix().apply { setSaturation(saturation) }
        matrix.postConcat(ColorMatrix(floatArrayOf(
            red,0f,0f,0f,lift, 0f,green,0f,0f,lift, 0f,0f,blue,0f,lift, 0f,0f,0f,1f,0f)))
        return matrix
    }
    fun colorFilter():ColorMatrixColorFilter=ColorMatrixColorFilter(colorMatrix())

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun videoEffect():androidx.media3.effect.RgbMatrix {
        val a=colorMatrix().array
        val matrix=floatArrayOf(a[0],a[5],a[10],0f,a[1],a[6],a[11],0f,a[2],a[7],a[12],0f,a[4]/255f,a[9]/255f,a[14]/255f,1f)
        return object:androidx.media3.effect.RgbMatrix {
            override fun getMatrix(presentationTimeUs:Long,useHdr:Boolean):FloatArray=matrix
        }
    }

    fun applyPreview(view:View) {
        if(Build.VERSION.SDK_INT>=31) view.setRenderEffect(
            if(this==ORIGINAL)null else RenderEffect.createColorFilterEffect(colorFilter()))
    }

    suspend fun save(context:Context,source:Uri,output:File)=withContext(Dispatchers.IO){
        val input=CameraImagePipeline.decode(context,source,4096,8_000_000L)
        try{
            currentCoroutineContext().ensureActive()
            val result=Bitmap.createBitmap(input.width,input.height,Bitmap.Config.ARGB_8888)
            try{
                Canvas(result).drawBitmap(input,0f,0f,Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply{colorFilter=this@CameraLiveFilter.colorFilter()})
                currentCoroutineContext().ensureActive()
                output.outputStream().use{check(result.compress(Bitmap.CompressFormat.JPEG,95,it))}
                currentCoroutineContext().ensureActive()
            }finally{result.recycle()}
        }finally{input.recycle()}
    }
}
