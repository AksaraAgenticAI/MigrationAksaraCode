package my.aksara.nativeapp.feature.today

import android.Manifest
import android.content.Context
import android.location.Geocoder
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

private val todayMuted=AksaraUnifiedGlass.secondary
private val todayGold=AksaraUnifiedGlass.accent
private val malay=Locale("ms","MY")
private val malaysiaZone=ZoneId.of("Asia/Kuala_Lumpur")
private fun todayCondition(code:Int)=when(code) {
    0 -> "Cerah"
    1,2 -> "Sebahagiannya berawan"
    3 -> "Berawan"
    45,48 -> "Berkabus"
    51,53,55,56,57 -> "Gerimis"
    61,63,65,66,67,80,81,82 -> "Hujan"
    71,73,75,77,85,86 -> "Salji"
    95,96,99 -> "Ribut petir"
    else -> "Keadaan cuaca"
}

private fun todayCoinGlyph(symbol:String):String=when(symbol.uppercase(Locale.US)) {
    "BTC" -> "₿"
    "ETH" -> "Ξ"
    "SOL" -> "◎"
    else -> "●"
}

private fun money(value:Double):String=NumberFormat.getCurrencyInstance(Locale.US).apply {
    maximumFractionDigits=if(value<1.0)4 else 2
}.format(value)

internal fun nextPrayer(prayer:TodayPrayer?,now:LocalTime):Pair<String,String>? {
    if(prayer==null)return null
    val next=prayer.times.firstOrNull { (_,time) ->
        runCatching { LocalTime.parse(time).isAfter(now) }.getOrDefault(false)
    } ?: prayer.nextDaySubuh?.let { "Subuh" to it } ?: return null
    val minutes=Duration.between(now,LocalTime.parse(next.second)).toMinutes()
    val remaining=if(minutes<0)minutes+24L*60L else minutes
    val hours=remaining/60L
    val mins=remaining%60L
    val duration=when {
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

@Suppress("DEPRECATION")
private fun resolveCity(context:Context,location:Location):String? {
    if(!Geocoder.isPresent())return null
    return runCatching {
        val place=Geocoder(context,malay).getFromLocation(location.latitude,location.longitude,1)
            ?.firstOrNull()
        listOf(place?.locality,place?.subAdminArea,place?.subLocality)
            .firstOrNull { !it.isNullOrBlank() }
    }.getOrNull()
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

/** All six Today tiles use one glass material and the same press interaction. */
@Composable private fun TodayCard(
    modifier:Modifier,label:String,onClick:()->Unit,content:@Composable BoxScope.()->Unit
) {
    AksaraGlassSurface(modifier.aksaraBouncyClick(onClick=onClick).semantics { contentDescription=label },
        radius=19.dp,role=LiquidGlassRole.Floating,border=Color.Transparent,content=content)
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
    memoryEnabled:Boolean=false,onTutorialTry:(String)->Unit={},tutorialProviders:List<Pair<String,String>> = emptyList(),
    modalBackdrop:HazeState?=null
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
    // Exactly one Today destination: permission, tutorial, or a detail window.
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
    LaunchedEffect(gestureMessage) {
        if(gestureMessage!=null) {
            delay(1_800L)
            gestureMessage=null
        }
    }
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
    // Tutorial owns its inner back stack. Never install two active back handlers.
    val backProgress=fluidityBackProgress(enabled=active && detailWindow!="tutorial",animated=aksaraMotionAllowed()) {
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
        val forceReload=epoch>consumedRefreshEpoch
        if(dashboard.prayer?.value?.date?.let{it!=clock.toLocalDate()}==true)dashboard.prayer=null
        consumedRefreshEpoch=epoch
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
                    dashboard.city=null
                    dashboard.weather=null
                    if(manualPrayerZone==null)dashboard.prayer=null
                    launch { dashboard.city=withContext(Dispatchers.IO) { resolveCity(context,found) } }
                }
                launch { dashboard.weather=repo.weather(found,force=forceReload) }
                if(manualPrayerZone==null)
                    launch { dashboard.prayer=repo.prayer(found,force=forceReload) }
            } else if(previous==null) {
                dashboard.city=null;dashboard.weather=null
                if(manualPrayerZone==null)dashboard.prayer=null
            }
        } else {
            dashboard.latestLocation=null
            dashboard.locationReady=false
            dashboard.city=null
            dashboard.weather=null
            if(manualPrayerZone==null)dashboard.prayer=null
        }
        manualPrayerZone?.let { zone ->
            launch { dashboard.prayer=repo.prayerByZone(zone,force=forceReload) }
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
    val dateFormatter=remember { DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy",malay) }
    val timeFormatter=remember { DateTimeFormatter.ofPattern("HH:mm") }
    val dateLabel=remember(clock.toLocalDate()) { clock.format(dateFormatter) }
    val calendarDay=clock.toLocalDate()
    val malaysiaEvent by produceState<String>("Memuat kalendar Malaysia…",feedActive,calendarDay,epoch){
        if(!feedActive)return@produceState
        val local=withContext(Dispatchers.IO) { MalaysiaCalendarEvents.deviceEvents(context,calendarDay) }
        val localNext=MalaysiaCalendarEvents.next(local,calendarDay)
        val feed=if(localNext==null)detailRepo.malaysiaCalendar(force=epoch>0)else null
        val event=localNext?:MalaysiaCalendarEvents.next(feed?.value.orEmpty(),calendarDay)
        value=when{
            event!=null->(if(event.date==calendarDay)"Hari ini: " else event.date.format(DateTimeFormatter.ofPattern("d MMM",malay))+" · ")+event.title.take(56)+(if(feed?.freshness==TodayFreshness.STALE)" · cache" else "")
            feed?.value==null->"Kalendar Malaysia belum tersedia"
            else->"Tiada acara akan datang dalam sumber"
        }
    }
    val prayerNow=clock.toLocalTime()
    val countdown=nextPrayer(dashboard.prayer?.value,prayerNow)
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
    val scene=remember { HazeState() }
    val imeInsets=WindowInsets.ime
    val density=LocalDensity.current
    val imeOpen by remember(imeInsets,density){derivedStateOf{imeInsets.getBottom(density)>0}}

    CompositionLocalProvider(LocalBackdrop provides wallpaperBackdrop,LocalFluidityEnabled provides true,LocalFluidityIme provides imeOpen) {
        Box(Modifier.fillMaxSize()) {
            // Capture the dashboard only when a modal needs it; never capture its own overlay.
            Box(Modifier.fillMaxSize().then(if(active && detailWindow!=null)Modifier.hazeSource(scene) else Modifier)) {
            if(modalBackdrop==null) ChatWallpaper(Modifier.fillMaxSize().hazeSource(wallpaperBackdrop),ocean=true)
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
                                gestureMessage="Menyegarkan data…"
                            }
                            dragDown=0f
                        },
                        onDragCancel={dragDown=0f}
                    )
                }
            }
            AksaraGlassModal(onClose={if(detailWindow==null)onBack()},preferredHeight=665.dp) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
            val compact=maxHeight<560.dp
            // Keep the ocean full-bleed but bound the card stack; short windows still use their available height.
            Column(Modifier.fillMaxSize().then(refreshModifier)
                .padding(horizontal=15.dp,vertical=if(compact)4.dp else 8.dp),
                verticalArrangement=Arrangement.spacedBy(if(compact)4.dp else 8.dp)) {


                AksaraDialogHeader("Dashboard",onBack=onBack)
                // Six cards in five rows. Clock and weather are independent side-by-side glass surfaces.
                TodayCard(Modifier.fillMaxWidth().weight(if(compact).15f else .11f),"Aksara AI Tutorial",onClick={ detailWindow="tutorial" }) {
                    Row(Modifier.fillMaxSize().padding(horizontal=14.dp,vertical=4.dp),
                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                        TutorialIcon("start",Modifier.size(if(compact)24.dp else 30.dp),uiIconAccent())
                        Column(Modifier.weight(1f)){
                            AksaraText(TutorialRegistry.TITLE,size=if(compact)12.5f else 15f,line=if(compact)15f else 19f,weight=600,color=AksaraUnifiedGlass.primary)
                            AksaraText(TutorialRegistry.SUBTITLE,size=if(compact)9f else 11f,line=if(compact)12f else 15f,color=todayMuted)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().weight(if(compact).26f else .23f),
                    horizontalArrangement=Arrangement.spacedBy(if(compact)4.dp else 8.dp)){
                    TodayCard(Modifier.weight(1f).fillMaxHeight(),"Jam dan kalendar",onClick={ detailWindow="clock" }) {
                        Column(Modifier.fillMaxSize().padding(horizontal=10.dp,vertical=4.dp),
                            verticalArrangement=Arrangement.Center){
                            AksaraText(clock.format(timeFormatter),size=if(compact)25f else 33f,line=if(compact)29f else 37f,weight=650)
                            AksaraText(if(compact)clock.format(DateTimeFormatter.ofPattern("d MMM yyyy",malay))else dateLabel,
                                size=if(compact)9f else 10.2f,line=if(compact)12f else 14f,color=todayMuted)
                            Spacer(Modifier.height(if(compact)3.dp else 6.dp))
                            AksaraText(malaysiaEvent,size=if(compact)8f else 9.5f,line=12f,color=todayMuted)
                        }
                    }
                    TodayCard(Modifier.weight(1f).fillMaxHeight(),"Cuaca dan lokasi",onClick={ if(!permissionLocation)explainLocation() else detailWindow="weather" }) {
                        val value=dashboard.weather?.value
                        Column(Modifier.fillMaxSize().padding(horizontal=10.dp,vertical=4.dp),
                            verticalArrangement=Arrangement.Center){
                            if(value!=null&&permissionLocation){
                                Spacer(Modifier.height(if(compact)2.dp else 4.dp))
                                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                                    AksaraText(String.format(Locale.US,"%.1f°C",value.celsius),Modifier.weight(1f),size=if(compact)18f else 23f,line=if(compact)22f else 28f,weight=600)
                                    AksaraIcon("location",Modifier.size(12.dp),todayGold)
                                }
                                AksaraText((dashboard.city?:"Lokasi semasa").take(38),size=9.5f,line=12f,color=todayMuted)
                                if(!compact){
                                    Spacer(Modifier.height(3.dp))
                                    AksaraText(todayCondition(value.code)+" · "+String.format(Locale.US,"%.0f km/j",value.windKmh),size=9.2f,line=12f,color=todayMuted)
                                }
                                if(dashboard.weather?.freshness==TodayFreshness.STALE) AksaraText(uiLabel("Stale data","Data lama"),size=9f,line=11f,color=todayGold)
                            }else AksaraText(if(!permissionLocation)"Benarkan lokasi" else if(dashboard.locating)"Mencari lokasi…" else "Cuaca tiada",size=10f,line=13f,color=todayMuted)
                        }
                    }
                }
                TodayCard(Modifier.fillMaxWidth().weight(if(compact).25f else .29f),"Waktu solat",onClick={ detailWindow="prayer" }) {
                    val value=dashboard.prayer?.value
                    Column(Modifier.fillMaxSize().padding(horizontal=14.dp,vertical=9.dp),
                        verticalArrangement=Arrangement.SpaceEvenly) {
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
                            horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                            AksaraText(uiLabel("Prayer Times","Waktu Solat"),Modifier.weight(1f),
                                size=12.5f,line=16f,weight=600,color=AksaraUnifiedGlass.primary)
                            AksaraText((value?.zone ?: "—") + if(dashboard.prayer?.freshness==TodayFreshness.STALE) " · Cache lama" else "",size=9f,line=12f,color=todayMuted)
                        }
                        if(value!=null) {
                            if(!compact && value.hijri.isNotBlank())AksaraText(value.hijri,
                                size=9.4f,line=12f,color=todayMuted)
                            // Two columns keep the compact dashboard readable without a full-height stack.
                            value.times.chunked(2).forEach { row ->
                                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                    row.forEach { (name,time) ->
                                        val upcoming=name==countdown?.first
                                        Row(Modifier.weight(1f),horizontalArrangement=Arrangement.SpaceBetween) {
                                            AksaraText(name,size=10.4f,line=14f,weight=if(upcoming)600 else 400,
                                                color=if(upcoming)todayGold else AksaraUnifiedGlass.primary)
                                            AksaraText(time,size=10.7f,line=14f,weight=600,
                                                color=if(upcoming)todayGold else todayMuted)
                                        }
                                    }
                                }
                            }
                        } else TodayPending(if(!permissionLocation && manualPrayerZone==null)
                            "Aktifkan lokasi atau pilih zon dalam butiran."
                            else if(dashboard.prayer==null)"Memuatkan jadual solat…"
                            else "Waktu solat tidak tersedia. Semak zon atau sumber.")
                    }
                }
                TodayCard(Modifier.fillMaxWidth().weight(if(compact).17f else .18f),"Pasaran kripto",onClick={ detailWindow="crypto" }) {
                    Column(Modifier.fillMaxSize().padding(horizontal=if(compact)9.dp else 14.dp,
                        vertical=if(compact)3.dp else 8.dp),
                        verticalArrangement=Arrangement.SpaceEvenly) {
                        AksaraText(uiLabel("Crypto Market · USD","Pasaran Kripto · USD"),size=12.5f,line=16f,
                            weight=600,color=AksaraUnifiedGlass.primary)
                        val coins=dashboard.crypto?.value.orEmpty()
                        if(coins.isEmpty())TodayPending(uiLabel("Prices unavailable.","Harga belum tersedia."))
                        else coins.take(3).forEach { coin ->
                            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                                Row(Modifier.weight(.22f),
                                    verticalAlignment=Alignment.CenterVertically,
                                    horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                                    AksaraText(todayCoinGlyph(coin.symbol),size=13f,
                                        line=16f,weight=700,color=todayGold)
                                    AksaraText(coin.symbol,size=10.5f,line=14f,weight=600)
                                }
                                AksaraText(money(coin.usd),Modifier.weight(.48f),
                                    size=11f,line=15f,weight=600)
                                AksaraText(String.format(Locale.US,"%+.2f%%",coin.change24h),
                                    Modifier.weight(.30f),size=10.4f,line=14f,
                                    color=if(coin.change24h>=0)Color(0xFF87D6AD)
                                        else Color(0xFFF1A5A1),
                                    weight=600)
                            }
                        }
                        if(dashboard.crypto?.freshness==TodayFreshness.STALE)AksaraText(updatedLabel(dashboard.crypto?.updatedAt,
                            dashboard.crypto?.fromCache==true,dashboard.crypto?.freshness ?: TodayFreshness.UNAVAILABLE),
                            size=8.6f,line=11f,color=todayMuted)
                    }
                }
                TodayCard(Modifier.fillMaxWidth().weight(if(compact).17f else .19f),"GitHub",onClick={ detailWindow="development" }) {
                    Column(Modifier.fillMaxSize().padding(horizontal=if(compact)9.dp else 14.dp,
                        vertical=if(compact)3.dp else 8.dp),
                        verticalArrangement=Arrangement.SpaceEvenly) {
                        Row(Modifier.fillMaxWidth(),
                            verticalAlignment=Alignment.CenterVertically,
                            horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                            AksaraIcon("activity",Modifier.size(14.dp),todayGold)
                            AksaraText("GitHub",Modifier.weight(1f),
                                size=12.5f,line=16f,weight=600,color=AksaraUnifiedGlass.primary)
                            if(dashboard.github?.freshness==TodayFreshness.STALE)AksaraText(uiLabel("Stale cache","Cache lama"),size=9f,line=12f,color=todayMuted)
                        }
                        if(dashboard.github?.value!=null) {
                            val commit=dashboard.github!!.value!!
                            if(!compact)AksaraText("Android · "+commit.sha.take(7)+" · "+
                                (localIsoTime(commit.date) ?: "masa tiada"),
                                size=9.7f,line=13f,color=todayMuted)
                            AksaraText(commit.message.take(90),
                                size=10.8f,line=14f,weight=600)
                            val ciColor=when(commit.ci) {
                                "Lulus" -> Color(0xFF87D6AD)
                                "Gagal" -> Color(0xFFF1A5A1)
                                "Sedang berjalan" -> todayGold
                                else -> todayMuted
                            }
                            val buildId=BuildConfig.SOURCE_COMMIT_SHA
                            val apkIdentity=if(buildId.isNotBlank()) "APK "+buildId.take(7)
                                else "APK "+BuildConfig.VERSION_NAME.take(17)
                            AksaraText(apkIdentity+" · Commit CI: "+commit.ci,
                                size=9.5f,line=13f,color=ciColor)
                        } else TodayPending(uiLabel("GitHub activity unavailable.","Aktiviti GitHub belum tersedia."))
                    }
                }
            }
            }
            } // Today modal
            if(gestureMessage!=null && active && detailWindow==null && !showLocationDialog) {
                AksaraGlassSurface(Modifier.align(Alignment.TopCenter)
                    .safeDrawingPadding().padding(top=8.dp),radius=999.dp,blur=12.dp) {
                    AksaraText(gestureMessage!!,Modifier.padding(horizontal=14.dp,vertical=8.dp),
                        size=10.5f,color=todayGold)
                }
            }
            } // Dashboard scene ends before the overlay.
            if(active && detailWindow!=null) CompositionLocalProvider(LocalBackdrop provides scene,LocalFluidityBackProgress provides backProgress) {
            if(detailWindow=="tutorial") {
                TutorialScreen(memoryEnabled,onClose={detailWindow=null},onTry={text->detailWindow=null;onTutorialTry(text)},providers=tutorialProviders)
            }else if(!showLocationDialog) {
                TodayDetailWindow(
                    kind=detailWindow!!,onClose={detailWindow=if(detailWindow=="map")"weather" else null},clock=clock,
                    weather=dashboard.weather,prayer=dashboard.prayer,
                    coins=dashboard.crypto,github=dashboard.github,
                    location=dashboard.latestLocation,city=dashboard.city,detailRepo=detailRepo,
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
