package my.aksara.nativeapp.feature.splash

import android.app.Activity
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalTime
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import my.aksara.nativeapp.R
import my.aksara.nativeapp.core.design.AksaraText
import my.aksara.nativeapp.core.design.AksaraThemeState
import my.aksara.nativeapp.core.design.LocalAksaraAppearance
import my.aksara.nativeapp.core.design.aksaraAnimationsEnabled
import my.aksara.nativeapp.core.design.aksaraAnimationsWanted
import my.aksara.nativeapp.core.design.uiLabel
import my.aksara.nativeapp.feature.chat.LocalAksaraAccount

/**
 * The way from Android's splash into Chat, once for each start of Aksara.
 *
 * Android's own splash can show one colour and one icon. Bisik is the static product mark while Aksara
 * loads. When the splash steps aside, the same mark stands in the same place, comes alive with a welcome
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
        val still=remember{Animatable(1f)}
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
        LivingMark(modifier,{mark.value},still)
        BoxWithConstraints(modifier.fillMaxSize().graphicsLayer{alpha=mark.value;compositingStrategy=CompositingStrategy.ModulateAlpha}) {
            val room=maxWidth-56.dp
            Box(Modifier.align(Alignment.Center).requiredSize(MARK_DP.dp)) {
                Image(painterResource(R.drawable.bisik_launcher_foreground),null,Modifier.matchParentSize().graphicsLayer{alpha=still.value})
            }
            Box(Modifier.align(Alignment.Center).width(room).padding(top=(2*WORDS_BELOW_DP).dp)
                .graphicsLayer{alpha=words.value;translationY=(1f-words.value)*10.dp.toPx()}) {
                AksaraText(greeting,Modifier.fillMaxWidth(),size=24f,line=32f,weight=600,color=AksaraThemeState.foreground,
                    maxLines=2,overflow=TextOverflow.Ellipsis,textAlign=TextAlign.Center)
            }
        }
    }

    /**
     * Bisik of the header, with the magnifying glass, in a performance as short as the welcome, exactly over the still mark. It moves as soon as Android's
     * splash leaves, and [still] fades out above it. The welcome never waits for it: it ends where the welcome ends, and
     * without it the still mark simply stays. It is drawn and not a view, because a view would keep touches from Chat.
     */
    @Composable private fun LivingMark(modifier:Modifier,shown:()->Float,still:Animatable<Float,*>) {
        val context=LocalContext.current
        var clip by remember{mutableStateOf<AnimatedImageDrawable?>(null)}
        var frame by remember{mutableIntStateOf(0)}
        val coming=remember{Animatable(0f)}
        LaunchedEffect(Unit) {
            if(!aksaraAnimationsWanted(context))return@LaunchedEffect
            val drawable=withContext(Dispatchers.IO){
                runCatching{ImageDecoder.decodeDrawable(ImageDecoder.createSource(context.assets,CLIP)) as? AnimatedImageDrawable}.getOrNull()
            }?:return@LaunchedEffect
            val clock=Handler(Looper.getMainLooper())
            drawable.callback=object:Drawable.Callback{
                override fun invalidateDrawable(who:Drawable){frame++}
                override fun scheduleDrawable(who:Drawable,what:Runnable,time:Long){clock.postAtTime(what,who,time)}
                override fun unscheduleDrawable(who:Drawable,what:Runnable){clock.removeCallbacks(what,who)}
            }
            try {
                drawable.repeatCount=0
                clip=drawable
                withTimeoutOrNull(SPLASH_MS){left.first{it}}
                drawable.start()
                // Below the still mark first, then the still mark goes together with the icon of Android's splash.
                coming.animateTo(1f,tween(SETTLE_MS/2))
                still.animateTo(0f,tween(SETTLE_MS/2))
                awaitCancellation()
            } finally {
                drawable.stop()
                drawable.callback=null
                clock.removeCallbacksAndMessages(null)
                clip=null
            }
        }
        val playing=clip?:return
        Box(modifier.fillMaxSize()) {
            Box(Modifier.align(Alignment.Center).offset(CLIP_X_DP.dp,CLIP_Y_DP.dp).requiredSize(CLIP_DP.dp)
                .graphicsLayer{alpha=shown()*coming.value}
                .drawBehind{
                    frame
                    playing.setBounds(0,0,size.width.roundToInt(),size.height.roundToInt())
                    playing.draw(drawContext.canvas.nativeCanvas)
                })
        }
    }

    /** Android draws the next splash before Aksara runs, so it has to know Light Mode beforehand. */
    @Composable private fun SplashFollowsTheme() {
        val activity=LocalContext.current as? Activity?:return
        val light=LocalAksaraAppearance.current?.state?.theme=="light"
        LaunchedEffect(light){runCatching{activity.splashScreen.setSplashScreenTheme(if(light)R.style.Theme_Aksara_Launch_Light else R.style.Theme_Aksara_Launch)}}
    }
    private const val MARK_DP=288
    private const val CLIP="bisik/Splash.webp"
    /** The size and place at which the clip covers the still mark exactly; printed by tools/living/bisik_brand.py. */
    private const val CLIP_DP=179.6f
    private const val CLIP_X_DP=12.6f
    private const val CLIP_Y_DP=-.1f
    /** From the middle of the window to the middle of the words; the icon fits the shared safe mask. */
    private const val WORDS_BELOW_DP=98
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
