package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.Image
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import my.aksara.nativeapp.core.design.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.painterResource
import my.aksara.nativeapp.R
import dev.chrisbanes.haze.HazeState

// Root-owned sources survive workspace navigation; standalone previews retain local fallbacks.
internal val LocalWorkspaceWallpaperBackdrop=staticCompositionLocalOf<HazeState?>{null}
internal val LocalWorkspaceSceneBackdrop=staticCompositionLocalOf<HazeState?>{null}

/** Restore the original cinematic Chat background, retaining full-bleed feathering and text contrast. */
@Composable internal fun ChatWallpaper(modifier: Modifier = Modifier, ocean: Boolean = false) {
    // Keep the source modifier on one layout node when the inner wallpaper changes kind.
    Box(modifier){
        // Gyroscope parallax: the scene moves a few dp behind the glass while foreground content stays still.
        // Liquid Glass only; flat themes, reduced motion and protected literary screens keep a fixed wallpaper.
        val parallax=ocean&&AksaraThemeState.isDefault&&aksaraMotionAllowed()
        if(parallax)AksaraTilt.Provide()
        val depth=if(parallax)Modifier.graphicsLayer{
            val shift=10.dp.toPx()
            scaleX=1.06f;scaleY=1.06f
            translationX=AksaraTilt.x*shift;translationY=AksaraTilt.y*shift
        } else Modifier
        ChatWallpaperContent(Modifier.fillMaxSize().then(depth),ocean)
        if(AksaraThemeState.isDefault) {
            val optical=Color.Transparent
            Box(Modifier.matchParentSize().background(optical))
        }
    }
}

@Composable private fun ChatWallpaperContent(modifier:Modifier,ocean:Boolean){
    val appearance=LocalAksaraAppearance.current
    val requestedWallpaper=appearance?.state?.wallpaper ?: "the_quiet_between_tides"
    val imported=requestedWallpaper=="custom"||requestedWallpaper=="video"
    var lastBuiltIn by remember{mutableStateOf(requestedWallpaper.takeUnless{imported}?:"the_quiet_between_tides")}
    if(!imported)SideEffect{lastBuiltIn=requestedWallpaper}
    val selectedTheme=LocalAksaraAppearance.current?.state?.theme ?: AksaraThemeState.theme
    if(selectedTheme=="light"||selectedTheme=="dark") {
        val background=if(selectedTheme=="light")AksaraVisualPolicy.lightBackground else Color.Black
        Box(modifier.background(background))
        return
    }
    if(ocean && !LocalAksaraMotionLocked.current) {
        val appearance=LocalAksaraAppearance.current
        val state=appearance?.state
        if(state?.wallpaper=="custom" && appearance!=null) {
            val cached=LocalAksaraWallpaperPhoto.current
            val photo=cached.bitmap
            if(photo!=null) {
                Box(modifier.fillMaxSize()) {
                    Image(photo,null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha=.32f)))
                }
                return
            }
            // Retain the previous built-in wallpaper while the custom photo loads.
            // The stable parent continues to own the Haze source.
        }
        if(state?.wallpaper=="video" && appearance!=null && appearance.video.isFile) {
            VideoWallpaper(appearance.video,appearance.videoPoster,appearance.videoSize,state.revision,modifier.fillMaxSize())
            return
        }
        if(requestedWallpaper in liveWallpaperIds) {
            LiveShaderWallpaper(requestedWallpaper,modifier.fillMaxSize())
            return
        }
    }
    if(ocean) {
        // Built-in wallpaper assets are local Android resources; display names live in Customize.
        val wallpaperId=if(imported)lastBuiltIn else requestedWallpaper
        // Live wallpapers on protected literary screens show their static artwork; a procedural scene has none, so it
        // shows its own still frame (LiveShaderWallpaper does not animate while motion is locked).
        if(!imported && wallpaperId in LiveWallpaperShaders.procedural && android.os.Build.VERSION.SDK_INT>=33) {
            LiveShaderWallpaper(wallpaperId,modifier.fillMaxSize())
            return
        }
        val resource=wallpaperResource(wallpaperId)
        Image(painterResource(resource),null,modifier.fillMaxSize(),contentScale=ContentScale.Crop)
        return
    }
    BoxWithConstraints(modifier.background(Color(0xFF080C17))) {
        val wallpaper = painterResource(if (maxWidth > 760.dp) R.drawable.aksara_cinematic_desktop else R.drawable.aksara_cinematic_mobile)
        // Fill tall/rounded device edges without cropping the approved original composition.
        Image(wallpaper, null,
            Modifier.fillMaxSize().blur(24.dp), alignment = Alignment.Center, contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Color(5,8,16,48)))
        Image(wallpaper, null,
            Modifier.fillMaxSize().blur(3.dp)
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithCache {
                    // Cache the size-dependent feather brush, preserving the same stops and blend.
                    val feather = Brush.verticalGradient(
                        0f to Color.Transparent,
                        .10f to Color.Transparent,
                        .25f to Color.White,
                        .75f to Color.White,
                        .90f to Color.Transparent,
                        1f to Color.Transparent
                    )
                    onDrawWithContent {
                        drawContent()
                        drawRect(feather, blendMode = BlendMode.DstIn)
                    }
                },
            alignment = Alignment.Center, contentScale = ContentScale.Fit)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            0f to Color(0xA0040810), .18f to Color(0x33040810), .55f to Color(0x17040810), .86f to Color(0x47040810), 1f to Color(0xA0040810))))
    }
}

/** Packaged artwork resource for a static or live wallpaper id. */
internal fun wallpaperResource(id: String): Int = when (liveWallpaperBase(id)) {
    "ocean" -> R.drawable.aksara_ocean
    "behind_the_rose_wall" -> R.drawable.behind_the_rose_wall
    "moonlight_farewell" -> R.drawable.moonlight_farewell
    "nostalgic_horizon" -> R.drawable.nostalgic_horizon
    "the_apothecarys_rose" -> R.drawable.the_apothecarys_rose
    "the_creation_of_cat" -> R.drawable.the_creation_of_cat
    "the_quiet_between_tides" -> R.drawable.the_quiet_between_tides
    "veil_of_clouds" -> R.drawable.veil_of_clouds
    else -> R.drawable.the_quiet_between_tides
}
