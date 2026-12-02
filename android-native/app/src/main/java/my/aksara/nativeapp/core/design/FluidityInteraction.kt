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
@Composable internal fun fluidityBackProgress(enabled:Boolean,animated:Boolean,onBack:()->Unit):State<Float> {
    val progress=remember { mutableFloatStateOf(0f) }
    val latestBack by rememberUpdatedState(onBack)
    val latestAnimated by rememberUpdatedState(animated)
    if(Build.VERSION.SDK_INT>=34 && animated) {
        PredictiveBackHandler(enabled=enabled) { events ->
            try {
                events.collect { event ->
                    progress.floatValue=if(latestAnimated) event.progress.coerceIn(0f,1f) else 0f
                }
                latestBack()
            } finally { progress.floatValue=0f }
        }
    } else {
        BackHandler(enabled=enabled) { latestBack() }
    }
    return progress
}
@Composable internal fun Modifier.fluidityBackTransform():Modifier {
    val progress=LocalFluidityBackProgress.current ?: return this
    return graphicsLayer {
        val fraction=progress.value
        scaleX=1f-.035f*fraction
        scaleY=scaleX
        alpha=1f-.08f*fraction
    }
}
