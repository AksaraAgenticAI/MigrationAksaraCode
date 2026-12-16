package my.aksara.nativeapp.feature.chat

import android.animation.ValueAnimator
import android.os.Build
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.snap
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.State
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import my.aksara.nativeapp.core.design.*

private val controlBrush get() = GlassGradient
private val controlEdge get()=AksaraThemeState.edge.copy(alpha=.42f)
private val brightEdge get()=AksaraThemeState.edge.copy(alpha=.78f)

/** Keep the existing API for previews and other callers. */
@Composable internal fun ReactiveThinkingButton(processing:Boolean,mode:String,onClick:()->Unit) =
    ReactiveThinkingButton(processing,mode,44.dp,onClick)
@Composable internal fun ReactiveSendButton(enabled:Boolean,onClick:()->Unit) =
    ReactiveSendButton(enabled,44.dp,onClick)

/** Responds to a pending assistant turn only; does not claim access to hidden reasoning. */
@Composable
internal fun ReactiveThinkingButton(
    processing: Boolean,
    mode: String,
    controlSize:Dp,
    onClick: () -> Unit
) {
    // Android's animator scale is the system-level reduced-motion switch.
    val allowMotion = aksaraMotionAllowed()
    val pulse = if (processing && allowMotion) {
        val transition = rememberInfiniteTransition(label = "aksara-processing")
        val intensity by transition.animateFloat(
            initialValue = .35f, targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(1700), repeatMode = RepeatMode.Reverse),
            label = "thinking-breath"
        )
        intensity
    } else if (processing) .75f else .25f
    Box(Modifier.size(controlSize).aksaraBouncyClick(onClick=onClick).semantics {
        contentDescription = "Thinking Mode"
        stateDescription = thinkingModeLabel(mode) + if(processing) " · Memproses" else " · Sedia"
        testTag = "thinking-glass-button"
    },contentAlignment=Alignment.Center) {
        androidx.compose.foundation.Image(painter=androidx.compose.ui.res.painterResource(my.aksara.nativeapp.R.drawable.humanistic_adaptive_intelligence_pulse),contentDescription=null,modifier=Modifier.size(24.dp).graphicsLayer{alpha=if(processing).85f+.15f*pulse else 1f})
    }
}

@Composable
internal fun ReactiveSendButton(enabled: Boolean, controlSize:Dp, onClick: () -> Unit) {
    Box(Modifier.size(controlSize).aksaraMotionClick(enabled=enabled,hapticFeedback=false,onClick=onClick).semantics {
        contentDescription = "Hantar soalan"
        testTag = "send-glass-button"
    },contentAlignment=Alignment.Center) {
        AksaraSendGlyph(enabled)
    }
}

/** Shared Send glyph. Keep individual composer touch targets and execution paths. */
@Composable internal fun AksaraSendGlyph(enabled:Boolean,modifier:Modifier=Modifier) {
    AksaraIcon("send",modifier.size(21.dp),if(enabled)uiIconAccent() else AksaraSemanticColour.disabled)
}

@Composable
internal fun ReactiveVoiceChip(status: VoiceLinkState, compact: Boolean, motionVisible: Boolean = true, onClick: () -> Unit) {
    AksaraGlassSurface(
        Modifier.width(if(compact) 82.328.dp else 93.484.dp)
            .height(AksaraGlassTokens.capsuleHeight)
            .aksaraBouncyClick(onClick=onClick).semantics {
                contentDescription = "Voice Chat"
                stateDescription = status.description
                testTag = "voice-status-chip"
            },
        radius=AksaraGlassTokens.capsuleRadius,
        blur=1.dp,role=LiquidGlassRole.Floating
    ) {
        Row(
            Modifier.align(Alignment.Center),
            horizontalArrangement=Arrangement.spacedBy(if(compact) 4.dp else 5.dp),
            verticalAlignment=Alignment.CenterVertically
        ) {
            // Only the waveform changes tone; the capsule and its label stay neutral.
            ReactiveVoiceWave(status, Modifier.size(if(compact) 15.dp else 17.dp), motionVisible)
            AksaraText("Voice Chat",size=if(compact) 9f else 10f,
                line=13f,weight=500,color=AksaraColors.text)
        }
    }
}


/** Draw-phase animation only: no per-frame layout or chat recomposition. */
@Composable
internal fun iconPhase(enabled: Boolean, duration: Int): State<Float> {
    val allowMotion = aksaraMotionAllowed()
    if (!enabled || !allowMotion) return rememberUpdatedState(0f)
    val transition = rememberInfiniteTransition(label = "aksara-icon-motion")
    return transition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(duration, easing = LinearEasing)),
        label = "icon-phase"
    )
}

@Composable
private fun ReactiveVoiceWave(status: VoiceLinkState, modifier: Modifier, motionVisible: Boolean) {
    val animated = motionVisible && status in setOf(VoiceLinkState.LIVE,VoiceLinkState.CONNECTING)
    val duration = when(status) {
        VoiceLinkState.LIVE -> 800
        VoiceLinkState.CONNECTING -> 1200
        else -> 2600
    }
    val phase = iconPhase(animated, duration)
    // Live and error are semantic; idle and connecting use the chosen icon color.
    val ink=if(status==VoiceLinkState.IDLE || status==VoiceLinkState.CONNECTING) uiIconAccent() else status.tone
    val amplitude = when(status) {
        VoiceLinkState.LIVE -> .30f
        VoiceLinkState.CONNECTING -> .20f
        VoiceLinkState.IDLE -> .12f
        VoiceLinkState.ERROR -> 0f
    }
    Canvas(modifier) {
        val heights = listOf(.20f, .48f, .76f, .48f, .20f)
        heights.forEachIndexed { index, base ->
            val wave = kotlin.math.sin((phase.value * 2 * Math.PI + index * .85)).toFloat()
            val half = size.height * base * (1f + amplitude * wave) / 2f
            val x = size.width * (.13f + index * .185f)
            drawLine(ink, Offset(x, center.y - half), Offset(x, center.y + half),
                strokeWidth = size.width * .063f, cap = StrokeCap.Round)
        }
    }
}

@Composable
internal fun ReactiveAdaptiveIcon(
    active: Boolean, motionVisible: Boolean, modifier: Modifier = Modifier.size(15.dp)
) {
    val phase = iconPhase(motionVisible && active, 800)
    val gold = uiIconAccent()
    Canvas(modifier) {
        val unit = size.minDimension
        val p = phase.value
        val beat = (.5 + .5 * kotlin.math.sin(p * 2 * Math.PI)).toFloat()
        val rx = unit * .42f
        val ry = unit * .17f
        for (i in 0 until 3) {
            val tilt = i * 60f - 60f
            rotate(tilt, center) {
                drawOval(gold.copy(alpha=if(active) .82f else .62f),
                    topLeft=Offset(center.x-rx,center.y-ry),
                    size=Size(rx*2,ry*2),style=Stroke(width=unit*.038f))
                val a = (p + i / 3f) * 2 * Math.PI
                val dot = Offset(center.x+rx*kotlin.math.cos(a).toFloat(),
                    center.y+ry*kotlin.math.sin(a).toFloat())
                drawCircle(gold.copy(alpha=if(active) .40f else .20f),unit*.10f,dot)
                drawCircle(gold,unit*.051f,dot)
            }
        }
        drawCircle(gold.copy(alpha=(if(active) .30f else .16f)+beat*.10f),unit*.18f,center)
        drawCircle(gold,unit*(.082f+.012f*beat),center)
    }
}

/** V39: Voice remains a real permission/session entry, without a second glass capsule. */
@Composable internal fun ComposerVoiceButton(status:VoiceLinkState,motionVisible:Boolean,
    onHoldState:(Boolean,Boolean)->Unit={_,_->},onHoldFinished:(Boolean)->Unit={},onClick:()->Unit){
    val tap by rememberUpdatedState(onClick)
    val hold by rememberUpdatedState(onHoldState)
    val finished by rememberUpdatedState(onHoldFinished)
    val hapticView=LocalView.current
    val hapticAllowed by rememberUpdatedState(!LocalAksaraMotionLocked.current&&motionVisible)
    var pressed by remember{mutableStateOf(false)}
    val motion=aksaraMotionAllowed()&&motionVisible
    val scale by animateFloatAsState(if(pressed&&motion)AksaraMotionTokens.pressScale else 1f,
        animationSpec=if(motion)spring(dampingRatio=.85f,stiffness=650f) else snap(),label="voice press")
    Box(Modifier.size(40.dp).graphicsLayer{scaleX=scale;scaleY=scale}.pointerInput(Unit){
        val gesture=VoiceHoldGesture(72.dp.toPx())
        awaitEachGesture {
            val down=awaitFirstDown()
            pressed=true
            try {
                val released=withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis){
                    Pair(true,waitForUpOrCancellation())
                }
                if(released!=null){
                    released.second?.let{it.consume();if(hapticAllowed)AksaraHaptics.play(hapticView,AksaraHapticEvent.TAP);tap()}
                }else{
                    gesture.start();if(hapticAllowed)AksaraHaptics.play(hapticView,AksaraHapticEvent.LONG_PRESS);hold(true,false)
                    while(true){
                        val event=awaitPointerEvent()
                        val change=event.changes.firstOrNull{it.id==down.id}?:break
                        if(change.isConsumed){gesture.cancel();break}
                        val wasCancelled=gesture.cancelled
                        gesture.drag(change.position.x-change.previousPosition.x)
                        if(hapticAllowed&&!wasCancelled&&gesture.cancelled)AksaraHaptics.play(hapticView,AksaraHapticEvent.THRESHOLD_CANCEL)
                        hold(true,gesture.cancelled)
                        change.consume()
                        if(!change.pressed){finished(gesture.finish());break}
                    }
                }
            }finally{gesture.cancel();hold(false,false);pressed=false}
        }
    }.semantics{
        contentDescription="Voice Menu";stateDescription=status.description;testTag="voice-composer-button"
        onClick { if(hapticAllowed)AksaraHaptics.play(hapticView,AksaraHapticEvent.TAP);tap();true }
    },contentAlignment=Alignment.Center){
        AksaraIcon("mic",Modifier.size(21.dp),AksaraUnifiedGlass.primary)
    }
}

/** The same entry and live health source in both Settings and Thinking. */
@Composable internal fun AdaptiveEntryRow(state:ChatState,showStatus:Boolean,onClick:()->Unit){
    val status=ProviderConnectionStatus.label(state.providers)
    val short=when(status){"Backend unreachable"->"Unreachable";"Status unavailable"->"Unavailable";else->status}
    AksaraSettingsAlignedRow("AI Models",onClick,value=short.takeIf{showStatus},valueColor=ProviderStatusPalette.color(status),
        modifier=Modifier.semantics{contentDescription="AI Models";if(showStatus)stateDescription=status;testTag="adaptive-ai-entry"}){
        AksaraIcon("adapter",Modifier.size(20.dp),AksaraUnifiedGlass.primary)
    }
}
