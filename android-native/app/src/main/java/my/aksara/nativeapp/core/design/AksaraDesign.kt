package my.aksara.nativeapp.core.design

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.graphics.*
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
    val capsuleHeight = 40.dp
    val capsuleBlur = 16.dp
    /** Shared backdrop blur for Main Chat, OpenCode and Hermes message bubbles. */
    val bubbleBlur = 3.dp
    // One modal material for sheets, settings, approvals and registered dialogs.
    val modalBlur = 8.dp
    val modalWallpaperFocusBlur = 20.dp
    // Restore pre-175 wallpaper material; flat Light/Dark keep their current tokens.
    // Preserve the approved shader material even on the lightweight Haze path.
    val wallpaperOpticalTint get() = AksaraThemeState.saraPalette?.let{Color(it.optical)} ?: Color(0x350A1722)
    val wallpaperOpticalBlur = 1.dp
    const val modalFlatOpacity = .97f
    val capsuleRadius = 999.dp
    val controlHeight = 42.dp
    val controlRadius = 17.dp
    val panelRadius = 20.dp
}
object AksaraColors {
    val text get()=AksaraThemeState.saraPalette?.let{Color(it.foreground)} ?: if(AksaraThemeState.isDefault)Color(0xFFFFF4E4) else AksaraThemeState.foreground
    // Neutral foreground for controls; keep the original theme-resolved value.
    val foregroundInk get()=AksaraThemeState.foreground
    val muted get()=AksaraThemeState.saraPalette?.let{Color(it.muted)} ?: if(AksaraThemeState.isDefault)Color(0xFFB9C1CD) else if(AksaraThemeState.isLight)AksaraThemeState.muted else AksaraThemeState.secondary
    val border get()=if(AksaraThemeState.isDefault)Color(190,201,214,55) else AksaraThemeState.edge.copy(alpha=.42f)
}
/** Default restores the original Liquid Glass palette; Light and Dark are monochrome alternatives. */
object AksaraUnifiedGlass {
    val primary get()=AksaraThemeState.saraPalette?.let{Color(it.foreground)} ?: if(AksaraThemeState.isDefault)Color(0xFFF4F7FB) else AksaraThemeState.foreground
    val secondary get()=AksaraThemeState.saraPalette?.let{Color(it.secondary)} ?: if(AksaraThemeState.isDefault)Color(0xFFD6DEE8) else AksaraThemeState.secondary
    val muted get()=AksaraThemeState.saraPalette?.let{Color(it.muted)} ?: if(AksaraThemeState.isDefault)Color(0xFFAEB9C7) else AksaraThemeState.muted
    val highlightInk get()=AksaraThemeState.saraPalette?.let{Color(it.foreground)} ?: if(AksaraThemeState.isDefault)Color.White else AksaraThemeState.foreground
    val ready get()=if(AksaraThemeState.isLight)Color(0xFF176B43) else Color(0xFF9ED8B5)
    val edge get()=AksaraThemeState.saraPalette?.let{AksaraThemeState.edge} ?: if(AksaraThemeState.isDefault)Color.White.copy(alpha=.17f) else AksaraThemeState.edge
    val chatBubble get()=AksaraThemeState.saraPalette?.let{Color(it.bubble)} ?: when {AksaraThemeState.isDefault->Color(0x66262626);AksaraThemeState.isLight->AksaraThemeState.secondarySurface;else->Color(0x66111111)}
    val assistantBubble get()=AksaraThemeState.saraPalette?.let{Color(it.surface)} ?: chatBubble
    val userBubble get()=chatBubble
}
@OptIn(ExperimentalTextApi::class)
object AksaraTypography {
    // Explicit supported axes avoid relying on platform synthesis or an absent 'ital' axis.
    private fun variable(id:Int,weight:Int)=Font(id,weight=FontWeight(weight),variationSettings=if(id==R.font.dm_sans)FontVariation.Settings(FontVariation.weight(weight),FontVariation.opticalSizing(14.sp)) else FontVariation.Settings(FontVariation.weight(weight)))
    val body = FontFamily(listOf(400,450,500,550,600,650,700).map{variable(R.font.dm_sans,it)})
    val heading = FontFamily(listOf(400,450,500,550,600,650,700).map{variable(R.font.space_grotesk,it)})
    /** Theme- and sampled wallpaper-aware shadow; monochrome surfaces already have stable contrast. */
    internal fun adaptiveShadow(ink:Color,density:Float=AksaraThemeState.textDensity,wallpaper:Boolean=AksaraThemeState.isDefault,readable:Boolean=false):Shadow? {
        if(!wallpaper)return null
        if(ink==Color.Unspecified||ink.alpha<=.01f)return null
        val lightInk=ink.luminance()>=.32f
        val risk=if(lightInk)AksaraThemeState.wallpaperLuminance else 1f-AksaraThemeState.wallpaperLuminance
        val strength=AksaraVisualPolicy.shadowAlpha(risk,readable)
        if(strength==0f)return null
        return Shadow(color=(if(lightInk)Color.Black else Color.White).copy(alpha=strength),
            offset=Offset(0f,.5f*density),blurRadius=density)
    }
    fun style(size: Float = 14f, line: Float = size * 1.6f, weight: Int = 400, color: Color = AksaraColors.text, optical:Boolean=true) = TextStyle(
        color = color, fontFamily = body, fontSize = size.sp, lineHeight = line.sp, fontWeight = FontWeight(if(optical)AksaraVisualPolicy.opticalWeight(weight) else weight),
        letterSpacing=(if(optical)AksaraVisualPolicy.trackingSp(size) else 0f).sp,
        textMotion=if(optical)TextMotion.Static else TextMotion.Animated,shadow=if(optical)adaptiveShadow(color) else null,
        platformStyle = PlatformTextStyle(includeFontPadding = false),lineHeightStyle=LineHeightStyle(LineHeightStyle.Alignment.Center,LineHeightStyle.Trim.None))
}
/** Semantic ink is independent of decorative accent and resolves against the active theme. */
object AksaraSemanticColour {
    val primary get()=AksaraUnifiedGlass.primary
    val secondary get()=AksaraUnifiedGlass.secondary
    val tertiary get()=AksaraUnifiedGlass.muted
    private val lightInk get()=AksaraUnifiedGlass.primary.luminance()>.5f
    val success get()=if(lightInk)Color(0xFF87D6AD) else Color(0xFF176B43)
    val error get()=if(lightInk)Color(0xFFF1A5A1) else Color(0xFFA52D32)
    val warning get()=if(lightInk)Color(0xFFFFC5A8) else Color(0xFF9A461C)
    val information get()=if(lightInk)Color(0xFFB7D88D) else Color(0xFF456C28)
    private fun ink(light:Long,dark:Long)=if(lightInk)Color(light) else Color(dark)
    // Keep evidence, availability, progress and selection distinct. Raw IDs stay English.
    fun status(label:String):Color {
        val s=label.trim().lowercase(java.util.Locale.ROOT)
        return when {
            s in setOf("active","online","connected") || s.endsWith(" online")->success
            s in setOf("verified","completed","completed before stop","saved","transcribed offline","transcribed by groq")->ink(0xFF72D6CB,0xFF176B63)
            s in setOf("ready","standby") || s.endsWith(" ready")->information
            s=="installed" || s.startsWith("installed ·")->ink(0xFFA8DCC5,0xFF356E55)
            s=="default"->ink(0xFFE0E0E0,0xFF505050)
            s in setOf("not installed","setup required","setup","resource restricted","agent busy","rate limited","cooldown","timeout","waiting for network")->warning
            s in setOf("partial","partial / unverified","degraded")->ink(0xFFF1B899,0xFF86432D)
            s=="evaluating"->ink(0xFFE8A9E9,0xFF85327D)
            s=="outcome unknown"->ink(0xFFD5B6CE,0xFF6D3B60)
            s in setOf("interrupted","install interrupted")->ink(0xFFE7B4A5,0xFF8B4737)
            s=="downloading" || s.startsWith("downloading ·")->ink(0xFFF1A9BB,0xFF953950)
            s=="quick thinking"->ink(0xFFF4C5D1,0xFF90475A)
            s=="autonomous"->ink(0xFF80CFC0,0xFF155D55)
            s in setOf("verifying","running","installing","checking","checking…","cancelling","removing","transcribing","transcribing offline","transcribing with groq")||s.startsWith("transcribing offline ·")->ink(0xFFD8BDEB,0xFF684181)
            s=="deep reasoning"->ink(0xFFD6B2DB,0xFF7C4282)
            s in setOf("failed","error","offline","auth error","failed before stop","runtime / dependency failure","misconfigured","backend unreachable")->error
            s in setOf("private","terhad","privasi")->ink(0xFFE9C1DC,0xFF754366)
            s in setOf("configured","available / not enabled")->ink(0xFFCDD6A5,0xFF596329)
            s in setOf("unsupported","unavailable","unverified","unknown","not checked","status unavailable","not run","skipped","pending","incoming","cancelled","inactive","off")->ink(0xFFB7B7B7,0xFF666666)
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
object AksaraSpacing { val shellSide = 7.dp; val shellBottom = 7.dp; val headerTop = 10.dp; val dialogPadding = 15.dp; val modalContentGap = 6.dp; val settingsClusterVertical = 4.dp }
@Composable fun AksaraText(text: String, modifier: Modifier = Modifier, size: Float = 14f, line: Float = size * 1.6f,
    weight: Int = 400, color: Color = AksaraColors.text, tracking: Float = 0f, family:FontFamily=if(LocalFluidityEnabled.current) FluidityTypography.body else AksaraTypography.body,readable:Boolean=false,maxLines:Int=Int.MAX_VALUE,softWrap:Boolean=true,
    overflow:androidx.compose.ui.text.style.TextOverflow=androidx.compose.ui.text.style.TextOverflow.Clip, textAlign:androidx.compose.ui.text.style.TextAlign=androidx.compose.ui.text.style.TextAlign.Start, tabularNums:Boolean=false) {
    BasicText(text, modifier, style = aksaraResolvedTextStyle(size,line,weight,color,tracking,family,readable,textAlign,tabularNums),maxLines=maxLines,softWrap=softWrap,overflow=overflow)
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
        wallpaper=optical&&AksaraThemeState.isDefault,readable=readable)
    // Dark can share the same ink for primary and secondary; do not infer a role from identical colors.
    val secondaryInk=ink!=AksaraUnifiedGlass.primary && ink!=AksaraColors.text &&
        ink in setOf(AksaraUnifiedGlass.secondary,AksaraUnifiedGlass.muted,AksaraColors.muted)
    val fontWeight=if(optical) AksaraVisualPolicy.secondaryOpticalWeight(weight,secondaryInk&&!LocalAksaraPrecisionProtected.current) else weight
    return AksaraTypography.style(refinedSize, refinedLine, weight, resolved,optical=optical).copy(fontWeight=FontWeight(fontWeight),letterSpacing = (if(optical&&tracking==0f)AksaraVisualPolicy.trackingSp(refinedSize) else tracking).sp,fontFamily=selectedFamily,shadow=contrastShadow,textAlign=textAlign,fontFeatureSettings=if(tabularNums) "tnum" else null)
}
val LocalBackdrop = staticCompositionLocalOf<HazeState> { error("Backdrop source missing") }
// Optional screen-local outline accent; the default preserves the shared theme palette.
val LocalGlassOutlineAccent = staticCompositionLocalOf<Color?> { null }
// Paint between the nearest backdrop root and a descendant filter, e.g. the status bar tint.
val LocalBackdropPaints=staticCompositionLocalOf<List<HazeState>>{emptyList()}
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
val DialogGradient: Brush get() = when {
    AksaraThemeState.isDefault -> cssGradient(150f,listOf(Color(23,31,45,92),Color(9,14,24,110)))
    AksaraThemeState.isLight -> cssGradient(150f,listOf(AksaraThemeState.surface.copy(alpha=.97f),AksaraThemeState.background.copy(alpha=.96f)))
    else -> cssGradient(150f,listOf(Color(0,0,0,248),Color(16,16,16,244)))
}
/** Optical material roles: content is not a second floating lens. */
enum class LiquidGlassRole { Auto, Floating, Content, Modal, Row, Bubble }
private val LocalGlassDepth = staticCompositionLocalOf { 0 }

/** V3 replaces the nested frosted surface across the shared UI, including literary routes.
 * The Haze source remains the real scene, never a previous lens's tint. */
@Composable fun AksaraGlassSurface(modifier: Modifier = Modifier, radius: Dp = 13.dp, blur: Dp = 2.dp,
    brush: Brush = GlassGradient, border: Color = AksaraColors.border, shape: Shape = RoundedCornerShape(radius), saturation:Float=1.1f,
    role: LiquidGlassRole = LiquidGlassRole.Auto, bubbleTint: Color? = null, refractionScale:Float=1f, surfaceTint:Color?=null, content: @Composable BoxScope.() -> Unit) {
    val depth = LocalGlassDepth.current
    val material = if(role == LiquidGlassRole.Auto) {
        if(depth == 0) LiquidGlassRole.Floating else LiquidGlassRole.Row
    } else role
    val ime = LocalFluidityIme.current
    val optical = material == LiquidGlassRole.Floating || material == LiquidGlassRole.Modal
    // Bubbles sample the live backdrop too, but stay on the lightweight Haze path.
    val samplesBackdrop = optical || material == LiquidGlassRole.Bubble
    val useShader = optical && AksaraThemeState.isDefault && !ime && LocalWorkspaceOpticsReady.current && android.os.Build.VERSION.SDK_INT >= 33
    val haze = LocalBackdrop.current
    // Do not recreate a compiled shader after each IME or workspace budget transition.
    val lens = remember { if(android.os.Build.VERSION.SDK_INT >= 33) lazy { FluidityLens() } else null }
    val radiusPx = with(androidx.compose.ui.platform.LocalDensity.current) { radius.toPx() }
    // Keep a small amount of spatial detail for refraction; never feed a 28dp blur to a lens.
    val effectiveBlur = when {
        // Fixed role priority: Bubble is always 3.dp, including IME and shader states.
        material == LiquidGlassRole.Bubble -> AksaraGlassTokens.bubbleBlur
        material == LiquidGlassRole.Modal && !AksaraThemeState.isDefault -> AksaraGlassTokens.modalBlur
        optical && AksaraThemeState.isDefault -> AksaraGlassTokens.wallpaperOpticalBlur
        ime -> 2.dp
        optical -> 6.dp
        else -> 1.dp
    }
    val effectStyle = remember(effectiveBlur) { HazeStyle(tints=emptyList(),backgroundColor=Color.Transparent,blurRadius=effectiveBlur,noiseFactor=0f) }
    val parentSurface=LocalAksaraSurfaceColor.current ?: AksaraThemeState.background
    val tone = (if(material==LiquidGlassRole.Modal)null else surfaceTint) ?: when(material) {
        LiquidGlassRole.Content -> AksaraThemeState.saraPalette?.let{Color(it.content)} ?: if(AksaraThemeState.isDefault)Color(0x63081521) else AksaraThemeState.surface
        LiquidGlassRole.Modal -> if(AksaraThemeState.isDefault)AksaraGlassTokens.wallpaperOpticalTint else AksaraThemeState.surface.copy(alpha=AksaraGlassTokens.modalFlatOpacity)
        LiquidGlassRole.Floating -> if(AksaraThemeState.isDefault)AksaraGlassTokens.wallpaperOpticalTint else AksaraThemeState.surface.copy(alpha=.94f)
        LiquidGlassRole.Row -> AksaraThemeState.saraPalette?.let{Color(it.row)} ?: if(AksaraThemeState.isDefault)Color(0x0DFFFFFF) else AksaraThemeState.secondarySurface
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
    val elevation = if(material==LiquidGlassRole.Floating && depth==0 && !ime && AksaraThemeState.isDefault) 5.dp else 0.dp
    Box(modifier.then(if(elevation>0.dp) Modifier.shadow(elevation,shape,clip=false) else Modifier).clip(shape).then(edge)) {
        if(samplesBackdrop) {
            // Bubble uses an explicit 3.dp Haze filter; only Floating/Modal can add refraction.
            val opticalShape=shape
            val opticalLayer=if(useShader) Modifier.graphicsLayer {
                this.shape=opticalShape;clip=true
                renderEffect=lens?.value?.effect(size.width,size.height,radiusPx,refractionScale)
            } else Modifier
            Box(Modifier.matchParentSize().clip(shape).then(opticalLayer).hazeEffect(haze,effectStyle))
        }
        // Always draw the shared material even when backdrop sampling is unavailable.
        val animatedTone=saraExperienceAnimatedColor(tone)
        Box(Modifier.matchParentSize().background(animatedTone))
        val textSurface=if(AksaraThemeState.isLight)animatedTone.compositeOver(parentSurface) else null
        // Material Text in isolated and registered UI surfaces shares the optical body default.
        // Keep intentional type weights, literary typography and dark camera/media ink intact.
        val inheritedStyle=androidx.compose.material3.LocalTextStyle.current
        val protected=LocalAksaraMotionLocked.current
        val inheritedWeight=inheritedStyle.fontWeight?.weight
        val opticalStyle=if(!protected&&(inheritedWeight==null||inheritedWeight==400)) inheritedStyle.copy(fontWeight=FontWeight(AksaraVisualPolicy.opticalWeight(400))) else inheritedStyle
        val inheritedInk=androidx.compose.material3.LocalContentColor.current
        val contentInk=if(protected||!LocalAksaraColorCustomization.current)inheritedInk else uiTextColor(if(inheritedInk==Color.Unspecified)AksaraUnifiedGlass.primary else inheritedInk)
        CompositionLocalProvider(LocalGlassDepth provides depth+1,LocalAksaraSurfaceColor provides textSurface,
            androidx.compose.material3.LocalTextStyle provides opticalStyle,androidx.compose.material3.LocalContentColor provides contentInk) { content() }
    }
}
@Composable fun AksaraButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: String? = null,
    size: Float = 12f, height: Dp = 44.dp, radius: Dp = 13.dp, enabled: Boolean = true, contentColor: Color = AksaraColors.text, iconSize:Dp?=null, navigationInk:Boolean=false) {
    val engine=icon=="code"||icon=="terminal"
    val controlRadius=if((icon!=null && label.isEmpty()) || label in setOf("×","‹")) 999.dp else maxOf(radius,17.dp)
    val controlShape=RoundedCornerShape(controlRadius)
    val material=remember(icon,AksaraThemeState.theme,AksaraThemeState.experience) {
        val base=if(AksaraThemeState.isLight)AksaraThemeState.surface else Color.Black
        val raised=if(AksaraThemeState.isLight)AksaraThemeState.secondarySurface else Color(0xFF111111)
        if(engine)cssGradient(180f,listOf(base.copy(alpha=.96f),raised.copy(alpha=.92f))) else GlassGradient
    }
    val edge=AksaraColors.border
    val neutralEdge=if(LocalAksaraMotionLocked.current)edge else uiAccent().copy(alpha=edge.alpha)
    AksaraGlassSurface(modifier.graphicsLayer { alpha=if(enabled)1f else .6f }.height(height).clip(controlShape).aksaraBouncyClick(enabled = enabled, onClick = onClick), controlRadius,blur=if(engine)8.dp else if(radius >= 100.dp) AksaraGlassTokens.capsuleBlur else 2.dp,brush=material,border=neutralEdge,shape=controlShape,saturation=if(engine)1.12f else if(icon=="brain"||icon=="sun"||icon=="moon"||icon=="send")1f else 1.1f) {
        Row(Modifier.align(Alignment.Center).padding(horizontal = if(size<10f)6.dp else 10.dp), horizontalArrangement = Arrangement.spacedBy(if(size<10f)4.dp else 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) AksaraIcon(icon, Modifier.size(iconSize?:if(icon=="code")15.dp else if(icon=="terminal")17.dp else if(icon=="brain")23.dp else if(icon=="send")19.dp else if(icon=="voice"&&size<10)12.dp else if(size<10)15.dp else 18.dp), contentColor,navigationInk=navigationInk)
            if (label.isNotEmpty()) AksaraText(label, size = size, line = size*1.4f, weight = 500, color = contentColor)
        }
    }
}
@Composable fun AksaraBackground(modifier: Modifier = Modifier) {
    Box(modifier.background(AksaraThemeState.background))
}
internal fun isKnownAksaraIcon(name: String): Boolean = HumanisticArtwork.icon(name) != null
internal fun hasUniqueAksaraIconArtwork(name:String):Boolean = HumanisticArtwork.uniqueIcon(name)

/** Original artwork is an explicit option for ordinary icons, not their default.
 * Identity marks retain their colors; semantic or protected surface ink remains separate. */
internal fun useOriginalHumanisticArtwork(
    authoredColor: Boolean, customize: Boolean, neutralIcon: Boolean,
    saraPaletteActive: Boolean, customIconInk: Boolean
): Boolean = authoredColor || (customize && neutralIcon && !saraPaletteActive && !customIconInk)

/** For older illustrated assets lacking a packaged ink mask, retain internal contours
 * in the alpha channel instead of flattening the entire painted interior to a solid blob. */
internal fun detailPreservingInkAlpha(pixel:Int):Int {
    val alpha=pixel ushr 24
    val red=(pixel ushr 16) and 255
    val green=(pixel ushr 8) and 255
    val blue=pixel and 255
    val luma=(54*red+183*green+19*blue+128) shr 8
    val strength=255-(luma*140+127)/255
    return (alpha*strength+127)/255
}

/** Small navigation illustrations need substantially greater interior separation than
 * large artwork. Preserve source transparency while opening bright painted areas. */
internal fun navigationDetailInkAlpha(pixel:Int):Int {
    val alpha=pixel ushr 24
    val red=(pixel ushr 16) and 255
    val green=(pixel ushr 8) and 255
    val blue=pixel and 255
    val luma=(54*red+183*green+19*blue+128) shr 8
    val strength=255-((luma-32).coerceIn(0,192)*255+96)/192
    return (alpha*strength+127)/255
}

@Composable private fun rememberHumanisticDetailMask(drawable:Int,navigationInk:Boolean=false):ImageBitmap? {
    val resources=androidx.compose.ui.platform.LocalContext.current.resources
    return remember(resources,drawable,navigationInk) {
        runCatching {
            val options=android.graphics.BitmapFactory.Options().apply {
                inScaled=false
                inPreferredConfig=android.graphics.Bitmap.Config.ARGB_8888
            }
            val source=android.graphics.BitmapFactory.decodeResource(resources,drawable,options)
                ?: return@runCatching null
            try {
                val width=source.width
                val height=source.height
                val pixels=IntArray(width*height)
                source.getPixels(pixels,0,width,0,0,width,height)
                for(i in pixels.indices) pixels[i]=((if(navigationInk) navigationDetailInkAlpha(pixels[i]) else detailPreservingInkAlpha(pixels[i])) shl 24) or 0x00FFFFFF
                android.graphics.Bitmap.createBitmap(pixels,width,height,android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
            } finally { source.recycle() }
        }.getOrNull()
    }
}

@Composable fun AksaraIcon(name: String, modifier: Modifier = Modifier.size(20.dp), color: Color = AksaraColors.foregroundInk, directAsset:Boolean=false, navigationInk:Boolean=false) {
    val originalDrawable = (if(directAsset) HumanisticArtwork.asset(name) else HumanisticArtwork.icon(name)) ?: return
    val authoredColor=HumanisticArtwork.usesAuthoredColor(name,directAsset) && !navigationInk
    val brand=authoredColor
    val customize=(LocalFluidityEnabled.current || LocalAksaraAppearance.current!=null) && !LocalAksaraMotionLocked.current && LocalAksaraColorCustomization.current
    val neutralIcon=color in setOf(AksaraUnifiedGlass.primary,AksaraUnifiedGlass.secondary,AksaraUnifiedGlass.muted,AksaraColors.text,AksaraColors.muted,AksaraColors.foregroundInk,AksaraUnifiedGlass.highlightInk,AksaraThemeState.foreground)
    val appearance=LocalAksaraAppearance.current?.state
    val showArtwork=useOriginalHumanisticArtwork(
        authoredColor, customize, neutralIcon, AksaraThemeState.saraPalette!=null,
        appearance?.customIconInk!=false
    )
    val drawable=if(showArtwork) originalDrawable else
        (if(directAsset) HumanisticArtwork.tintedAsset(name) else HumanisticArtwork.tintedIcon(name)) ?: originalDrawable
    val detailMask=if(!showArtwork && navigationInk && HumanisticArtwork.hasPaintedArtwork(name,directAsset))
        rememberHumanisticDetailMask(originalDrawable,navigationInk=true)
    else if(!showArtwork && HumanisticArtwork.needsDetailInkMask(name,directAsset))
        rememberHumanisticDetailMask(originalDrawable) else null
    val targetInk=when {
        brand->color
        customize && (color==AksaraColors.foregroundInk || color==AksaraUnifiedGlass.highlightInk)->uiIconAccent()
        customize && neutralIcon->uiCustomIcon(color)
        else->color
    }
    val animatedInk=saraExperienceAnimatedColor(targetInk)
    val ink=if(brand)targetInk else animatedInk
    androidx.compose.foundation.Image(
        painter=if(detailMask!=null) remember(detailMask){androidx.compose.ui.graphics.painter.BitmapPainter(detailMask)}
            else androidx.compose.ui.res.painterResource(drawable),
        contentDescription=null,
        modifier=modifier,
        contentScale=androidx.compose.ui.layout.ContentScale.Fit,
        colorFilter=if(showArtwork) null else androidx.compose.ui.graphics.ColorFilter.tint(ink)
    )
}

/** Light/Dark retain the pre-V2 scene optics; wallpaper mode keeps wallpaper-only focus. */
@Composable internal fun aksaraFlatTheme():Boolean {
    val theme=LocalAksaraAppearance.current?.state?.theme
    return theme=="light" || theme=="dark"
}

/** Suppress only foreground drawing, keeping composition, layout, popup anchors and state alive. */
fun Modifier.aksaraModalForeground(hidden:Boolean):Modifier =
    this.then(Modifier.drawWithContent { if(!hidden) drawContent() })

/** A sibling of the wallpaper source and modal, never part of either optical layer. */
@Composable internal fun AksaraModalFocusLayer(scene:HazeState,progress:Float,modifier:Modifier=Modifier) {
    if(progress<=.001f)return
    val strength=progress.coerceIn(0f,1f)
    val style=remember(strength){HazeStyle(tints=emptyList(),backgroundColor=Color.Transparent,blurRadius=AksaraGlassTokens.modalWallpaperFocusBlur*strength,noiseFactor=0f)}
    Box(modifier.then(Modifier.hazeEffect(scene,style)).background(Color.Black.copy(alpha=.04f*strength))
        .pointerInput(Unit){awaitPointerEventScope{while(true){awaitPointerEvent(PointerEventPass.Initial).changes.forEach{it.consume()}}}})
}
