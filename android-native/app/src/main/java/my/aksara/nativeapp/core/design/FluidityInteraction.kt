package my.aksara.nativeapp.core.design

import android.os.Build
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job

// The system owns the refresh-rate decision. Never force a display mode or
// resolution switch; request higher pacing only for active foreground work.
@Composable internal fun FluidityRefreshHint(active:Boolean,permitted:Boolean) {
    val view=LocalView.current
    DisposableEffect(view,active,permitted) {
        if(Build.VERSION.SDK_INT>=35) {
            view.setRequestedFrameRate(if(active&&permitted)
                View.REQUESTED_FRAME_RATE_CATEGORY_HIGH else View.REQUESTED_FRAME_RATE_CATEGORY_NO_PREFERENCE)
        }
        onDispose {
            if(Build.VERSION.SDK_INT>=35) view.setRequestedFrameRate(View.REQUESTED_FRAME_RATE_CATEGORY_NO_PREFERENCE)
        }
    }
}

// Read progress in the graphics layer, not in layout/recomposition. Cancelled
// gestures never execute the navigation callback. Literary routes keep BackHandler.
internal val LocalFluidityBackProgress = staticCompositionLocalOf<State<Float>?> { null }

/** The back gesture as motion: how far it is, and, for a dialog that has a way out of its own, that way. */
@Stable internal class FluidBack:State<Float> {
    private val progress=androidx.compose.animation.core.Animatable(0f)
    override val value:Float get()=progress.value
    var leave:((()->Unit)->Unit)?=null
    suspend fun follow(to:Float)=progress.snapTo(to)
    suspend fun rest(){progress.animateTo(0f,FluidMotion.enter)}
}

/**
 * Follows the back gesture and calls [onBack] when it is carried out. Nothing jumps when the finger lets go: a page over
 * the chat goes on from where it is with the speed of the finger ([pages]), a dialog that [closes] takes its own way out
 * from there, and a gesture that is taken back springs to rest. [holds] is for a surface that adds the gesture to a
 * motion of its own and goes away with it.
 */
@Composable internal fun fluidityBackProgress(enabled:Boolean,animated:Boolean,pages:FluidPages?=LocalFluidPages.current,holds:Boolean=false,closes:()->Boolean={false},onBack:()->Unit):State<Float> {
    val progress=remember { FluidBack() }
    // Exiting content is kept for its pixels only; it must not win a subsequent Back dispatch.
    val acceptsBack=enabled && LocalFluidPage.current?.live!=false
    val scope=rememberCoroutineScope()
    val latestBack by rememberUpdatedState(onBack)
    val latestCloses by rememberUpdatedState(closes)
    val latestAnimated by rememberUpdatedState(animated)
    val latestAcceptsBack by rememberUpdatedState(acceptsBack)
    val latestPages by rememberUpdatedState(pages)
    val reset=remember { arrayOfNulls<Job>(1) }
    // Keep a leaving panel at its gesture position; a reopened panel starts at rest.
    LaunchedEffect(acceptsBack,animated) {
        if(acceptsBack || !animated){reset[0]?.cancel();progress.follow(0f)}
    }
    if(Build.VERSION.SDK_INT>=34 && animated) {
        PredictiveBackHandler(enabled=acceptsBack) { events ->
            reset[0]?.cancel()
            val owner=latestPages
            val page=owner?.live?.takeIf{it.flows}
            val finger=GestureSpeed()
            var done=false
            var leaves=false
            try {
                events.collect { event ->
                    val at=if(latestAnimated) event.progress.coerceIn(0f,1f) else 0f
                    finger.add(at,android.os.SystemClock.uptimeMillis())
                    progress.follow(at)
                    if(page!=null&&latestAnimated&&latestAcceptsBack)owner?.drag(page,at)
                }
                if(!latestAcceptsBack)return@PredictiveBackHandler
                done=true
                val way=progress.leave
                if(page!=null&&latestAnimated)owner?.release(page,finger.speed)
                leaves=page==null&&way!=null&&latestCloses()
                if(leaves)way?.invoke(latestBack) else latestBack()
            } finally {
                if(!done&&page!=null&&latestAnimated)owner?.release(page,0f)
                if(!done||!holds)reset[0]=scope.launch{
                    // A dialog on its way out keeps the size at which the finger left it.
                    if(leaves)kotlinx.coroutines.delay(AksaraMotionTokens.exitMs.toLong())
                    if(latestAnimated)progress.rest() else progress.follow(0f)
                }
            }
        }
    } else {
        BackHandler(enabled=acceptsBack) { val way=progress.leave;if(latestPages?.live?.flows!=true&&way!=null&&latestCloses())way(latestBack) else latestBack() }
    }
    return progress
}
@Composable internal fun Modifier.fluidityBackTransform():Modifier {
    val progress=LocalFluidityBackProgress.current ?: return this
    // The page itself already follows the finger.
    if(LocalFluidPage.current!=null)return this
    return graphicsLayer {
        val fraction=progress.value
        scaleX=1f-.035f*fraction
        scaleY=scaleX
        alpha=1f-.08f*fraction
    }
}
