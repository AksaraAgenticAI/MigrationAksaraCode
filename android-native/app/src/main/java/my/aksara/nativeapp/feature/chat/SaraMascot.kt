package my.aksara.nativeapp.feature.chat

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlin.random.Random
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import my.aksara.nativeapp.core.design.AksaraGlassSurface
import my.aksara.nativeapp.core.design.AksaraIcon
import my.aksara.nativeapp.core.design.AksaraText
import my.aksara.nativeapp.core.design.AksaraThemeState
import my.aksara.nativeapp.core.design.AksaraUnifiedGlass
import my.aksara.nativeapp.core.design.LiquidGlassRole
import my.aksara.nativeapp.core.design.aksaraMotionClick
import my.aksara.nativeapp.core.design.aksaraMotionAllowed

/** State is a view of real app/session signals; it never starts or claims work itself. */
internal enum class SaraMotionState {
    IDLE, CURIOUS, LISTENING, THINKING, WORKING, SPEAKING, COMPLETED, ERROR, SLEEPING, GREETING, INTERRUPTED,
    ATTENTIVE, FOCUSED, CALM, CONCERNED, RELIEVED, PLAYFUL
}

internal fun saraAnchorMotionState(resumed:Boolean,completed:Boolean,greeting:Boolean):SaraMotionState = when {
    !resumed->SaraMotionState.SLEEPING
    completed->SaraMotionState.COMPLETED
    greeting->SaraMotionState.GREETING
    else->SaraMotionState.IDLE
}

/** Distinct native motion signatures for all 17 established expressions. */
internal data class SaraGestureProfile(val travel:Float,val lift:Float,val tilt:Float,val hopChance:Float,val pauseMin:Long,val pauseMax:Long)
internal fun saraGestureProfile(state:SaraMotionState):SaraGestureProfile=when(state){
    SaraMotionState.IDLE->SaraGestureProfile(1f,1f,1f,.48f,850,3200)
    SaraMotionState.CURIOUS->SaraGestureProfile(.85f,.65f,1.35f,.20f,700,2000)
    SaraMotionState.LISTENING->SaraGestureProfile(.16f,.20f,.32f,0f,1300,2700)
    SaraMotionState.THINKING->SaraGestureProfile(.27f,.40f,.78f,.08f,900,2200)
    SaraMotionState.WORKING->SaraGestureProfile(.18f,.25f,.22f,0f,1100,2600)
    SaraMotionState.SPEAKING->SaraGestureProfile(.10f,.28f,.26f,0f,1000,2400)
    SaraMotionState.COMPLETED->SaraGestureProfile(.45f,.80f,.72f,.75f,1100,2500)
    SaraMotionState.ERROR->SaraGestureProfile(.14f,.10f,.42f,0f,1800,3400)
    SaraMotionState.SLEEPING->SaraGestureProfile(0f,0f,0f,0f,2500,5000)
    SaraMotionState.GREETING->SaraGestureProfile(.50f,.90f,.65f,.55f,1100,2400)
    SaraMotionState.INTERRUPTED->SaraGestureProfile(.20f,.12f,.55f,0f,1600,3300)
    SaraMotionState.ATTENTIVE->SaraGestureProfile(.25f,.28f,.43f,.04f,1000,2600)
    SaraMotionState.FOCUSED->SaraGestureProfile(.12f,.15f,.18f,0f,1700,3500)
    SaraMotionState.CALM->SaraGestureProfile(.35f,.42f,.24f,0f,2300,4300)
    SaraMotionState.CONCERNED->SaraGestureProfile(.18f,.18f,.38f,0f,1900,3600)
    SaraMotionState.RELIEVED->SaraGestureProfile(.40f,.60f,.45f,.22f,1600,3200)
    SaraMotionState.PLAYFUL->SaraGestureProfile(1f,1f,1.2f,.80f,650,1800)
}

internal object SaraMotionSpec {
    const val IDLE_BREATH_MS = 3600
    const val SLEEP_BREATH_MS = 5000
    const val THINKING_PULSE_MS = 1800
    const val WORKING_MOTION_MS = 1500
    const val GREETING_SPRING_MS = 650
    const val COMPLETION_BOUNCE_MS = 700
    const val STATE_TRANSITION_MS = 280
    const val BLINK_MIN_MS = 3000
    const val BLINK_MAX_MS = 7000
}

internal object SaraPalette {
    const val BLUSH = 0xFFF7C6DF
    const val ROSE = 0xFFE4A0C2
    const val ORCHID = 0xFFBB7099
    const val VISOR = 0xFF241F29
    const val EYE_HIGHLIGHT = 0xFFFFE3F2
}

@Composable
internal fun SaraShortcut(icon: String, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    AksaraGlassSurface(modifier.heightIn(min = 64.dp).clip(RoundedCornerShape(18.dp))
        .aksaraMotionClick(onClick = onClick).semantics { contentDescription = label; testTag = "sara-shortcut-$icon" },
        radius = 18.dp, role = LiquidGlassRole.Row, border = Color.Transparent) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            AksaraIcon(icon, Modifier.size(19.dp), saraIdentityInk())
            AksaraText(label, size = 12f, weight = 600, color = AksaraUnifiedGlass.primary)
        }
    }
}

/** Compact reference-faithful mascot. It follows Aksara animator, resource and lifecycle policy. */
@Composable
internal fun SaraMascot(
    state: SaraMotionState,
    engaged: Boolean,
    modifier: Modifier = Modifier,
    width: Dp = 25.dp,
    height: Dp = 23.dp,
    motionEnabled: Boolean = true,
    audioLevel: Float = 0f,
    description: String = "Sara Personal Assistant · ${state.name.lowercase()}",
    compact:Boolean = width < 48.dp,
    showStatusRing:Boolean=true
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val lifecycleState by lifecycleOwner.lifecycle.currentStateFlow.collectAsStateWithLifecycle()
    val animate = motionEnabled && aksaraMotionAllowed() && lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
    val blinkMotion = remember { Animatable(1f) }
    val bodyX = remember { Animatable(0f) }
    val bodyY = remember { Animatable(0f) }
    val bodyTilt = remember { Animatable(0f) }
    val hop = remember { Animatable(0f) }
    val gazeX = remember { Animatable(0f) }
    val gazeY = remember { Animatable(0f) }
    LaunchedEffect(animate, state, width, height, compact) {
        if (!animate) {
            bodyX.snapTo(0f);bodyY.snapTo(0f);bodyTilt.snapTo(0f);hop.snapTo(0f);gazeX.snapTo(0f);gazeY.snapTo(0f)
            return@LaunchedEffect
        }
        if(state==SaraMotionState.SLEEPING){
            coroutineScope{listOf(bodyX,bodyY,bodyTilt,hop,gazeX,gazeY).forEach{axis->launch{axis.animateTo(0f,spring(dampingRatio=.9f,stiffness=180f))}}}
            return@LaunchedEffect
        }
        val profile=saraGestureProfile(state)
        val standalone = !compact
        val travelX = (if (standalone) width.value * .2f else 1.5f)*profile.travel
        val travelY = (if (standalone) height.value * .16f else 1f)*profile.lift
        if(standalone&&state==SaraMotionState.PLAYFUL){hop.animateTo(1f,spring(dampingRatio=.55f,stiffness=460f));hop.animateTo(0f,spring(dampingRatio=.58f,stiffness=330f))}
        while (true) {
            delay(Random.nextLong(profile.pauseMin,profile.pauseMax+1L))
            val lookX = Random.nextFloat() * 2f - 1f
            val lookY = Random.nextFloat() * 2f - 1f
            val curiousTilt = (Random.nextFloat() * 2f - 1f) * (if (standalone) 8f else 3f)*profile.tilt
            val moveX = lookX * travelX
            val moveY = (Random.nextFloat() * 2f - 1f) * travelY
            coroutineScope {
                launch { gazeX.animateTo(lookX, spring(dampingRatio=.58f, stiffness=260f)) }
                launch { gazeY.animateTo(lookY, spring(dampingRatio=.62f, stiffness=280f)) }
                launch { if(standalone)delay(100L);bodyX.animateTo(moveX, spring(dampingRatio=.68f, stiffness=190f)) }
                launch { bodyY.animateTo(moveY, spring(dampingRatio=.62f, stiffness=220f)) }
                launch { bodyTilt.animateTo(curiousTilt, spring(dampingRatio=.56f, stiffness=230f)) }
                if (standalone && Random.nextFloat() < profile.hopChance) {
                    launch {
                        hop.animateTo(1f, spring(dampingRatio=.48f, stiffness=430f))
                        hop.animateTo(0f, spring(dampingRatio=.38f, stiffness=320f))
                    }
                }
            }
            coroutineScope {
                launch { bodyX.animateTo(0f, spring(dampingRatio=.72f, stiffness=170f)) }
                launch { bodyY.animateTo(0f, spring(dampingRatio=.7f, stiffness=180f)) }
                launch { bodyTilt.animateTo(0f, spring(dampingRatio=.68f, stiffness=190f)) }
            }
        }
    }
    LaunchedEffect(animate, state) {
        if (!animate || state == SaraMotionState.SLEEPING) {
            blinkMotion.snapTo(1f)
            return@LaunchedEffect
        }
        while (true) {
            delay(Random.nextLong(SaraMotionSpec.BLINK_MIN_MS.toLong(), SaraMotionSpec.BLINK_MAX_MS.toLong() + 1L))
            blinkMotion.animateTo(.12f, tween(80))
            blinkMotion.animateTo(1f, tween(100))
        }
    }
    val breath: Float
    val blink: Float
    val pulse: Float
    val orbit: Float
    if (animate) {
        val transition = rememberInfiniteTransition(label = "sara-motion")
        val breathDuration = when (state) {
            SaraMotionState.SLEEPING -> SaraMotionSpec.SLEEP_BREATH_MS
            SaraMotionState.THINKING -> SaraMotionSpec.THINKING_PULSE_MS
            SaraMotionState.WORKING -> SaraMotionSpec.WORKING_MOTION_MS
            else -> SaraMotionSpec.IDLE_BREATH_MS
        }
        val breathing by transition.animateFloat(
            initialValue = 0f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(breathDuration / 2), RepeatMode.Reverse),
            label = "sara-breath"
        )
        val pulsing = if (state == SaraMotionState.THINKING) {
            val value by transition.animateFloat(
                initialValue = .28f, targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(SaraMotionSpec.THINKING_PULSE_MS / 2), RepeatMode.Reverse),
                label = "sara-thinking-pulse"
            )
            value
        } else .55f
        val rotating = if (state == SaraMotionState.WORKING) {
            val value by transition.animateFloat(
                initialValue = 0f, targetValue = 360f,
                animationSpec = infiniteRepeatable(tween(SaraMotionSpec.WORKING_MOTION_MS)),
                label = "sara-working-activity"
            )
            value
        } else 0f
        breath = breathing
        blink = if (state == SaraMotionState.SLEEPING) .12f else blinkMotion.value
        pulse = pulsing
        orbit = rotating
    } else {
        breath = 0f
        blink = if (state == SaraMotionState.SLEEPING) .12f else blinkMotion.value
        pulse = .55f
        orbit = 0f
    }
    val celebration by animateFloatAsState(
        targetValue = if (state == SaraMotionState.COMPLETED) 1f else 0f,
        animationSpec = if (animate) spring(dampingRatio = .52f, stiffness = 260f) else snap(), label = "sara-completion-bounce")
    val greeting by animateFloatAsState(
        targetValue = if (state == SaraMotionState.GREETING) 1f else 0f,
        animationSpec = if (animate) spring(dampingRatio = .48f, stiffness = 440f) else snap(),
        label = "sara-greeting-spring")
    val expressionEyeHeight by animateFloatAsState(
        targetValue = when (state) {
            SaraMotionState.CURIOUS -> 11f
            SaraMotionState.LISTENING -> 15f
            SaraMotionState.THINKING -> 10f
            SaraMotionState.SPEAKING -> 9f
            SaraMotionState.ERROR -> 8f
            SaraMotionState.INTERRUPTED -> 7f
            SaraMotionState.ATTENTIVE -> 16f
            SaraMotionState.FOCUSED -> 9f
            SaraMotionState.CALM -> 10f
            SaraMotionState.CONCERNED -> 8f
            SaraMotionState.RELIEVED -> 11f
            SaraMotionState.PLAYFUL -> 14f
            else -> 13f
        }, animationSpec = if (animate) tween(SaraMotionSpec.STATE_TRANSITION_MS) else snap(),
        label = "sara-expression-transition")
    val casing = Color(SaraPalette.ROSE)
    val casingHighlight = Color(SaraPalette.BLUSH)
    val face = Color(SaraPalette.VISOR)
    val eye = Color(SaraPalette.EYE_HIGHLIGHT)
    val mouth = Color(SaraPalette.EYE_HIGHLIGHT)
    val stateAlpha = when (state) {
        SaraMotionState.THINKING -> pulse
        SaraMotionState.LISTENING -> .34f + .52f * audioLevel.coerceIn(0f, 1f)
        SaraMotionState.WORKING -> .58f + .3f * breath
        SaraMotionState.SPEAKING -> .48f + .42f * audioLevel.coerceIn(0f, 1f)
        else -> .65f
    }
    val breathScale = if (state == SaraMotionState.SLEEPING) .006f * breath else if(compact).012f*breath else .035f*breath
    val inputScale = if (state == SaraMotionState.LISTENING) .018f * audioLevel.coerceIn(0f, 1f) else 0f
    val bodyScale = 1f + .035f * celebration + .055f * greeting + breathScale + inputScale

    Box(
        modifier = modifier.size(width, height)
            .semantics {
            contentDescription = description
            stateDescription = state.name.lowercase().replaceFirstChar { it.uppercase() }
            testTag = "sara-mascot-${state.name.lowercase()}"
        }, contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.size(width, height).graphicsLayer {
            translationX = bodyX.value.dp.toPx()
            val lifecycleHop=when(state){
                SaraMotionState.GREETING -> greeting
                SaraMotionState.COMPLETED -> celebration
                else -> 0f
            }
            translationY = bodyY.value.dp.toPx() - maxOf(hop.value,lifecycleHop) * height.toPx() * (if(compact).03f else .17f)
            rotationZ = bodyTilt.value + if (state == SaraMotionState.COMPLETED) celebration * 5f else 0f
            val squash=if(compact)0f else maxOf(hop.value,greeting*.7f,celebration*.5f)*.085f
            scaleX = bodyScale-squash
            scaleY = bodyScale+squash
            transformOrigin = androidx.compose.ui.graphics.TransformOrigin.Center
        }) {
            val unit = minOf(size.width / 100f, size.height / 84f)
            val left = (size.width - 100f * unit) / 2f
            val top = (size.height - 84f * unit) / 2f
            fun p(x: Float, y: Float) = Offset(left + x * unit, top + y * unit)
            fun rect(x: Float, y: Float, w: Float, h: Float) = androidx.compose.ui.geometry.Offset(left + x * unit, top + y * unit) to Size(w * unit, h * unit)
            val center = p(50f, 42f)
            val ringState = state in setOf(SaraMotionState.LISTENING, SaraMotionState.THINKING, SaraMotionState.WORKING, SaraMotionState.ERROR)
            if (ringState&&showStatusRing) {
                val ringColor = when (state) {
                    SaraMotionState.THINKING, SaraMotionState.WORKING -> Color(SaraPalette.ORCHID)
                    else -> casing
                }
                val radius = (36f + if (state == SaraMotionState.LISTENING) breath * 2f + audioLevel.coerceIn(0f, 1f) * 3f else 0f) * unit
                if (state == SaraMotionState.WORKING) {
                    rotate(orbit, center) {
                        drawArc(ringColor.copy(alpha = .65f), -115f, 100f, false,
                            Offset(center.x - radius, center.y - radius), Size(radius * 2f, radius * 2f),
                            style = Stroke(width = 2f * unit, cap = androidx.compose.ui.graphics.StrokeCap.Round))
                    }
                } else {
                    val dash = if (state in setOf(SaraMotionState.LISTENING, SaraMotionState.THINKING, SaraMotionState.ERROR))
                        androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(2f * unit, 3f * unit), 0f) else null
                    drawCircle(ringColor.copy(alpha = stateAlpha * if (state == SaraMotionState.ERROR) .48f else .38f), radius, center,
                        style = Stroke(width = 1.5f * unit, pathEffect = dash))
                }
            }
            drawOval(
                Color(0xFF593B4D).copy(alpha = if (AksaraThemeState.isLight) .13f else .25f),
                topLeft = p(22f, 73f), size = Size(56f * unit, 5f * unit)
            )
            // The outer graphics layer already scales the complete character.
            run {
                val (bodyTop, bodySize) = rect(8f, 11f, 84f, 61f)
                drawRoundRect(casing, bodyTop, bodySize, androidx.compose.ui.geometry.CornerRadius(29f * unit, 29f * unit))
                val (highlightTop, highlightSize) = rect(19f, 17f, 29f, 3f)
                drawRoundRect(casingHighlight.copy(alpha = .82f), highlightTop, highlightSize, androidx.compose.ui.geometry.CornerRadius(2f * unit, 2f * unit))
                val (faceTop, faceSize) = rect(18f, 25f, 64f, 36f)
                drawRoundRect(face, faceTop, faceSize, androidx.compose.ui.geometry.CornerRadius(18f * unit, 18f * unit))
            }

            val eyesOpen = when (state) {
                SaraMotionState.SLEEPING, SaraMotionState.COMPLETED, SaraMotionState.WORKING -> false
                else -> blink > .35f
            }
            val eyeShift = gazeX.value * 4f + when (state) {
                SaraMotionState.THINKING -> -2f
                SaraMotionState.CURIOUS -> 1f
                SaraMotionState.LISTENING -> .8f
                else -> if (engaged) 1.5f else 0f
            }
            if (eyesOpen) {
                val eyeHeight = when (state) {
                    SaraMotionState.SPEAKING -> expressionEyeHeight * unit
                    else -> maxOf(1.4f * unit, expressionEyeHeight * unit * blink)
                }
                val eyeShiftY = gazeY.value * 2.8f
                drawOval(eye, topLeft = p(34f + eyeShift, 34f + (13f - eyeHeight / unit) / 2f + eyeShiftY), size = Size(8f * unit, eyeHeight))
                drawOval(eye, topLeft = p(58f + eyeShift, 34f + (13f - eyeHeight / unit) / 2f + eyeShiftY), size = Size(8f * unit, eyeHeight))
            } else if (state == SaraMotionState.WORKING) {
                val workingEyes = Path().apply {
                    moveTo(p(33f, 40f).x, p(33f, 40f).y); lineTo(p(43f, 40f).x, p(43f, 40f).y)
                    moveTo(p(57f, 40f).x, p(57f, 40f).y); lineTo(p(67f, 40f).x, p(67f, 40f).y)
                }
                drawPath(workingEyes, eye, style = Stroke(2.8f * unit, cap = androidx.compose.ui.graphics.StrokeCap.Round))
            } else if (state == SaraMotionState.SLEEPING) {
                val sleepEyes = Path().apply {
                    moveTo(p(32f, 43f).x, p(32f, 43f).y); quadraticTo(p(38f, 48f).x, p(38f, 48f).y, p(43f, 42f).x, p(43f, 42f).y)
                    moveTo(p(57f, 42f).x, p(57f, 42f).y); quadraticTo(p(63f, 48f).x, p(63f, 48f).y, p(68f, 43f).x, p(68f, 43f).y)
                }
                drawPath(sleepEyes, eye.copy(alpha = .9f), style = Stroke(2.4f * unit, cap = androidx.compose.ui.graphics.StrokeCap.Round))
            } else {
                val happyEyes = Path().apply {
                    moveTo(p(32f, 42f).x, p(32f, 42f).y); quadraticTo(p(38f, 34f).x, p(38f, 34f).y, p(44f, 42f).x, p(44f, 42f).y)
                    moveTo(p(56f, 42f).x, p(56f, 42f).y); quadraticTo(p(62f, 34f).x, p(62f, 34f).y, p(68f, 42f).x, p(68f, 42f).y)
                }
                drawPath(happyEyes, eye, style = Stroke(2.6f * unit, cap = androidx.compose.ui.graphics.StrokeCap.Round))
            }
            if (state == SaraMotionState.ERROR || state == SaraMotionState.CONCERNED) {
                val concernedBrows = Path().apply {
                    moveTo(p(32f, 31f).x, p(32f, 31f).y); lineTo(p(42f, 34f).x, p(42f, 34f).y)
                    moveTo(p(58f, 34f).x, p(58f, 34f).y); lineTo(p(68f, 31f).x, p(68f, 31f).y)
                }
                drawPath(concernedBrows, mouth.copy(alpha = .86f), style = Stroke(2f * unit, cap = androidx.compose.ui.graphics.StrokeCap.Round))
            }

            when (state) {
                SaraMotionState.SPEAKING -> drawOval(mouth, topLeft = p(45f, 47f), size = Size(10f * unit, (2f + 10f * audioLevel.coerceIn(0f, 1f)) * unit))
                SaraMotionState.LISTENING -> drawOval(mouth.copy(alpha = .9f), topLeft = p(47f, 49f),
                    size = Size((6f + 4f * audioLevel.coerceIn(0f, 1f)) * unit, (3f + 3f * audioLevel.coerceIn(0f, 1f)) * unit))
                SaraMotionState.THINKING, SaraMotionState.FOCUSED, SaraMotionState.CALM -> {
                    val thoughtful = Path().apply { moveTo(p(46f, 51f).x, p(46f, 51f).y); quadraticTo(p(50f, 53f).x, p(50f, 53f).y, p(54f, 51f).x, p(54f, 51f).y) }
                    drawPath(thoughtful, mouth.copy(alpha = .88f), style = Stroke(2f * unit, cap = androidx.compose.ui.graphics.StrokeCap.Round))
                }
                SaraMotionState.ERROR, SaraMotionState.CONCERNED -> {
                    val concerned = Path().apply {
                        moveTo(p(42f, 53f).x, p(42f, 53f).y)
                        cubicTo(p(46f, 47f).x, p(46f, 47f).y, p(54f, 47f).x, p(54f, 47f).y, p(58f, 53f).x, p(58f, 53f).y)
                    }
                    drawPath(concerned, mouth, style = Stroke(2.3f * unit, cap = androidx.compose.ui.graphics.StrokeCap.Round))
                }
                SaraMotionState.SLEEPING -> {
                    val rest = Path().apply { moveTo(p(45f, 52f).x, p(45f, 52f).y); quadraticTo(p(50f, 56f).x, p(50f, 56f).y, p(55f, 52f).x, p(55f, 52f).y) }
                    drawPath(rest, mouth.copy(alpha = .72f), style = Stroke(2f * unit, cap = androidx.compose.ui.graphics.StrokeCap.Round))
                }
                SaraMotionState.COMPLETED, SaraMotionState.GREETING, SaraMotionState.RELIEVED, SaraMotionState.PLAYFUL -> {
                    val smile = Path().apply {
                        moveTo(p(38f, 43f).x, p(38f, 43f).y)
                        quadraticTo(p(50f, if (state == SaraMotionState.GREETING) 59f else 57f).x,
                            p(50f, if (state == SaraMotionState.GREETING) 59f else 57f).y,
                            p(62f, 43f).x, p(62f, 43f).y)
                    }
                    drawPath(smile, mouth, style = Stroke(2.5f * unit, cap = androidx.compose.ui.graphics.StrokeCap.Round))
                }
                else -> {
                    val smile = Path().apply { moveTo(p(42f, 47f).x, p(42f, 47f).y); quadraticTo(p(50f, 55f).x, p(50f, 55f).y, p(58f, 47f).x, p(58f, 47f).y) }
                    drawPath(smile, mouth, style = Stroke(2.3f * unit, cap = androidx.compose.ui.graphics.StrokeCap.Round))
                }
            }
            if (state == SaraMotionState.COMPLETED) {
                val sparkle = Path().apply {
                    moveTo(p(82f, 5f).x, p(82f, 5f).y)
                    lineTo(p(84f, 10f).x, p(84f, 10f).y)
                    lineTo(p(89f, 12f).x, p(89f, 12f).y)
                    lineTo(p(84f, 14f).x, p(84f, 14f).y)
                    lineTo(p(82f, 19f).x, p(82f, 19f).y)
                    lineTo(p(80f, 14f).x, p(80f, 14f).y)
                    lineTo(p(75f, 12f).x, p(75f, 12f).y)
                    lineTo(p(80f, 10f).x, p(80f, 10f).y)
                    close()
                }
                drawPath(sparkle, Color(SaraPalette.ORCHID).copy(alpha = .88f))
            }
        }
    }
}
