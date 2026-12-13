package my.aksara.nativeapp.feature.chat

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import my.aksara.nativeapp.core.design.AksaraGlassSurface
import my.aksara.nativeapp.core.design.AksaraText
import my.aksara.nativeapp.core.design.AksaraThemeState
import my.aksara.nativeapp.core.design.AksaraUnifiedGlass
import my.aksara.nativeapp.core.design.LiquidGlassRole
import my.aksara.nativeapp.core.design.aksaraMotionClick
import my.aksara.nativeapp.core.design.aksaraMotionAllowed

/** State is a view of real app/session signals; it never starts or claims work itself. */
internal enum class SaraMotionState {
    IDLE, LISTENING, THINKING, WORKING, SPEAKING, COMPLETED, ERROR, SLEEPING, GREETING
}

internal fun resolveSaraMotionState(
    selected: Boolean,
    screenResumed: Boolean,
    saraTurn: Boolean,
    busy: Boolean,
    error: Boolean,
    microphoneActive: Boolean,
    audioOutputActive: Boolean,
    taskActive: Boolean,
    completionPulse: Boolean,
    greeting: Boolean
): SaraMotionState = when {
    (error && (selected || saraTurn)) -> SaraMotionState.ERROR
    audioOutputActive && (selected || saraTurn) -> SaraMotionState.SPEAKING
    microphoneActive && selected -> SaraMotionState.LISTENING
    busy && saraTurn && taskActive -> SaraMotionState.WORKING
    busy && saraTurn -> SaraMotionState.THINKING
    completionPulse && saraTurn -> SaraMotionState.COMPLETED
    greeting && selected -> SaraMotionState.GREETING
    !screenResumed -> SaraMotionState.SLEEPING
    else -> SaraMotionState.IDLE
}

@Composable
internal fun SaraAssistantToggle(selected: Boolean, state: SaraMotionState, attention: Boolean,
    audioLevel: Float, motionVisible: Boolean = true, onClick: () -> Unit) {
    val label = if (selected) uiLabel("Sara personal assistant selected", "Pembantu peribadi Sara dipilih") else uiLabel("Select Sara personal assistant", "Pilih pembantu peribadi Sara")
    val stateLabel = when (state) {
        SaraMotionState.IDLE -> uiLabel("Idle", "Sedia")
        SaraMotionState.LISTENING -> uiLabel("Listening", "Mendengar")
        SaraMotionState.THINKING -> uiLabel("Thinking", "Berfikir")
        SaraMotionState.WORKING -> uiLabel("Working", "Sedang bekerja")
        SaraMotionState.SPEAKING -> uiLabel("Speaking", "Bercakap")
        SaraMotionState.COMPLETED -> uiLabel("Completed", "Selesai")
        SaraMotionState.ERROR -> uiLabel("Needs attention", "Perlu perhatian")
        SaraMotionState.SLEEPING -> uiLabel("Resting", "Berehat")
        SaraMotionState.GREETING -> uiLabel("Hello", "Helo")
    }
    AksaraGlassSurface(
        Modifier.size(width = 66.dp, height = 34.dp)
            .aksaraMotionClick(selected = selected, onClick = onClick)
            .semantics {
                contentDescription = label
                stateDescription = stateLabel
                role = Role.Switch
                toggleableState = if (selected) ToggleableState.On else ToggleableState.Off
                testTag = "sara-assistant-toggle"
            },
        radius = 999.dp,
        blur = 2.dp,
        role = LiquidGlassRole.Floating,
        border = Color.Transparent
    ) {
        Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically) {
            SaraMascot(state, engaged = attention, width = 28.dp, height = 28.dp,
                motionEnabled = motionVisible && (selected || state !in setOf(SaraMotionState.IDLE, SaraMotionState.SLEEPING)),
                audioLevel = audioLevel, description = label)
            AksaraText("Sara", size = 9.5f, weight = 550,
                color = if (selected) saraIdentityInk() else AksaraUnifiedGlass.secondary)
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
    description: String = "Sara Personal Assistant · ${state.name.lowercase()}"
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val lifecycleState by lifecycleOwner.lifecycle.currentStateFlow.collectAsStateWithLifecycle()
    val animate = motionEnabled && aksaraMotionAllowed() && lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
    val breath: Float
    val blink: Float
    val pulse: Float
    val orbit: Float
    if (animate && state != SaraMotionState.SLEEPING) {
        val transition = rememberInfiniteTransition(label = "sara-motion")
        val breathDuration = when (state) {
            SaraMotionState.LISTENING -> 720
            SaraMotionState.THINKING -> 1100
            SaraMotionState.WORKING -> 560
            SaraMotionState.SPEAKING -> 420
            else -> 2600
        }
        val breathing by transition.animateFloat(
            initialValue = 0f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(breathDuration), RepeatMode.Reverse),
            label = "sara-breath"
        )
        val blinking by transition.animateFloat(
            initialValue = 1f, targetValue = 1f,
            animationSpec = infiniteRepeatable(
                keyframes {
                    durationMillis = 3900
                    1f at 0
                    1f at 3220
                    .12f at 3280
                    1f at 3360
                }
            ), label = "sara-blink"
        )
        val pulsing = if (state == SaraMotionState.THINKING) {
            val value by transition.animateFloat(
                initialValue = .28f, targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(1300), RepeatMode.Reverse),
                label = "sara-thinking-pulse"
            )
            value
        } else .55f
        val rotating = if (state == SaraMotionState.WORKING) {
            val value by transition.animateFloat(
                initialValue = 0f, targetValue = 360f,
                animationSpec = infiniteRepeatable(tween(3200)),
                label = "sara-working-activity"
            )
            value
        } else 0f
        breath = breathing
        blink = if (state == SaraMotionState.SLEEPING) .12f else blinking
        pulse = pulsing
        orbit = rotating
    } else {
        breath = 0f
        blink = if (state == SaraMotionState.SLEEPING) .12f else 1f
        pulse = .55f
        orbit = 0f
    }
    val celebration by animateFloatAsState(
        targetValue = if (state == SaraMotionState.COMPLETED || state == SaraMotionState.GREETING) 1f else 0f,
        animationSpec = if (animate) spring(dampingRatio = .42f, stiffness = 520f) else snap(),
        label = "sara-success-bounce"
    )
    val casing = Color(0xFFE77CAA)
    val casingHighlight = Color(0xFFFFD2E4)
    val face = Color(0xFF2B1D29)
    val eye = Color(0xFFFFEEF5)
    val mouth = Color(0xFFFFD9E8)
    val stateAlpha = when (state) {
        SaraMotionState.THINKING -> pulse
        SaraMotionState.LISTENING -> .34f + .52f * audioLevel.coerceIn(0f, 1f)
        SaraMotionState.WORKING -> .58f + .3f * breath
        SaraMotionState.SPEAKING -> .62f + .25f * breath
        else -> .65f
    }
    val breathScale = if (state == SaraMotionState.IDLE || state == SaraMotionState.LISTENING) .012f * breath else .008f * breath
    val inputScale = if (state == SaraMotionState.LISTENING) .018f * audioLevel.coerceIn(0f, 1f) else 0f
    val bodyScale = 1f + .035f * celebration + breathScale + inputScale

    Box(
        modifier = modifier.size(width, height).semantics {
            contentDescription = description
            stateDescription = state.name.lowercase().replaceFirstChar { it.uppercase() }
            testTag = "sara-mascot-${state.name.lowercase()}"
        }, contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.size(width, height)) {
            val unit = minOf(size.width / 100f, size.height / 84f)
            val left = (size.width - 100f * unit) / 2f
            val top = (size.height - 84f * unit) / 2f
            fun p(x: Float, y: Float) = Offset(left + x * unit, top + y * unit)
            fun rect(x: Float, y: Float, w: Float, h: Float) = androidx.compose.ui.geometry.Offset(left + x * unit, top + y * unit) to Size(w * unit, h * unit)
            val center = p(50f, 42f)
            val ringState = state in setOf(SaraMotionState.LISTENING, SaraMotionState.THINKING, SaraMotionState.WORKING, SaraMotionState.ERROR)
            if (ringState) {
                val radius = (36f + if (state == SaraMotionState.LISTENING) breath * 2f + audioLevel.coerceIn(0f, 1f) * 3f else 0f) * unit
                if (state == SaraMotionState.WORKING) {
                    rotate(orbit, center) {
                        drawArc(casing.copy(alpha = .55f), -115f, 100f, false,
                            Offset(center.x - radius, center.y - radius), Size(radius * 2f, radius * 2f),
                            style = Stroke(width = 2f * unit, cap = androidx.compose.ui.graphics.StrokeCap.Round))
                    }
                } else {
                    val dash = if (state in setOf(SaraMotionState.LISTENING, SaraMotionState.THINKING, SaraMotionState.ERROR))
                        androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(2f * unit, 3f * unit), 0f) else null
                    drawCircle(casing.copy(alpha = stateAlpha * if (state == SaraMotionState.ERROR) .48f else .32f), radius, center,
                        style = Stroke(width = 1.5f * unit, pathEffect = dash))
                }
            }
            drawOval(
                Color(0xFF593B4D).copy(alpha = if (AksaraThemeState.isLight) .13f else .25f),
                topLeft = p(22f, 73f), size = Size(56f * unit, 5f * unit)
            )
            withTransform({
                translate(center.x, center.y)
                scale(bodyScale, bodyScale, Offset.Zero)
                translate(-center.x, -center.y)
            }) {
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
            val eyeShift = if (engaged) 1.5f else 0f
            if (eyesOpen) {
                val eyeHeight = when (state) {
                    SaraMotionState.SPEAKING -> (8f + breath * 2.5f) * unit
                    SaraMotionState.ERROR -> 8f * unit
                    else -> maxOf(1.4f * unit, 13f * unit * blink)
                }
                drawOval(eye, topLeft = p(34f + eyeShift, 34f + (13f - eyeHeight / unit) / 2f), size = Size(8f * unit, eyeHeight))
                drawOval(eye, topLeft = p(58f + eyeShift, 34f + (13f - eyeHeight / unit) / 2f), size = Size(8f * unit, eyeHeight))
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
            if (state == SaraMotionState.ERROR) {
                val concernedBrows = Path().apply {
                    moveTo(p(32f, 31f).x, p(32f, 31f).y); lineTo(p(42f, 34f).x, p(42f, 34f).y)
                    moveTo(p(58f, 34f).x, p(58f, 34f).y); lineTo(p(68f, 31f).x, p(68f, 31f).y)
                }
                drawPath(concernedBrows, mouth.copy(alpha = .86f), style = Stroke(2f * unit, cap = androidx.compose.ui.graphics.StrokeCap.Round))
            }

            when (state) {
                SaraMotionState.SPEAKING -> drawOval(mouth, topLeft = p(45f, 47f + breath), size = Size(10f * unit, (7f + 3f * breath) * unit))
                SaraMotionState.ERROR -> {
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
                SaraMotionState.COMPLETED, SaraMotionState.GREETING -> {
                    val smile = Path().apply { moveTo(p(40f, 43f).x, p(40f, 43f).y); quadraticTo(p(50f, 57f).x, p(50f, 57f).y, p(60f, 43f).x, p(60f, 43f).y) }
                    drawPath(smile, mouth, style = Stroke(2.5f * unit, cap = androidx.compose.ui.graphics.StrokeCap.Round))
                }
                else -> {
                    val smile = Path().apply { moveTo(p(42f, 47f).x, p(42f, 47f).y); quadraticTo(p(50f, 55f).x, p(50f, 55f).y, p(58f, 47f).x, p(58f, 47f).y) }
                    drawPath(smile, mouth, style = Stroke(2.3f * unit, cap = androidx.compose.ui.graphics.StrokeCap.Round))
                }
            }
            if (state == SaraMotionState.COMPLETED || state == SaraMotionState.GREETING) {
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
                drawPath(sparkle, Color(0xFFC65E94).copy(alpha = .88f))
            }
        }
    }
}
