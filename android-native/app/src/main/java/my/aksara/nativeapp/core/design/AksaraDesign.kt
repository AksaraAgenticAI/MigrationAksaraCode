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
import androidx.compose.ui.graphics.vector.PathParser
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
    return AksaraTypography.style(refinedSize, refinedLine, weight, resolved,optical=optical).copy(letterSpacing = (if(optical&&tracking==0f)AksaraVisualPolicy.trackingSp(refinedSize) else tracking).sp,fontFamily=selectedFamily,shadow=contrastShadow,textAlign=textAlign,fontFeatureSettings=if(tabularNums) "tnum" else null)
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
    size: Float = 12f, height: Dp = 44.dp, radius: Dp = 13.dp, enabled: Boolean = true, contentColor: Color = AksaraColors.text, iconSize:Dp?=null) {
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
            if (icon != null) AksaraIcon(icon, Modifier.size(iconSize?:if(icon=="code")15.dp else if(icon=="terminal")17.dp else if(icon=="brain")23.dp else if(icon=="send")19.dp else if(icon=="voice"&&size<10)12.dp else if(size<10)15.dp else 18.dp), contentColor)
            if (label.isNotEmpty()) AksaraText(label, size = size, line = size*1.4f, weight = 500, color = contentColor)
        }
    }
}
@Composable fun AksaraBackground(modifier: Modifier = Modifier) {
    Box(modifier.background(AksaraThemeState.background))
}
private val iconPaths = mapOf(
    "flower-2" to listOf("M12 12c-4.5-1-6-4-4-6 1.5-1.5 3-1 4 1.5C13 5 14.5 4.5 16 6c2 2 .5 5-4 6Z","M12 12c-2-4-5-4-7-2-2 2 .5 5 4.5 5.5C7 18 9 21 11 20c1.5-.5 2-3 1-8Z","M12 12c2-4 5-4 7-2 2 2-.5 5-4.5 5.5C17 18 15 21 13 20c-1.5-.5-2-3-1-8Z","M12 10v4"),
    "message-circle-heart" to listOf("M21 11.5a9 9 0 0 1-9.5 9 10 10 0 0 1-4-.9L3 21l1.4-4.5A9 9 0 1 1 21 11.5Z","M12 15.5 8.5 12a2.1 2.1 0 0 1 3.5-2.3 2.1 2.1 0 0 1 3.5 2.3Z"),
    "coffee" to listOf("M3 9h14v5a4 4 0 0 1-4 4H7a4 4 0 0 1-4-4Z","M17 10h2a2 2 0 0 1 0 4h-2","M2 21h17","M7 3v3M11 3v3M15 3v3"),
    "heart" to listOf("M20.8 4.6a5.5 5.5 0 0 0-7.8 0l-1 1-1-1a5.5 5.5 0 0 0-7.8 7.8l1 1L12 21l7.8-7.6 1-1a5.5 5.5 0 0 0 0-7.8Z"),
    "server" to listOf("M3 4h18v6H3z","M3 14h18v6H3z","M7 7h.01M7 17h.01"),
    "track-lock" to listOf("M5 10h14v11H5Z","M8 10V6a4 4 0 0 1 8 0v4","M12 14v3"),
    "track-unlock" to listOf("M5 10h14v11H5Z","M8 10V6a4 4 0 0 1 8 0","M12 14v3"),
    "track-muted" to listOf("M3 9h4l5-4v14l-5-4H3Z","M16 9l5 6m0-6-5 6"),
    "fusion-core" to emptyList<String>(),
    "headphones" to listOf("M3 14v-2a9 9 0 0 1 18 0v2","M3 14h3a2 2 0 0 1 2 2v3a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z","M21 14h-3a2 2 0 0 0-2 2v3a2 2 0 0 0 2 2h1a2 2 0 0 0 2-2z"),
    "live-translation" to listOf("M3 5h12M9 2v3M5 5c1 6 4 9 9 11M13 5c-1 6-4 9-9 11","M13 21l4-11 4 11M15 17h4"),
    "clipboard" to listOf("M9 4H6v18h12V4h-3","M9 2h6v5H9Z","M9 12h6m-6 4h6"),
    "save" to listOf("M4 3h13l4 4v14H3V3Z","M7 3v7h10V3M7 21v-7h10v7"),
    "archive" to listOf("M3 3h18v5H3Z","M5 8v13h14V8M9 12h6"),
    "trash" to listOf("M3 6h18M9 6V3h6v3M6 6l1 15h10l1-15M10 10v7m4-7v7"),
    "keyboard" to listOf("M3 5h18v14H3Z","M6 9h1m3 0h1m3 0h1m3 0h1M6 13h1m3 0h1m3 0h1m3 0h1M8 16h8"),
    "cortex-folder" to listOf("M2.4 18.72V6H9.6L12.24 9.12H21.36V18.72Z"),
    "gauge" to listOf("M4 19a9 9 0 1 1 16 0Z","M12 15l4-5M7 12l1 1M12 7v2M17 12l-1 1"),
    "journal" to listOf("M5 3h14v18H5ZM8 7h8M8 11h8M8 15h8"),
    "repo-branch" to listOf("M6 5a2 2 0 1 0 0 4a2 2 0 0 0 0-4ZM6 17a2 2 0 1 0 0 4a2 2 0 0 0 0-4ZM18 5a2 2 0 1 0 0 4a2 2 0 0 0 0-4ZM6 9v8M18 9c0 5-12 2-12 8"),
    "key" to listOf("M15 3a5 5 0 1 1-3 9L4 20H2v-4l8-7a5 5 0 0 1 5-6Z","M15 7h.1"),
    "toolchain" to listOf("M4 4l16 16M15 4l5 5-3 3-5-5ZM8 13l3 3-5 5-3-3Z"),
    "utilities" to listOf("M14 6a5 5 0 0 0-6 6L3 17l4 4 5-5a5 5 0 0 0 6-6l-3 3-4-4Z"),
    "package" to listOf("M3 7l9-5 9 5v10l-9 5-9-5ZM3 7l9 5 9-5M12 12v10M7.5 4.5l9 5"),
    "refresh" to listOf("M20 7a8 8 0 1 0 0 10M20 3v5h-5"),
    "attachment-plus" to listOf("M12 5v14M5 12h14"),
    "attachment-folder-open" to listOf("M3 19V5a2 2 0 0 1 2-2h4l2 3h8a2 2 0 0 1 2 2v2","M3 19l4-9h15l-4 9Z"),
    "attachment-gallery" to listOf("M7 3h13a1 1 0 0 1 1 1v13a1 1 0 0 1-1 1H7a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1Z","M3 7v13a1 1 0 0 0 1 1h13","M6 15l5-5 3 3 2-2 5 5","M10 6a1 1 0 1 0 0 2a1 1 0 1 0 0-2Z"),
    "attachment-film" to listOf("M4 3h16v18H4Z","M8 3v18M16 3v18M4 8h4M4 16h4M16 8h4M16 16h4M8 12h8"),
    "attachment-waveform" to listOf("M3 12h2l2-5 3 10 3-14 3 16 2-7h3"),
    "arrow-left" to listOf("M19 12H5m7-7-7 7 7 7"),
    "arrow-right" to listOf("M5 12h14m-7-7 7 7-7 7"),
    "aksara-provider-arrow" to listOf("M3.5 12h16m-6-6 6 6-6 6"),
    "stop" to listOf("M6 6h12v12H6Z"),
    "audio-play" to listOf("M8 5l12 7-12 7Z"),
    "audio-pause" to listOf("M9 5v14M15 5v14"),
    "audio-confirm" to listOf("M5 12l4 4 10-10"),
    "new-message" to listOf("M12 4H5v15h15v-7","M12 12l7-7 2 2-7 7h-2Z"),
    "palette" to listOf("M12 3a9 9 0 1 0 0 18h2a2 2 0 0 0 0-4 2 2 0 0 1 0-4h3a4 4 0 0 0 4-4c0-3-4-6-9-6Z","M7 9h.2M12 6h.2M17 8h.2M6 14h.2"),
    "globe" to listOf("M12 2a10 10 0 1 0 0 20a10 10 0 0 0 0-20Z","M2 12h20","M12 2c-3 3-3 17 0 20","M12 2c3 3 3 17 0 20"),
    "language" to listOf("M3 6h12M9 3v3M5 6c1 5 4 8 8 10M13 6c-1 5-4 9-9 12M13 21l4-11 4 11M15 17h4"),
    "user" to listOf("M12 12a4 4 0 1 0 0-8a4 4 0 1 0 0 8Z","M4 21v-2a8 8 0 0 1 16 0v2"),
    "info" to listOf("M12 22a10 10 0 1 0 0-20a10 10 0 1 0 0 20Z","M12 11v6M12 7v.2"),
    "microchip" to listOf("M6 6h12v12H6Z","M9 9h6v6H9Z","M9 2v4M15 2v4M9 18v4M15 18v4M2 9h4M2 15h4M18 9h4M18 15h4"),
    "edit" to listOf("M4 20l4-1 12-12-3-3L5 16Z","M15 6l3 3"),
    "copy" to listOf("M8 8h12v13H8Z","M16 8V4H4v13h4"),
    "repeat" to listOf("M17 2l4 4-4 4","M3 11V9a3 3 0 0 1 3-3h15","M7 22l-4-4 4-4","M21 13v2a3 3 0 0 1-3 3H3"),
    "pencil" to listOf("M4 20l4-1 12-12-3-3L5 16Z","M15 6l3 3"),
    "git-branch" to listOf("M6 5a2 2 0 1 0 0 4a2 2 0 0 0 0-4ZM6 17a2 2 0 1 0 0 4a2 2 0 0 0 0-4ZM18 5a2 2 0 1 0 0 4a2 2 0 0 0 0-4ZM6 9v8M18 9c0 5-12 2-12 8"),
    "menu" to listOf("M4 6h16M4 12h16M4 18h16"),
    "search" to listOf("M10.5 3.5a7 7 0 1 0 0 14a7 7 0 1 0 0-14Z", "m16 16 5 5"),
    // Unique semantic identities, shared 24dp stroke treatment with all native icons.
    "settings" to listOf("M9.5 3h5l.5 2.4 1.7 1 2.3-.8 2.5 4.3-1.8 1.6v2l1.8 1.6-2.5 4.3-2.3-.8-1.7 1-.5 2.4h-5L9 19.6l-1.7-1-2.3.8-2.5-4.3 1.8-1.6v-2L2.5 9.9 5 5.6l2.3.8 1.7-1Z", "M15 12a3 3 0 1 1-6 0a3 3 0 1 1 6 0Z"),
    "home" to listOf("m3 10 9-7 9 7", "M5 9v12h14V9", "M9 21v-8h6v8"),
    "image" to listOf("M4 4h16a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2Z", "M8 9a1.5 1.5 0 1 0 0-3a1.5 1.5 0 1 0 0 3Z", "m3 18 6-6 4 4 3-3 5 5"),
    "camera" to listOf("M4 7h3l2-3h6l2 3h3a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V9a2 2 0 0 1 2-2Z", "M12 17a4 4 0 1 0 0-8a4 4 0 1 0 0 8Z"),
    "video" to listOf("M3 6h13a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H3a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2Z", "m18 10 5-3v10l-5-3"),
    "file-text" to listOf("M5 2h9l5 5v15H5a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2Z", "M14 2v5h5", "M7 12h8M7 16h8"),
    "audio" to listOf("M10 5v11a4 4 0 1 1-2-3.5V7l12-3v10a4 4 0 1 1-2-3.5V4"),

    "novel" to listOf("M3 5c3-1.6 6-1.6 9 .1 3-1.7 6-1.7 9-.1v14c-3-1.6-6-1.6-9 .1-3-1.7-6-1.7-9-.1Z", "M12 5v14", "M6 9h3m6 0h3M6 13h3m6 0h3"),
    // Same 24dp single-stroke language as Home, Studio and Library. No separate icon tiles.
    "chat" to listOf("M4 4h13a3 3 0 0 1 3 3v8a3 3 0 0 1-3 3H9l-5 4v-4a3 3 0 0 1-3-3V7a3 3 0 0 1 3-3Z", "M6 9h9M6 13h6"),
    "research" to listOf("M5 3h10l4 4v4M15 3v4h4M5 3v18h10", "M14.5 17a3.5 3.5 0 1 0 7 0a3.5 3.5 0 1 0-7 0Z", "m21 20 2 2"),
    "activity" to listOf("M2 12h4l3-7 5 14 3-7h5"),
    "external" to listOf("M13 4h7v7M20 4l-9 9", "M19 14v5a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2h5"),

    "location" to listOf(
        "M12 22s-7.5-6.4-7.5-12a7.5 7.5 0 0 1 15 0C19.5 15.6 12 22 12 22Z",
        "M12 7.5a2.5 2.5 0 1 0 0 5a2.5 2.5 0 1 0 0-5Z"
    ),
    "clock" to listOf("M12 3a9 9 0 1 1 0 18a9 9 0 1 1 0-18Z","M12 7v5l3 2"),
    "aksara" to listOf("M12 2.5 20.5 7.2v9.6L12 21.5l-8.5-4.7V7.2Z", "M7.6 17.3 12 6.3l4.4 11", "M9.4 13.2h5.2"),
    "gemini" to listOf("M12 2c1 5.3 4.7 9 10 10-5.3 1-9 4.7-10 10-1-5.3-4.7-9-10-10 5.3-1 9-4.7 10-10Z"),
    "groq" to listOf("M5 7a2 2 0 1 1 4 0a2 2 0 1 1-4 0ZM15 17a2 2 0 1 1 4 0a2 2 0 1 1-4 0ZM8 8l8 8M17 6l-8 12"),
    "workers_ai" to listOf("M7 18h11a4 4 0 0 0 .2-8 6 6 0 0 0-11-2A5 5 0 0 0 7 18Z"),
    "openrouter" to listOf("M3 12h11m-4-5 5 5-5 5M16 5h5v14h-5"),
    // Custom Aksara glyphs, not official provider trademarks. Readable at 15dp.
    "sealion" to listOf("M3 17c4 0 4-3 8-3s4 3 10 3", "M3 21c4 0 4-3 8-3s4 3 10 3", "M7 11l2-6 3 2 3-2 2 6-5 3Z"),
    "crowllm" to listOf("M3 8l9 4 9-6-4 11-5 3-4-5Z", "M12 12l5 5"),
     "apisfreellm" to listOf("M4 7h16M4 12h11M4 17h16", "M17 9l3 3-3 3"),
     "kilo" to listOf("M4 4v16m0-8 8-8m-8 8 8 8m2-8h6"),
    "ai_horde" to listOf("M12 2l5 3v6l-5 3-5-3V5Z", "M6 12l5 3v6H5l-4-3v-4Z", "M18 12l5 2v4l-4 3h-6v-6Z"),
    "adaptive_ai" to listOf("M2 12a10 4 0 1 0 20 0a10 4 0 1 0-20 0Z", "M7 3.34a10 4 60 1 0 10 17.32a10 4 60 1 0-10-17.32Z", "M17 3.34a10 4 120 1 0-10 17.32a10 4 120 1 0 10-17.32Z", "M12 10.5a1.5 1.5 0 1 0 0 3a1.5 1.5 0 1 0 0-3Z"),
    "person-outline" to listOf("M12 3a4 4 0 1 0 0 8a4 4 0 1 0 0-8Z","M4 21v-2a8 8 0 0 1 16 0v2"),
    "sun" to listOf("M16 12a4 4 0 1 1-8 0a4 4 0 1 1 8 0Z", "M12 2v2m0 16v2M4.93 4.93l1.42 1.42m11.3 11.3 1.42 1.42M2 12h2m16 0h2M4.93 19.07l1.42-1.42m11.3-11.3 1.42-1.42"),
    "moon" to listOf("M20.5 14.3A8.5 8.5 0 0 1 9.7 3.5 8.5 8.5 0 1 0 20.5 14.3Z"),
    "send" to listOf("m5 12 14-9-3.6 18L11 13l-6-1Z", "m11 13 8-10"),
    "attach" to listOf("m21.4 11.6-8.9 9a6.4 6.4 0 0 1-9.1-9.1L13 1.9a4.3 4.3 0 0 1 6.1 6.1l-9.5 9.5a2.2 2.2 0 0 1-3.1-3.1l8.6-8.6"),
    "brain" to listOf("M12 20V5a3 3 0 0 0-5.8-.9A3.7 3.7 0 0 0 3.5 9a3.4 3.4 0 0 0 .1 5.4A3.6 3.6 0 0 0 6.8 19 3 3 0 0 0 12 20Zm0 0V5a3 3 0 0 1 5.8-.9A3.7 3.7 0 0 1 20.5 9a3.4 3.4 0 0 1-.1 5.4A3.6 3.6 0 0 1 17.2 19 3 3 0 0 1 12 20Z", "M5.5 9h3l2 2.1v3.2M18.5 9h-3l-2 2.1v3.2M6.2 15.5h2.6m6.4 0h2.6"),
    "terminal" to listOf("M5.3 4.2h13.4a2.8 2.8 0 0 1 2.8 2.8v10a2.8 2.8 0 0 1-2.8 2.8H5.3a2.8 2.8 0 0 1-2.8-2.8V7a2.8 2.8 0 0 1 2.8-2.8Z", "m7 9 3.7 3-3.7 3m6.2.4h4.2"),
    "code" to listOf("M8 6h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2Z", "M10 9h4a1 1 0 0 1 1 1v4a1 1 0 0 1-1 1h-4a1 1 0 0 1-1-1v-4a1 1 0 0 1 1-1Z", "M9 2v4m6-4v4M9 18v4m6-4v4M2 9h4m-4 6h4m12-6h4m-4 6h4"),
    "adapter" to listOf("M9 3v5m6-5v5M7 8h10v4a5 5 0 0 1-10 0V8zm5 9v4","M5 8h14"),
    "network" to listOf("M5 5.5 12 12l7-7M12 12l7.3 7M12 12 4.8 18.5", "m12 7.2 1.25 3.55L16.8 12l-3.55 1.25L12 16.8l-1.25-3.55L7.2 12l3.55-1.25Z"),
    "grid" to listOf("M4 4h6v6H4ZM14 4h6v6h-6ZM4 14h6v6H4ZM14 14h6v6h-6Z"),
    "voice" to listOf("M3 10v4m4-7v10m5-13v16m5-13v10m4-7v4"),
    // Connector: two interlocking service ports, not the Skill plug or MCP tree.
    "attachment-connector" to listOf("M3 5h7a3 3 0 0 1 3 3v3H9V8H6v8h3v-3h4v3a3 3 0 0 1-3 3H3Z","M21 5h-7v3h4v8h-4v3h7Z","M10 12h7"),
    "attachment-mcp-nodes" to listOf("M12 8v3m0 0-6 4m6-4 6 4","M9 2h6v6H9Z","M3 15h6v6H3Z","M15 15h6v6h-6Z"),
    "plugin" to listOf("M9 3v4m6-4v4M7 7h10v3a5 5 0 0 1-5 5h0a5 5 0 0 1-5-5V7Zm5 8v6M9 7H5m10 0h4"),
    "mic" to listOf("M9 6a3 3 0 0 1 6 0v6a3 3 0 0 1-6 0ZM5 11v1a7 7 0 0 0 14 0v-1M12 19v3m-4 0h8"),
    "close" to listOf("m6 6 12 12M6 18 18 6"),
    "book" to listOf("M4 5.5c3-1.5 5.5-1.5 8 .2 2.5-1.7 5-1.7 8-.2V19c-3-1.5-5.5-1.5-8 .2-2.5-1.7-5-1.7-8-.2zM12 5.7v13.5"),
    "shield" to listOf("M12 2 4 5v6c0 5.4 3.6 9.4 8 11 4.4-1.6 8-5.6 8-11V5l-8-3Z", "m9 12 2 2 4-4"),
    "end" to listOf("M4 8q8-7 16 0v6h-4v-4q-4-2-8 0v4H4Z"),
    "speaker" to listOf("M4 9h4l5-4v14l-5-4H4ZM17 8a6 6 0 0 1 0 8M20 5a10 10 0 0 1 0 14"),
    "notification-settings" to listOf("M12 3a7 7 0 0 0-7 7v4l-2 3h18l-2-3v-4a7 7 0 0 0-7-7Z","M9 20a3 3 0 0 0 6 0","M12 6v4m-2-2h4"),
    "document-intelligence" to listOf("M5 2h9l5 5v15H5a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2Z","M14 2v5h5","M7 12h4","M7 16h4","M15 12l1.5 1.5L19 11"),
    "benchmark-neural" to listOf("M4 19V5","M4 19h16","M8 16v-4","M12 16V8","M16 16V5","M18.5 5.5h.1"),
    "report-issue" to listOf("M5 3h14v18H5Z","M8 8h8M8 12h5","M15.5 15.5v.2","M15.5 18v.2")
)
private fun connectorDrawable(name: String): Int? = when (name) {
    "connector-github" -> my.aksara.nativeapp.R.drawable.connector_github
    "connector-netlify" -> my.aksara.nativeapp.R.drawable.connector_netlify
    "connector-sentry" -> my.aksara.nativeapp.R.drawable.connector_sentry
    "connector-notion" -> my.aksara.nativeapp.R.drawable.connector_notion
    "connector-gmail" -> my.aksara.nativeapp.R.drawable.connector_gmail
    "connector-drive" -> my.aksara.nativeapp.R.drawable.connector_drive
    "connector-calendar" -> my.aksara.nativeapp.R.drawable.connector_calendar
    "connector-docs" -> my.aksara.nativeapp.R.drawable.connector_docs
    "connector-sheets" -> my.aksara.nativeapp.R.drawable.connector_sheets
    "connector-slides" -> my.aksara.nativeapp.R.drawable.connector_slides
    "connector-chat" -> my.aksara.nativeapp.R.drawable.connector_chat
    "connector-tasks" -> my.aksara.nativeapp.R.drawable.connector_tasks
    "connector-contacts" -> my.aksara.nativeapp.R.drawable.connector_contacts
    "connector-workspace" -> my.aksara.nativeapp.R.drawable.connector_workspace
    else -> null
}

/** Accessible to regression tests so an unknown icon cannot silently render blank. */
internal fun isKnownAksaraIcon(name: String): Boolean = iconPaths.containsKey(name) || connectorDrawable(name) != null || name=="voice-notes-signature" || name=="cortex-paste"
internal fun hasUniqueAksaraIconArtwork(name:String):Boolean = name=="voice-notes-signature" || name=="cortex-paste" || connectorDrawable(name) != null || (iconPaths[name]?.let { path ->
    iconPaths.values.count { it==path }==1
} ?: false)

@Composable fun AksaraIcon(name: String, modifier: Modifier = Modifier.size(20.dp), color: Color = AksaraColors.foregroundInk) {
    val connector = connectorDrawable(name)
    if (connector != null) {
        val monochrome = name == "connector-github" || name == "connector-netlify" || name == "connector-sentry"
        androidx.compose.foundation.Image(
            painter = androidx.compose.ui.res.painterResource(connector),
            contentDescription = null, // The adjacent accessible label names the connector.
            modifier = modifier,
            colorFilter = if (monochrome) androidx.compose.ui.graphics.ColorFilter.tint(AksaraUnifiedGlass.primary) else null
        )
        return
    }
    val paths = remember(name) { iconPaths[name].orEmpty().map { PathParser().parsePathString(it).toPath() } }
    val customize=(LocalFluidityEnabled.current || LocalAksaraAppearance.current!=null) && !LocalAksaraMotionLocked.current && LocalAksaraColorCustomization.current
    val brand=name in setOf("gemini","groq","workers_ai","openrouter","sealion","crowllm","apisfreellm","kilo","ai_horde")
    val neutralIcon=color in setOf(AksaraUnifiedGlass.primary,AksaraUnifiedGlass.secondary,AksaraUnifiedGlass.muted,AksaraColors.text,AksaraColors.muted)
    val targetInk=when {
        brand->color
        customize && !brand && (color==AksaraColors.foregroundInk || color==AksaraUnifiedGlass.highlightInk)->uiIconAccent()
        customize && !brand && neutralIcon->uiCustomIcon(color)
        else->color
    }
    val animatedInk=saraExperienceAnimatedColor(targetInk)
    val ink=if(brand)targetInk else animatedInk
    if(name=="cortex-paste") {
        androidx.compose.foundation.Image(painter=androidx.compose.ui.res.painterResource(my.aksara.nativeapp.R.drawable.aksara_cortex_paste),contentDescription=null,modifier=modifier,colorFilter=androidx.compose.ui.graphics.ColorFilter.tint(ink))
        return
    }
    if(name=="voice-notes-signature") {
        androidx.compose.foundation.Image(painter=androidx.compose.ui.res.painterResource(my.aksara.nativeapp.R.drawable.ic_voice_notes_signature),contentDescription=null,modifier=modifier,colorFilter=androidx.compose.ui.graphics.ColorFilter.tint(ink))
        return
    }
    if(name=="fusion-core") {
        androidx.compose.foundation.Image(painter=androidx.compose.ui.res.painterResource(my.aksara.nativeapp.R.drawable.ic_fusion_core),contentDescription=null,modifier=modifier,colorFilter=androidx.compose.ui.graphics.ColorFilter.tint(ink))
        return
    }
    Canvas(modifier) { scale(size.width/24f, size.height/24f, pivot = Offset.Zero) { paths.forEach { drawPath(it, ink, style = Stroke(1.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)) }; if(name=="network")listOf(Offset(5f,5.5f),Offset(19f,5f),Offset(19.3f,19f),Offset(4.8f,18.5f)).forEach{drawCircle(ink,1.55f,it)} } }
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
