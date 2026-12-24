package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import my.aksara.nativeapp.core.design.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.painterResource
import my.aksara.nativeapp.R
import dev.chrisbanes.haze.HazeState

// Root-owned sources survive workspace navigation; standalone previews retain local fallbacks.
internal val LocalWorkspaceWallpaperBackdrop=staticCompositionLocalOf<HazeState?>{null}
internal val LocalWorkspaceSceneBackdrop=staticCompositionLocalOf<HazeState?>{null}

/** The wallpaper the person chose, or the plain background of the Light and Dark themes. */
@Composable internal fun ChatWallpaper(modifier: Modifier = Modifier) {
    // Keep the source modifier on one layout node when the inner wallpaper changes kind.
    Box(modifier){
        // Gyroscope parallax: the scene moves a few dp behind the glass while foreground content stays still.
        // Liquid Glass only; flat themes, reduced motion and protected literary screens keep a fixed wallpaper.
        val parallax=AksaraThemeState.isDefault&&aksaraMotionAllowed()
        if(parallax)AksaraTilt.Provide()
        val depth=if(parallax)Modifier.graphicsLayer{
            val shift=10.dp.toPx()
            scaleX=1.06f;scaleY=1.06f
            translationX=AksaraTilt.x*shift;translationY=AksaraTilt.y*shift
        } else Modifier
        ChatWallpaperContent(Modifier.fillMaxSize().then(depth))
        if(AksaraThemeState.isDefault) {
            val optical=Color.Transparent
            Box(Modifier.matchParentSize().background(optical))
        }
    }
}

@Composable private fun ChatWallpaperContent(modifier:Modifier){
    val appearance=LocalAksaraAppearance.current
    val requestedWallpaper=appearance?.state?.wallpaper ?: "the_art_of_returning"
    val imported=requestedWallpaper=="custom"||requestedWallpaper=="video"
    var lastBuiltIn by remember{mutableStateOf(requestedWallpaper.takeUnless{imported}?:"the_art_of_returning")}
    if(!imported)SideEffect{lastBuiltIn=requestedWallpaper}
    val selectedTheme=LocalAksaraAppearance.current?.state?.theme ?: AksaraThemeState.theme
    if(selectedTheme=="light"||selectedTheme=="dark") {
        val background=if(selectedTheme=="light")AksaraVisualPolicy.lightBackground else Color.Black
        Box(modifier.background(background))
        return
    }
    if(!LocalAksaraMotionLocked.current) {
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
    // Built-in wallpaper assets are local Android resources; display names live in Customize.
    // The live wallpaper on protected literary screens shows its static artwork.
    Image(painterResource(wallpaperResource(if(imported)lastBuiltIn else requestedWallpaper)),null,modifier.fillMaxSize(),contentScale=ContentScale.Crop)
}

/** Packaged artwork resource for a static or live wallpaper id. */
internal fun wallpaperResource(id: String): Int = when (liveWallpaperBase(id)) {
    "ocean" -> R.drawable.aksara_ocean
    "behind_the_rose_wall" -> R.drawable.behind_the_rose_wall
    "moonlight_farewell" -> R.drawable.moonlight_farewell
    "nostalgic_horizon" -> R.drawable.nostalgic_horizon
    "the_apothecarys_rose" -> R.drawable.the_apothecarys_rose
    "the_creation_of_cat" -> R.drawable.the_creation_of_cat
    "the_art_of_returning" -> R.drawable.the_art_of_returning
    "veil_of_clouds" -> R.drawable.veil_of_clouds
    else -> R.drawable.the_art_of_returning
}
