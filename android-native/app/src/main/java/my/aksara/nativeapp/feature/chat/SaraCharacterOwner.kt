package my.aksara.nativeapp.feature.chat

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.aksaraMotionAllowed

/** One presentation owner per workspace. Slots report geometry and actual state; no execution ownership. */
internal enum class SaraCharacterSurface { ANCHOR, ISLAND, HOME, VOICE }
internal data class SaraCharacterPresentation(val state:SaraMotionState,val engaged:Boolean,val motion:Boolean,val audio:Float,val description:String,val showStatusRing:Boolean=true)
internal data class SaraCharacterGeometry(val center:Offset,val size:Size)

internal class SaraCharacterOwner {
    private data class Slot(val surface:SaraCharacterSurface,val presentation:SaraCharacterPresentation?=null,val geometry:SaraCharacterGeometry?=null)
    private val slots=mutableStateMapOf<Any,Slot>()
    var idleBlocked by mutableStateOf(false)
    var voicePickerVisible by mutableStateOf(false)
    fun register(token:Any,surface:SaraCharacterSurface){slots[token]=Slot(surface)}
    fun unregister(token:Any){slots.remove(token)}
    fun presentation(token:Any,value:SaraCharacterPresentation){slots[token]?.let{if(it.presentation!=value)slots[token]=it.copy(presentation=value)}}
    fun geometry(token:Any,value:SaraCharacterGeometry?){slots[token]?.let{if(it.geometry!=value)slots[token]=it.copy(geometry=value)}}
    fun target():Pair<SaraCharacterPresentation,SaraCharacterGeometry>? =
        slots.values.filter{it.presentation!=null&&it.geometry!=null}.maxByOrNull{it.surface.ordinal}
            ?.let{it.presentation!! to it.geometry!!}
}
internal val LocalSaraCharacterOwner=staticCompositionLocalOf<SaraCharacterOwner?>{null}

@Composable internal fun SaraCharacterSlot(surface:SaraCharacterSurface,state:SaraMotionState,engaged:Boolean,
    width:Dp,height:Dp,modifier:Modifier=Modifier,motionEnabled:Boolean=true,audioLevel:Float=0f,description:String="Sara"){
    val owner=LocalSaraCharacterOwner.current
    if(owner==null){
        SaraMascot(state,engaged,modifier,width,height,motionEnabled,audioLevel,description,showStatusRing=surface!=SaraCharacterSurface.VOICE)
        return
    }
    val token=remember(owner,surface){Any()}
    DisposableEffect(owner,token,surface){owner.register(token,surface);onDispose{owner.unregister(token)}}
    SideEffect{owner.presentation(token,SaraCharacterPresentation(state,engaged,motionEnabled,audioLevel,description,surface!=SaraCharacterSurface.VOICE))}
    Box(modifier.size(width,height).onGloballyPositioned{c->
        if(c.isAttached&&c.size.width>0&&c.size.height>0){
            val size=Size(c.size.width.toFloat(),c.size.height.toFloat())
            owner.geometry(token,SaraCharacterGeometry(c.positionInRoot()+Offset(size.width/2f,size.height/2f),size))
        }else owner.geometry(token,null)
    })
}

@Composable internal fun SaraCharacterLayer(owner:SaraCharacterOwner,modifier:Modifier=Modifier,visible:Boolean=true){
    var center by remember{mutableStateOf(Offset.Zero)}
    val target=owner.target()
    val density=LocalDensity.current
    val baseWidth=with(density){68.dp.toPx()}
    val baseHeight=with(density){54.dp.toPx()}
    var previousTarget by remember{mutableStateOf<Pair<SaraCharacterPresentation,SaraCharacterGeometry>?>(null)}
    SideEffect{if(target!=null)previousTarget=target}
    val geometry=(target?:previousTarget)?.second
    val presentation=(target?:previousTarget)?.first
    val lifecycle=androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val lifecycleState by lifecycle.currentStateFlow.collectAsState()
    // A measured anchor remains registered across Home/Island transitions. No duplicate renderer.
    val shown=visible&&target!=null&&!owner.voicePickerVisible
    val motion=shown&&lifecycleState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)&&
        aksaraMotionAllowed()&&presentation?.motion==true
    val spec=if(motion)spring<Float>(dampingRatio=.78f,stiffness=380f) else snap()
    val shift=geometry?.center?.minus(center)?:Offset.Zero
    val x by animateFloatAsState(shift.x,spec,label="sara-root-x")
    val y by animateFloatAsState(shift.y,spec,label="sara-root-y")
    val widthScale by animateFloatAsState((geometry?.size?.width?:baseWidth)/baseWidth,spec,label="sara-root-width")
    val heightScale by animateFloatAsState((geometry?.size?.height?:baseHeight)/baseHeight,spec,label="sara-root-height")
    Box(modifier.onGloballyPositioned{c->
        center=c.positionInRoot()+Offset(c.size.width/2f,c.size.height/2f)
    }.then(if(shown)Modifier else Modifier.clearAndSetSemantics{}),contentAlignment=Alignment.Center){
        // Keep the composition and its animation state alive even during transient slot removal.
        SaraMascot(presentation?.state?:SaraMotionState.IDLE,presentation?.engaged==true,
            modifier=Modifier.graphicsLayer{translationX=x;translationY=y;scaleX=widthScale;scaleY=heightScale;alpha=if(shown)1f else 0f},
            width=68.dp,height=54.dp,motionEnabled=shown&&motion,
            compact=(geometry?.size?.width?:baseWidth)<with(density){48.dp.toPx()},
            audioLevel=if(motion)presentation?.audio?.takeIf{it.isFinite()}?.coerceIn(0f,1f)?:0f else 0f,description=if(shown)presentation?.description.orEmpty() else "",showStatusRing=presentation?.showStatusRing!=false)
    }
}
