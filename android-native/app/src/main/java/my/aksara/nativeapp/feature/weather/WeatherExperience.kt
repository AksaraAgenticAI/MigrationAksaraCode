package my.aksara.nativeapp.feature.weather

import android.content.Context
import android.location.Location
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import my.aksara.nativeapp.AksaraPermission
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.chat.AksaraGlassModal
import my.aksara.nativeapp.feature.library.EditorialAction
import my.aksara.nativeapp.feature.library.EditorialHeader
import my.aksara.nativeapp.feature.today.*
import my.aksara.nativeapp.rememberAksaraPermission

/** Keeps the last readings across rotation. Location, caches and their limits stay with the Dashboard's repositories. */
internal class WeatherViewModel:ViewModel() {
    var current by mutableStateOf<TodayFeed<TodayWeather>?>(null)
    var forecast by mutableStateOf<TodayFeed<TodayForecast>?>(null)
    var loading by mutableStateOf(false)
    var located by mutableStateOf<Boolean?>(null)

    suspend fun load(context:Context,dashboard:TodayDashboardViewModel,force:Boolean) {
        loading=true
        try {
            val now=System.currentTimeMillis()
            val previous=dashboard.latestLocation
            val found=if(TodayRefreshCoordinator.needsLocation(previous,dashboard.lastLocationCheck,now,force)){
                val fresh=withTimeoutOrNull(12_000L){todayLocation(context)}
                dashboard.lastLocationCheck=now
                fresh?:previous
            } else previous
            located=found!=null
            if(found==null){current=null;forecast=null;return}
            if(previous==null||previous.distanceTo(found)>1500f){current=null;forecast=null}
            dashboard.latestLocation=found
            coroutineScope{
                launch{TodayRepository(context).weather(found,force).let{current=it}}
                launch{forecast=TodayDetailRepository(context).forecast(found.latitude,found.longitude,force,maxHours=168)}
                if(TodayAreaPolicy.shouldResolve(dashboard.city,dashboard.lastCityAttempt,now,false,force))launch{
                    dashboard.lastCityAttempt=now
                    resolveTodayArea(context,found)?.let{dashboard.city=it;dashboard.cityLocation=Location(found);dashboard.cityStale=false}
                }
            }
            val feed=current;val reading=feed?.value;val at=feed?.updatedAt
            if(reading!=null&&at!=null)withContext(Dispatchers.IO){my.aksara.nativeapp.AksaraWidgetSnapshot.publishWeather(context,reading,dashboard.city,at)}
        } finally { loading=false }
    }
    suspend fun forget(context:Context,dashboard:TodayDashboardViewModel) {
        current=null;forecast=null;located=null
        dashboard.latestLocation=null;dashboard.clearCity()
        withContext(Dispatchers.IO){
            context.getSharedPreferences("aksara_today_location",Context.MODE_PRIVATE).edit().clear().apply()
            TodayRepository(context).clearLocationData();TodayDetailRepository(context).clearLocationData()
        }
    }
}

private val sceneInk=Color(0xFFF7F8F8)
private val sceneMuted=Color(0xFFD9E0E3)

/** Glass over the live sky. Light and Dark keep a dark panel, because the sky's own light ink is written on it. */
@Composable private fun SkyGlass(modifier:Modifier,radius:Dp,content:@Composable BoxScope.()->Unit) =
    AksaraGlassSurface(modifier,radius=radius,role=LiquidGlassRole.Floating,
        surfaceTint=if(AksaraThemeState.isDefault)null else Color(0xFF0C1418).copy(alpha=.72f),content=content)

@Composable private fun conditionLabel(condition:SkyCondition)=when(condition){
    SkyCondition.CLEAR->uiLabel("Clear","Cerah")
    SkyCondition.PARTLY->uiLabel("Partly cloudy","Sebahagiannya berawan")
    SkyCondition.CLOUDY->uiLabel("Cloudy","Berawan")
    SkyCondition.FOG->uiLabel("Fog","Berkabus")
    SkyCondition.DRIZZLE->uiLabel("Drizzle","Gerimis")
    SkyCondition.RAIN->uiLabel("Rain","Hujan")
    SkyCondition.SNOW->uiLabel("Snow","Salji")
    SkyCondition.THUNDER->uiLabel("Thunderstorm","Ribut petir")
    SkyCondition.UNKNOWN->uiLabel("Weather","Cuaca")
}

private fun degrees(value:Double)="${value.roundToInt()}°"

/** Entry point: a full-size weather surface in the shared modal shell. */
@Composable internal fun WeatherExperience(onClose:()->Unit) {
    val context=LocalContext.current.applicationContext
    val dashboard=viewModel<TodayDashboardViewModel>()
    val model=viewModel<WeatherViewModel>()
    val permission=rememberAksaraPermission(AksaraPermission.LOCATION)
    val allowed=permission.granted
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    var refresh by remember{mutableIntStateOf(0)}
    var served by remember{mutableIntStateOf(0)}
    var clock by remember{mutableStateOf(Instant.now())}
    LaunchedEffect(allowed,refresh,lifecycle){
        if(!allowed){model.forget(context,dashboard);return@LaunchedEffect}
        // Each repository keeps its own refresh interval, so this tick costs nothing while data is fresh.
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED){
            while(true){
                clock=Instant.now()
                val force=refresh>served;served=refresh
                model.load(context,dashboard,force)
                delay(TodayRefreshCoordinator.ACTIVE_TICK_MS)
            }
        }
    }
    val forecast=model.forecast?.value
    val timeline=remember(forecast){forecast?.let(::ForecastTimeline)}
    val nowIndex=timeline?.nowIndex(clock)
    // Kept as the hour itself, so a new forecast or a rotation still shows the hour that was chosen.
    var chosen by rememberSaveable{mutableStateOf<String?>(null)}
    var metric by rememberSaveable{mutableStateOf(WeatherMetric.TEMPERATURE)}
    val index=timeline?.let{line->line.forecast.hours.indexOfFirst{it.time==chosen}.takeIf{it>=0}?:nowIndex?:0}
    val hour=index?.let{timeline.hour(it)}
    val day=index?.let{timeline.forecast.days.getOrNull(timeline.dayOf(it))}
    val showingNow=index==null||index==nowIndex
    val current=model.current?.value
    val minute=if(showingNow)(timeline?.localNow(clock)?:java.time.LocalDateTime.ofInstant(clock,ZoneId.systemDefault())).let{it.hour*60+it.minute} else index?.let{timeline?.time(it)}?.let{it.hour*60}?:720
    val code=if(showingNow)current?.code?.takeIf{it>=0}?:hour?.code else hour?.code
    val scene=weatherScene(code,minute,hour?.isDay,day?.sunrise,day?.sunset,if(showingNow)current?.windKmh?:hour?.windKmh else hour?.windKmh,hour?.windFrom,hour?.rainMm)
    AksaraGlassModal(onClose=onClose,preferredHeight=Dp.Unspecified,expanded=true){
        val sky=rememberHazeState()
        WeatherSceneView(scene,Modifier.matchParentSize().hazeSource(sky))
        CompositionLocalProvider(LocalBackdrop provides sky){
        BoxWithConstraints(Modifier.fillMaxSize()){
            val body=maxHeight-56.dp
            val wide=maxWidth>maxHeight&&maxWidth>=560.dp||maxWidth>=840.dp
            val readings:@Composable (Modifier)->Unit={modifier->
                CurrentReading(modifier,dashboard.city,current,hour,showingNow,scene.condition,index?.let{timeline?.time(it)},model,allowed,
                    onAllow={permission.request(true){}},onRetry={refresh++})
            }
            val panel:@Composable (Modifier)->Unit={modifier->
                if(timeline!=null&&index!=null)ForecastPanel(modifier,timeline,index,nowIndex,clock,metric,{metric=it}){next->chosen=if(next==nowIndex)null else timeline.hour(next)?.time}
            }
            Column(Modifier.fillMaxSize()){
                SceneHeader(onClose,model.loading,allowed){refresh++}
                if(wide)Row(Modifier.fillMaxSize().padding(horizontal=20.dp),horizontalArrangement=Arrangement.spacedBy(24.dp)){
                    Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(bottom=16.dp)){readings(Modifier.fillMaxWidth())}
                    Column(Modifier.weight(1.15f).widthIn(max=620.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(bottom=16.dp),verticalArrangement=Arrangement.Bottom){panel(Modifier.fillMaxWidth())}
                }else{
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())){
                        // The scene stays open between the reading and the forecast; both scroll when the window or type is too large.
                        Column(Modifier.fillMaxWidth().heightIn(min=body),verticalArrangement=Arrangement.SpaceBetween){
                            readings(Modifier.fillMaxWidth().padding(horizontal=20.dp))
                            Spacer(Modifier.height(24.dp))
                            panel(Modifier.fillMaxWidth().padding(horizontal=12.dp).padding(bottom=12.dp))
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable private fun SceneHeader(onClose:()->Unit,loading:Boolean,allowed:Boolean,onRefresh:()->Unit) {
    EditorialHeader(uiLabel("Weather","Cuaca"),onClose,Modifier.padding(horizontal=8.dp),closeModal=true,ink=sceneInk){
        EditorialAction("refresh",if(loading)uiLabel("Refreshing","Sedang memuat semula") else uiLabel("Refresh","Muat semula"),onRefresh,enabled=allowed&&!loading,ink=sceneInk)
    }
}

@Composable private fun CurrentReading(modifier:Modifier,city:String?,current:TodayWeather?,hour:TodayForecastHour?,now:Boolean,
    condition:SkyCondition,time:java.time.LocalDateTime?,model:WeatherViewModel,allowed:Boolean,onAllow:()->Unit,onRetry:()->Unit) {
    val locale=if(uiLabel("en","ms")=="en")Locale.ENGLISH else Locale.forLanguageTag("ms-MY")
    val celsius=if(now)current?.celsius?:hour?.celsius else hour?.celsius
    Column(modifier,verticalArrangement=Arrangement.spacedBy(2.dp)){
        if(celsius!=null){
            AksaraText(city?:uiLabel("Current location","Lokasi semasa"),size=17f,line=23f,weight=600,color=sceneInk)
            AksaraText(if(now)uiLabel("Now","Sekarang") else uiLabel("Forecast","Ramalan")+(time?.format(DateTimeFormatter.ofPattern(" · EEE HH:mm",locale)).orEmpty()),size=13f,line=18f,color=sceneMuted)
            AksaraText(degrees(celsius),Modifier.semantics{liveRegion=LiveRegionMode.Polite},size=104f,line=112f,weight=700,color=sceneInk,tracking=-3f,tabularNums=true)
            AksaraText(conditionLabel(condition),size=24f,line=30f,weight=600,color=sceneInk)
            val feels=if(now)current?.feelsLike?:hour?.feels else hour?.feels
            feels?.let{AksaraText(uiLabel("Feels like ","Terasa seperti ")+degrees(it),size=14f,line=20f,color=sceneMuted)}
            Spacer(Modifier.height(10.dp))
            @OptIn(ExperimentalLayoutApi::class)
            SkyGlass(Modifier,22.dp){FlowRow(Modifier.padding(horizontal=14.dp,vertical=11.dp),horizontalArrangement=Arrangement.spacedBy(16.dp),verticalArrangement=Arrangement.spacedBy(9.dp)){
                hour?.rain?.let{Reading("rain-drops",uiLabel("Rain chance","Kebarangkalian hujan"),"$it%")}
                hour?.rainMm?.takeIf{it>0.0}?.let{Reading("ink-drop",uiLabel("Rainfall","Jumlah hujan"),String.format(Locale.US,"%.1f mm",it))}
                (if(now)current?.windKmh?:hour?.windKmh else hour?.windKmh)?.let{Reading("wind",uiLabel("Wind","Angin"),"${it.roundToInt()} "+uiLabel("km/h","km/j"))}
                hour?.gustKmh?.let{Reading("wind",uiLabel("Gusts","Angin kencang"),"${it.roundToInt()} "+uiLabel("km/h","km/j"))}
                hour?.uv?.takeIf{it>0.0}?.let{Reading("uv-index","UV",String.format(Locale.US,"%.0f",it))}
                (if(now)current?.humidity?:hour?.humidity else hour?.humidity)?.let{Reading("ink-drop",uiLabel("Humidity","Kelembapan"),"$it%")}
            }}
            Spacer(Modifier.height(8.dp))
        }
        FeedNotice(model,allowed,celsius!=null,locale,onAllow,onRetry)
    }
}

@Composable private fun Reading(icon:String,label:String,value:String) {
    Row(Modifier.semantics(mergeDescendants=true){},
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)){
        AksaraIcon(icon,Modifier.size(15.dp),sceneInk)
        AksaraText(label,size=11f,line=15f,color=sceneMuted)
        AksaraText(value,size=12f,line=16f,weight=650,color=sceneInk,tabularNums=true)
    }
}

/** Says exactly which reading is missing or old, and offers only the action that can help. */
@Composable private fun FeedNotice(model:WeatherViewModel,allowed:Boolean,hasReading:Boolean,locale:Locale,onAllow:()->Unit,onRetry:()->Unit) {
    val feeds=listOfNotNull(model.current,model.forecast)
    val stale=feeds.filter{it.freshness==TodayFreshness.STALE}
    val oldest=(stale.ifEmpty{feeds.filter{it.value!=null}}).mapNotNull{it.updatedAt}.minOrNull()
    val time=oldest?.let{Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM HH:mm",locale))}
    val text=when{
        !allowed->uiLabel("Allow location to see the weather where you are. Coordinates are rounded and sent to Open-Meteo only.","Benarkan lokasi untuk melihat cuaca di tempat anda. Koordinat dibundarkan dan dihantar kepada Open-Meteo sahaja.")
        !hasReading&&model.loading||!hasReading&&model.located==null->uiLabel("Loading weather…","Memuatkan cuaca…")
        model.located==false->uiLabel("Your location is not available. Turn on Location in Android, then try again.","Lokasi anda tidak tersedia. Hidupkan Lokasi dalam Android, kemudian cuba lagi.")
        !hasReading->uiLabel("The weather source could not be reached and nothing is saved for this place.","Sumber cuaca tidak dapat dihubungi dan tiada data tersimpan untuk tempat ini.")
        stale.isNotEmpty()->uiLabel("Offline copy from ","Salinan luar talian dari ")+(time?:uiLabel("an unknown time","masa tidak diketahui"))+uiLabel(". The source could not be reached.",". Sumber tidak dapat dihubungi.")
        model.forecast?.value==null&&!model.loading->uiLabel("The forecast is not available right now.","Ramalan tidak tersedia buat masa ini.")
        else->time?.let{uiLabel("Updated ","Dikemas kini ")+it}.orEmpty()
    }
    val action=when{
        !allowed->uiLabel("Allow location","Benarkan lokasi") to onAllow
        !model.loading&&(model.located==false||!hasReading&&model.located!=null||stale.isNotEmpty())->uiLabel("Try again","Cuba lagi") to onRetry
        else->null
    }
    if(text.isNotBlank())AksaraText(text,Modifier.widthIn(max=420.dp),size=if(hasReading)12f else 16f,line=if(hasReading)17f else 23f,color=if(hasReading)sceneMuted else sceneInk)
    if(action!=null){Spacer(Modifier.height(10.dp));SkyGlass(Modifier.aksaraBouncyClick(onClick=action.second),22.dp){AksaraText(action.first,Modifier.padding(horizontal=18.dp,vertical=13.dp),size=14f,line=18f,weight=600,color=sceneInk)}}
}

@Composable private fun ForecastPanel(modifier:Modifier,timeline:ForecastTimeline,index:Int,nowIndex:Int?,clock:Instant,metric:WeatherMetric,
    onMetric:(WeatherMetric)->Unit,onHour:(Int)->Unit) {
    val dayIndex=timeline.dayOf(index)
    val range=timeline.forecast.days.getOrNull(dayIndex)?.let{timeline.hoursOf(it.date)}?:IntRange.EMPTY
    val hours=range.mapNotNull(timeline::hour)
    val metrics=remember(hours){availableMetrics(hours)}
    val shown=if(metric in metrics)metric else metrics.firstOrNull()
    val locale=if(uiLabel("en","ms")=="en")Locale.ENGLISH else Locale.forLanguageTag("ms-MY")
    val todayText=uiLabel("Today","Hari ini")
    SkyGlass(modifier,26.dp){Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
        if(shown!=null&&hours.size>=2){
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                metrics.forEach{option->
                    val active=option==shown
                    Row(Modifier.clip(RoundedCornerShape(13.dp)).background(if(active)sceneInk.copy(alpha=.18f) else Color.Transparent)
                        .aksaraMotionClick(selected=active){onMetric(option)}.heightIn(min=44.dp).padding(horizontal=11.dp),
                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                        AksaraIcon(option.icon,Modifier.size(15.dp),sceneInk)
                        AksaraText(uiLabel(option.english,option.malay),size=12f,line=16f,weight=if(active)650 else 500,color=sceneInk)
                    }
                }
            }
            HourScrubber(timeline,range,index,nowIndex,shown,onHour)
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
            timeline.forecast.days.forEachIndexed{position,day->
                val target=timeline.openDay(position,index,nowIndex)
                val active=position==dayIndex
                val label=dayLabel(day.date,timeline.localNow(clock).toLocalDate(),locale,todayText)
                Column(Modifier.widthIn(min=68.dp).clip(RoundedCornerShape(17.dp)).background(if(active)sceneInk.copy(alpha=.18f) else Color.Transparent)
                    .aksaraMotionClick(enabled=target!=null,selected=active){target?.let(onHour)}.semantics(mergeDescendants=true){}.padding(horizontal=11.dp,vertical=10.dp),
                    horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(3.dp)){
                    AksaraText(label,size=12f,line=16f,weight=if(active)650 else 500,color=sceneInk)
                    AksaraText(degrees(day.high),size=17f,line=22f,weight=650,color=sceneInk,tabularNums=true)
                    AksaraText(degrees(day.low),size=13f,line=17f,color=sceneMuted,tabularNums=true)
                    AksaraText("${day.rain}%",Modifier.semantics{contentDescription="${day.rain}%"},size=11f,line=15f,color=sceneMuted,tabularNums=true)
                }
            }
        }
        AksaraText(uiLabel("Open-Meteo forecast. Not an official METMalaysia warning.","Ramalan Open-Meteo. Bukan amaran rasmi METMalaysia."),size=10f,line=14f,color=sceneMuted)
    }}
}

/** One day of real hourly samples. Drag or tap to choose an hour; TalkBack and keyboards move it in steps. */
@Composable private fun HourScrubber(timeline:ForecastTimeline,range:IntRange,index:Int,nowIndex:Int?,metric:WeatherMetric,onHour:(Int)->Unit) {
    val hours=range.mapNotNull(timeline::hour)
    val values=hours.map(metric::value)
    val present=values.filterNotNull()
    val (low,high)=metric.bounds(present)
    val view=LocalView.current
    val latest by rememberUpdatedState(onHour)
    val chosen by rememberUpdatedState(index)
    val unit=if(metric==WeatherMetric.WIND)uiLabel(" km/h"," km/j") else metric.unit
    fun text(value:Double?)=if(value==null)"" else "${value.roundToInt()}$unit"
    val hourText=timeline.time(index)?.format(DateTimeFormatter.ofPattern("HH:mm")).orEmpty()
    val name=uiLabel(metric.english,metric.malay)
    fun choose(next:Int){if(next!=chosen){AksaraHaptics.play(view,AksaraHapticEvent.SLIDER_TICK);latest(next)}}
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(6.dp)){
        Row(Modifier.fillMaxWidth().padding(horizontal=4.dp),verticalAlignment=Alignment.Bottom,horizontalArrangement=Arrangement.spacedBy(8.dp)){
            AksaraText(text(timeline.hour(index)?.let(metric::value)),size=22f,line=28f,weight=650,color=sceneInk,tabularNums=true)
            AksaraText(hourText,Modifier.weight(1f),size=13f,line=20f,color=sceneMuted,tabularNums=true)
            AksaraText(text(present.minOrNull())+" – "+text(present.maxOrNull()),size=12f,line=20f,color=sceneMuted,tabularNums=true)
        }
        Canvas(Modifier.fillMaxWidth().height(96.dp)
            .semantics{
                contentDescription=name
                stateDescription=hourText+", "+text(timeline.hour(index)?.let(metric::value))
                progressBarRangeInfo=ProgressBarRangeInfo((index-range.first).toFloat(),0f..(range.last-range.first).toFloat(),(range.last-range.first-1).coerceAtLeast(0))
                setProgress{target->choose((range.first+target.roundToInt()).coerceIn(range.first,range.last));true}
            }
            .pointerInput(range,metric){
                val inset=8.dp.toPx()
                fun at(x:Float)=scrubIndex(x-inset,size.width-inset*2,range)
                awaitEachGesture{
                    val down=awaitFirstDown()
                    // Horizontal movement scrubs; a vertical one still scrolls the page.
                    val drag=awaitHorizontalTouchSlopOrCancellation(down.id){change,_->change.consume();choose(at(change.position.x))}
                    if(drag!=null)horizontalDrag(drag.id){change->if(change.positionChange()!=Offset.Zero)change.consume();choose(at(change.position.x))}
                    else if(currentEvent.changes.none{it.pressed})choose(at(down.position.x))
                }
            }){
            val inset=8.dp.toPx();val top=10.dp.toPx();val bottom=size.height-8.dp.toPx()
            val step=if(values.size>1)(size.width-inset*2)/(values.size-1) else 0f
            fun y(value:Double)=(bottom-(bottom-top)*((value-low)/(high-low).coerceAtLeast(.001))).toFloat()
            if(metric==WeatherMetric.RAIN)values.forEachIndexed{i,value->
                if(value!=null)drawLine(sceneInk.copy(alpha=if(i+range.first==index)1f else .46f),Offset(inset+step*i,bottom),Offset(inset+step*i,minOf(y(value),bottom-1f)),step*.52f,StrokeCap.Butt)
            }else{
                val line=Path();val fill=Path();var open=false;var last=0f
                values.forEachIndexed{i,value->
                    val x=inset+step*i
                    if(value==null){if(open){fill.lineTo(last,bottom);fill.close()};open=false}
                    else{
                        if(!open){line.moveTo(x,y(value));fill.moveTo(x,bottom);fill.lineTo(x,y(value));open=true} else {line.lineTo(x,y(value));fill.lineTo(x,y(value))}
                        last=x
                    }
                }
                if(open){fill.lineTo(last,bottom);fill.close()}
                drawPath(fill,Brush.verticalGradient(listOf(sceneInk.copy(alpha=.28f),sceneInk.copy(alpha=.02f)),top,bottom))
                drawPath(line,sceneInk,style=Stroke(2.4.dp.toPx(),cap=StrokeCap.Round,join=StrokeJoin.Round))
            }
            if(nowIndex!=null&&nowIndex in range&&nowIndex!=index)drawCircle(sceneInk.copy(alpha=.6f),2.5.dp.toPx(),Offset(inset+step*(nowIndex-range.first),bottom+4.dp.toPx()))
            val x=inset+step*(index-range.first)
            drawLine(sceneInk.copy(alpha=.5f),Offset(x,top*.4f),Offset(x,bottom),1.dp.toPx())
            values.getOrNull(index-range.first)?.let{if(metric!=WeatherMetric.RAIN){drawCircle(Color(0xFF0C1418),7.dp.toPx(),Offset(x,y(it)));drawCircle(sceneInk,4.6.dp.toPx(),Offset(x,y(it)))}}
        }
        Row(Modifier.fillMaxWidth().padding(horizontal=4.dp).clearAndSetSemantics{},horizontalArrangement=Arrangement.SpaceBetween){
            listOf(0f,.25f,.5f,.75f,1f).forEach{part->
                val at=range.first+((range.last-range.first)*part).roundToInt()
                AksaraText(timeline.time(at)?.format(DateTimeFormatter.ofPattern("HH")).orEmpty(),size=11f,line=15f,color=sceneMuted,tabularNums=true)
            }
        }
    }
}
