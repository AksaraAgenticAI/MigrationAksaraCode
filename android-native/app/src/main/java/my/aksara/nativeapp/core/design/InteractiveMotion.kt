package my.aksara.nativeapp.core.design

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** One passive observer per visible control. Its click, drag and hold owners keep every event. */
@Composable internal fun rememberTouchMotion(enabled:Boolean=true):TouchMotion? {
    if (!aksaraMotionAllowed() || !enabled) return null
    val scope=rememberCoroutineScope()
    val touch=remember(scope){TouchMotion(scope)}
    DisposableEffect(touch){onDispose { touch.dispose() }}
    return touch
}

internal class TouchMotion(private val scope:CoroutineScope) {
    private var point by mutableStateOf(Offset.Zero)
    private val amount=Animatable(0f)
    private var response:Job?=null
    fun dispose(){ response?.cancel() }

    private fun press(down:Boolean,speed:Float=0f) {
        response?.cancel()
        response=scope.launch {
            if(down) amount.animateTo(1f,tween(85))
            else amount.animateTo(0f,spring(dampingRatio=.86f,stiffness=480f+speed*220f))
        }
    }

    val observer=Modifier.pointerInput(this) {
        awaitEachGesture {
            val down=awaitFirstDown(requireUnconsumed=false,pass=PointerEventPass.Initial)
            if(down.isConsumed) return@awaitEachGesture
            val w=size.width.coerceAtLeast(1)
            val h=size.height.coerceAtLeast(1)
            fun normalized(p:Offset)=Offset((2f*p.x/w-1f).coerceIn(-1f,1f),(2f*p.y/h-1f).coerceIn(-1f,1f))
            val velocity=VelocityTracker()
            velocity.addPosition(down.uptimeMillis,down.position)
            var releaseSpeed=0f
            point=normalized(down.position)
            press(true)
            try {
                while(true) {
                    val event=awaitPointerEvent(PointerEventPass.Final)
                    val change=event.changes.singleOrNull() ?: break
                    if(change.id!=down.id) break
                    velocity.addPosition(change.uptimeMillis,change.position)
                    if(!change.pressed) {
                        val v=velocity.calculateVelocity()
                        releaseSpeed=(Offset(v.x,v.y).getDistance()/1200.dp.toPx()).coerceIn(0f,1f)
                        break
                    }
                    if(change.isConsumed && change.position!=change.previousPosition) break
                    if(change.position.x !in 0f..w.toFloat() || change.position.y !in 0f..h.toFloat()) break
                    point=normalized(change.position)
                }
            } finally { press(false,releaseSpeed) }
        }
    }

    // Apply to the artwork inside a stationary hit target.
    val magnet=Modifier.graphicsLayer {
        val reach=3.dp.toPx()*amount.value
        translationX=point.x*reach
        translationY=point.y*reach
    }

    val tilt=Modifier.graphicsLayer {
        cameraDistance=22f*density
        rotationX=-point.y*amount.value*3.5f
        rotationY=point.x*amount.value*4.5f
    }

    // This layer lives inside the clipped card, below the icon and text.
    val spotlight=Modifier.drawWithCache {
        val radius=size.minDimension*.78f
        if(radius<=0f) return@drawWithCache onDrawBehind {}
        val glow=Brush.radialGradient(listOf(Color.White.copy(alpha=.105f),Color.Transparent),
            center=Offset.Zero,radius=radius)
        onDrawBehind {
            val level=amount.value.coerceIn(0f,1f)
            if(level>0f) translate((point.x+1f)*size.width*.5f,(point.y+1f)*size.height*.5f) {
                drawCircle(glow,radius,Offset.Zero,alpha=level)
            }
        }
    }
}

/** Reveal the already laid-out text. TalkBack, line breaks and selection see the whole quote. */
@Composable internal fun Modifier.reflectionReveal(identity:String):Modifier {
    if(!aksaraMotionAllowed()) return this
    val progress=remember(identity){Animatable(0f)}
    LaunchedEffect(progress){progress.animateTo(1f,tween(540))}
    return drawWithContent {
        if(progress.value>=1f) drawContent()
        else clipRect(bottom=size.height*progress.value){ this@drawWithContent.drawContent() }
    }
}
