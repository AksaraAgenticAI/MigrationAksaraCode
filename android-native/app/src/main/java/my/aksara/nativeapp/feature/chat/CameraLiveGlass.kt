package my.aksara.nativeapp.feature.chat

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.design.*
import kotlin.math.roundToInt

/** UI-only preview copy, never an ImageCapture, VideoCapture or ML input. */
internal data class CameraGlassFrame(val image:ImageBitmap,val lightBand:Int)

internal object CameraGlassBudget {
    const val MAX_VIEW_PIXELS=3_500_000L
    const val MAX_COPY_EDGE=480
    const val PREVIEW_INTERVAL_MS=250L
    const val RECORD_INTERVAL_MS=500L
    const val SLOW_INTERVAL_MS=1000L
    const val PRESSURE_INTERVAL_MS=2000L

    fun copySize(width:Int,height:Int):Pair<Int,Int>? {
        if(width<=0||height<=0||width.toLong()*height>MAX_VIEW_PIXELS)return null
        val factor=minOf(1f,MAX_COPY_EDGE.toFloat()/maxOf(width,height))
        return (width*factor).roundToInt().coerceAtLeast(1) to (height*factor).roundToInt().coerceAtLeast(1)
    }

    fun interval(recording:Boolean,elapsed:Long):Long=when {
        elapsed>50L -> PRESSURE_INTERVAL_MS
        elapsed>24L -> SLOW_INTERVAL_MS
        recording -> RECORD_INTERVAL_MS
        else -> PREVIEW_INTERVAL_MS
    }

    fun tint(band:Int):Color=Color.Black.copy(alpha=when(band){0->.26f;1->.38f;else->.52f})
}

internal val LocalCameraGlassReady=staticCompositionLocalOf{false}
internal val LocalCameraGlassTint=staticCompositionLocalOf{Color.Black.copy(alpha=.44f)}

/**
 * CameraX returns the actual displayed, transformed viewfinder via its public UI-thread API.
 * The real native preview stays full rate. Only the small optical source is sampled.
 * Stop and clear immediately when the session, lifecycle or resource budget no longer allows it.
 */
@Composable
internal fun rememberCameraGlassFrame(
    context:Context,owner:LifecycleOwner,preview:PreviewView?,session:Any?,
    enabled:Boolean,recording:Boolean
):State<CameraGlassFrame?> {
    val frame=remember(preview,session,enabled,recording){mutableStateOf<CameraGlassFrame?>(null)}
    LaunchedEffect(preview,session,enabled,recording,owner) {
        val source=preview ?: return@LaunchedEffect
        if(!enabled||Build.VERSION.SDK_INT<31)return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var nextBudgetCheck=0L
            var permitted=false
            try {
                while(true) {
                    val now=SystemClock.elapsedRealtime()
                    if(now>=nextBudgetCheck) {
                        permitted=withContext(Dispatchers.IO){NativeResourceGovernor.allowExtraWork(context)}
                        nextBudgetCheck=now+CameraGlassBudget.PRESSURE_INTERVAL_MS
                    }
                    if(!permitted||!source.isAttachedToWindow||source.previewStreamState.value!=PreviewView.StreamState.STREAMING||
                        CameraGlassBudget.copySize(source.width,source.height)==null) {
                        frame.value=null
                        delay(CameraGlassBudget.PRESSURE_INTERVAL_MS)
                        continue
                    }
                    val started=SystemClock.elapsedRealtime()
                    // PreviewView.getBitmap must be called on Main; do not capture the dialog/window.
                    frame.value=readCameraGlassFrame(source)
                    val elapsed=SystemClock.elapsedRealtime()-started
                    delay(CameraGlassBudget.interval(recording,elapsed))
                }
            } finally { frame.value=null }
        }
    }
    return frame
}

private fun readCameraGlassFrame(source:PreviewView):CameraGlassFrame? {
    val raw=try { source.bitmap } catch(_:RuntimeException){null} ?: return null
    val target=CameraGlassBudget.copySize(raw.width,raw.height)
    if(target==null){raw.recycle();return null}
    var small=raw
    var published=false
    try {
        small=Bitmap.createScaledBitmap(raw,target.first,target.second,true)
        // Quantize luminance to avoid recomposing chrome for every small lighting change.
        var sum=0
        val points=listOf(.15f to .15f,.85f to .15f,.5f to .5f,.15f to .85f,.85f to .85f)
        for((x,y) in points) {
            val pixel=small.getPixel((x*(small.width-1)).roundToInt(),(y*(small.height-1)).roundToInt())
            sum+=(android.graphics.Color.red(pixel)*.2126f+android.graphics.Color.green(pixel)*.7152f+android.graphics.Color.blue(pixel)*.0722f).roundToInt()
        }
        val light=sum/points.size
        val result=CameraGlassFrame(small.asImageBitmap(),if(light<75)0 else if(light<155)1 else 2)
        published=true
        return result
    } catch(_:RuntimeException) { return null }
    finally {
        if(small!==raw)raw.recycle()
        // Published snapshots are immutable and reclaimed normally after Compose/Haze releases them.
        if(!published)small.recycle()
    }
}

/** Registered under the real, opaque PreviewView. No text, grid or controls are sampled. */
@Composable
internal fun CameraLiveGlassSource(frame:State<CameraGlassFrame?>,backdrop:HazeState,modifier:Modifier=Modifier) {
    frame.value?.let { sample ->
        Image(sample.image,contentDescription=null,modifier=modifier.hazeSource(backdrop),contentScale=ContentScale.FillBounds)
    }
}

/** All optical treatment is delegated to the existing shared Haze / FluidityLens material. */
@Composable
internal fun CameraGlassChrome(modifier:Modifier=Modifier,radius:Dp,content:@Composable BoxScope.()->Unit) {
    val ready=LocalCameraGlassReady.current
    AksaraGlassSurface(modifier,radius=radius,shape=RoundedCornerShape(radius),border=Color.Transparent,
        role=if(ready)LiquidGlassRole.Floating else LiquidGlassRole.Row,
        refractionScale=.30f,surfaceTint=LocalCameraGlassTint.current,content=content)
}
