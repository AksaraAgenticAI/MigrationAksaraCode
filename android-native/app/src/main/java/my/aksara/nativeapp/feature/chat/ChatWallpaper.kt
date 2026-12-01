package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.Image
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ImageBitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.design.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.painterResource
import my.aksara.nativeapp.R

/** Restore the original cinematic Chat background, retaining full-bleed feathering and text contrast. */
@Composable internal fun ChatWallpaper(modifier: Modifier = Modifier, ocean: Boolean = false) {
    if(ocean && !LocalAksaraMotionLocked.current) {
        val appearance=LocalAksaraAppearance.current
        val state=appearance?.state
        if(state?.wallpaper=="midnight") {
            Box(modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF101C2B),Color(0xFF060B12)))))
            return
        }
        if(state?.wallpaper=="custom" && appearance!=null) {
            val photo by produceState<ImageBitmap?>(null,state.revision) {
                value=withContext(Dispatchers.IO){runCatching{BitmapFactory.decodeFile(appearance.photo.absolutePath)?.asImageBitmap()}.getOrNull()}
            }
            if(photo!=null) {
                Box(modifier.fillMaxSize()) {
                    Image(photo!!,null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
                    // A fixed legibility floor, not an exposed glass-physics slider.
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha=.32f)))
                }
                return
            }
        }
    }
    if(ocean) {
        // Source photograph is unmodified. One draw, no duplicate bitmap or offscreen feather layer.
        Image(painterResource(R.drawable.aksara_ocean),null,modifier.fillMaxSize(),contentScale=ContentScale.Crop)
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
                .drawWithContent {
                    drawContent()
                    // Feather the fitted original into its blurred full-bleed extension.
                    drawRect(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            .10f to Color.Transparent,
                            .25f to Color.White,
                            .75f to Color.White,
                            .90f to Color.Transparent,
                            1f to Color.Transparent
                        ),
                        blendMode = BlendMode.DstIn
                    )
                },
            alignment = Alignment.Center, contentScale = ContentScale.Fit)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            0f to Color(0xA0040810), .18f to Color(0x33040810), .55f to Color(0x17040810), .86f to Color(0x47040810), 1f to Color(0xA0040810))))
    }
}
