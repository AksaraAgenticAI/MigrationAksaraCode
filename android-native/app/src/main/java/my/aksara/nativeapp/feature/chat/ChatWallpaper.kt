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
        ChatWallpaperContent(Modifier.fillMaxSize(),ocean)
        if(AksaraThemeState.isDefault) {
            val optical=saraExperienceAnimatedColor(AksaraThemeState.saraPalette?.let{Color(it.optical)}?:Color.Transparent)
            Box(Modifier.matchParentSize().background(optical))
        }
    }
}

@Composable private fun ChatWallpaperContent(modifier:Modifier,ocean:Boolean){
    val appearance=LocalAksaraAppearance.current
    val requestedWallpaper=appearance?.state?.wallpaper ?: "behind_the_rose_wall"
    var lastBuiltIn by remember{mutableStateOf(requestedWallpaper.takeUnless{it=="custom"}?:"behind_the_rose_wall")}
    if(requestedWallpaper!="custom")SideEffect{lastBuiltIn=requestedWallpaper}
    val selectedTheme=LocalAksaraAppearance.current?.state?.theme ?: AksaraThemeState.theme
    if(selectedTheme=="light"||selectedTheme=="dark") {
        val background=saraExperienceAnimatedColor(AksaraThemeState.saraPalette?.let{Color(it.background)} ?: if(selectedTheme=="light")AksaraVisualPolicy.lightBackground else Color.Black)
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
    }
    if(ocean) {
        // Built-in wallpaper assets are local Android resources; display names live in Customize.
        val wallpaperId=if(requestedWallpaper=="custom")lastBuiltIn else requestedWallpaper
        val resource=when(wallpaperId) {
            "ocean" -> R.drawable.aksara_ocean
            "behind_the_rose_wall" -> R.drawable.behind_the_rose_wall
            "moonlight_farewell" -> R.drawable.moonlight_farewell
            "nostalgic_horizon" -> R.drawable.nostalgic_horizon
            "the_apothecarys_rose" -> R.drawable.the_apothecarys_rose
            "the_creation_of_cat" -> R.drawable.the_creation_of_cat
            "the_opened_heavens" -> R.drawable.the_opened_heavens
            "where_shadow_meets_light" -> R.drawable.where_shadow_meets_light
            "veil_of_clouds" -> R.drawable.veil_of_clouds
            else -> R.drawable.behind_the_rose_wall
        }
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
