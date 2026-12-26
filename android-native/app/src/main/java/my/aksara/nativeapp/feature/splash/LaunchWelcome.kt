package my.aksara.nativeapp.feature.splash

import android.app.Activity
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalTime
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import my.aksara.nativeapp.R
import my.aksara.nativeapp.core.design.AksaraText
import my.aksara.nativeapp.core.design.AksaraThemeState
import my.aksara.nativeapp.core.design.LocalAksaraAppearance
import my.aksara.nativeapp.core.design.aksaraAnimationsEnabled
import my.aksara.nativeapp.core.design.fallbackWallpaperId
import my.aksara.nativeapp.core.design.liveWallpaperBase
import my.aksara.nativeapp.core.design.uiLabel
import my.aksara.nativeapp.feature.chat.LocalAksaraAccount

/**
 * The way from Android's splash into Chat, once for each start of Aksara.
 *
 * Android's own splash can show one colour and one icon and nothing else; the quill writes the logo there while Aksara
 * loads. When the splash steps aside, the same logo stands at the same place over the living wallpaper with a welcome
 * below it, and then gives way to Chat. Chat is ready underneath the whole time: the first touch reaches it and ends
 * the welcome.
 */
internal object LaunchWelcome {
    private var used=false
    /** 0 while only the wallpaper, the logo and the welcome are drawn, 1 for all of Chat. */
    private var chat by mutableFloatStateOf(1f)
    var showing by mutableStateOf(false)
        private set
    private val left=MutableStateFlow(false)
    private val touched=MutableStateFlow(false)

    /** False for a second window of the same process, for a launch with something to do, and without animations. */
    fun begin(plain:Boolean):Boolean {
        val first=!used
        used=true
        if(!first||!plain||!aksaraAnimationsEnabled())return false
        chat=0f;showing=true
        return true
    }
    /** Android's splash begins to dissolve: what is behind it can be seen from now on. */
    fun splashLeaves(){left.value=true}
    fun end(){touched.value=true}

    /** Everything that is not the wallpaper. Alpha goes to each drawn piece, so that no glass is composed off screen. */
    fun veil():Modifier=if(!showing)Modifier else Modifier.graphicsLayer{alpha=chat;compositingStrategy=CompositingStrategy.ModulateAlpha}
    /** Sees the first touch and consumes nothing. */
    fun watch():Modifier=if(!showing)Modifier else Modifier.pointerInput(Unit){awaitPointerEventScope{awaitPointerEvent(PointerEventPass.Initial);end()}}

    @Composable fun Content(modifier:Modifier=Modifier) {
        SplashFollowsTheme()
        if(!showing)return
        val mark=remember{Animatable(1f)}
        val words=remember{Animatable(0f)}
        LaunchedEffect(Unit) {
            try {
                // Without an answer from Android the logo is on screen already and the welcome goes on by itself.
                withTimeoutOrNull(SPLASH_MS){left.first{it}}
                withTimeoutOrNull(HOLD_MS){coroutineScope{val coming=launch{words.animateTo(1f,tween(WORDS_MS,delayMillis=SETTLE_MS))};touched.first{it};coming.cancel()}}
                coroutineScope{
                    launch{mark.animateTo(0f,tween(LEAVE_MS))}
                    launch{animate(chat,1f,animationSpec=tween(LEAVE_MS)){value,_->chat=value}}
                }
            } finally {
                chat=1f;showing=false
            }
        }
        val name=LocalAksaraAccount.current?.name.orEmpty()
        val greeting=uiLabel(launchGreeting(LocalTime.now().hour,name,true),launchGreeting(LocalTime.now().hour,name,false))
        val look=LocalAksaraAppearance.current?.state
        // The kittens hold the right side of the screen, so the logo moves over to the empty wall.
        val aside=look!=null&&look.theme=="default"&&liveWallpaperBase(look.wallpaper)==fallbackWallpaperId
        // Parchment on black is lost on a bright picture: there the ink of the light logo takes its place.
        val ink=launchInk(AksaraThemeState.isLight,AksaraThemeState.isDefault,AksaraThemeState.wallpaperLuminance)
        BoxWithConstraints(modifier.fillMaxSize().graphicsLayer{alpha=mark.value;compositingStrategy=CompositingStrategy.ModulateAlpha}) {
            val shift=if(aside)maxWidth*KITTENS_SHIFT else 0.dp
            val room=if(aside)maxWidth*KITTENS_ROOM else maxWidth-56.dp
            Box(Modifier.align(Alignment.Center).requiredSize(MARK_DP.dp).graphicsLayer{translationX=-shift.toPx()*words.value}) {
                // The size that Android gives a splash icon, in the middle of the whole window like Android's.
                if(!ink||!AksaraThemeState.isLight)Image(painterResource(R.drawable.aksara_mark_dark),null,Modifier.matchParentSize().graphicsLayer{alpha=if(ink)1f-words.value else 1f})
                if(ink)Image(painterResource(R.drawable.aksara_mark_light),null,Modifier.matchParentSize().graphicsLayer{alpha=if(AksaraThemeState.isLight)1f else words.value})
            }
            Box(Modifier.align(Alignment.Center).width(room).padding(top=(2*WORDS_BELOW_DP).dp)
                .graphicsLayer{alpha=words.value;translationX=-shift.toPx();translationY=(1f-words.value)*10.dp.toPx()}) {
                AksaraText(greeting,Modifier.fillMaxWidth(),size=24f,line=32f,weight=600,color=AksaraThemeState.foreground,
                    maxLines=2,overflow=TextOverflow.Ellipsis,textAlign=TextAlign.Center)
            }
        }
    }

    /** Android draws the next splash before Aksara runs, so it has to know Light Mode beforehand. */
    @Composable private fun SplashFollowsTheme() {
        val activity=LocalContext.current as? Activity?:return
        val light=LocalAksaraAppearance.current?.state?.theme=="light"
        LaunchedEffect(light){runCatching{activity.splashScreen.setSplashScreenTheme(if(light)R.style.Theme_Aksara_Launch_Light else R.style.Theme_Aksara_Launch)}}
    }
    private const val MARK_DP=288
    /** From the middle of the window to the middle of the words: the logo ends 59 dp below the middle. */
    private const val WORDS_BELOW_DP=98
    private const val KITTENS_SHIFT=.21f
    private const val KITTENS_ROOM=.54f
    private const val SPLASH_MS=1_500L
    private const val HOLD_MS=1_500L
    /** Until Android's splash is gone the logo below it does not move: the two are one. */
    private const val SETTLE_MS=360
    private const val WORDS_MS=420
    private const val LEAVE_MS=320
}

/** "Developer" is the name of an account that nobody has named. */
internal fun launchGreeting(hour:Int,name:String,english:Boolean):String {
    val words=when(hour){
        in 0..4->if(english)"Still up" else "Masih berjaga"
        in 5..11->if(english)"Good morning" else "Selamat pagi"
        in 12..13->if(english)"Good afternoon" else "Selamat tengah hari"
        in 14..18->if(english)"Good afternoon" else "Selamat petang"
        else->if(english)"Good evening" else "Selamat malam"
    }
    val called=name.trim().takeUnless{it.isEmpty()||it=="Developer"}
    return words+(called?.let{", $it"}?:"")+if(hour in 0..4)"?" else ""
}

/** True for the dark-ink logo: on Light Mode and on a bright wallpaper. */
internal fun launchInk(light:Boolean,wallpaper:Boolean,luminance:Float):Boolean=light||wallpaper&&luminance>=.28f
