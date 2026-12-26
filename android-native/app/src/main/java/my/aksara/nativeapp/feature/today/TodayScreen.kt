package my.aksara.nativeapp.feature.today

import my.aksara.nativeapp.AksaraPermission
import my.aksara.nativeapp.rememberAksaraPermission
import android.content.Context
import android.location.Location
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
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
import my.aksara.nativeapp.feature.chat.ChatWallpaper
import my.aksara.nativeapp.feature.chat.AksaraGlassModal
import my.aksara.nativeapp.feature.chat.AksaraDialogHeader
import my.aksara.nativeapp.feature.weather.WeatherExperience
import my.aksara.nativeapp.feature.weather.WeatherSummary
import my.aksara.nativeapp.feature.weather.WeatherViewModel
import java.text.NumberFormat
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val todayMuted get()=AksaraUnifiedGlass.secondary
private val todayHighlight get()=AksaraUnifiedGlass.highlightInk
private val malay=Locale("ms","MY")
private val malaysiaZone=ZoneId.of("Asia/Kuala_Lumpur")
private fun todayCoinArtwork(symbol:String):String=when(symbol.uppercase(Locale.US)) {
    "BTC" -> "btc"
    "ETH" -> "eth"
    "SOL" -> "sol"
    else -> "crypto-market"
}

private fun money(value:Double):String=NumberFormat.getCurrencyInstance(Locale.US).apply {
    maximumFractionDigits=when{value<1.0->4;value<1000.0->2;else->0}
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

private fun updatedLabel(at:Long?,cached:Boolean,freshness:TodayFreshness=if(cached)TodayFreshness.CACHED else TodayFreshness.LIVE):String {
    val time=at?.let {
        Instant.ofEpochMilli(it).atZone(malaysiaZone)
            .format(DateTimeFormatter.ofPattern("dd MMM, HH:mm",malay))
    } ?: "time unavailable"
    return when(freshness) {
        TodayFreshness.LIVE -> "Dikemas kini "+time
        TodayFreshness.CACHED -> "Dikemas kini "+time
        TodayFreshness.STALE -> "Data lama • "+time
        TodayFreshness.UNAVAILABLE -> "Data unavailable"
    }
}

/** All Today tiles use one glass material and the same press interaction. */
@Composable private fun TodayCard(
    modifier:Modifier,label:String,onClick:()->Unit,content:@Composable BoxScope.()->Unit
) {
    AksaraGlassSurface(modifier.aksaraBouncyClick(onClick=onClick).semantics { contentDescription=label },
        radius=19.dp,role=LiquidGlassRole.Row,border=Color.Transparent,content=content)
}

/** One prayer on the line of the day. The next one is larger and says how long is left. */
@Composable private fun PrayerRow(name:String,time:String,remaining:String?,before:Boolean,after:Boolean) {
    val next=remaining!=null
    val ink=AksaraUnifiedGlass.primary
    val line=ink.copy(alpha=.30f)
    val height=(if(next)44.dp else 32.dp)*LocalDensity.current.fontScale.coerceAtLeast(1f)
    Row(Modifier.fillMaxWidth().height(height),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Canvas(Modifier.width(14.dp).fillMaxHeight()) {
            if(before)drawLine(line,Offset(center.x,0f),center,2.dp.toPx())
            if(after)drawLine(line,center,Offset(center.x,size.height),2.dp.toPx())
            drawCircle(ink,(if(next)6.dp else 3.5.dp).toPx())
        }
        AksaraText(time,Modifier.widthIn(min=78.dp),size=if(next)25f else 15f,line=if(next)31f else 19f,weight=if(next)650 else 600,tabularNums=true)
        Column {
            AksaraText(name,size=if(next)14f else 12.5f,line=17f,weight=if(next)650 else 500)
            if(remaining!=null)AksaraText(uiLabel("in $remaining","$remaining lagi"),size=11f,line=15f,weight=600,color=todayMuted)
        }
    }
}

@Composable private fun TodayPending(message:String) {
    AksaraText(message,size=11.5f,line=17f,color=todayMuted)
}

@Composable internal fun TodayScreen(
    active:Boolean,onBack:()->Unit,
    onDialogVisibilityChange:(Boolean)->Unit={},
    modalBackdrop:HazeState?=null,
    onRefreshActivity:(Boolean)->Unit={}
) {
    val context=LocalContext.current
    val repo=remember(context) { TodayRepository(context) }
    val detailRepo=remember(context) { TodayDetailRepository(context) }
    val zonePrefs=remember(context) {
        context.getSharedPreferences("aksara_today_prayer_zone",Context.MODE_PRIVATE)
    }
    var manualPrayerZone by rememberSaveable {
        mutableStateOf(zonePrefs.getString("manual_zone",null))
    }
    var permissionLocation by remember { mutableStateOf(hasTodayLocationPermission(context)) }
    // Exactly one Today destination: permission or a detail window.
    var detailWindow by rememberSaveable {
        mutableStateOf<String?>(null)
    }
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
    fun closeDetail() {
        detailWindow=null
    }
    val backProgress=fluidityBackProgress(enabled=active,animated=aksaraMotionAllowed()) {
        if(detailWindow!=null)closeDetail() else onBack()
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
    // a permanent forced-refresh flag on every return to Today.
    var consumedRefreshEpoch by remember { mutableIntStateOf(0) }
    val dashboard=androidx.lifecycle.viewmodel.compose.viewModel<TodayDashboardViewModel>()
    val weather=androidx.lifecycle.viewmodel.compose.viewModel<WeatherViewModel>()
    var clock by remember { mutableStateOf(ZonedDateTime.now(malaysiaZone)) }
    val todayLocationPermission=rememberAksaraPermission(AksaraPermission.LOCATION)
    LaunchedEffect(resumed) {
        if(resumed) permissionLocation=hasTodayLocationPermission(context)
    }

    LaunchedEffect(feedActive) {
        while(feedActive) {
            clock=ZonedDateTime.now(malaysiaZone)
            delay(30_000L)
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
        if(permissionLocation) {
            val now=System.currentTimeMillis()
            val shouldLocate=TodayRefreshCoordinator.needsLocation(
                dashboard.latestLocation,dashboard.lastLocationCheck,now,forceReload)
            val previous=dashboard.latestLocation
            val found=if(shouldLocate)withTimeoutOrNull(12_000L) { todayLocation(context) }
                else dashboard.latestLocation
            if(shouldLocate)dashboard.lastLocationCheck=now
            if(found!=null) {
                val moved=previous==null || previous.distanceTo(found)>1500f
                dashboard.latestLocation=found
                if(moved&&manualPrayerZone==null)dashboard.prayer=null
                // Weather shares this position; an area name belongs only to the fix it was found for.
                if(dashboard.cityLocation?.distanceTo(found)?.let{it>1500f}==true)dashboard.clearCity()
                if(manualPrayerZone==null)
                    launch { dashboard.prayer=repo.prayer(found,force=forceReload) }
                launch { weather.read(context,dashboard,found,forceReload) }
            } else if(previous==null) {
                weather.clear();weather.located=false
                dashboard.clearCity()
                if(manualPrayerZone==null)dashboard.prayer=null
            }
        } else {
            dashboard.latestLocation=null
            dashboard.clearCity()
            weather.clear();weather.located=null
            if(manualPrayerZone==null)dashboard.prayer=null
        }
        manualPrayerZone?.let { zone ->
            launch { dashboard.prayer=repo.prayerByZone(zone,force=forceReload) }
        }
        } } finally {
            if(forceReload&&epoch==runEpoch){gestureMessage=null;reportRefresh(false)}
        }
    }
    // Revoke old coordinate-derived cache once, not on every 60-second poll.
    LaunchedEffect(permissionLocation) {
        if(!permissionLocation) withContext(Dispatchers.IO) {
            context.getSharedPreferences("aksara_today_location",Context.MODE_PRIVATE)
                .edit().clear().apply()
            repo.clearLocationData(manualPrayerZone)
            detailRepo.clearLocationData()
        }
    }
    val calendarLocale=if(uiLabel("en","ms")=="en")Locale.ENGLISH else malay
    val calendarDay=clock.toLocalDate()
    val holidaysRepo=remember(context){TodayHolidayRepository(context)}
    val holidayLocation=dashboard.latestLocation.takeIf{permissionLocation}
    val holidayLocationUnavailable=uiLabel("Holiday location unavailable","Lokasi cuti belum tersedia")
    val holidayDataUnavailable=uiLabel("Holiday data unavailable","Data cuti belum tersedia")
    val malaysiaEvent by produceState("" to "",feedActive,calendarDay,epoch,calendarLocale,holidayLocation?.latitude,holidayLocation?.longitude){
        value="" to ""
        if(!feedActive)return@produceState
        val state=holidaysRepo.stateOf(context,holidayLocation)
        if(state==null){value=holidayLocationUnavailable to "";return@produceState}
        val current=holidaysRepo.fetch(calendarDay.year,state)
        var event=nextStateHoliday(current.entries,calendarDay)
        if(event==null && current.entries.isNotEmpty())event=nextStateHoliday(holidaysRepo.fetch(calendarDay.year+1,state).entries,calendarDay)
        value=event?.let{localizedHolidayName(it.name,calendarLocale.language=="en") to holidayCountdown(it,calendarDay,calendarLocale.language=="en")}
            ?:(holidayDataUnavailable to "")
    }
    val prayerNow=clock.toLocalTime()
    val countdown=nextPrayer(dashboard.prayer?.value,prayerNow,calendarLocale.language=="en")
    LaunchedEffect(feedActive,dashboard.prayer,permissionLocation,manualPrayerZone) {
        val prayer=dashboard.prayer?.value
        if(feedActive&&prayer!=null&&(permissionLocation||manualPrayerZone!=null))
            withContext(Dispatchers.IO){my.aksara.nativeapp.AksaraWidgetSnapshot.publishPrayer(context.applicationContext,prayer)}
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
            if(modalBackdrop==null) ChatWallpaper(Modifier.fillMaxSize().hazeSource(wallpaperBackdrop))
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
            AksaraGlassModal(onClose={if(detailWindow==null)onBack()},preferredHeight=androidx.compose.ui.unit.Dp.Unspecified,refinedWallpaperOptics=true) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
            // The cards keep their own height. A window too low for them scrolls; otherwise a pull down refreshes.
            val scrolls=maxHeight<640.dp*LocalDensity.current.fontScale.coerceAtLeast(1f)
            Column(Modifier.fillMaxWidth().then(if(scrolls)Modifier.verticalScroll(rememberScrollState()) else refreshModifier)
                .padding(start=12.dp,end=12.dp,top=8.dp,bottom=12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                AksaraDialogHeader(uiLabel("Today","Hari Ini"),onBack=onBack)
                TodayCard(Modifier.fillMaxWidth(),uiLabel("Weather","Cuaca"),onClick={detailWindow="weather"}) {
                    WeatherSummary(weather,dashboard.city,permissionLocation,clock.toInstant())
                }
                TodayCard(Modifier.fillMaxWidth(),uiLabel("Prayer times","Waktu solat"),onClick={
                    // Without a zone the page has nothing to show yet, so it first says why location helps.
                    detailWindow=if(!permissionLocation&&manualPrayerZone==null)"location-permission" else "prayer"
                }) {
                    val value=dashboard.prayer?.value
                    Column(Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                        AksaraText(uiLabel("Prayer Times","Waktu Solat"),size=12.5f,line=16f,weight=600,color=AksaraUnifiedGlass.primary)
                        if(value!=null) {
                            val prayerOrder=listOf("Subuh","Zohor","Asar","Maghrib","Isyak")
                            val orderedTimes=value.times.filter{it.first in prayerOrder}.sortedBy{prayerOrder.indexOf(it.first)}
                            Column(Modifier.fillMaxWidth()) {
                                orderedTimes.forEachIndexed { index,(name,time) ->
                                    val upcoming=name==countdown?.first
                                    // After Isyak the next prayer is tomorrow's Subuh, which has its own time.
                                    val shown=if(upcoming&&prayerNow.toString().take(5)>=time)value.nextDaySubuh?:time else time
                                    PrayerRow(name,shown,if(upcoming)countdown?.second else null,index>0,index<orderedTimes.lastIndex)
                                }
                            }
                            AksaraText(uiLabel("Zone ","Zon ")+value.zone+if(dashboard.prayer?.freshness==TodayFreshness.STALE) uiLabel(" · Stale data"," · Data lama") else "",size=10f,line=13f,color=todayMuted)
                        } else TodayPending(if(!permissionLocation && manualPrayerZone==null)
                            uiLabel("Tap to allow location or choose a zone.","Tekan untuk benarkan lokasi atau pilih zon.")
                            else if(dashboard.prayer==null)uiLabel("Loading prayer times…","Memuatkan jadual solat…")
                            else uiLabel("Prayer times unavailable. Check the zone or source.","Waktu solat tidak tersedia. Semak zon atau sumber."))
                    }
                }
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    TodayCard(Modifier.weight(1f).fillMaxHeight(),uiLabel("Calendar","Kalendar"),onClick={ detailWindow="calendar" }) {
                        Column(Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=12.dp),verticalArrangement=Arrangement.spacedBy(2.dp)) {
                            AksaraText(calendarDay.format(DateTimeFormatter.ofPattern("EEE · MMMM",calendarLocale)),size=11f,line=15f,weight=600,color=todayMuted)
                            AksaraText(calendarDay.dayOfMonth.toString(),size=30f,line=36f,weight=650,tabularNums=true)
                            dashboard.prayer?.value?.hijri?.takeIf{it.isNotBlank()}?.let{AksaraText(formatDashboardHijri(it),size=11f,line=15f,weight=600,color=todayMuted)}
                        }
                    }
                    TodayCard(Modifier.weight(1f).fillMaxHeight(),uiLabel("Next public holiday","Cuti umum seterusnya"),onClick={ detailWindow="calendar" }) {
                        Column(Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=12.dp),verticalArrangement=Arrangement.spacedBy(2.dp)) {
                            val (event,remaining)=malaysiaEvent
                            AksaraText(uiLabel("Next holiday","Cuti seterusnya"),size=11f,line=15f,weight=600,color=todayMuted)
                            AksaraText(event,size=if(remaining.isEmpty())11f else 15f,line=if(remaining.isEmpty())15f else 19f,weight=650,maxLines=2,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            if(remaining.isNotEmpty())AksaraText(remaining,size=11f,line=15f,weight=600,color=todayMuted)
                        }
                    }
                }
                TodayCard(Modifier.fillMaxWidth(),uiLabel("Crypto market","Pasaran kripto"),onClick={ detailWindow="crypto" }) {
                    Column(Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        AksaraText(uiLabel("Crypto Market · USD","Pasaran Kripto · USD"),size=12.5f,line=16f,
                            weight=600,color=AksaraUnifiedGlass.primary)
                        val coins=dashboard.crypto?.value.orEmpty().associateBy{it.symbol}
                        val missingPriceDescription=uiLabel("Price change unavailable","Perubahan harga tidak tersedia")
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            listOf("BTC","ETH","SOL").forEach { symbol ->
                                val coin=coins[symbol]
                                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                                        AksaraIcon(todayCoinArtwork(symbol),Modifier.size(13.dp),AksaraUnifiedGlass.primary,directAsset=true,navigationInk=true)
                                        AksaraText(symbol,size=11f,line=15f,weight=600,color=todayMuted)
                                    }
                                    AksaraText(coin?.usd?.let(::money)?:"—",size=15f,line=19f,weight=650,tabularNums=true,maxLines=1,softWrap=false)
                                    if(coin!=null)CryptoChangeText(coin.change24h,size=10.5f)
                                    else AksaraText("—",Modifier.semantics{contentDescription=missingPriceDescription},size=10.5f,color=todayMuted)
                                }
                            }
                        }
                        if(dashboard.crypto?.freshness==TodayFreshness.STALE)AksaraText(updatedLabel(dashboard.crypto?.updatedAt,
                            dashboard.crypto?.fromCache==true,dashboard.crypto?.freshness ?: TodayFreshness.UNAVAILABLE),
                            size=10f,line=13f,color=todayMuted)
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
            } // Today scene ends before the overlay.
            AksaraModalFocusLayer(scene,detailFocus,Modifier.fillMaxSize())
            if(active && detailWindow!=null) CompositionLocalProvider(LocalBackdrop provides scene,LocalFluidityBackProgress provides backProgress) {
            if(detailWindow=="weather")WeatherExperience(onClose={closeDetail()})
            else if(!showLocationDialog) {
                TodayDetailWindow(
                    kind=detailWindow!!,onClose={closeDetail()},clock=clock,
                    prayer=dashboard.prayer,coins=dashboard.crypto,
                    location=dashboard.latestLocation,detailRepo=detailRepo,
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
                AksaraGlassModal(onClose={ closeDetail() },preferredHeight=androidx.compose.ui.unit.Dp.Unspecified) {
                    my.aksara.nativeapp.feature.chat.AksaraModalPages(Modifier.fillMaxWidth().padding(18.dp),
                        verticalArrangement=Arrangement.spacedBy(11.dp)) {
                        Row(verticalAlignment=Alignment.CenterVertically,
                            horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                            AksaraGlassSurface(Modifier.size(44.dp),radius=999.dp) {
                                AksaraIcon("location",Modifier.align(Alignment.Center).size(23.dp),todayHighlight)
                            }
                            Column(Modifier.weight(1f)) {
                                AksaraText(uiLabel("Location Permission","Kebenaran Lokasi"),size=17f,weight=600,family=FluidityTypography.dialog)
                            }
                        }
                        AksaraText(uiLabel("Location finds your prayer zone and the public holidays of your state, and the weather.","Lokasi digunakan untuk mencari zon solat, cuti umum negeri anda, dan cuaca."),
                            size=12.5f,line=19f)
                        AksaraText(uiLabel("You may decline: choose a prayer zone by hand, and the crypto market still works. Coordinates are sent only to the prayer zone and weather services, when they are used.","Izin boleh ditolak: pilih zon solat sendiri, dan pasaran kripto masih berfungsi. Koordinat dihantar hanya kepada servis zon solat dan cuaca, apabila digunakan."),
                            size=10.5f,line=17f,color=todayMuted)
                        Row(Modifier.fillMaxWidth(),
                            horizontalArrangement=Arrangement.spacedBy(9.dp)) {
                            AksaraButton(uiLabel("Choose a zone","Pilih zon"),{detailWindow="prayer"},
                                Modifier.weight(1f),height=42.dp,size=10.5f)
                            AksaraButton(uiLabel("Allow location","Benarkan lokasi"),{
                                detailWindow=null
                                todayLocationPermission.request(true) {
                                    permissionLocation=hasTodayLocationPermission(context)
                                    epoch++
                                }
                            },Modifier.weight(1f),height=42.dp,size=10.5f)
                        }
                    }
                }
            }
            } // Single overlay host.
        }
    }
}
