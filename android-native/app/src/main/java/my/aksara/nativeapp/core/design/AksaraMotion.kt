package my.aksara.nativeapp.core.design

import android.animation.ValueAnimator
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import android.os.SystemClock
import android.os.VibratorManager
import android.os.VibrationEffect
import android.os.VibrationAttributes
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.ui.platform.LocalView
import java.util.WeakHashMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** V1 motion tokens. No animation modifies measured size or application state. */
internal object AksaraMotionTokens {
    const val pressMs=90
    const val selectionMs=150
    const val entranceMs=220
    const val exitMs=180
    const val pressScale=.96f
    fun duration(base:Int,allowed:Boolean)=if(allowed)base else 0
}

/** Literary screens keep their previous interaction behavior. */
internal val LocalAksaraMotionLocked=staticCompositionLocalOf { false }
internal val LocalAksaraMotionBudget=staticCompositionLocalOf { true }
/** Voice effects budget: memory and temperature only. */
internal val LocalAksaraEffectBudget=staticCompositionLocalOf { true }

/** Android animator scale is authoritative. */
internal fun aksaraAnimationsEnabled():Boolean =
    Build.VERSION.SDK_INT<26 || ValueAnimator.areAnimatorsEnabled()

@Composable
internal fun aksaraMotionAllowed():Boolean {
    return !LocalAksaraMotionLocked.current && LocalAksaraMotionBudget.current && aksaraAnimationsEnabled()
}

/** Remove animations as the person's own choice. A phone may also switch every animator off by itself in Battery Saver;
 * that must not freeze what the person chose to have moving. */
internal fun aksaraAnimationsWanted(context:android.content.Context):Boolean =
    Settings.Global.getFloat(context.contentResolver,Settings.Global.ANIMATOR_DURATION_SCALE,1f)!=0f

/** Gate the ink of Voice Chat without changing the person’s system animation preference. */
@Composable
internal fun aksaraEffectsAllowed():Boolean {
    return !LocalAksaraMotionLocked.current && LocalAksaraEffectBudget.current &&
        aksaraAnimationsWanted(androidx.compose.ui.platform.LocalContext.current)
}

/** Native UI feedback: Android chooses the supported motor effect and honors system preferences. */
internal enum class AksaraHapticEvent { TAP, SELECTION, LONG_PRESS, CONFIRM, REJECT, DRAG_START, THRESHOLD, THRESHOLD_CANCEL, SLIDER_TICK, TOGGLE_ON, TOGGLE_OFF }
internal object AksaraHaptics {
    private val lastPulse=WeakHashMap<View,Long>()
    /** Use advanced primitives only for a deliberate tactile action, not continuous UI animation.
     * The platform touch usage and explicit user preference both remain authoritative. */
    private fun playAdvanced(view:View,event:AksaraHapticEvent):Boolean{
        if(Build.VERSION.SDK_INT<33||event !in setOf(AksaraHapticEvent.LONG_PRESS,AksaraHapticEvent.DRAG_START,AksaraHapticEvent.CONFIRM))return false
        return runCatching{
            val context=view.context
            if(Settings.System.getInt(context.contentResolver,Settings.System.HAPTIC_FEEDBACK_ENABLED,0)!=1)return@runCatching false
            val vibrator=context.getSystemService(VibratorManager::class.java)?.defaultVibrator?:return@runCatching false
            if(!vibrator.hasVibrator())return@runCatching false
            val advanced=if(Build.VERSION.SDK_INT>=36&&event!=AksaraHapticEvent.CONFIRM&&vibrator.areEnvelopeEffectsSupported()){
                val limits=vibrator.envelopeEffectInfo
                val duration=limits?.minControlPointDurationMillis?.coerceAtLeast(20L)?:20L
                if(limits!=null&&duration<=40L&&duration<=limits.maxControlPointDurationMillis){
                    VibrationEffect.BasicEnvelopeBuilder()
                        .addControlPoint(.46f,.72f,duration)
                        .addControlPoint(0f,.72f,duration)
                        .build()
                }else null
            }else null
            val primitive=if(event==AksaraHapticEvent.CONFIRM)VibrationEffect.Composition.PRIMITIVE_CLICK else VibrationEffect.Composition.PRIMITIVE_LOW_TICK
            val effect=advanced?:if(vibrator.areAllPrimitivesSupported(primitive)){
                VibrationEffect.startComposition().addPrimitive(primitive,if(event==AksaraHapticEvent.CONFIRM).55f else .65f).compose()
            }else null
            if(effect==null)return@runCatching false
            vibrator.vibrate(effect,VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH))
            true
        }.getOrDefault(false)
    }
    fun play(view:View,event:AksaraHapticEvent){
        // The in-app Haptic Feedback preference and Android's own touch-feedback setting both apply.
        if(!AksaraFeedback.hapticEnabled || !view.isHapticFeedbackEnabled || !view.isAttachedToWindow)return
        val now=SystemClock.uptimeMillis()
        if(now-(lastPulse[view]?:-1000L)<45L)return
        val effect=when(event){
            AksaraHapticEvent.TAP -> HapticFeedbackConstants.CONTEXT_CLICK
            AksaraHapticEvent.SELECTION -> if(Build.VERSION.SDK_INT>=34)HapticFeedbackConstants.SEGMENT_TICK else HapticFeedbackConstants.CLOCK_TICK
            AksaraHapticEvent.LONG_PRESS -> HapticFeedbackConstants.LONG_PRESS
            AksaraHapticEvent.DRAG_START -> if(Build.VERSION.SDK_INT>=34)HapticFeedbackConstants.DRAG_START else HapticFeedbackConstants.LONG_PRESS
            AksaraHapticEvent.THRESHOLD -> if(Build.VERSION.SDK_INT>=34)HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE else HapticFeedbackConstants.CLOCK_TICK
            AksaraHapticEvent.THRESHOLD_CANCEL -> if(Build.VERSION.SDK_INT>=34)HapticFeedbackConstants.GESTURE_THRESHOLD_DEACTIVATE else HapticFeedbackConstants.CLOCK_TICK
            AksaraHapticEvent.SLIDER_TICK -> if(Build.VERSION.SDK_INT>=34)HapticFeedbackConstants.SEGMENT_FREQUENT_TICK else HapticFeedbackConstants.CLOCK_TICK
            AksaraHapticEvent.TOGGLE_ON -> if(Build.VERSION.SDK_INT>=34)HapticFeedbackConstants.TOGGLE_ON else HapticFeedbackConstants.CONTEXT_CLICK
            AksaraHapticEvent.TOGGLE_OFF -> if(Build.VERSION.SDK_INT>=34)HapticFeedbackConstants.TOGGLE_OFF else HapticFeedbackConstants.CLOCK_TICK
            AksaraHapticEvent.CONFIRM -> if(Build.VERSION.SDK_INT>=30)HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.CONTEXT_CLICK
            AksaraHapticEvent.REJECT -> if(Build.VERSION.SDK_INT>=30)HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS
        }
        // Exactly one path; never override disabled system touch feedback.
        if(playAdvanced(view,event)||view.performHapticFeedback(effect))lastPulse[view]=now
    }
}
/** Preserve the existing API and click semantics for all shared controls. */
@Composable
fun Modifier.aksaraBouncyClick(enabled:Boolean=true,onClick:()->Unit):Modifier =
    aksaraMotionClick(enabled=enabled,onClick=onClick)

@Composable
internal fun Modifier.aksaraMotionClick(
    enabled:Boolean=true,
    hapticFeedback:Boolean=true,
    selected:Boolean?=null,
    onClick:()->Unit
):Modifier = aksaraMotionControl(enabled,hapticFeedback,selected,null,null,null,onClick)

@Composable internal fun Modifier.aksaraMotionCombinedClick(
    enabled:Boolean=true,onClickLabel:String?=null,onLongClickLabel:String?=null,
    onLongClick:(()->Unit)?=null,onClick:()->Unit
):Modifier = aksaraMotionControl(enabled,true,null,onClickLabel,onLongClickLabel,onLongClick,onClick)

@OptIn(ExperimentalFoundationApi::class)
/** A touch on an empty area, such as the scene behind a dialog: it acts and draws nothing. */
@Composable internal fun Modifier.aksaraQuietClick(onClick:()->Unit):Modifier =
    clickable(remember{MutableInteractionSource()},indication=null,onClick=onClick)

@Composable private fun Modifier.aksaraMotionControl(
    enabled:Boolean,hapticFeedback:Boolean,selected:Boolean?,onClickLabel:String?,
    onLongClickLabel:String?,onLongClick:(()->Unit)?,onClick:()->Unit
):Modifier {
    val interaction=remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val locked=LocalAksaraMotionLocked.current
    val motion=aksaraMotionAllowed()
    val hapticView=LocalView.current
    val target=if(enabled&&pressed&&(motion||locked&&aksaraAnimationsEnabled())) {
        if(locked).965f else AksaraMotionTokens.pressScale
    } else 1f
    val scale by animateFloatAsState(
        targetValue=target,
        animationSpec=when {
            locked -> spring(dampingRatio=Spring.DampingRatioMediumBouncy,stiffness=Spring.StiffnessMedium)
            !motion -> snap()
            pressed -> tween(AksaraMotionTokens.pressMs)
            else -> spring(dampingRatio=.72f,stiffness=Spring.StiffnessHigh)
        },
        label="aksara-press-scale"
    )
    val activate:()->Unit = {
        if(!locked&&hapticFeedback&&selected!=true)AksaraHaptics.play(hapticView,if(selected==null)AksaraHapticEvent.TAP else AksaraHapticEvent.SELECTION)
        onClick()
    }
    val pressLayer=graphicsLayer { scaleX=scale;scaleY=scale }
    return if(selected!=null) pressLayer.selectable(
        selected=selected,enabled=enabled,interactionSource=interaction,indication=null,role=Role.Tab,onClick=activate
    ) else if(onLongClick!=null) pressLayer.combinedClickable(
        enabled=enabled,interactionSource=interaction,indication=null,onClickLabel=onClickLabel,
        onLongClickLabel=onLongClickLabel,onLongClick=onLongClick,onClick=activate
    ) else pressLayer.clickable(
        enabled=enabled,interactionSource=interaction,indication=null,onClickLabel=onClickLabel,onClick=activate
    )
}

/** One-shot fade/translation. Keys are stable identities, never streamed text. */
@Composable
internal fun Modifier.aksaraMotionEntrance(identity:Any?,enabled:Boolean=true,delayMillis:Int=0):Modifier {
    val allowed=aksaraMotionAllowed()&&enabled
    val offset=with(LocalDensity.current){6.dp.toPx()}
    val progress=remember(identity){Animatable(if(allowed)0f else 1f)}
    LaunchedEffect(identity,allowed) {
        if(!allowed)progress.snapTo(1f)
        else if(progress.value<1f){
            if(delayMillis>0)delay(delayMillis.toLong())
            progress.animateTo(1f,tween(AksaraMotionTokens.entranceMs,easing=FastOutSlowInEasing))
        }
    }
    return graphicsLayer {
        val p=if(allowed)progress.value else 1f
        alpha=.72f+.28f*p
        translationY=offset*(1f-p)
    }
}

/** Animate real state transitions, not the initial state or every token. */
@Composable
internal fun Modifier.aksaraMotionChange(identity:Any?,enabled:Boolean=true):Modifier {
    val allowed=aksaraMotionAllowed()&&enabled
    val progress=remember{Animatable(1f)}
    var previous by remember { mutableStateOf(identity) }
    LaunchedEffect(identity,allowed){
        val changed=previous!=identity
        previous=identity
        if(allowed&&changed){
            progress.snapTo(0f)
            progress.animateTo(1f,tween(AksaraMotionTokens.selectionMs))
        }else progress.snapTo(1f)
    }
    return graphicsLayer { alpha=if(allowed).76f+.24f*progress.value else 1f }
}

@Composable
internal fun aksaraMotionColor(target:Color,enabled:Boolean=true,springSelection:Boolean=false):Color {
    val allowed=aksaraMotionAllowed()&&enabled
    val color by animateColorAsState(targetValue=target,
        animationSpec=when { !allowed -> snap(); springSelection -> spring(dampingRatio=.9f,stiffness=Spring.StiffnessMedium); else -> tween(AksaraMotionTokens.selectionMs) },label="aksara-state-color")
    return color
}

/** GPU-only modal entrance. Retain legacy timing in the protected literary scope. */
@Composable
fun Modifier.aksaraModalEntrance():Modifier {
    // A page over the chat arrives as a whole; what opens inside it later has an entrance of its own.
    val page=LocalFluidPage.current
    val arrives=remember{page!=null&&page.shown.value<.9f}
    if(arrives)return this
    val locked=LocalAksaraMotionLocked.current
    val motion=if(locked)aksaraAnimationsEnabled() else aksaraMotionAllowed()
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered=true }
    val scale by animateFloatAsState(
        targetValue=if(entered || !motion)1f else .96f,
        animationSpec=if(!motion)snap() else spring(
            dampingRatio=if(locked)Spring.DampingRatioMediumBouncy else .8f,
            stiffness=if(locked)Spring.StiffnessMediumLow else 900f
        ),
        label="aksara-modal-scale"
    )
    val alpha by animateFloatAsState(
        targetValue=if(entered || !motion)1f else 0f,
        animationSpec=if(!motion)snap() else tween(durationMillis=if(locked)170 else AksaraMotionTokens.entranceMs),
        label="aksara-modal-opacity"
    )
    return graphicsLayer { scaleX=scale;scaleY=scale;this.alpha=alpha }
}

/** Only passive dialogs use this exit; permission and runtime actions stay immediate. */
@Composable
internal fun Modifier.aksaraMotionDismiss(closing:Boolean):Modifier {
    val allowed=aksaraMotionAllowed()
    val opacity by animateFloatAsState(if(closing)0f else 1f,
        animationSpec=if(allowed)tween(AksaraMotionTokens.exitMs) else snap(),label="aksara-modal-exit")
    return graphicsLayer { alpha=opacity;scaleX=.98f+.02f*opacity;scaleY=.98f+.02f*opacity }
}

/** Shared modal backdrop intensity; transitions between non-empty modal routes keep focus. */
@Composable internal fun aksaraModalFocusProgress(active:Boolean):State<Float> {
    val motion=aksaraMotionAllowed()
    return animateFloatAsState(if(active)1f else 0f,animationSpec=if(motion) (if(active)FluidMotion.enter else FluidMotion.leave) else snap(),label="modal background focus")
}

@Composable internal fun Modifier.aksaraAttachmentEntrance(closing:Boolean=false,originX:Float=0f):Modifier {
    val allowed=aksaraMotionAllowed()
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit){entered=true}
    val scale by animateFloatAsState(if(!allowed)1f else if(closing || !entered).96f else 1f,animationSpec=if(allowed)spring(dampingRatio=.85f,stiffness=650f) else snap(),label="attachment spring")
    val opacity by animateFloatAsState(if(!allowed)1f else if(closing || !entered)0f else 1f,animationSpec=if(allowed)tween(if(closing)AksaraMotionTokens.exitMs else 220) else snap(),label="attachment opacity")
    return graphicsLayer { transformOrigin=androidx.compose.ui.graphics.TransformOrigin(originX,1f); scaleX=scale; scaleY=scale; alpha=opacity }
}
