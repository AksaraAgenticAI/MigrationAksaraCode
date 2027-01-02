package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.*
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.*
import my.aksara.nativeapp.core.design.*

/**
 * One dialog visual contract for native overlays. Mirrors the connection and
 * Portal panels: modal backdrop, central glass, tint, border, blur and gutters.
 * Menu dialogs stay fixed; entered detail content may scroll inside the glass.
 */
internal object AksaraModalStyle {
    val radius = 27.dp
    val blur get() = AksaraGlassTokens.modalBlur
    val border get()=Color.Transparent
    val side = 21.dp
}

/** The bounds of a control in the window, and the [end] of it on which a small menu stands. */
internal data class AksaraMenuAnchor(val name:String,val control:()->androidx.compose.ui.geometry.Rect?,val end:Boolean)
private val MenuWidth=198.dp
private val MenuGap=10.dp

internal val LocalModalDismiss=staticCompositionLocalOf<((()->Unit)->Unit)?>{null}

/**
 * Shared, centered Liquid Glass shell for Search Hub and Settings. [expanded] is the same shell for a reading, writing or
 * weather surface: it takes the whole safe area (bars, cutout and keyboard) at every width instead of a 600 dp card.
 * [open] is the same shell without a glass of its own: a full page whose groups are each a lens over the blurred scene.
 * [above] is the same shell as a small menu that stands on a control of the page.
 */
@Composable
internal fun AksaraGlassModal(
    onClose: () -> Unit,
    preferredHeight: Dp,
    border: Color = AksaraModalStyle.border,
    bottomAligned: Boolean = false,
    imeAware: Boolean = false,
    refinedWallpaperOptics: Boolean = false,
    sound: Boolean = false,
    expanded: Boolean = false,
    open: Boolean = false,
    above: AksaraMenuAnchor? = null,
    content: @Composable BoxScope.() -> Unit
) {
    if(sound){
        // The shared dialog sounds, once per modal session (pages inside it do not repeat them).
        val soundContext=androidx.compose.ui.platform.LocalContext.current
        DisposableEffect(Unit){
            my.aksara.nativeapp.core.design.AksaraFeedback.play(soundContext,my.aksara.nativeapp.core.design.AksaraSound.DIALOG_OPEN)
            onDispose{my.aksara.nativeapp.core.design.AksaraFeedback.play(soundContext,my.aksara.nativeapp.core.design.AksaraSound.DIALOG_CLOSE)}
        }
    }
    val margins = aksaraDeviceMargins()
    val haze = LocalBackdrop.current
    var closing by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val latestClose by rememberUpdatedState(onClose)
    val motion=aksaraMotionAllowed()
    // The pages over the chat leave by themselves, with whatever closed them.
    val hosted=LocalFluidPage.current!=null
    val dismiss:((()->Unit)->Unit)={action->if(!closing){if(motion&&!hosted){pending=action;closing=true}else action()}}
    val requestClose:()->Unit={dismiss{latestClose()}}
    LaunchedEffect(closing,motion){if(closing){if(motion)kotlinx.coroutines.delay(AksaraMotionTokens.exitMs.toLong());val action=pending;pending=null;closing=false;action?.invoke()}}
    val gesture=LocalFluidityBackProgress.current as? FluidBack
    val latestDismiss by rememberUpdatedState(dismiss)
    if(gesture!=null&&!hosted)DisposableEffect(gesture){gesture.leave={action->latestDismiss(action)};onDispose{gesture.leave=null}}
    // The modal samples the scene directly, not a blurred scrim.
    // A page starts below the Dynamic Island, which would otherwise lie over its title and buttons.
    val island=if(expanded||open)LocalWorkspaceIslandHeight.current else 0.dp
    // The flat themes have no blurred scene to stand on, so an open page brings its own plain ground.
    if(open&&!AksaraThemeState.isDefault)Box(Modifier.fillMaxSize().background(AksaraThemeState.background))
    BoxWithConstraints(Modifier.fillMaxSize().then(if(expanded||open)Modifier.safeDrawingPadding().padding(top=if(island>0.dp)island+4.dp else 0.dp) else if(imeAware)Modifier.imePadding() else Modifier)) {
        val availableHeight = maxHeight
        var host by remember{mutableStateOf<androidx.compose.ui.geometry.Rect?>(null)}
        val density=androidx.compose.ui.platform.LocalDensity.current
        // Where the menu stands, measured from the edges of this host. Without a measured control it stays at the margins.
        val control=above?.control?.invoke()
        val menu=above?.let{with(density){
            val space=host
            if(control==null||space==null)DpOffset(AksaraModalStyle.side,margins.bottom)
            else DpOffset((if(it.end)space.right-control.right else control.left-space.left).toDp(),(space.bottom-control.top).toDp()+MenuGap)
        }}?.let{DpOffset(it.x.coerceIn(0.dp,(maxWidth-MenuWidth).coerceAtLeast(0.dp)),it.y.coerceAtLeast(0.dp))}
        val usableHeight=if(expanded||open)(availableHeight-AksaraOpenPageEnd).coerceAtLeast(0.dp) else (availableHeight-maxOf(28.dp,margins.top+margins.bottom+16.dp)).coerceAtLeast(0.dp)
        Box(
            Modifier.fillMaxSize()
                .then(if(above!=null)Modifier.onGloballyPositioned{host=it.boundsInRoot()} else Modifier)
                .clickable(interactionSource=remember{androidx.compose.foundation.interaction.MutableInteractionSource()},indication=null){if(!open)requestClose()}
        )
        if(open)CompositionLocalProvider(LocalModalDismiss provides dismiss) {
            AksaraOpenGlass {
                Box(Modifier.align(Alignment.TopCenter).padding(horizontal=6.dp).widthIn(max=600.dp).fillMaxWidth()
                    .heightIn(max=usableHeight).aksaraModalEntrance().aksaraMotionDismiss(closing).fluidityBackTransform().testTag("aksara-glass-modal"),
                    content=content)
            }
        }
        else CompositionLocalProvider(LocalBackdrop provides haze, LocalModalDismiss provides dismiss) {
            AksaraGlassSurface(
                (if(menu!=null)Modifier.align(if(above.end)AbsoluteAlignment.BottomRight else AbsoluteAlignment.BottomLeft)
                    .absolutePadding(left=if(above.end)0.dp else menu.x,right=if(above.end)menu.x else 0.dp,bottom=menu.y)
                    .width(MenuWidth).heightIn(max=(availableHeight-menu.y-margins.top).coerceAtLeast(0.dp))
                else Modifier.align(if(bottomAligned)Alignment.BottomCenter else Alignment.Center)
                    .padding(horizontal = if(expanded) 6.dp else AksaraModalStyle.side)
                    .padding(bottom=if(bottomAligned)margins.bottom else 0.dp)
                    .widthIn(max = if(expanded) Dp.Infinity else 600.dp)
                    .fillMaxWidth()
                    .heightIn(max = usableHeight))
                    .then(if(expanded) Modifier.height(usableHeight) else if(!preferredHeight.isSpecified) Modifier.wrapContentHeight() else Modifier.height(minOf(preferredHeight, (availableHeight - 60.dp).coerceAtLeast(0.dp))))
                    .then(if(motion&&!expanded&&!preferredHeight.isSpecified) Modifier.animateContentSize(spring(dampingRatio=.95f,stiffness=650f)) else Modifier)
                    .aksaraModalEntrance()
                    .aksaraMotionDismiss(closing)
                    .fluidityBackTransform()
                    .testTag("aksara-glass-modal")
                    // The surface gathers what its rows say; a pane's name cannot be gathered, so it stands on the surface itself.
                    .then(if(above!=null)Modifier.semantics{paneTitle=above.name} else Modifier)
                    .clickable(enabled = false) {},
                radius = AksaraModalStyle.radius,
                blur = AksaraModalStyle.blur,
                role = LiquidGlassRole.Modal,
                border = border,
                modalTintScale = if(refinedWallpaperOptics) .8f else 1f
            ) {
                content()
            }
        }
    }
}

/** What an open page leaves free above the system bar. */
internal val AksaraOpenPageEnd=12.dp

/** Center the title independently of the back control; no redundant close X. */
@Composable internal fun AksaraDialogHeader(title:String,onBack:()->Unit,size:Float=19f,closeModal:Boolean=true,onRefresh:(()->Unit)?=null) {
    val backDescription=uiLabel("Back","Kembali")
    val refreshDescription=uiLabel("Refresh","Muat Semula")
    val dismiss=LocalModalDismiss.current
    val headingSize=if(LocalAksaraMotionLocked.current)size else 19f
    Box(Modifier.fillMaxWidth().heightIn(min=44.dp)) {
        Column(Modifier.align(Alignment.Center).padding(horizontal=48.dp),horizontalAlignment=Alignment.CenterHorizontally) {
            AksaraText(title,Modifier.aksaraMotionChange(title),size=headingSize,line=headingSize*1.3f,weight=600,textAlign=androidx.compose.ui.text.style.TextAlign.Center,
                color=if(LocalAksaraMotionLocked.current)AksaraColors.text else AksaraUnifiedGlass.primary,
                family=if(LocalAksaraMotionLocked.current)FluidityTypography.literaryDialog else FluidityTypography.dialog)
        }
        Box(Modifier.align(Alignment.CenterStart).size(44.dp).aksaraBouncyClick {
            if(dismiss==null||!closeModal)onBack() else dismiss(onBack)
        }.semantics { contentDescription=backDescription },contentAlignment=Alignment.Center) {
            AksaraIcon("arrow-left",Modifier.size(19.dp),AksaraUnifiedGlass.primary)
        }
        if(onRefresh!=null)Box(Modifier.align(Alignment.CenterEnd).size(44.dp).aksaraBouncyClick(onClick=onRefresh)
            .semantics{contentDescription=refreshDescription},contentAlignment=Alignment.Center){
            AksaraIcon("refresh",Modifier.size(19.dp),AksaraUnifiedGlass.primary)
        }
    }
}
