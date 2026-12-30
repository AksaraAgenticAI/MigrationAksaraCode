package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import my.aksara.nativeapp.core.design.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import my.aksara.nativeapp.R
import dev.chrisbanes.haze.HazeState

// Root-owned sources survive workspace navigation; standalone previews retain local fallbacks.
internal val LocalWorkspaceWallpaperBackdrop=staticCompositionLocalOf<HazeState?>{null}
internal val LocalWorkspaceSceneBackdrop=staticCompositionLocalOf<HazeState?>{null}

/** One static backdrop source; the optical glass continues to sample the original artwork. */
@Composable internal fun ChatWallpaper(modifier: Modifier = Modifier) {
    Box(modifier) {
        val requested=LocalAksaraAppearance.current?.state?.wallpaper ?: defaultWallpaperId
        val imported=requested=="custom"
        var lastBuiltIn by remember { mutableStateOf(requested.takeUnless{imported} ?: fallbackWallpaperId) }
        if(!imported) SideEffect { lastBuiltIn=requested }
        val theme=LocalAksaraAppearance.current?.state?.theme ?: AksaraThemeState.theme
        val surface=Modifier.fillMaxSize()
        if(theme=="light" || theme=="dark") {
            Box(surface.background(if(theme=="light")AksaraVisualPolicy.lightBackground else Color.Black))
        } else {
            val photo=LocalAksaraWallpaperPhoto.current.bitmap
            if(imported && photo!=null && !LocalAksaraMotionLocked.current) {
                Image(photo,null,surface,contentScale=ContentScale.Crop)
            } else {
                StillWallpaper(if(imported)lastBuiltIn else requested,surface)
            }
        }
    }
}

/** Packaged artwork resource for a static or live wallpaper id. */
internal fun wallpaperResource(id: String): Int = when (liveWallpaperBase(id)) {
    "when_the_rain_remembers" -> R.drawable.when_the_rain_remembers
    "rose_in_the_mist" -> R.drawable.rose_in_the_mist
    "a_parliament_of_kittens" -> R.drawable.a_parliament_of_kittens
    else -> R.drawable.the_stillness_of_ivory
}
