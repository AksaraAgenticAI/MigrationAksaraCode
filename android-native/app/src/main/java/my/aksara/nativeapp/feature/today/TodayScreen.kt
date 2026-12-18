package my.aksara.nativeapp.feature.today

import android.Manifest
import android.content.Context
import android.location.Location
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.BuildConfig
import my.aksara.nativeapp.feature.chat.ChatWallpaper
import my.aksara.nativeapp.feature.chat.AksaraGlassModal
import my.aksara.nativeapp.feature.chat.AksaraDialogHeader
import java.text.NumberFormat
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val todayMuted get()=AksaraUnifiedGlass.secondary
private val todayGold get()=AksaraUnifiedGlass.highlightInk
private val malay=Locale("ms","MY")
private val malaysiaZone=ZoneId.of("Asia/Kuala_Lumpur")
@Composable private fun todayCondition(code:Int)=when(code) {
    0 -> uiLabel("Clear","Cerah")
    1,2 -> uiLabel("Partly cloudy","Sebahagiannya berawan")
    3 -> uiLabel("Cloudy","Berawan")
    45,48 -> uiLabel("Fog","Berkabus")
    51,53,55,56,57 -> uiLabel("Drizzle","Gerimis")
    61,63,65,66,67,80,81,82 -> uiLabel("Rain","Hujan")
    71,73,75,77,85,86 -> uiLabel("Snow","Salji")
    95,96,99 -> uiLabel("Thunderstorm","Ribut petir")
    else -> uiLabel("Weather conditions","Keadaan cuaca")
}

private fun todayCoinArtwork(symbol:String):String=when(symbol.uppercase(Locale.US)) {
    "BTC" -> "btc"
    "ETH" -> "eth"
    "SOL" -> "sol"
    else -> "crypto-market"
}

private fun money(value:Double):String=NumberFormat.getCurrencyInstance(Locale.US).apply {
    maximumFractionDigits=if(value<1.0)4 else 2
}.format(value)

internal fun nextPrayer(prayer:TodayPrayer?,now:LocalTime,english:Boolean=false):Pair<String,String>? {
    if(prayer==null)return null
    val next=prayer.times.firstOrNull { (_,time) ->
        runCatching { LocalTime.parse(time).isAfter(now) }.getOrDefault(false)
    } ?: prayer.nextDaySubuh?.let { "Subuh" to it } ?: return null
    val minutes=Duration.between(now,LocalTime.parse(next.second)).toMinutes()
    val remaining=if(minutes<0)minutes+24L*60L else minutes
    val hours=remaining/60L
    val mins=remaining%60L
    val duration=if(english)listOfNotNull(hours.takeIf{it>0}?.let{"$it "+if(it==1L)"hour" else "hours"},mins.takeIf{it>0||hours==0L}?.let{"$it "+if(it==1L)"minute" else "minutes"}).joinToString(" ") else when {
        hours>0 && mins>0 -> "$hours jam $mins minit"
        hours>0 -> "$hours jam"
        else -> "$mins minit"
    }
    return next.first to duration
}

/** Progress between the previous and next prayer, including the midnight Isyak/Subuh gap. */
internal fun prayerTimelineProgress(prayer:TodayPrayer?, now:LocalTime):Float? {
    val minutes=prayer?.times?.mapNotNull { (_,raw) ->
        runCatching { LocalTime.parse(raw).toSecondOfDay()/60 }.getOrNull()
    }?.sorted() ?: return null
    if(minutes.size<2 || minutes.distinct().size!=minutes.size)return null
    val current=now.toSecondOfDay()/60
    // Before Subuh we cannot know yesterday's Isyak from today's single-day list.
    val previous=minutes.lastOrNull { it<=current } ?: return null
    val tomorrow=prayer.nextDaySubuh?.let { runCatching { LocalTime.parse(it).toSecondOfDay()/60+1440 }.getOrNull() }
    val next=minutes.firstOrNull { it>current } ?: tomorrow ?: return null
    return if(next>previous) ((current-previous).toFloat()/(next-previous)).coerceIn(0f,1f) else null
}


private fun localIsoTime(iso:String):String?=runCatching {
    Instant.parse(iso).atZone(malaysiaZone)
        .format(DateTimeFormatter.ofPattern("dd MMM, HH:mm",malay))
}.getOrNull()

private fun updatedLabel(at:Long?,cached:Boolean,freshness:TodayFreshness=if(cached)TodayFreshness.CACHED else TodayFreshness.LIVE):String {
    val time=at?.let {
        Instant.ofEpochMilli(it).atZone(malaysiaZone)
            .format(DateTimeFormatter.ofPattern("dd MMM, HH:mm",malay))
    } ?: "masa tidak tersedia"
    return when(freshness) {
        TodayFreshness.LIVE -> "Dikemas kini "+time
        TodayFreshness.CACHED -> "Dikemas kini "+time
        TodayFreshness.STALE -> "Data lama • "+time
        TodayFreshness.UNAVAILABLE -> "Data tidak tersedia"
    }
}

/** All five Today tiles use one glass material and the same press interaction. */
@Composable private fun TodayCard(
    modifier:Modifier,label:String,onClick:()->Unit,content:@Composable BoxScope.()->Unit
) {
    AksaraGlassSurface(modifier.aksaraBouncyClick(onClick=onClick).semantics { contentDescription=label },
        radius=19.dp,role=LiquidGlassRole.Row,border=Color.Transparent,content=content)
}

@Composable private fun TodayPending(message:String) {
    AksaraText(message,size=11.5f,line=17f,color=todayMuted)
}
/** The location education sheet is displayed on first entry, never as a surprise OS prompt. */
internal fun shouldShowTodayLocationIntro(active:Boolean,permissionGranted:Boolean,introShown:Boolean):Boolean =
    active && !permissionGranted && !introShown

@Composable internal fun TodayScreen(
    active:Boolean,onBack:()->Unit,
    onDialogVisibilityChange:(Boolean)->Unit={},
    modalBackdrop:HazeState?=null,
    onRefreshActivity:(Boolean)->Unit={}
) {
    val context=LocalContext.current
    val repo=remember(context) { TodayRepository(context) }
    val detailRepo=remember(context) { TodayDetailRepository(context) }
    val permissionPrefs=remember(context) {
        context.getSharedPreferences("aksara_today_v1_permissions",Context.MODE_PRIVATE)
    }
    val zonePrefs=remember(context) {
        context.getSharedPreferences("aksara_today_prayer_zone",Context.MODE_PRIVATE)
    }
    var manualPrayerZone by rememberSaveable {
        mutableStateOf(zonePrefs.getString("manual_zone",null))
    }
    var permissionLocation by remember { mutableStateOf(hasTodayLocationPermission(context)) }
    // Exactly one Today destination: permission or a detail window.
    var detailWindow by remember { mutableStateOf<String?>(null) }
    val showLocationDialog=detailWindow=="location-permission"
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    var resumed by remember(lifecycle){mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))}
    DisposableEffect(lifecycle) {
        val observer=LifecycleEventObserver { _,_->resumed=lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val feedActive=active && resumed
    var gestureMessage by remember { mutableStateOf<String?>(null) }
    val reportRefresh by rememberUpdatedState(onRefreshActivity)
    DisposableEffect(Unit){onDispose{reportRefresh(false)}}
    val reportDialog by rememberUpdatedState(onDialogVisibilityChange)
    LaunchedEffect(active,detailWindow) {
        if(!active)detailWindow=null
        reportDialog(active)
    }
    DisposableEffect(Unit) {
        onDispose { reportDialog(false) }
    }
    fun explainLocation() {
        permissionPrefs.edit().putBoolean("today_all_permissions_intro_shown",true).apply()
        detailWindow="location-permission"
    }
    val backProgress=fluidityBackProgress(enabled=active,animated=aksaraMotionAllowed()) {
        if(detailWindow=="map")detailWindow="weather" else if(detailWindow!=null)detailWindow=null else onBack()
    }
    var epoch by remember { mutableIntStateOf(0) }
    var refreshTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(feedActive) {
        while(feedActive) {
            delay(TodayRefreshCoordinator.ACTIVE_TICK_MS)
            refreshTick++
        }
    }
    // Navigation should re-use each feed's TTL, not turn one manual refresh into
    // a permanent forced-refresh flag on every return to Dashboard.
    var consumedRefreshEpoch by remember { mutableIntStateOf(0) }
    val dashboard=androidx.lifecycle.viewmodel.compose.viewModel<TodayDashboardViewModel>()
    var clock by remember { mutableStateOf(ZonedDateTime.now(malaysiaZone)) }
    val todayPermissionPrompt=rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        permissionLocation=hasTodayLocationPermission(context) ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION]==true ||
            grants[Manifest.permission.ACCESS_FINE_LOCATION]==true
        epoch++
    }
    // Startup owns the automatic permission prompt; the weather card remains a manual retry.
    LaunchedEffect(resumed) {
        if(resumed) permissionLocation=hasTodayLocationPermission(context)
    }

    LaunchedEffect(feedActive,detailWindow) {
        while(feedActive) {
            clock=ZonedDateTime.now(malaysiaZone)
            delay(if(detailWindow=="clock")1_000L else 30_000L)
        }
    }
    LaunchedEffect(feedActive,epoch,refreshTick,permissionLocation,manualPrayerZone,clock.toLocalDate()) {
        if(!feedActive)return@LaunchedEffect
        withFrameNanos { }
        val runEpoch=epoch
        val forceReload=runEpoch>consumedRefreshEpoch
        if(dashboard.prayer?.value?.date?.let{it!=clock.toLocalDate()}==true)dashboard.prayer=null
        consumedRefreshEpoch=runEpoch
        if(forceReload)reportRefresh(true)
        try { kotlinx.coroutines.coroutineScope {
        launch { dashboard.crypto=repo.crypto(force=forceReload) }
        launch { dashboard.github=repo.github(force=forceReload) }
        if(permissionLocation) {
            val now=System.currentTimeMillis()
            val shouldLocate=TodayRefreshCoordinator.needsLocation(
                dashboard.latestLocation,dashboard.lastLocationCheck,now,forceReload)
            if(shouldLocate)dashboard.locating=true
            val previous=dashboard.latestLocation
            val found=if(shouldLocate)withTimeoutOrNull(12_000L) { todayLocation(context) }
                else dashboard.latestLocation
            if(shouldLocate)dashboard.lastLocationCheck=now
            dashboard.locating=false
            dashboard.locationReady=found!=null
            if(found!=null) {
                val moved=previous==null || previous.distanceTo(found)>1500f
                dashboard.latestLocation=found
                if(moved) {
                    dashboard.weather=null
                    if(manualPrayerZone==null)dashboard.prayer=null
                }
                // A cached area belongs to its successful fix, not to the last GPS poll.
                if(dashboard.cityLocation?.distanceTo(found)?.let{it>1500f}==true) {
                    dashboard.city=null
                    dashboard.cityLocation=null
                    dashboard.cityStale=false
                    dashboard.lastCityAttempt=0L
                }
                if(TodayAreaPolicy.shouldResolve(dashboard.city, dashboard.lastCityAttempt, now, shouldLocate, forceReload)) {
                    dashboard.lastCityAttempt=now
                    launch {
                        val resolved=resolveTodayArea(context,found)
                        if(resolved!=null) {
                            dashboard.city=resolved
                            dashboard.cityLocation=Location(found)
                            dashboard.cityStale=false
                        }else{
                            dashboard.cityStale=dashboard.city!=null
                        }
                    }
                }
                launch { dashboard.weather=repo.weather(found,force=forceReload) }
                if(manualPrayerZone==null)
                    launch { dashboard.prayer=repo.prayer(found,force=forceReload) }
            } else if(previous==null) {
                dashboard.clearCity();dashboard.weather=null
                if(manualPrayerZone==null)dashboard.prayer=null
            }
        } else {
            dashboard.latestLocation=null
            dashboard.locationReady=false
            dashboard.clearCity()
            dashboard.weather=null
            if(manualPrayerZone==null)dashboard.prayer=null
        }
        manualPrayerZone?.let { zone ->
            launch { dashboard.prayer=repo.prayerByZone(zone,force=forceReload) }
        }
        } } finally {
            dashboard.locating=false
            if(forceReload&&epoch==runEpoch){gestureMessage=null;reportRefresh(false)}
        }
    }
    // Revoke old coordinate-derived cache once, not on every 60-second poll.
    LaunchedEffect(permissionLocation) {
        if(!permissionLocation) withContext(Dispatchers.IO) {
            context.getSharedPreferences("aksara_today_location",Context.MODE_PRIVATE)
                .edit().clear().apply()
            repo.clearLocationData()
            detailRepo.clearLocationData()
        }
    }
    // Clock ticks should not recreate expensive date/time format patterns.
    val calendarLocale=if(uiLabel("en","ms")=="en")Locale.ENGLISH else malay
    val dateFormatter=remember(calendarLocale) { DateTimeFormatter.ofPattern("EEE, d MMM yyyy",calendarLocale) }
    val timeFormatter=remember { DateTimeFormatter.ofPattern("HH:mm") }
    val dateLabel=remember(clock.toLocalDate(),calendarLocale) { clock.format(dateFormatter) }
    val calendarDay=clock.toLocalDate()
    val holidaysRepo=remember(context){TodayHolidayRepository(context)}
    val holidayLocation=dashboard.latestLocation.takeIf{permissionLocation}
    val holidayLocationUnavailable=uiLabel("Holiday location unavailable","Lokasi cuti belum tersedia")
    val holidayDataUnavailable=uiLabel("Holiday data unavailable","Data cuti belum tersedia")
    val malaysiaEvent by produceState<String>("",feedActive,calendarDay,epoch,calendarLocale,holidayLocation?.latitude,holidayLocation?.longitude){
        value=""
        if(!feedActive)return@produceState
        val state=holidaysRepo.stateOf(context,holidayLocation)
        if(state==null){value=holidayLocationUnavailable;return@produceState}
        val current=holidaysRepo.fetch(calendarDay.year,state)
        var event=nextStateHoliday(current.entries,calendarDay)
        if(event==null && current.entries.isNotEmpty())event=nextStateHoliday(holidaysRepo.fetch(calendarDay.year+1,state).entries,calendarDay)
        value=event?.let{holidayCountdownLabel(it,calendarDay,calendarLocale.language=="en")}
            ?:holidayDataUnavailable
    }
    val prayerNow=clock.toLocalTime()
    val countdown=nextPrayer(dashboard.prayer?.value,prayerNow,calendarLocale.language=="en")
    LaunchedEffect(feedActive, dashboard.weather, dashboard.prayer, permissionLocation, manualPrayerZone) {
        if(feedActive) {
            val weather=dashboard.weather
            val prayer=dashboard.prayer
            val weatherLabel=weather?.value?.takeIf{permissionLocation}?.let{"Cuaca "+it.celsius.toInt()+" °C · cache"}
            val prayerLabel=prayer?.value?.takeIf{permissionLocation||manualPrayerZone!=null}?.let{p->
                p.times.joinToString("  "){it.first+" "+it.second}.take(180)
            }
            withContext(Dispatchers.IO) {
                my.aksara.nativeapp.AksaraTodayWidget.publish(context.applicationContext,weatherLabel,
                    prayerLabel,weather?.updatedAt,prayer?.updatedAt)
            }
        }
    }
    val fallbackBackdrop=remember { HazeState() }
    val wallpaperBackdrop=modalBackdrop ?: fallbackBackdrop
    val flatTheme=aksaraFlatTheme()
    val flatScene=remember { HazeState() }
    val scene=if(flatTheme) flatScene else wallpaperBackdrop
    val detailFocus by aksaraModalFocusProgress(active && detailWindow!=null)
    val imeInsets=WindowInsets.ime
    val density=LocalDensity.current
    val imeOpen by remember(imeInsets,density){derivedStateOf{imeInsets.getBottom(density)>0}}

    CompositionLocalProvider(LocalBackdrop provides wallpaperBackdrop,LocalFluidityEnabled provides true,LocalFluidityIme provides imeOpen) {
        Box(Modifier.fillMaxSize()) {
            // The detail modal samples wallpaper, not dashboard cards.
            if(modalBackdrop==null) ChatWallpaper(Modifier.fillMaxSize().hazeSource(wallpaperBackdrop),ocean=true)
            Box(Modifier.fillMaxSize().then(if(flatTheme && active && (detailWindow!=null || detailFocus>.001f)) Modifier.hazeSource(scene) else Modifier).aksaraModalForeground(!flatTheme && active && (detailWindow!=null || detailFocus>.001f))) {
            val refreshModifier=Modifier.pointerInput(active,detailWindow) {
                if(active && detailWindow==null) {
                    var dragDown=0f
                    val threshold=100.dp.toPx()
                    detectVerticalDragGestures(
                        onDragStart={dragDown=0f},
                        onVerticalDrag={_,delta->dragDown=(dragDown+delta).coerceAtLeast(0f)},
                        onDragEnd={
                            if(dragDown>threshold) {
                                epoch++
                                gestureMessage="Refreshing Data"
                            }
                            dragDown=0f
                        },
                        onDragCancel={dragDown=0f}
                    )
                }
            }
            AksaraGlassModal(onClose={if(detailWindow==null)onBack()},preferredHeight=665.dp,refinedWallpaperOptics=true) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
            val compact=maxHeight<560.dp
            // Keep the ocean full-bleed but bound the card stack; short windows still use their available height.
            Column(Modifier.fillMaxSize().then(refreshModifier)
                .padding(horizontal=15.dp,vertical=if(compact)4.dp else 8.dp),
                verticalArrangement=Arrangement.spacedBy(if(compact)4.dp else 8.dp)) {


                AksaraDialogHeader("Dashboard",onBack=onBack)
                // Dashboard cards: clock, weather, prayer, crypto and GitHub.
                Row(Modifier.fillMaxWidth().weight(if(compact).31f else .26f),
                    horizontalArrangement=Arrangement.spacedBy(if(compact)4.dp else 8.dp)){
                    TodayCard(Modifier.weight(1f).fillMaxHeight(),uiLabel("Clock and calendar","Jam dan kalendar"),onClick={ detailWindow="clock" }) {
                        Column(Modifier.fillMaxSize().padding(horizontal=10.dp,vertical=4.dp),
                            verticalArrangement=Arrangement.Center){
                            AksaraText(clock.format(timeFormatter),size=if(compact)25f else 33f,line=if(compact)29f else 37f,weight=650)
                            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                                AksaraText(dateLabel,Modifier.weight(1f),size=if(compact)9f else 10.2f,line=if(compact)12f else 14f,weight=600,color=todayMuted)
                            }
                            Spacer(Modifier.height(if(compact)3.dp else 6.dp))
                            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                                AksaraText(malaysiaEvent,Modifier.weight(1f),size=if(compact)8f else 9.2f,line=12f,weight=600,color=todayMuted,maxLines=2,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            }
                        }
                    }
                    TodayCard(Modifier.weight(1f).fillMaxHeight(),uiLabel("Weather and location","Cuaca dan lokasi"),onClick={ if(!permissionLocation)explainLocation() else detailWindow="weather" }) {
                        val value=dashboard.weather?.value
                        Column(Modifier.fillMaxSize().padding(horizontal=10.dp,vertical=4.dp),
                            verticalArrangement=Arrangement.Center){
                            if(value!=null&&permissionLocation){
                                AksaraText(String.format(Locale.US,"%.1f°C",value.celsius),size=if(compact)25f else 33f,line=if(compact)29f else 37f,weight=650)
                                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                                    AksaraText((dashboard.city?.let{if(dashboard.cityStale)it+" · "+uiLabel("Cached","Cache")else it}?:uiLabel("Current location","Lokasi semasa")).take(32),Modifier.weight(1f),size=if(compact)9f else 10.2f,line=if(compact)12f else 14f,weight=600,color=todayMuted)
                                }
                                Spacer(Modifier.height(if(compact)3.dp else 6.dp))
                                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                                    AksaraText(todayCondition(value.code)+" · "+String.format(Locale.US,"%.0f",value.windKmh)+uiLabel(" km/h"," km/j"),Modifier.weight(1f),size=if(compact)8f else 9.2f,line=12f,weight=600,color=todayMuted)
                                }
                                if(dashboard.weather?.freshness==TodayFreshness.STALE) AksaraText(uiLabel("Stale data","Data lama"),size=9f,line=11f,color=todayGold)
                            }else{
                                AksaraText(if(!permissionLocation)uiLabel("Allow location","Benarkan lokasi") else if(dashboard.locating)uiLabel("Locating…","Mencari lokasi…") else uiLabel("Weather unavailable","Cuaca tiada"),size=10f,line=13f,color=todayMuted)
                                Spacer(Modifier.height(if(compact)3.dp else 6.dp))
                                AksaraText(uiLabel("Weather and wind","Cuaca dan angin"),size=if(compact)8f else 9.2f,line=12f,color=todayMuted)
                            }
                        }
                    }
                }
                TodayCard(Modifier.fillMaxWidth().weight(if(compact).29f else .33f),uiLabel("Prayer times","Waktu solat"),onClick={ detailWindow="prayer" }) {
                    val value=dashboard.prayer?.value
                    Column(Modifier.fillMaxSize().padding(horizontal=14.dp,vertical=9.dp),
                        verticalArrangement=Arrangement.SpaceEvenly) {
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
                            horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                            AksaraText(uiLabel("Prayer Times","Waktu Solat"),Modifier.weight(1f),
                                size=12.5f,line=16f,weight=600,color=AksaraUnifiedGlass.primary)
                            AksaraText((value?.zone ?: "—") + if(dashboard.prayer?.freshness==TodayFreshness.STALE) uiLabel(" · Stale data"," · Data lama") else "",size=9f,line=12f,color=todayMuted)
                        }
                        if(value!=null) {
                            val prayerOrder=listOf("Subuh","Zohor","Asar","Maghrib","Isyak")
                            val orderedTimes=value.times.filter{it.first in prayerOrder}.sortedBy{prayerOrder.indexOf(it.first)}
                            Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(2.dp)){
                                orderedTimes.forEach { (name,time) ->
                                    val upcoming=name==countdown?.first
                                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                                        AksaraText(name,size=10.4f,line=14f,weight=if(upcoming)600 else 400,
                                            color=if(upcoming)todayGold else AksaraUnifiedGlass.primary)
                                        AksaraText(time,size=10.7f,line=14f,weight=600,
                                            color=if(upcoming)todayGold else todayMuted)
                                    }
                                }
                            }
                        } else TodayPending(if(!permissionLocation && manualPrayerZone==null)
                            uiLabel("Enable location or select a zone in details.","Aktifkan lokasi atau pilih zon dalam butiran.")
                            else if(dashboard.prayer==null)uiLabel("Loading prayer times…","Memuatkan jadual solat…")
                            else uiLabel("Prayer times unavailable. Check the zone or source.","Waktu solat tidak tersedia. Semak zon atau sumber."))
                    }
                }
                TodayCard(Modifier.fillMaxWidth().weight(if(compact).20f else .20f),uiLabel("Crypto market","Pasaran kripto"),onClick={ detailWindow="crypto" }) {
                    Column(Modifier.fillMaxSize().padding(horizontal=if(compact)9.dp else 14.dp,
                        vertical=if(compact)3.dp else 8.dp),
                        verticalArrangement=Arrangement.SpaceEvenly) {
                        AksaraText(uiLabel("Crypto Market · USD","Pasaran Kripto · USD"),size=12.5f,line=16f,
                            weight=600,color=AksaraUnifiedGlass.primary)
                        val coins=dashboard.crypto?.value.orEmpty().associateBy{it.symbol}
                        listOf("BTC","ETH","SOL").forEach { symbol ->
                            val coin=coins[symbol]
                            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                                Row(Modifier.weight(1f),
                                    verticalAlignment=Alignment.CenterVertically,
                                    horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                                    AksaraIcon(todayCoinArtwork(symbol),Modifier.size(13.dp),AksaraUnifiedGlass.primary,directAsset=true,navigationInk=true)
                                    AksaraText(symbol,size=10.5f,line=14f,weight=600)
                                }
                                AksaraText(coin?.usd?.let(::money)?:"—",size=11f,line=15f,weight=600,textAlign=androidx.compose.ui.text.style.TextAlign.End,tabularNums=true)
                                Spacer(Modifier.width(8.dp))
                                val missingPriceDescription=uiLabel("Price change unavailable","Perubahan harga tidak tersedia")
                                if(coin!=null)CryptoChangeText(coin.change24h,Modifier.widthIn(min=40.dp),size=10.4f)
                                else AksaraText("—",Modifier.widthIn(min=40.dp).semantics{contentDescription=missingPriceDescription},size=10.4f,color=todayMuted,textAlign=androidx.compose.ui.text.style.TextAlign.End)
                            }
                        }
                        if(dashboard.crypto?.freshness==TodayFreshness.STALE)AksaraText(updatedLabel(dashboard.crypto?.updatedAt,
                            dashboard.crypto?.fromCache==true,dashboard.crypto?.freshness ?: TodayFreshness.UNAVAILABLE),
                            size=8.6f,line=11f,color=todayMuted)
                    }
                }
                TodayCard(Modifier.fillMaxWidth().weight(if(compact).20f else .21f),"GitHub",onClick={ detailWindow="development" }) {
                    Column(Modifier.fillMaxSize().padding(horizontal=if(compact)9.dp else 14.dp,
                        vertical=if(compact)3.dp else 8.dp),
                        verticalArrangement=Arrangement.SpaceEvenly) {
                        Row(Modifier.fillMaxWidth(),
                            verticalAlignment=Alignment.CenterVertically,
                            horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                            AksaraText(uiLabel("Development Activity","Aktiviti pembangunan"),Modifier.weight(1f),
                                size=12.5f,line=16f,weight=600,color=AksaraUnifiedGlass.primary)
                        }
                        if(dashboard.github?.value!=null) {
                            val commit=dashboard.github!!.value!!
                            AksaraText(commit.dashboardMessage,Modifier.fillMaxWidth(),
                                 size=10.8f,line=14f,weight=600,maxLines=1,softWrap=false,
                                 overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            val ciColor=when(commit.releaseApk) {
                                "Lulus" -> AksaraSemanticColour.success
                                "Gagal" -> AksaraSemanticColour.error
                                "Sedang berjalan" -> AksaraSemanticColour.information
                                else -> todayMuted
                            }
                            val releaseLabel=when(commit.releaseApk){
                                "Lulus"->uiLabel("Passed","Lulus")
                                "Gagal"->uiLabel("Failed","Gagal")
                                "Sedang berjalan"->uiLabel("Running","Sedang berjalan")
                                else->uiStatusLabel(commit.releaseApk)
                            }
                            AksaraText(uiLabel("Release APK: ","APK keluaran: ")+releaseLabel,
                                size=9.5f,line=13f,color=ciColor)
                        } else TodayPending(uiLabel("GitHub activity unavailable.","Aktiviti GitHub belum tersedia."))
                    }
                }
            }
            }
            } // Today modal
            if(active && detailWindow==null && !showLocationDialog && my.aksara.nativeapp.feature.chat.LocalWorkspaceInlineActivity.current) {
                Box(Modifier.align(Alignment.TopCenter).safeDrawingPadding().padding(top=8.dp)) {
                    my.aksara.nativeapp.feature.chat.WorkspaceLiveActivity(false,extra=if(gestureMessage!=null)
                        listOf(my.aksara.nativeapp.feature.chat.WorkspaceActivity("Dashboard","Refreshing Dashboard Data")) else emptyList(),forceVisible=true)
                }
            }
            } // Dashboard scene ends before the overlay.
            AksaraModalFocusLayer(scene,detailFocus,Modifier.fillMaxSize())
            if(active && detailWindow!=null) CompositionLocalProvider(LocalBackdrop provides scene,LocalFluidityBackProgress provides backProgress) {
            if(!showLocationDialog) {
                TodayDetailWindow(
                    kind=detailWindow!!,onClose={detailWindow=if(detailWindow=="map")"weather" else null},clock=clock,
                    weather=dashboard.weather,prayer=dashboard.prayer,
                    coins=dashboard.crypto,github=dashboard.github,
                    location=dashboard.latestLocation,city=dashboard.city?.let{if(dashboard.cityStale)it+" · "+uiLabel("Cached","Cache")else it},detailRepo=detailRepo,
                    onNavigate={ detailWindow=it },
                    onPrayerZoneSelected={ zone ->
                        val selected=zone.takeIf { it.isNotBlank() }
                        if(manualPrayerZone!=selected)dashboard.prayer=null
                        manualPrayerZone=selected
                        zonePrefs.edit().apply {
                            if(selected==null)remove("manual_zone")
                            else putString("manual_zone",selected)
                        }.apply()
                    }
                )
            }else {
                AksaraGlassModal(onClose={ detailWindow=null },preferredHeight=365.dp) {
                    Column(Modifier.fillMaxSize().padding(18.dp),
                        verticalArrangement=Arrangement.spacedBy(11.dp)) {
                        Row(verticalAlignment=Alignment.CenterVertically,
                            horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                            AksaraGlassSurface(Modifier.size(44.dp),radius=999.dp) {
                                AksaraIcon("location",Modifier.align(Alignment.Center).size(23.dp),todayGold)
                            }
                            Column(Modifier.weight(1f)) {
                                AksaraText(uiLabel("Location Permission","Kebenaran Lokasi"),size=17f,weight=600,family=FluidityTypography.dialog)
                            }
                        }
                        AksaraText(uiLabel("Location is used for weather, prayer zones, maps and GPS navigation. Other permissions are requested only when those features are opened.","Lokasi digunakan untuk cuaca, zon solat, peta dan panduan GPS. Kebenaran lain hanya akan diminta apabila fungsi tersebut dibuka."),
                            size=12.5f,line=19f)
                        AksaraText(uiLabel("You may decline permission. Clock, crypto and GitHub still work. Coordinates are sent to weather, prayer and map providers only when location features are used.","Izin boleh ditolak. Jam, kripto dan GitHub masih berfungsi. Koordinat hanya dihantar kepada penyedia cuaca, solat dan peta apabila ciri lokasi digunakan."),
                            size=10.5f,line=17f,color=todayMuted)
                        Spacer(Modifier.weight(1f))
                        Row(Modifier.fillMaxWidth(),
                            horizontalArrangement=Arrangement.spacedBy(9.dp)) {
                            AksaraButton(uiLabel("Not now","Bukan sekarang"),{detailWindow=null},
                                Modifier.weight(1f),height=42.dp,size=10.5f)
                            AksaraButton(uiLabel("Allow location","Benarkan lokasi"),{
                                detailWindow=null
                                todayPermissionPrompt.launch(arrayOf(
                                    Manifest.permission.ACCESS_COARSE_LOCATION,
                                    Manifest.permission.ACCESS_FINE_LOCATION
                                ))
                            },Modifier.weight(1f),height=42.dp,size=10.5f)
                        }
                    }
                }
            }
            } // Single overlay host.
        }
    }
}
