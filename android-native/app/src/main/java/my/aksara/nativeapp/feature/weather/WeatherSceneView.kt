package my.aksara.nativeapp.feature.weather

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin
import my.aksara.nativeapp.core.design.aksaraMotionAllowed

/** Upper sky, lower sky, far land and near land. The upper sky stays dark enough for light text in every condition. */
private class ScenePalette(val high:Color,val low:Color,val far:Color,val near:Color)
private fun palette(condition:SkyCondition,day:Boolean)=when(condition){
    SkyCondition.CLEAR,SkyCondition.UNKNOWN->if(day)ScenePalette(Color(0xFF1F5A6B),Color(0xFFF0B79A),Color(0xFF4E7F7C),Color(0xFF17383A)) else ScenePalette(Color(0xFF0B1220),Color(0xFF33415C),Color(0xFF1C2A3A),Color(0xFF080E16))
    SkyCondition.PARTLY->if(day)ScenePalette(Color(0xFF2B5F70),Color(0xFFDDBFAE),Color(0xFF567F7E),Color(0xFF1B3B3D)) else ScenePalette(Color(0xFF0E1624),Color(0xFF3A4760),Color(0xFF202D3C),Color(0xFF0A1018))
    SkyCondition.CLOUDY->if(day)ScenePalette(Color(0xFF465864),Color(0xFFB9C0BF),Color(0xFF667C7D),Color(0xFF253739)) else ScenePalette(Color(0xFF131A23),Color(0xFF3C4552),Color(0xFF232C37),Color(0xFF0C1117))
    SkyCondition.FOG->if(day)ScenePalette(Color(0xFF58666B),Color(0xFFCBCFCB),Color(0xFF8C9B99),Color(0xFF46585A)) else ScenePalette(Color(0xFF1A2027),Color(0xFF525B64),Color(0xFF39424A),Color(0xFF151A1F))
    SkyCondition.DRIZZLE,SkyCondition.RAIN->if(day)ScenePalette(Color(0xFF2E434F),Color(0xFF8EA3A8),Color(0xFF4C6669),Color(0xFF1A2C30)) else ScenePalette(Color(0xFF0C131B),Color(0xFF2E3B49),Color(0xFF1B2631),Color(0xFF070C11))
    SkyCondition.SNOW->if(day)ScenePalette(Color(0xFF4A6070),Color(0xFFD5DCE0),Color(0xFFB4C2C8),Color(0xFF7F939D)) else ScenePalette(Color(0xFF141D2A),Color(0xFF46546A),Color(0xFF5D6C80),Color(0xFF35424F))
    SkyCondition.THUNDER->if(day)ScenePalette(Color(0xFF282F3E),Color(0xFF77798A),Color(0xFF424A57),Color(0xFF161B23)) else ScenePalette(Color(0xFF0A0D14),Color(0xFF2F3344),Color(0xFF1B202B),Color(0xFF06080C))
}

private fun noise(index:Int,salt:Int):Float {
    var x=index*374761393+salt*668265263
    x=(x xor (x ushr 13))*1274126177
    return ((x xor (x ushr 16)) and 0x7fffffff)/2147483647f
}

/**
 * A native diorama of the selected hour: the sun or moon stands where that hour puts it, grass and clouds lean with the
 * reported wind, and water, snow or fog appear only when reported. The clock runs only while the screen is resumed and
 * motion is allowed; otherwise one still frame carries the same information.
 */
@Composable internal fun WeatherSceneView(scene:WeatherScene,modifier:Modifier=Modifier) {
    val motion=aksaraMotionAllowed()
    val clock=remember{mutableFloatStateOf(12f)}
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    if(motion)LaunchedEffect(lifecycle){
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED){
            var last=0L
            while(true){
                // About 30 updates a second is enough for weather and halves the drawing work.
                val moved=withFrameNanos{now->
                    if(last==0L){last=now;false} else if(now-last>=30_000_000L){clock.floatValue=(clock.floatValue+min(now-last,100_000_000L)/1e9f)%3600f;last=now;true} else false
                }
                // The main thread sleeps until shortly before the next one is due.
                if(moved)kotlinx.coroutines.delay(20L)
            }
        }
    }
    @Composable fun eased(value:Float,label:String)=animateFloatAsState(value,if(motion)tween(700) else snap(),label=label)
    val daylight=eased(scene.daylight,"daylight");val sunX=eased(scene.sunX,"sun x");val sunHeight=eased(scene.sunHeight,"sun height")
    val cloud=eased(scene.cloud,"cloud");val rain=eased(scene.rain,"rain");val snow=eased(scene.snow,"snow");val fog=eased(scene.fog,"fog")
    val wind=eased(scene.wind,"wind");val drift=eased(scene.drift,"drift")
    // Two conditions cross-fade by colour; geometry is shared, so nothing jumps.
    var from by remember{mutableStateOf(scene.condition)}
    var to by remember{mutableStateOf(scene.condition)}
    val blend=remember{androidx.compose.animation.core.Animatable(1f)}
    LaunchedEffect(scene.condition,motion){
        if(scene.condition!=to){from=to;to=scene.condition;blend.snapTo(0f)}
        if(motion)blend.animateTo(1f,tween(700)) else blend.snapTo(1f)
    }
    Canvas(modifier.clearAndSetSemantics{}){
        val light=daylight.value;val mix=blend.value
        fun tone(pick:(ScenePalette)->Color)=lerp(
            lerp(pick(palette(from,false)),pick(palette(from,true)),light),lerp(pick(palette(to,false)),pick(palette(to,true)),light),mix)
        drawScene(clock.floatValue,tone{it.high},tone{it.low},tone{it.far},tone{it.near},light,sunX.value,sunHeight.value,
            cloud.value,rain.value,snow.value,fog.value,wind.value,drift.value,scene.thunder&&motion)
    }
}

private fun DrawScope.drawScene(t:Float,high:Color,low:Color,far:Color,near:Color,light:Float,sunX:Float,sunHeight:Float,
    cloud:Float,rain:Float,snow:Float,fog:Float,wind:Float,drift:Float,thunder:Boolean) {
    val w=size.width;val h=size.height;val unit=min(w,h);val horizon=h*.7f
    drawRect(Brush.verticalGradient(0f to high,.42f to lerp(high,low,.45f),.72f to low,1f to low))
    // Stars, only in a dark and open sky.
    val open=(1f-light)*(1f-cloud)
    if(open>.02f)for(i in 0 until 70){
        val twinkle=.55f+.45f*sin(t*(.6f+noise(i,3))+i)
        drawCircle(Color.White.copy(alpha=open*.8f*twinkle*(.4f+.6f*noise(i,5))),unit*(.0012f+.0022f*noise(i,7)),Offset(noise(i,1)*w,noise(i,2)*horizon*.8f))
    }
    // Sun or moon on the arc of its own hours.
    val body=Offset(w*(.12f+.76f*sunX),horizon-(horizon-h*.2f)*sunHeight)
    val radius=unit*.115f;val veil=1f-cloud*.62f
    val sun=lerp(Color(0xFFE9EDF2),Color(0xFFFFE6D2),light)
    drawCircle(Brush.radialGradient(listOf(sun.copy(alpha=.42f*veil),Color.Transparent),body,radius*(3.4f+.12f*sin(t*.7f))),radius*3.6f,body)
    drawCircle(sun.copy(alpha=.35f+.65f*veil),radius,body)
    if(light<.98f){
        val shade=(1f-light)*(.3f+.7f*veil)
        for(i in 0..3)drawCircle(Color(0xFF9AA6B5).copy(alpha=.32f*shade),radius*(.12f+.09f*i%3),body+Offset(radius*(noise(i,11)-.5f)*1.1f,radius*(noise(i,12)-.5f)*1.1f))
    }
    // Far hills.
    fun ridge(base:Float,height:Float,seed:Float,color:Color)=drawPath(Path().apply{
        moveTo(0f,h);lineTo(0f,base)
        val steps=32
        for(i in 0..steps){val x=i/steps.toFloat();lineTo(w*x,base-height*(.5f+.32f*sin(x*5.3f+seed)+.18f*sin(x*12.7f+seed*2.1f)))}
        lineTo(w,h);close()
    },color)
    ridge(horizon,h*.13f,1.4f,lerp(far,low,.48f))
    ridge(horizon+h*.02f,h*.085f,4.2f,lerp(far,low,.2f))
    // Clouds: three depths of rounded banks that travel with the wind.
    if(cloud>.01f){
        val banks=7
        val body2=lerp(lerp(Color(0xFF3A4656),Color(0xFFF1EEEA),light),lerp(high,low,.35f),(cloud*.62f).coerceIn(0f,1f))
        for(i in 0 until banks){
            val shown=(cloud*banks-i*.8f).coerceIn(0f,1f)
            if(shown<=0f)continue
            val depth=.55f+.45f*noise(i,21);val span=unit*(.34f+.3f*noise(i,22))*depth*1.5f
            val travel=w+span*2.4f
            val speed=unit*(.006f+.06f*abs(drift))*depth*(if(drift<0f)-1f else 1f)
            val x=(((noise(i,23)*travel+t*speed)%travel)+travel)%travel-span*1.2f
            val y=h*(.2f+.3f*noise(i,24))+sin(t*.25f+i)*unit*.006f
            val color=lerp(body2,high,.12f*(i%3)).copy(alpha=shown*(.62f+.3f*depth))
            val puff=Path().apply{
                addRoundRect(androidx.compose.ui.geometry.RoundRect(x-span*.62f,y-span*.1f,x+span*.62f,y+span*.14f,androidx.compose.ui.geometry.CornerRadius(span*.12f)))
                for(k in 0..4){val r=span*(.12f+.14f*sin((k+.6f)/5.2f*PI.toFloat()));addOval(androidx.compose.ui.geometry.Rect(Offset(x+span*(k-2)*.22f,y-r*.42f),r))}
            }
            drawPath(puff,color)
        }
    }
    ridge(horizon+h*.075f,h*.07f,2.7f,far)
    // Still water in front of the hills: it holds the light, and rings show where rain lands.
    val shore=horizon+h*.075f
    drawRect(Brush.verticalGradient(listOf(lerp(low,far,.35f),lerp(high,near,.5f)),shore,h),Offset(0f,shore),Size(w,h-shore))
    for(i in 0 until 9){
        val y=shore+(h-shore)*(.06f+.075f*i);val sway=sin(t*(.7f+wind)+i*1.7f)*unit*.02f
        val half=radius*(.95f-.06f*i)*(.7f+.3f*noise(i,31))
        drawLine(sun.copy(alpha=(.34f-.03f*i).coerceAtLeast(.03f)*veil),Offset(body.x-half+sway,y),Offset(body.x+half+sway,y),unit*.006f,StrokeCap.Round)
    }
    if(rain>.01f){
        for(i in 0 until (26*rain).toInt()){
            val life=(t*(.8f+.5f*noise(i,41))+noise(i,42))%1f
            val cycle=(t*(.8f+.5f*noise(i,41))+noise(i,42)).toInt()
            val at=Offset(noise(i+cycle*31,43)*w,shore+(h-shore)*(.08f+.7f*noise(i+cycle*17,44)))
            val r=unit*.035f*life
            drawOval(Color.White.copy(alpha=.34f*(1f-life)),at-Offset(r,r*.34f),Size(r*2f,r*.68f),style=Stroke(unit*.0024f))
        }
        val length=unit*(.035f+.05f*rain)
        for(i in 0 until (36+170*rain).toInt()){
            val depth=.45f+.55f*noise(i,51)
            val fall=((t*(1.25f+.9f*depth)+noise(i,52))%1f)
            val x=(noise(i,53)*1.5f-.25f)*w+drift*h*.42f*(fall-.5f)
            val y=fall*h*1.05f-length
            drawLine(Color(0xFFDDE8EC).copy(alpha=.16f+.36f*depth),Offset(x,y),Offset(x+drift*length*.9f,y+length*depth),unit*.0036f*depth,StrokeCap.Round)
        }
    }
    if(snow>.01f)for(i in 0 until (40+150*snow).toInt()){
        val depth=.35f+.65f*noise(i,61)
        val fall=(t*(.07f+.09f*depth)+noise(i,62))%1f
        val x=((noise(i,63)+drift*fall*.8f+.03f*sin(t*(.6f+noise(i,64))+i))%1f+1f)%1f
        drawCircle(Color.White.copy(alpha=.4f+.5f*depth),unit*.0065f*depth,Offset(x*w,fall*h))
    }
    // Reeds on the near bank answer the wind: a lean from its speed and a slower gust travelling across them.
    drawPath(Path().apply{
        moveTo(0f,h);lineTo(0f,h*.93f);quadraticTo(w*.28f,h*.885f,w*.55f,h*.945f);quadraticTo(w*.8f,h*.985f,w,h*.93f);lineTo(w,h);close()
    },near)
    val reeds=(w/unit*46).toInt().coerceIn(40,110)
    for(i in 0 until reeds){
        val x=w*(i+noise(i,71))/reeds
        val base=h*(.955f+.03f*noise(i,72));val tall=unit*(.09f+.1f*noise(i,73))
        val gust=sin(t*(1.1f+2.2f*wind)-x/w*5f+noise(i,74)*.8f)
        val lean=tall*(drift*.75f+gust*(.05f+.2f*wind))
        val tip=Offset(x+lean,base-tall*(1f-.22f*abs(drift)))
        drawPath(Path().apply{moveTo(x,base);quadraticTo(x+lean*.18f,base-tall*.6f,tip.x,tip.y)},near,style=Stroke(unit*.0052f,cap=StrokeCap.Round))
        if(i%4==0)drawLine(near,tip,tip+Offset(lean*.12f,-unit*.028f),unit*.0125f,StrokeCap.Round)
    }
    if(fog>.01f)for(i in 0..5){
        val y=horizon-h*.12f+h*.055f*i;val shift=sin(t*.09f*(1f+i*.2f)+i*2f)*w*.1f+drift*w*.05f
        drawRect(Brush.verticalGradient(listOf(Color.Transparent,lerp(low,Color.White,.18f).copy(alpha=.3f*fog),Color.Transparent),y-h*.06f,y+h*.06f),Offset(shift-w*.2f,y-h*.06f),Size(w*1.4f,h*.12f))
    }
    // One soft swell of light every ten seconds or so; never a flicker.
    if(thunder){
        val phase=t%11f
        if(phase<1.3f)drawRect(Brush.verticalGradient(listOf(Color(0xFFDAD9EC).copy(alpha=.26f*sin(phase/1.3f*PI.toFloat())),Color.Transparent),0f,horizon))
    }
    drawRect(Brush.verticalGradient(0f to Color.Black.copy(alpha=.16f),.3f to Color.Transparent))
}
