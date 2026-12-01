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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.State
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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

private val controlBrush get() = cssGradient(145f, listOf(
    Color(244,216,171,14), Color(64,87,112,9)
))
private val controlEdge = Color(244,213,166,77)
private val brightEdge = Color(244,213,166,148)

/** Keep the existing API for previews and other callers. */
@Composable internal fun ReactiveThinkingButton(processing:Boolean,mode:String,onClick:()->Unit) =
    ReactiveThinkingButton(processing,mode,44.dp,null,onClick)
@Composable internal fun ReactiveSendButton(enabled:Boolean,onClick:()->Unit) =
    ReactiveSendButton(enabled,44.dp,onClick)

/** Responds to a pending assistant turn only; does not claim access to hidden reasoning. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ReactiveThinkingButton(
    processing: Boolean,
    mode: String,
    controlSize:Dp,
    onAdaptive:(()->Unit)?=null,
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
    AksaraGlassSurface(
        Modifier.size(controlSize).then(if(onAdaptive==null)Modifier.aksaraBouncyClick(onClick=onClick) else Modifier.combinedClickable(
            interactionSource=remember{MutableInteractionSource()},indication=null,onClick=onClick,
            onLongClickLabel="Adaptive AI",onLongClick=onAdaptive)).semantics {
            contentDescription = "Thinking Mode"
            stateDescription = thinkingModeLabel(mode) +
                if (processing) " · Memproses" else " · Sedia"
            testTag = "thinking-glass-button"
        }, radius = 999.dp, blur = 1.dp, role = LiquidGlassRole.Row,
        border = if (processing) brightEdge else controlEdge, saturation = 1f
    ) {
        if(!LocalFluidityEnabled.current) Box(
            Modifier.align(Alignment.Center).size(32.dp)
                .background(Brush.radialGradient(listOf(
                    uiAccent().copy(alpha = if(processing) .24f * pulse else .10f),
                    Color.Transparent
                )), RoundedCornerShape(999.dp))
        )
        AksaraIcon("brain", Modifier.align(Alignment.Center).size(23.dp),
            if(processing) uiIconAccent().copy(alpha = .85f + .15f*pulse) else uiCustomIcon(AksaraUnifiedGlass.primary))
    }
}

@Composable
internal fun ReactiveSendButton(enabled: Boolean, controlSize:Dp, onClick: () -> Unit) {
    AksaraGlassSurface(
        Modifier.size(controlSize).aksaraBouncyClick(enabled=enabled, onClick=onClick).semantics {
            contentDescription = "Hantar soalan"
            testTag = "send-glass-button"
        }, radius = 999.dp, blur = 1.dp, role = LiquidGlassRole.Row,
        // Idle never loses its glass outline; sending state increases emphasis.
        border = if(enabled) brightEdge else controlEdge, saturation = 1f
    ) {
        if(!LocalFluidityEnabled.current) Box(
            Modifier.align(Alignment.Center).size(31.dp)
                .background(Brush.radialGradient(listOf(
                    uiAccent().copy(alpha=if(enabled) .18f else .10f),
                    Color.Transparent
                )), RoundedCornerShape(999.dp))
        )
        AksaraIcon("send", Modifier.align(Alignment.Center).size(21.dp),
            if(enabled) uiIconAccent() else AksaraUnifiedGlass.secondary)
    }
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
@Composable internal fun ComposerVoiceButton(status:VoiceLinkState,motionVisible:Boolean,onClick:()->Unit){
    Box(Modifier.size(40.dp).aksaraBouncyClick(onClick=onClick).semantics{
        contentDescription="Voice Chat";stateDescription=status.description;testTag="voice-composer-button"
    },contentAlignment=Alignment.Center){
        ReactiveVoiceWave(status,Modifier.size(21.dp),motionVisible)
    }
}

/** The same entry and live health source in both Settings and Thinking. */
@Composable internal fun AdaptiveEntryRow(state:ChatState,showStatus:Boolean,onClick:()->Unit){
    val status=ProviderConnectionStatus.label(state.providers)
    val short=when(status){"Backend unreachable"->"Unreachable";"Status unavailable"->"Unavailable";else->status}
    Row(Modifier.fillMaxWidth().heightIn(min=43.dp).aksaraBouncyClick(onClick=onClick)
        .semantics{contentDescription="Adaptive AI";if(showStatus)stateDescription=status;testTag="adaptive-ai-entry"}
        .padding(vertical=5.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
        ReactiveAdaptiveIcon(active=state.providerRefreshing||state.busy,motionVisible=true,modifier=Modifier.size(20.dp))
        AksaraText("Adaptive AI",Modifier.weight(1f),size=13f,weight=500)
        if(showStatus)AksaraText(short,size=10.5f,color=ProviderStatusPalette.color(status))
    }
}
