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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import my.aksara.nativeapp.AksaraPermission
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.chat.AksaraGlassModal
import my.aksara.nativeapp.feature.chat.PageRefresh
import my.aksara.nativeapp.feature.chat.RefreshPage
import my.aksara.nativeapp.feature.today.*
import my.aksara.nativeapp.rememberAksaraPermission

/** Keeps the last readings across rotation. Location, caches and their limits stay with the Dashboard's repositories. */
internal class WeatherViewModel:ViewModel() {
    var current by mutableStateOf<TodayFeed<TodayWeather>?>(null)
    var forecast by mutableStateOf<TodayFeed<TodayForecast>?>(null)
    var loading by mutableStateOf(false)
    var located by mutableStateOf<Boolean?>(null)
    private var place:Location?=null
    // Today and this page can ask at the same moment; the second then reads what the first has just stored.
    private val oneAtATime=Mutex()

    /** Whether both readings came back new. */
    suspend fun load(context:Context,dashboard:TodayDashboardViewModel,force:Boolean):Boolean {
        loading=true
        return try {
            val now=System.currentTimeMillis()
            val previous=dashboard.latestLocation
            val found=if(TodayRefreshCoordinator.needsLocation(previous,dashboard.lastLocationCheck,now,force)){
                val fresh=withTimeoutOrNull(12_000L){todayLocation(context)}
                dashboard.lastLocationCheck=now
                fresh?:previous
            } else previous
            located=found!=null
            if(found==null){clear();return false}
            dashboard.latestLocation=found
            read(context,dashboard,found,force)
            live
        } finally { loading=false }
    }
    val live get()=current?.freshness==TodayFreshness.LIVE&&forecast?.freshness==TodayFreshness.LIVE
    /** The readings of a place already found, by this page or by Today. */
    suspend fun read(context:Context,dashboard:TodayDashboardViewModel,found:Location,force:Boolean)=oneAtATime.withLock{
        val now=System.currentTimeMillis()
        loading=true
        try {
            located=true
            if(place?.distanceTo(found)?.let{it>1500f}!=false)clear()
            place=Location(found)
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
    /** Nothing is known about this place. */
    fun clear(){current=null;forecast=null;place=null}
    suspend fun forget(context:Context,dashboard:TodayDashboardViewModel) {
        clear();located=null
        dashboard.latestLocation=null;dashboard.clearCity()
        withContext(Dispatchers.IO){
            context.getSharedPreferences("aksara_today_location",Context.MODE_PRIVATE).edit().clear().apply()
            TodayRepository(context).clearLocationData();TodayDetailRepository(context).clearLocationData()
        }
    }
}

private val ink get()=AksaraThemeState.foreground

/** One group of readings, made of the same glass as a group in Settings. */
@Composable private fun WeatherGroup(modifier:Modifier,radius:Dp=28.dp,content:@Composable BoxScope.()->Unit) =
    AksaraGlassSurface(modifier,radius=radius,border=Color.Transparent,refractionScale=.7f,readable=true,content=content)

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

/** Entry point: an open page over the wallpaper, like Settings. */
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
                if(force)PageRefresh.run{model.load(context,dashboard,true)} else model.load(context,dashboard,false)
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
    val showingNow=index==null||index==nowIndex
    val current=model.current?.value
    val condition=skyCondition(if(showingNow)current?.code?.takeIf{it>=0}?:hour?.code else hour?.code)
    AksaraGlassModal(onClose=onClose,preferredHeight=Dp.Unspecified,open=true){
        RefreshPage(uiLabel("Weather","Cuaca"),onClose,rememberScrollState(),enabled=allowed,onRefresh={refresh++}){
                CurrentReading(Modifier.fillMaxWidth().padding(horizontal=8.dp),dashboard.city,current,hour,showingNow,condition,index?.let{timeline?.time(it)},model,allowed,
                    onAllow={permission.request(true){}},onRetry={refresh++})
                if(timeline!=null&&index!=null)ForecastPanel(Modifier.fillMaxWidth(),timeline,index,nowIndex,clock,metric,{metric=it}){next->chosen=if(next==nowIndex)null else timeline.hour(next)?.time}
        }
    }
}

/** The weather as the first card of Today; the page it opens has the rest. */
@Composable internal fun WeatherSummary(model:WeatherViewModel,city:String?,allowed:Boolean,now:Instant) {
    val timeline=model.forecast?.value?.let{value->remember(value){ForecastTimeline(value)}}
    val hour=timeline?.nowIndex(now)?.let(timeline::hour)
    val current=model.current?.value
    val celsius=current?.celsius?:hour?.celsius
    val today=timeline?.let{line->line.forecast.days.firstOrNull{it.date==line.localNow(now).toLocalDate().toString()}}
    val muted=AksaraUnifiedGlass.secondary
    if(celsius==null)Row(Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        AksaraIcon("weather",Modifier.size(22.dp),AksaraUnifiedGlass.primary,navigationInk=true)
        AksaraText(when{
            !allowed->uiLabel("Tap to see the weather where you are.","Tekan untuk melihat cuaca di tempat anda.")
            model.loading||model.current==null&&model.located!=false->uiLabel("Loading weather…","Memuatkan cuaca…")
            else->uiLabel("Weather unavailable. Tap for details.","Cuaca tidak tersedia. Tekan untuk butiran.")
        },Modifier.weight(1f),size=11.5f,line=17f,color=muted)
    } else Column(Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=12.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            AksaraText(degrees(celsius),size=62f,line=66f,weight=650,tracking=-2f,tabularNums=true)
            Column(Modifier.weight(1f),horizontalAlignment=Alignment.End) {
                AksaraText(conditionLabel(skyCondition(current?.code?.takeIf{it>=0}?:hour?.code)),size=17f,line=22f,weight=650,textAlign=TextAlign.End)
                AksaraText(city?:uiLabel("Current location","Lokasi semasa"),size=11f,line=15f,weight=600,color=muted,textAlign=TextAlign.End)
                if(today!=null)AksaraText(degrees(today.high)+" / "+degrees(today.low),size=12.5f,line=18f,weight=600,tabularNums=true)
                if(listOfNotNull(model.current,model.forecast).any{it.freshness==TodayFreshness.STALE})AksaraText(uiLabel("Stale data","Data lama"),size=10f,line=13f,color=muted)
            }
        }
        // Only what the response holds; a missing reading leaves no empty place.
        val readings=listOfNotNull(
            (today?.rain?:hour?.rain)?.let{"$it%" to uiLabel("Rain","Hujan")},
            (current?.humidity?:hour?.humidity)?.let{"$it%" to uiLabel("Humidity","Kelembapan")},
            (current?.windKmh?:hour?.windKmh)?.let{"${it.roundToInt()} "+uiLabel("km/h","km/j") to uiLabel("Wind","Angin")},
            (current?.feelsLike?:hour?.feels)?.let{degrees(it) to uiLabel("Feels like","Terasa")})
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            readings.forEach{(value,label)->Column(Modifier.weight(1f)) {
                AksaraText(value,size=13.5f,line=18f,weight=650,tabularNums=true,maxLines=1,softWrap=false)
                AksaraText(label,size=10.5f,line=14f,weight=600,color=muted,maxLines=1,softWrap=false)
            }}
        }
        val ahead=timeline?.ahead(now,6)?:IntRange.EMPTY
        if(timeline!=null&&ahead.count()>1)Row(Modifier.fillMaxWidth()) {
            ahead.forEach{index->
                val at=timeline.hour(index);val time=timeline.time(index)
                if(at!=null&&time!=null)Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(3.dp)) {
                    AksaraText(if(index==ahead.first)uiLabel("Now","Kini") else String.format(Locale.US,"%02d",time.hour),size=10.5f,line=14f,weight=600,color=muted,tabularNums=true,maxLines=1)
                    AksaraIcon(skyIcon(skyCondition(at.code),time.hour),Modifier.size(20.dp),AksaraUnifiedGlass.primary)
                    AksaraText(degrees(at.celsius),size=13f,line=17f,weight=650,tabularNums=true,maxLines=1)
                }
            }
        }
    }
}

@Composable private fun CurrentReading(modifier:Modifier,city:String?,current:TodayWeather?,hour:TodayForecastHour?,now:Boolean,
    condition:SkyCondition,time:java.time.LocalDateTime?,model:WeatherViewModel,allowed:Boolean,onAllow:()->Unit,onRetry:()->Unit) {
    val locale=if(uiLabel("en","ms")=="en")Locale.ENGLISH else Locale.forLanguageTag("ms-MY")
    val celsius=if(now)current?.celsius?:hour?.celsius else hour?.celsius
    Column(modifier,verticalArrangement=Arrangement.spacedBy(2.dp)){
        if(celsius!=null){
            AksaraText(city?:uiLabel("Current location","Lokasi semasa"),size=17f,line=23f,weight=600,color=ink)
            AksaraText(if(now)uiLabel("Now","Sekarang") else uiLabel("Forecast","Ramalan")+(time?.format(DateTimeFormatter.ofPattern(" · EEE HH:mm",locale)).orEmpty()),size=13f,line=18f,color=ink)
            AksaraText(degrees(celsius),Modifier.semantics{liveRegion=LiveRegionMode.Polite},size=104f,line=112f,weight=700,color=ink,tracking=-3f,tabularNums=true)
            AksaraText(conditionLabel(condition),size=24f,line=30f,weight=600,color=ink)
            val feels=if(now)current?.feelsLike?:hour?.feels else hour?.feels
            feels?.let{AksaraText(uiLabel("Feels like ","Terasa seperti ")+degrees(it),size=14f,line=20f,color=ink)}
            Spacer(Modifier.height(10.dp))
            @OptIn(ExperimentalLayoutApi::class)
            WeatherGroup(Modifier.fillMaxWidth()){FlowRow(Modifier.padding(horizontal=16.dp,vertical=14.dp),horizontalArrangement=Arrangement.spacedBy(16.dp),verticalArrangement=Arrangement.spacedBy(9.dp)){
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
        AksaraIcon(icon,Modifier.size(15.dp),ink)
        AksaraText(label,size=11f,line=15f,color=ink)
        AksaraText(value,size=12f,line=16f,weight=650,color=ink,tabularNums=true)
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
    if(text.isNotBlank())AksaraText(text,Modifier.widthIn(max=420.dp),size=if(hasReading)12f else 16f,line=if(hasReading)17f else 23f,color=ink)
    if(action!=null){Spacer(Modifier.height(10.dp));WeatherGroup(Modifier.aksaraBouncyClick(onClick=action.second),22.dp){AksaraText(action.first,Modifier.padding(horizontal=18.dp,vertical=13.dp),size=14f,line=18f,weight=600,color=ink)}}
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
    WeatherGroup(modifier){Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
        if(shown!=null&&hours.size>=2){
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                metrics.forEach{option->
                    val active=option==shown
                    Row(Modifier.clip(RoundedCornerShape(13.dp)).background(if(active)ink.copy(alpha=.18f) else Color.Transparent)
                        .aksaraMotionClick(selected=active){onMetric(option)}.heightIn(min=44.dp).padding(horizontal=11.dp),
                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                        AksaraIcon(option.icon,Modifier.size(15.dp),ink)
                        AksaraText(uiLabel(option.english,option.malay),size=12f,line=16f,weight=if(active)650 else 500,color=ink)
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
                Column(Modifier.widthIn(min=68.dp).clip(RoundedCornerShape(17.dp)).background(if(active)ink.copy(alpha=.18f) else Color.Transparent)
                    .aksaraMotionClick(enabled=target!=null,selected=active){target?.let(onHour)}.semantics(mergeDescendants=true){}.padding(horizontal=11.dp,vertical=10.dp),
                    horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(3.dp)){
                    AksaraText(label,size=12f,line=16f,weight=if(active)650 else 500,color=ink)
                    AksaraText(degrees(day.high),size=17f,line=22f,weight=650,color=ink,tabularNums=true)
                    AksaraText(degrees(day.low),size=13f,line=17f,color=ink,tabularNums=true)
                    AksaraText("${day.rain}%",Modifier.semantics{contentDescription="${day.rain}%"},size=11f,line=15f,color=ink,tabularNums=true)
                }
            }
        }
        AksaraText(uiLabel("Open-Meteo forecast. Not an official METMalaysia warning.","Ramalan Open-Meteo. Bukan amaran rasmi METMalaysia."),size=10f,line=14f,color=ink)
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
            AksaraText(text(timeline.hour(index)?.let(metric::value)),size=22f,line=28f,weight=650,color=ink,tabularNums=true)
            AksaraText(hourText,Modifier.weight(1f),size=13f,line=20f,color=ink,tabularNums=true)
            AksaraText(text(present.minOrNull())+" – "+text(present.maxOrNull()),size=12f,line=20f,color=ink,tabularNums=true)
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
                if(value!=null)drawLine(ink.copy(alpha=if(i+range.first==index)1f else .46f),Offset(inset+step*i,bottom),Offset(inset+step*i,minOf(y(value),bottom-1f)),step*.52f,StrokeCap.Butt)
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
                drawPath(fill,Brush.verticalGradient(listOf(ink.copy(alpha=.28f),ink.copy(alpha=.02f)),top,bottom))
                drawPath(line,ink,style=Stroke(2.4.dp.toPx(),cap=StrokeCap.Round,join=StrokeJoin.Round))
            }
            if(nowIndex!=null&&nowIndex in range&&nowIndex!=index)drawCircle(ink.copy(alpha=.6f),2.5.dp.toPx(),Offset(inset+step*(nowIndex-range.first),bottom+4.dp.toPx()))
            val x=inset+step*(index-range.first)
            drawLine(ink.copy(alpha=.5f),Offset(x,top*.4f),Offset(x,bottom),1.dp.toPx())
            values.getOrNull(index-range.first)?.let{if(metric!=WeatherMetric.RAIN){drawCircle(ink,5.6.dp.toPx(),Offset(x,y(it)))}}
        }
        Row(Modifier.fillMaxWidth().padding(horizontal=4.dp).clearAndSetSemantics{},horizontalArrangement=Arrangement.SpaceBetween){
            listOf(0f,.25f,.5f,.75f,1f).forEach{part->
                val at=range.first+((range.last-range.first)*part).roundToInt()
                AksaraText(timeline.time(at)?.format(DateTimeFormatter.ofPattern("HH")).orEmpty(),size=11f,line=15f,color=ink,tabularNums=true)
            }
        }
    }
}
