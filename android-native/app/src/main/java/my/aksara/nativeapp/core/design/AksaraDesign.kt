package my.aksara.nativeapp.core.design

import my.aksara.look.aksaraGlass
import my.aksara.look.LiquidGlassMaterial
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.*
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextMotion
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.layout.ContentScale
import dev.chrisbanes.haze.*
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur
import my.aksara.nativeapp.R

/**
 * Safe glass-frame gutters for immersive Android screens.
 *
 * Compose safeDrawing handles cutouts and visible system bars; these additional
 * bounded gutters protect border strokes from the *physical* rounded display
 * corners, which safeDrawing does not describe. Background art remains edge-to-edge.
 */
data class AksaraDeviceMargins(val horizontal: Dp, val top: Dp, val bottom: Dp)
@Composable fun aksaraDeviceMargins(): AksaraDeviceMargins {
    val view = androidx.compose.ui.platform.LocalView.current
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    val insets = if (android.os.Build.VERSION.SDK_INT >= 31) view.rootWindowInsets else null
    val topRadiusPx = if (android.os.Build.VERSION.SDK_INT >= 31) maxOf(
        insets?.getRoundedCorner(android.view.RoundedCorner.POSITION_TOP_LEFT)?.radius ?: 0,
        insets?.getRoundedCorner(android.view.RoundedCorner.POSITION_TOP_RIGHT)?.radius ?: 0
    ) else 0
    val bottomRadiusPx = if (android.os.Build.VERSION.SDK_INT >= 31) maxOf(
        insets?.getRoundedCorner(android.view.RoundedCorner.POSITION_BOTTOM_LEFT)?.radius ?: 0,
        insets?.getRoundedCorner(android.view.RoundedCorner.POSITION_BOTTOM_RIGHT)?.radius ?: 0
    ) else 0
    val topRadiusDp = topRadiusPx / density
    val bottomRadiusDp = bottomRadiusPx / density
    val widestRadiusDp = maxOf(topRadiusDp, bottomRadiusDp)
    return AksaraDeviceMargins(
        horizontal = maxOf(12f, minOf(20f, widestRadiusDp * .35f)).dp,
        top = maxOf(6f, minOf(13f, topRadiusDp * .25f)).dp,
        bottom = maxOf(12f, minOf(20f, bottomRadiusDp * .36f)).dp
    )
}

/** Shared glass dimensions: pill controls stay equal within their respective rows. */
object AksaraGlassTokens {
    val capsuleBlur = 16.dp
    /** Shared backdrop blur for Main Chat and OpenCode message bubbles. */
    val bubbleBlur = 3.dp
    // One modal material for sheets, settings, approvals and registered dialogs.
    val modalBlur = 8.dp
    val modalWallpaperFocusBlur = 20.dp
    // A strong focus blur made every optical lens sample fog instead of wallpaper.
    // Keep a small depth cue while preserving scene detail for refraction.
    val clearWallpaperFocusBlur = 1.5.dp
    // Owner-approved 2026-12-24 (Liquid Glass 2.0): no tint at all where the lens draws the glass. Its thick rim shows
    // the shape; white ink stays readable through its weight and the adaptive contrast policy, never a dark layer.
    // Android 12 and older have no lens, so there the earlier 8% still marks where the glass is.
    val wallpaperOpticalTint get() = opticalTint(android.os.Build.VERSION.SDK_INT >= 33)
    /** The approved workspace composer and navigation retain their floating colour policy. */
    internal val floatingSurfaceTone get() = if(AksaraThemeState.isDefault)wallpaperOpticalTint else AksaraThemeState.surface.copy(alpha=.94f)
    /** Nested dashboard pills must remain distinguishable from their parent panel in every mode. */
    internal val dashboardControlTone get() = if(AksaraThemeState.isDefault) AksaraThemeState.foreground.copy(alpha=.10f) else AksaraThemeState.secondarySurface
    internal fun opticalTint(lens:Boolean) = if(lens) Color.Transparent else Color(0x14FFFFFF)
    // Settles busy wallpaper behind text without hiding it.
    val wallpaperOpticalBlur = 3.dp
    /** The same lens under a paragraph or a form: a calmer picture instead of a darker one. */
    val readableOpticalBlur = 14.dp
    const val modalFlatOpacity = .97f
    val controlHeight = 42.dp
    val controlRadius = 17.dp
}
object AksaraColors {
    val text get()=AksaraThemeState.foreground
    // Neutral foreground for controls; keep the original theme-resolved value.
    val foregroundInk get()=AksaraThemeState.foreground
    val muted get()=AksaraThemeState.muted
    val border get()=if(AksaraThemeState.isDefault)Color(190,201,214,55) else AksaraThemeState.edge.copy(alpha=.42f)
}
/** Default restores the original Liquid Glass palette; Light and Dark are monochrome alternatives. */
object AksaraUnifiedGlass {
    val primary get()=AksaraThemeState.foreground
    val secondary get()=AksaraThemeState.secondary
    val muted get()=AksaraThemeState.muted
    val highlightInk get()=AksaraThemeState.foreground
    val ready get()=if(AksaraThemeState.isLight||AksaraThemeState.darkGlassInk)Color(0xFF176B43) else Color(0xFF9ED8B5)
    val edge get()=if(AksaraThemeState.isDefault)Color.White.copy(alpha=.17f) else AksaraThemeState.edge
    val chatBubble get()=when {AksaraThemeState.isDefault->Color(0x1AFFFFFF);AksaraThemeState.isLight->AksaraThemeState.secondarySurface;else->Color(0x66111111)}
}
@OptIn(ExperimentalTextApi::class)
object AksaraTypography {
    // Explicit supported axes avoid relying on platform synthesis or an absent 'ital' axis.
    private fun variable(id:Int,weight:Int)=KeptFont(id,FontWeight(weight),if(id==R.font.dm_sans)FontVariation.Settings(FontVariation.weight(weight),FontVariation.opticalSizing(14.sp)) else FontVariation.Settings(FontVariation.weight(weight)))
    val body = FontFamily(listOf(400,450,500,550,600,650,700).map{variable(R.font.dm_sans,it)})
    val heading = FontFamily(listOf(400,450,500,550,600,650,700).map{variable(R.font.space_grotesk,it)})
    /** Theme- and sampled wallpaper-aware shadow; monochrome surfaces already have stable contrast. */
    internal fun adaptiveShadow(ink:Color,density:Float=AksaraThemeState.textDensity,wallpaper:Boolean=AksaraThemeState.isDefault,readable:Boolean=false,open:Boolean=false):Shadow? {
        if(!wallpaper)return null
        if(ink==Color.Unspecified||ink.alpha<=.01f)return null
        val lightInk=ink.luminance()>=.32f
        // Dark ink reads by itself on anything but a dark picture; a pale halo there only turns black into grey.
        if(!lightInk&&AksaraThemeState.wallpaperLuminance>=.3f)return null
        val risk=if(lightInk)AksaraThemeState.wallpaperLuminance else 1f-AksaraThemeState.wallpaperLuminance
        val strength=if(open)AksaraVisualPolicy.openShadowAlpha(risk) else AksaraVisualPolicy.shadowAlpha(risk,readable)
        if(strength==0f)return null
        return Shadow(color=(if(lightInk)Color.Black else Color.White).copy(alpha=strength),
            offset=Offset(0f,.75f*density),blurRadius=(if(open)4.2f else 2.5f)*density)
    }
    fun style(size: Float = 14f, line: Float = size * 1.6f, weight: Int = 400, color: Color = AksaraColors.text, optical:Boolean=true) = TextStyle(
        color = if(optical)liquidGlassOrdinaryTextInk(color) else color, fontFamily = body, fontSize = size.sp, lineHeight = line.sp, fontWeight = FontWeight(if(optical)AksaraVisualPolicy.opticalWeight(weight) else weight),
        letterSpacing=(if(optical)AksaraVisualPolicy.trackingSp(size) else 0f).sp,
        textMotion=if(optical)TextMotion.Static else TextMotion.Animated,shadow=if(optical)adaptiveShadow(color) else null,
        platformStyle = PlatformTextStyle(includeFontPadding = false),lineHeightStyle=LineHeightStyle(LineHeightStyle.Alignment.Center,LineHeightStyle.Trim.None))
}
/** Semantic ink is independent of decorative accent and resolves against the active theme. */
object AksaraSemanticColour {
    val primary get()=AksaraUnifiedGlass.primary
    val secondary get()=AksaraUnifiedGlass.secondary
    private val lightInk get()=AksaraUnifiedGlass.primary.luminance()>.5f
    val success get()=if(lightInk)Color(0xFF87D6AD) else Color(0xFF176B43)
    /** Filled marks, which have to hold over any wallpaper without a shadow. */
    val done get()=Color(0xFF22B573)
    val failure get()=Color(0xFFEF4444)
    /** Tags that carry white text: a rise and a fall, over any wallpaper and on every theme. */
    val rise get()=Color(0xFF15803D)
    val fall get()=Color(0xFFDC2626)
    val error get()=if(lightInk)Color(0xFFF1A5A1) else Color(0xFFA52D32)
    val warning get()=if(lightInk)Color(0xFFFFC5A8) else Color(0xFF9A461C)
    val information get()=if(lightInk)Color(0xFFB7D88D) else Color(0xFF456C28)
    private fun ink(light:Long,dark:Long)=if(lightInk)Color(light) else Color(dark)
    // Ordinary status labels convey evidence through text, not decorative color.
    // Resource pressure, operational failures and semantic actions retain their own ink.
    fun status(label:String):Color {
        val s=label.trim().lowercase(java.util.Locale.ROOT)
        return when {
            s in setOf("failed","error","offline","auth error","failed before stop","runtime / dependency failure","misconfigured","backend unreachable")->error
            s in setOf("resource restricted","rate limited","cooldown","timeout","degraded","partial","partial / unverified","interrupted","install interrupted","outcome unknown","installed · degraded")->warning
            else->secondary
        }
    }
    val disabled get()=secondary.copy(alpha=.65f)
}
/** Shared roles for new and migrated screens; explicit screen typography and literary locks are retained. */
internal enum class AksaraTypeRole(val size:Float,val line:Float,val weight:Int) {
    DIALOG_TITLE(19f,24.7f,600),
    SECTION_TITLE(13f,18f,600),
    BODY(14f,22.4f,400),
    METADATA(10.5f,16f,400),
    STATUS(10f,14f,500),
    METRIC(19f,25f,650)
}
@Composable internal fun AksaraRoleText(text:String,role:AksaraTypeRole,modifier:Modifier=Modifier,
    color:Color=AksaraSemanticColour.primary,tabularNums:Boolean=role==AksaraTypeRole.METRIC){
    AksaraText(text,modifier,size=role.size,line=role.line,weight=role.weight,color=color,tabularNums=tabularNums)
}
object AksaraSpacing { val shellSide = 7.dp; val shellBottom = 7.dp; val headerTop = 10.dp; val dialogPadding = 15.dp; val modalContentGap = 6.dp; val settingsClusterVertical = 5.dp; val pageGroupGap = 11.dp }
@Composable fun AksaraText(text: String, modifier: Modifier = Modifier, size: Float = 14f, line: Float = size * 1.6f,
    weight: Int = 400, color: Color = AksaraColors.text, tracking: Float = 0f, family:FontFamily=if(LocalFluidityEnabled.current) FluidityTypography.body else AksaraTypography.body,readable:Boolean=false,maxLines:Int=Int.MAX_VALUE,softWrap:Boolean=true,
    overflow:androidx.compose.ui.text.style.TextOverflow=androidx.compose.ui.text.style.TextOverflow.Clip, textAlign:androidx.compose.ui.text.style.TextAlign=androidx.compose.ui.text.style.TextAlign.Start, tabularNums:Boolean=false,
    /** The smallest size a label may take when its place is too narrow; it keeps its size without it. */
    least:Float?=null) {
    val style=aksaraResolvedTextStyle(size,line,weight,color,tracking,family,readable,textAlign,tabularNums)
    BasicText(text, modifier, style = style,maxLines=maxLines,softWrap=softWrap,overflow=overflow,
        autoSize=least?.let{androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize=it.sp,maxFontSize=style.fontSize,stepSize=.25f.sp)})
}

/** The same resolved typography is used by rendering and width measurement. */
@Composable internal fun aksaraResolvedTextStyle(size:Float,line:Float,weight:Int,color:Color,
    tracking:Float=0f,family:FontFamily=if(LocalFluidityEnabled.current) FluidityTypography.body else AksaraTypography.body,
    readable:Boolean=false,textAlign:androidx.compose.ui.text.style.TextAlign=androidx.compose.ui.text.style.TextAlign.Start,
    tabularNums:Boolean=false):TextStyle {
    val fluid=LocalFluidityEnabled.current
    val locked=LocalAksaraMotionLocked.current
    val selectedFamily=if(fluid && family==AksaraTypography.heading) {
        if(locked)FluidityTypography.literaryHeading else FluidityTypography.body
    } else family
    val ink=when {
        fluid && color==AksaraColors.text -> AksaraUnifiedGlass.primary
        fluid && !locked && color==AksaraColors.muted -> AksaraUnifiedGlass.secondary
        else -> color
    }
    val resolved=uiTextColor(ink)
    val optical=!locked&&selectedFamily!=FluidityTypography.mono
    val refinedSize=AksaraVisualPolicy.precisionSize(size,protected=!optical||LocalAksaraPrecisionProtected.current)
    val refinedLine=AksaraVisualPolicy.precisionLine(size,line,refinedSize)
    val contrastShadow=AksaraTypography.adaptiveShadow(resolved,androidx.compose.ui.platform.LocalDensity.current.density,
        wallpaper=optical&&AksaraThemeState.isDefault,readable=readable,open=LocalOpenText.current)
    // Dark can share the same ink for primary and secondary; do not infer a role from identical colors.
    val secondaryInk=ink!=AksaraUnifiedGlass.primary && ink!=AksaraColors.text &&
        ink in setOf(AksaraUnifiedGlass.secondary,AksaraUnifiedGlass.muted,AksaraColors.muted)
    val fontWeight=if(optical) AksaraVisualPolicy.secondaryOpticalWeight(weight,secondaryInk&&!LocalAksaraPrecisionProtected.current) else weight
    return AksaraTypography.style(refinedSize, refinedLine, weight, resolved,optical=optical).copy(fontWeight=FontWeight(fontWeight),letterSpacing = (if(optical&&tracking==0f)AksaraVisualPolicy.trackingSp(refinedSize) else tracking).sp,fontFamily=selectedFamily,shadow=contrastShadow,textAlign=textAlign,fontFeatureSettings=if(tabularNums) "tnum" else null)
}
/** Text that lies on the wallpaper itself, with no surface behind it: its own shadow has to do the whole work. */
internal val LocalOpenText = staticCompositionLocalOf { false }
/** Inside an integrated app the glass samples the wallpaper of that app's window, as everything there does. */
internal val LocalWindowGlass = staticCompositionLocalOf { false }
val LocalBackdrop = staticCompositionLocalOf<HazeState> { error("Backdrop source missing") }
/** An already-displayed focus scene, never a rendered glass or foreground.
 * Retain the original input identity so isolated/native scenes cannot inherit it. */
internal data class FocusedGlassBackdrop(val original:HazeState,val visible:HazeState)
internal val LocalFocusedGlassBackdrop = staticCompositionLocalOf<FocusedGlassBackdrop?> { null }
// Optional screen-local outline accent; the default preserves the shared theme palette.
val LocalGlassOutlineAccent = staticCompositionLocalOf<Color?> { null }
/** CSS gradient angles use physical viewport geometry, rather than corner-to-corner offsets. */
fun cssGradient(degrees:Float,colors:List<Color>):Brush=object:ShaderBrush(){
    override fun createShader(size:androidx.compose.ui.geometry.Size):Shader{
        val angle=Math.toRadians(degrees.toDouble())
        val dx=kotlin.math.sin(angle).toFloat();val dy=-kotlin.math.cos(angle).toFloat()
        val half=(kotlin.math.abs(size.width*dx)+kotlin.math.abs(size.height*dy))/2f
        val center=Offset(size.width/2f,size.height/2f)
        return LinearGradientShader(center-Offset(dx*half,dy*half),center+Offset(dx*half,dy*half),colors)
    }
}
// Preserve the original optical gradients in Default; Light and Dark use neutral glass.
val GlassGradient: Brush get() = when {
    AksaraThemeState.isDefault -> cssGradient(145f,listOf(Color(255,247,224,9),Color(125,167,205,5)))
    AksaraThemeState.isLight -> cssGradient(145f,listOf(AksaraThemeState.surface.copy(alpha=.93f),AksaraThemeState.secondarySurface.copy(alpha=.90f)))
    else -> cssGradient(145f,listOf(Color(0,0,0,238),Color(18,18,18,230)))
}
/** Optical material roles: content is not a second floating lens. */
enum class LiquidGlassRole { Auto, Floating, Content, Modal, Row, Bubble }
private val LocalGlassDepth = staticCompositionLocalOf { 0 }
/** The scene sampled by the nearest enclosing optical (Floating/Modal) glass, if any. */
private val LocalOpticalBackdrop = staticCompositionLocalOf<HazeState?> { null }

/** V3 replaces the nested frosted surface across the shared UI, including literary routes.
 * The Haze source remains the real scene, never a previous lens's tint. */
@Composable fun AksaraGlassSurface(modifier: Modifier = Modifier, radius: Dp = 13.dp, blur: Dp = 2.dp,
    brush: Brush = GlassGradient, border: Color = AksaraColors.border, shape: Shape = RoundedCornerShape(radius), saturation:Float=1.1f,
    role: LiquidGlassRole = LiquidGlassRole.Auto, bubbleTint: Color? = null, refractionScale:Float=1f, surfaceTint:Color?=null, modalTintScale:Float=1f,
    physics:Boolean=true, readable:Boolean=false, fallbackRimStrength:Float=1f, reflectionScale:Float=1f, bevelLimitDp:Float=18f, dashboardControlSurface:Boolean=false, content: @Composable BoxScope.() -> Unit) {
    val depth = LocalGlassDepth.current
    val rawBackdrop = LocalBackdrop.current
    val haze = LocalFocusedGlassBackdrop.current?.takeIf { it.original === rawBackdrop }?.visible ?: rawBackdrop
    val nestedScene = LocalOpticalBackdrop.current === haze
    val requested = if(role == LiquidGlassRole.Auto) {
        if(depth == 0) LiquidGlassRole.Floating else LiquidGlassRole.Row
    } else role
    // Nested controls read the original source, never their parent's composited pixels.
    // Resolve them as rows to avoid adding another press observer or modal focus owner.
    val nestedOptical = (requested == LiquidGlassRole.Floating || requested == LiquidGlassRole.Modal || requested == LiquidGlassRole.Bubble) &&
        nestedScene
    val material = if(nestedOptical) LiquidGlassRole.Row else requested
    // Only Floating has an IME-dependent visible blur/elevation branch. Bubble
    // and Modal resolve fixed blur before that branch.
    // Avoid subscribing every message bubble to keyboard visibility changes.
    val ime = material == LiquidGlassRole.Floating && LocalFluidityIme.current
    val optical = material == LiquidGlassRole.Floating || material == LiquidGlassRole.Modal
    // Visible message bubbles use the same material, without per-bubble tilt or gesture observers.
    val detail = (material == LiquidGlassRole.Row || material == LiquidGlassRole.Content) &&
        surfaceTint == null && AksaraThemeState.isDefault && android.os.Build.VERSION.SDK_INT >= 33 &&
        (LocalWorkspaceOpticsReady.current || LocalWindowGlass.current)
    val samplesBackdrop = optical || material == LiquidGlassRole.Bubble || detail
    // IME and optional resource budgets must not switch the shared optical material.
    val windowGlass = samplesBackdrop && LocalWindowGlass.current
    val wantsShader = samplesBackdrop && !windowGlass && AksaraThemeState.isDefault && LocalWorkspaceOpticsReady.current && android.os.Build.VERSION.SDK_INT >= 33
    // Cache one renderer per visible surface across layout and focus changes.
    val lensCache = if(samplesBackdrop && !windowGlass && android.os.Build.VERSION.SDK_INT >= 33)
        remember { lazy { LiquidGlassMaterial.Renderer.create() } } else null
    val lens = if(wantsShader) lensCache?.value else null
    val useShader = lens != null
    val interactive = optical && physics
    val radiusPx = with(androidx.compose.ui.platform.LocalDensity.current) { radius.toPx() }
    // Touch-responsive glass: observed on the Initial pass and never consumed, so every gesture keeps its meaning.
    // The press value springs in and out and is read only in the layer block (no recomposition per frame).
    val touchPress = if(useShader && interactive) remember { androidx.compose.animation.core.Animatable(0f) } else null
    val touchPoint = remember { FloatArray(2) }
    val touchInput = if(touchPress != null && aksaraMotionAllowed()) Modifier.pointerInput(Unit) {
        kotlinx.coroutines.coroutineScope {
            val springs = this
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                touchPoint[0] = down.position.x; touchPoint[1] = down.position.y
                springs.launch { touchPress.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = .72f, stiffness = 520f)) }
                waitForUpOrCancellation(PointerEventPass.Initial)
                springs.launch { touchPress.animateTo(0f, androidx.compose.animation.core.spring(dampingRatio = .42f, stiffness = 260f)) }
            }
        }
    } else Modifier
    // Existing fallback blur values are unchanged; the optical path samples the unfiltered scene.
    val effectiveBlur = when {
        // Fixed role priority: Bubble is always 3.dp, including IME and shader states.
        material == LiquidGlassRole.Bubble -> AksaraGlassTokens.bubbleBlur
        material == LiquidGlassRole.Modal && !AksaraThemeState.isDefault -> AksaraGlassTokens.modalBlur
        readable && optical && AksaraThemeState.isDefault -> AksaraGlassTokens.readableOpticalBlur
        optical && AksaraThemeState.isDefault -> AksaraGlassTokens.wallpaperOpticalBlur
        ime -> 2.dp
        optical -> 6.dp
        else -> 1.dp
    }
    val effectStyle = remember(effectiveBlur) { aksaraBackdropBlur(effectiveBlur) }
    val parentSurface=LocalAksaraSurfaceColor.current ?: AksaraThemeState.background
    val clearDetail = detail && (useShader || windowGlass)
    val tone = if(dashboardControlSurface) AksaraGlassTokens.dashboardControlTone else if(clearDetail) Color.Transparent else (if(material==LiquidGlassRole.Modal)null else surfaceTint) ?: when(material) {
        LiquidGlassRole.Content -> if(AksaraThemeState.isDefault)Color(0x14FFFFFF) else AksaraThemeState.surface
        LiquidGlassRole.Modal -> if(AksaraThemeState.isDefault)AksaraGlassTokens.wallpaperOpticalTint else AksaraThemeState.surface.copy(alpha=AksaraGlassTokens.modalFlatOpacity)
        LiquidGlassRole.Floating -> AksaraGlassTokens.floatingSurfaceTone
        LiquidGlassRole.Row -> if(AksaraThemeState.isDefault)Color(0x0DFFFFFF) else AksaraThemeState.secondarySurface
        LiquidGlassRole.Bubble -> bubbleTint ?: AksaraUnifiedGlass.chatBubble
        else -> Color.Transparent
    }
    val accent = LocalGlassOutlineAccent.current
    // Default-theme modal shells stay borderless like Floating attachment surfaces.
    // Explicit composition-local accents remain available for intentionally outlined controls.
    val selected = if(material == LiquidGlassRole.Content && border == Color.Transparent) null
        else if(optical && accent == null) null
        else accent ?: border.takeIf { it.alpha >= .8f }
    // Default Liquid Glass stays borderless at the optical rim; a white hairline
    // reads as a hard outline and breaks the continuous frosted-glass material.
    // Explicit local accents remain available across all themes.
    val edge = if(selected != null) Modifier.border(.75.dp, selected.copy(alpha=.62f),shape)
        else if(material == LiquidGlassRole.Bubble && bubbleTint != null) Modifier
        else Modifier
    // No elevation shadow: Android casts it under the whole outline, so through translucent glass it shows as
    // smoke inside the surface and as dark corners at the rim. The glass is defined by refraction and light.
    Box(modifier.clip(shape).then(edge).then(touchInput)) {
        if(windowGlass)Box(Modifier.matchParentSize().aksaraGlass(radius,tone))
        else if(samplesBackdrop) {
            if(lens != null) {
                Box(Modifier.matchParentSize().liquidGlassBackdrop(haze,lens,radiusPx,focusedScene=haze !== rawBackdrop,bevelLimitDp=bevelLimitDp) {
                    LiquidGlassMaterial.Motion(
                        lightX=0f,
                        lightY=1f,
                        touchX=touchPoint[0],touchY=touchPoint[1],press=touchPress?.value?:0f,
                        strength=refractionScale,dispersion=interactive,reflectionScale=reflectionScale,nested=nestedScene)
                })
            } else {
                // API < 33, inactive workspace or unavailable runtime shader:
                // retain the existing honest fallback material and flat themes.
                if(!detail) Box(Modifier.matchParentSize().hazeBlur(HazeInput.Sources(haze),effectStyle,HazePerformanceMode.Quality))
            }
        }
        // Always draw the shared material even when backdrop sampling is unavailable.
        val animatedTone=if(material==LiquidGlassRole.Modal&&AksaraThemeState.isDefault&&modalTintScale!=1f)tone.copy(alpha=tone.alpha*modalTintScale.coerceIn(0f,1f)) else tone
        // A real lens draws its own edge. Keep a soft rim on fallback rows.
        val rim=AksaraThemeState.isDefault&&!optical&&!useShader&&!windowGlass&&!(material==LiquidGlassRole.Content&&animatedTone.alpha==0f)
        if(!windowGlass)Box(Modifier.matchParentSize().background(animatedTone).then(if(rim)Modifier.aksaraGlassRim(shape,fallbackRimStrength) else Modifier))
        val textSurface=if(AksaraThemeState.isLight)animatedTone.compositeOver(parentSurface) else null
        // Material Text in isolated and registered UI surfaces shares the optical body default.
        // Keep intentional type weights, literary typography and dark camera/media ink intact.
        val inheritedStyle=androidx.compose.material3.LocalTextStyle.current
        val protected=LocalAksaraMotionLocked.current
        val inheritedWeight=inheritedStyle.fontWeight?.weight
        val opticalStyle=if(!protected&&(inheritedWeight==null||inheritedWeight==400)) inheritedStyle.copy(fontWeight=FontWeight(AksaraVisualPolicy.opticalWeight(400))) else inheritedStyle
        val inheritedInk=androidx.compose.material3.LocalContentColor.current
        val contentInk=if(protected||!LocalAksaraColorCustomization.current)inheritedInk else uiTextColor(if(inheritedInk==Color.Unspecified)AksaraUnifiedGlass.primary else inheritedInk)
        CompositionLocalProvider(LocalGlassDepth provides depth+1,LocalOpenText provides false,LocalOpticalBackdrop provides (if(samplesBackdrop) haze else LocalOpticalBackdrop.current),LocalAksaraSurfaceColor provides textSurface,
            androidx.compose.material3.LocalTextStyle provides opticalStyle,androidx.compose.material3.LocalContentColor provides contentInk) { content() }
    }
}
/** Soft light that exists only inside the rim: wide and faint, strongest above and below, never a drawn line. */
internal fun Modifier.aksaraGlassRim(shape:Shape,strength:Float=1f):Modifier=drawWithCache {
    val outline=shape.createOutline(size,layoutDirection,this)
    fun light(alpha:Float)=Brush.verticalGradient(0f to Color.White.copy(alpha=alpha*strength),.45f to Color.White.copy(alpha=alpha*.35f*strength),1f to Color.White.copy(alpha=alpha*.8f*strength))
    val rings=listOf(9f to .035f,6f to .05f,3.5f to .07f).map{(width,alpha)->Stroke(width.dp.toPx()) to light(alpha)}
    onDrawWithContent {
        drawContent()
        rings.forEach{(stroke,brush)->drawOutline(outline,brush,style=stroke)}
    }
}

/** Moving decoration stays below labels and uses the same source as its stationary track. */
@Composable internal fun AksaraSelectionLens(modifier:Modifier,radius:Dp,flat:Color,strength:Float=1f) {
    val shape=RoundedCornerShape(radius)
    if(!AksaraThemeState.isDefault) {
        Box(modifier.clip(shape).background(flat))
        return
    }
    // A working lens owns its highlights. The fallback gets one selection cue only.
    AksaraGlassSurface(modifier,radius=radius,role=LiquidGlassRole.Row,border=Color.Transparent,
        physics=false,fallbackRimStrength=1.8f*strength,reflectionScale=1.35f*strength) {}
}

/** Soft selection cue on low-detail wallpaper without whitening the centre. */
@Composable internal fun Modifier.aksaraGlassLift(shape:Shape,strength:Float=1f):Modifier =
    if(AksaraThemeState.isDefault)clip(shape).aksaraGlassRim(shape,1.8f*strength)
    else clip(shape).background(AksaraUnifiedGlass.primary.copy(alpha=.14f*strength))

/**
 * A page of separate pieces of glass straight over the scene. Every group on it is a lens of its own, because no larger
 * glass lies around it.
 */
@Composable internal fun AksaraOpenGlass(content:@Composable ()->Unit) =
    CompositionLocalProvider(LocalGlassDepth provides 0,LocalOpticalBackdrop provides null,LocalOpenText provides true,LocalAksaraSurfaceColor provides null,content=content)

@Composable fun AksaraButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: String? = null,
    size: Float = 12f, height: Dp = 44.dp, radius: Dp = 13.dp, enabled: Boolean = true, contentColor: Color = AksaraColors.text, iconSize:Dp?=null, navigationInk:Boolean=false, dashboardControlSurface:Boolean=false, fit:Boolean=false) {
    val touch=if(icon=="new-message")rememberTouchMotion(enabled) else null
    val engine=icon=="code"||icon=="terminal"
    val controlRadius=if((icon!=null && label.isEmpty()) || label in setOf("×","‹")) 999.dp else maxOf(radius,17.dp)
    val controlShape=RoundedCornerShape(controlRadius)
    val material=remember(icon,AksaraThemeState.theme) {
        val base=if(AksaraThemeState.isLight)AksaraThemeState.surface else Color.Black
        val raised=if(AksaraThemeState.isLight)AksaraThemeState.secondarySurface else Color(0xFF111111)
        if(engine)cssGradient(180f,listOf(base.copy(alpha=.96f),raised.copy(alpha=.92f))) else GlassGradient
    }
    val edge=AksaraColors.border
    val neutralEdge=if(LocalAksaraMotionLocked.current)edge else uiAccent().copy(alpha=edge.alpha)
    AksaraGlassSurface(modifier.graphicsLayer { alpha=if(enabled)1f else .6f }.height(height).then(touch?.observer ?: Modifier).clip(controlShape).aksaraBouncyClick(enabled = enabled, onClick = onClick), controlRadius,blur=if(engine)8.dp else if(radius >= 100.dp) AksaraGlassTokens.capsuleBlur else 2.dp,brush=material,border=neutralEdge,shape=controlShape,saturation=if(engine)1.12f else if(icon=="brain"||icon=="sun"||icon=="moon"||icon=="send")1f else 1.1f,dashboardControlSurface=dashboardControlSurface) {
        Row(Modifier.align(Alignment.Center).then(touch?.magnet ?: Modifier).padding(horizontal = if(size<10f)6.dp else 10.dp), horizontalArrangement = Arrangement.spacedBy(if(size<10f)4.dp else 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) AksaraIcon(icon, Modifier.size(iconSize?:if(icon=="code")15.dp else if(icon=="terminal")17.dp else if(icon=="brain")23.dp else if(icon=="send")19.dp else if(icon=="voice"&&size<10)12.dp else if(size<10)15.dp else 18.dp), contentColor,navigationInk=navigationInk)
            if (label.isNotEmpty()) AksaraText(label, size = size, line = size*1.4f, weight = 500, color = contentColor, maxLines = if(fit)1 else Int.MAX_VALUE, least = if(fit)10f else null)
        }
    }
}
internal fun isKnownAksaraIcon(name: String): Boolean =
    AksaraVectorIcons.hasGlyph(AksaraVectorIcons.assetId(name)) || HumanisticArtwork.usesAuthoredColor(name)
internal fun hasUniqueAksaraIconArtwork(name:String):Boolean =
    if(HumanisticArtwork.usesAuthoredColor(name)) HumanisticArtwork.uniqueIcon(name)
    else AksaraVectorIcons.uniqueGlyph(AksaraVectorIcons.assetId(name))

/** The existing icon size belongs to the caller. Only the renderer changes. */
@Composable fun AksaraIcon(name: String, modifier: Modifier = Modifier.size(20.dp), color: Color = AksaraColors.foregroundInk, directAsset:Boolean=false, navigationInk:Boolean=false) {
    val assetId=AksaraVectorIcons.assetId(name,directAsset)
    val authoredColor=AksaraVectorIcons.preserveIdentity(name,directAsset,navigationInk)
    val customize=(LocalFluidityEnabled.current || LocalAksaraAppearance.current!=null) && !LocalAksaraMotionLocked.current && LocalAksaraColorCustomization.current
    val neutralIcon=color in setOf(AksaraUnifiedGlass.primary,AksaraUnifiedGlass.secondary,AksaraUnifiedGlass.muted,AksaraColors.text,AksaraColors.muted,AksaraColors.foregroundInk,AksaraUnifiedGlass.highlightInk,AksaraThemeState.foreground)
    if(authoredColor) {
        val drawable=HumanisticArtwork.asset(assetId)
        if(drawable!=null) {
            Image(painterResource(drawable),contentDescription=null,modifier=modifier,contentScale=ContentScale.Fit)
            return
        }
    }
    val targetInk=when {
        customize && (color==AksaraColors.foregroundInk || color==AksaraUnifiedGlass.highlightInk)->uiIconAccent()
        customize && neutralIcon->uiCustomIcon(color)
        else->color
    }
    val ink=targetInk
    val drawable=AksaraVectorIcons.drawables[assetId]
    if(drawable!=null) {
        Image(painterResource(drawable),contentDescription=null,modifier=modifier,contentScale=ContentScale.Fit,colorFilter=ColorFilter.tint(ink))
        return
    }
    val paths=remember(assetId) {
        if(!AksaraVectorIcons.hasGlyph(assetId)) android.util.Log.w("AksaraIcon","Unregistered vector icon: "+assetId)
        AksaraVectorIcons.pathData(assetId).map { PathParser().parsePathString(it).toPath() }
    }
    Canvas(modifier) {
        val unit=minOf(size.width,size.height)/24f
        translate((size.width-24f*unit)/2f,(size.height-24f*unit)/2f) {
            scale(unit,unit,pivot=Offset.Zero) {
                paths.forEach { drawPath(it,ink,style=Stroke(1.5f,cap=StrokeCap.Round,join=StrokeJoin.Round)) }
                if(assetId=="network") listOf(Offset(5f,5.5f),Offset(19f,5f),Offset(19.3f,19f),Offset(4.8f,18.5f)).forEach { drawCircle(ink,1.55f,it) }
            }
        }
    }
}

/** Light/Dark retain the pre-V2 scene optics; wallpaper mode keeps wallpaper-only focus. */
@Composable internal fun aksaraFlatTheme():Boolean {
    val theme=LocalAksaraAppearance.current?.state?.theme
    return theme=="light" || theme=="dark"
}

/** Suppress only foreground drawing, keeping composition, layout, popup anchors and state alive. */
fun Modifier.aksaraModalForeground(hidden:Boolean):Modifier =
    this.then(Modifier.drawWithContent { if(!hidden) drawContent() })

/** Blur only: Aksara draws its own tint, so none is added when blur is unavailable either. */
internal fun aksaraBackdropBlur(radius:Dp):HazeBlurStyle = HazeBlurStyle {
    blurRadius(radius)
    noiseFactor(0f)
    backgroundColor(Color.Transparent)
    colorEffects(emptyList())
    fallbackColorEffect(null)
}

/** A sibling of the wallpaper source and modal, never part of either optical layer. */
@Composable internal fun AksaraModalFocusLayer(scene:HazeState,progress:Float,modifier:Modifier=Modifier):FocusedGlassBackdrop? =
    AksaraModalFocusLayer(scene,{progress},modifier)

/** Captures only the already visible wallpaper focus, never glass or content.
 * The original source stays separate for functional focus/further overlays. */
@Composable internal fun AksaraModalFocusLayer(scene:HazeState,motion:()->Float,modifier:Modifier=Modifier,takesTouch:Boolean=true):FocusedGlassBackdrop? {
    val progress=motion()
    if(progress<=.001f)return null
    val strength=progress.coerceIn(0f,1f)
    val focusRadius=if(AksaraThemeState.isDefault) AksaraGlassTokens.clearWallpaperFocusBlur
        else AksaraGlassTokens.modalWallpaperFocusBlur
    val style=remember(strength,focusRadius){aksaraBackdropBlur(focusRadius*strength)}
    val cover=FluidMotion.cover(strength)
    val shield=if(takesTouch)Modifier.pointerInput(Unit){awaitPointerEventScope{while(true){awaitPointerEvent(PointerEventPass.Initial).changes.forEach{it.consume()}}}} else Modifier
    // Flat themes and unsupported devices retain their exact former path.
    if(!AksaraThemeState.isDefault || android.os.Build.VERSION.SDK_INT<33) {
        Box(modifier.graphicsLayer{alpha=cover}.then(Modifier.hazeBlur(HazeInput.Sources(scene),style,HazePerformanceMode.Quality)).then(shield))
        return null
    }
    val visible=remember(scene){HazeState()}
    // During opening, capture the actual raw-plus-focus composite, not a
    // partially transparent focus copy that a lens would blend a second time.
    // At rest the existing opaque focus pass is the only child and only blur.
    Box(modifier.hazeSource(visible).then(shield)) {
        if(cover<.999f) Box(Modifier.matchParentSize().liquidGlassSource(scene))
        Box(Modifier.matchParentSize().graphicsLayer{alpha=cover}.then(
            Modifier.hazeBlur(HazeInput.Sources(scene),style,HazePerformanceMode.Quality)))
    }
    return remember(scene,visible){FocusedGlassBackdrop(scene,visible)}
}
