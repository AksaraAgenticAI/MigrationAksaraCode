package my.aksara.nativeapp.feature.chat

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.*

/** One presentation owner per workspace. Slots report geometry and actual state; no execution ownership. */
internal enum class SaraCharacterSurface { ANCHOR, ISLAND, HOME, VOICE }
internal data class SaraCharacterPresentation(val state:SaraMotionState,val engaged:Boolean,val motion:Boolean,val audio:Float,val description:String,val showStatusRing:Boolean=true,val idlePhrase:String?=null)
internal data class SaraCharacterGeometry(val center:Offset,val size:Size)

internal class SaraCharacterOwner {
    private data class Slot(val surface:SaraCharacterSurface,val presentation:SaraCharacterPresentation?=null,val geometry:SaraCharacterGeometry?=null)
    private val slots=mutableStateMapOf<Any,Slot>()
    var idleBlocked by mutableStateOf(false)
    var anchorDetached by mutableStateOf(false)
        private set
    fun updateAnchorPlacement(free:Boolean,position:Offset?,anchor:Offset,halfRowPx:Float){
        val detached=if(free)position!=null&&(position-anchor).getDistance()>halfRowPx else position!=null&&anchorDetached
        if(anchorDetached!=detached)anchorDetached=detached
    }
    var voicePickerVisible by mutableStateOf(false)
    var anchorInteractionEnabled by mutableStateOf(false)
    var anchorTap by mutableStateOf<(() -> Unit)?>(null)
    fun targetSurface():SaraCharacterSurface? = slots.values.filter{it.presentation!=null&&it.geometry!=null}.maxByOrNull{it.surface.ordinal}?.surface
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
    width:Dp,height:Dp,modifier:Modifier=Modifier,motionEnabled:Boolean=true,audioLevel:Float=0f,description:String="Sara",idlePhrase:String?=null){
    val owner=LocalSaraCharacterOwner.current
    if(owner==null){
        SaraMascot(state,engaged,modifier,width,height,motionEnabled,audioLevel,description,showStatusRing=surface!=SaraCharacterSurface.VOICE)
        return
    }
    val token=remember(owner,surface){Any()}
    DisposableEffect(owner,token,surface){owner.register(token,surface);onDispose{owner.unregister(token)}}
    SideEffect{owner.presentation(token,SaraCharacterPresentation(state,engaged,motionEnabled,audioLevel,description,surface!=SaraCharacterSurface.VOICE,idlePhrase))}
    Box(modifier.size(width,height).onGloballyPositioned{c->
        if(c.isAttached&&c.size.width>0&&c.size.height>0){
            val size=Size(c.size.width.toFloat(),c.size.height.toFloat())
            owner.geometry(token,SaraCharacterGeometry(c.positionInRoot()+Offset(size.width/2f,size.height/2f),size))
        }else owner.geometry(token,null)
    })
}

@Composable internal fun SaraCharacterLayer(owner:SaraCharacterOwner,modifier:Modifier=Modifier,visible:Boolean=true,hideIdleAnchor:Boolean=false){
    var center by remember{mutableStateOf(Offset.Zero)}
    var rootSize by remember{mutableStateOf(Size.Zero)}
    val freePositionState=remember{mutableStateOf<Offset?>(null)}
    var freePosition by freePositionState
    var dragging by remember{mutableStateOf(false)}
    var fling by remember{mutableStateOf<Job?>(null)}
    val scope=rememberCoroutineScope()
    val target=owner.target()
    val density=LocalDensity.current
    val baseWidth=with(density){68.dp.toPx()}
    val baseHeight=with(density){54.dp.toPx()}
    val anchorHalfRow=with(density){42.dp.toPx()}
    DisposableEffect(owner){onDispose{owner.updateAnchorPlacement(false,null,Offset.Zero,0f)}}
    var previousTarget by remember{mutableStateOf<Pair<SaraCharacterPresentation,SaraCharacterGeometry>?>(null)}
    SideEffect{if(target!=null)previousTarget=target}
    val geometry=(target?:previousTarget)?.second
    val presentation=(target?:previousTarget)?.first
    val lifecycle=androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val lifecycleState by lifecycle.currentStateFlow.collectAsState()
    // A measured anchor remains registered across Home/Island transitions. No duplicate renderer.
    val shown=visible&&target!=null&&!owner.voicePickerVisible&&(!hideIdleAnchor||owner.targetSurface()!=SaraCharacterSurface.ANCHOR)
    val motion=shown&&lifecycleState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)&&
        aksaraMotionAllowed()&&presentation?.motion==true
    val spec=if(motion)spring<Float>(dampingRatio=.78f,stiffness=380f) else snap()
    // Manual interaction is independent of decorative motion/idle eligibility. Modal and Island ownership still win.
    val free=shown&&lifecycleState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)&&owner.targetSurface()==SaraCharacterSurface.ANCHOR&&owner.anchorInteractionEnabled
    val allowFling by rememberUpdatedState(aksaraAnimationsEnabled())
    val safeTop=with(density){112.dp.toPx()}+baseHeight/2f
    val safeBottom=with(density){120.dp.toPx()}+baseHeight/2f
    fun bound(p:Offset):Offset {
        val halfW=baseWidth/2f
        val left=-rootSize.width/2f+halfW
        val right=maxOf(left,rootSize.width/2f-halfW)
        val top=-rootSize.height/2f+safeTop
        val bottom=maxOf(top,rootSize.height/2f-safeBottom)
        return Offset(p.x.coerceIn(left,right),p.y.coerceIn(top,bottom))
    }
    LaunchedEffect(free,rootSize){
        if(!free){fling?.cancel();dragging=false}
        else freePosition=freePosition?.let(::bound)
    }
    val anchored=geometry?.center?.minus(center)?:Offset.Zero
    val widthScale by animateFloatAsState((geometry?.size?.width?:baseWidth)/baseWidth,spec,label="sara-root-width")
    val heightScale by animateFloatAsState((geometry?.size?.height?:baseHeight)/baseHeight,spec,label="sara-root-height")
    Box(modifier.onGloballyPositioned{c->
        center=c.positionInRoot()+Offset(c.size.width/2f,c.size.height/2f)
        rootSize=Size(c.size.width.toFloat(),c.size.height.toFloat())
    }.then(if(shown)Modifier else Modifier.clearAndSetSemantics{}),contentAlignment=Alignment.Center){
        // Isolate per-frame drag/fling state reads from root geometry and lifecycle composition.
        SaraCharacterTranslation(anchored,free,freePositionState,::bound,spec){xState,yState->
        val x by xState
        val y by yState
        // Publish only a placement boundary crossing, not every animation frame.
        val position=freePositionState.value
        SideEffect{owner.updateAnchorPlacement(free,position,anchored,anchorHalfRow)}
        // Keep the composition and its animation state alive even during transient slot removal.
        SaraMascot(presentation?.state?:SaraMotionState.IDLE,presentation?.engaged==true,
            modifier=Modifier.graphicsLayer{translationX=x;translationY=y;scaleX=widthScale;scaleY=heightScale;alpha=if(shown)1f else 0f}
                .then(if(free)Modifier.pointerInput(owner){detectTapGestures(onTap={if(!dragging)owner.anchorTap?.invoke()})}
                    // Bounds read the current rootSize state; a resize need not restart the gesture coroutine.
                    .pointerInput(owner,baseWidth,baseHeight){
                        val tracker=VelocityTracker()
                        var cumulative=Offset.Zero
                        detectDragGesturesAfterLongPress(
                            onDragStart={fling?.cancel();dragging=true;cumulative=Offset.Zero;tracker.resetTracking();freePosition=bound(Offset(x,y))},
                            onDrag={change,delta->
                                change.consume();cumulative+=delta;tracker.addPosition(change.uptimeMillis,cumulative)
                                freePosition=bound((freePosition?:Offset(x,y))+delta)
                            },
                            onDragCancel={dragging=false;fling?.cancel()},
                            onDragEnd={
                                dragging=false
                                val initial=tracker.calculateVelocity()
                                if(allowFling)fling=scope.launch{
                                    var v=Offset(initial.x.coerceIn(-2200f,2200f),initial.y.coerceIn(-2200f,2200f))
                                    var previous=withFrameNanos{it}
                                    while(v.getDistance()>18f&&owner.targetSurface()==SaraCharacterSurface.ANCHOR&&owner.anchorInteractionEnabled&&allowFling){
                                        val now=withFrameNanos{it};val dt=((now-previous)/1_000_000_000f).coerceIn(0f,.032f);previous=now
                                        val proposed=(freePosition?:break)+v*dt
                                        val next=bound(proposed);freePosition=next
                                        val damping=kotlin.math.exp(-4.8f*dt)
                                        v=Offset(v.x*damping*(if(next.x!=proposed.x)-.48f else 1f),v.y*damping*(if(next.y!=proposed.y)-.48f else 1f))
                                    }
                                }
                            })
                    } else Modifier),
            width=68.dp,height=54.dp,motionEnabled=shown&&motion,
            compact=(geometry?.size?.width?:baseWidth)<with(density){48.dp.toPx()},
            audioLevel=if(motion)presentation?.audio?.takeIf{it.isFinite()}?.coerceIn(0f,1f)?:0f else 0f,description=if(shown)presentation?.description.orEmpty() else "",showStatusRing=presentation?.showStatusRing!=false)
        val phrase=target?.first?.idlePhrase?.takeIf{shown&&owner.targetSurface()==SaraCharacterSurface.ANCHOR&&!owner.idleBlocked}
        if(phrase!=null){
            val bubbleHalf=with(density){66.dp.toPx()}
            val horizontalLimit=(rootSize.width/2f-bubbleHalf).coerceAtLeast(0f)
            val below=with(density){40.dp.toPx()}
            AksaraGlassSurface(Modifier.widthIn(max=132.dp).semantics{testTag="sara-playful-idle"}.graphicsLayer{
                translationX=x.coerceIn(-horizontalLimit,horizontalLimit);translationY=y+below
            },radius=999.dp,role=LiquidGlassRole.Floating,border=androidx.compose.ui.graphics.Color.Transparent){
                AksaraText(phrase,Modifier.padding(horizontal=10.dp,vertical=3.dp),size=12f,maxLines=1,softWrap=false,color=uiExternalStatusTextColor(AksaraUnifiedGlass.primary))
            }
        }
        }
    }
}

/** Drag/fling targets update this restartable scope, not the root layout. Keep the original motion specs. */
@Composable private fun SaraCharacterTranslation(
    anchored:Offset,free:Boolean,freePosition:State<Offset?>,bound:(Offset)->Offset,
    spec:AnimationSpec<Float>,content:@Composable (State<Float>,State<Float>)->Unit
){
    val position=if(free)freePosition.value else null
    val shift=position?.let(bound)?:anchored
    val movementSpec=if(position!=null)snap<Float>() else spec
    val x=animateFloatAsState(shift.x,movementSpec,label="sara-root-x")
    val y=animateFloatAsState(shift.y,movementSpec,label="sara-root-y")
    content(x,y)
}
