package my.aksara.nativeapp.feature.today

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.launch
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.BuildConfig
import my.aksara.nativeapp.feature.chat.AksaraGlassModal
import my.aksara.nativeapp.feature.chat.AksaraDialogHeader
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.random.Random
import android.location.Location

private val muted get()=AksaraUnifiedGlass.secondary
private val ms=Locale("ms","MY")
private val kl=ZoneId.of("Asia/Kuala_Lumpur")

@Composable private fun WindowLine(title:String,value:String) {
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,
        verticalAlignment=Alignment.Top) {
        AksaraText(title,Modifier.weight(1f),size=11f,color=muted)
        AksaraText(value,Modifier.weight(1f),size=11.5f,weight=600,textAlign=androidx.compose.ui.text.style.TextAlign.End,tabularNums=true)
    }
}
@Composable private fun DetailNote(message:String) {
    AksaraRoleText(message,AksaraTypeRole.METADATA,color=muted)
}
@Composable private fun GlassSection(title:String,content:@Composable ColumnScope.()->Unit) {
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=16.dp,role=LiquidGlassRole.Row,
        border=Color.Transparent) {
        Column(Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement=Arrangement.spacedBy(8.dp)) {
            if(title.isNotBlank())AksaraText(title,size=12.5f,weight=600,color=AksaraUnifiedGlass.primary)
            content()
        }
    }
}
@Composable private fun readableDate(iso:String):String {
    val locale=if(uiLabel("en","ms")=="en")Locale.ENGLISH else ms
    return runCatching {
    Instant.parse(iso).atZone(kl)
        .format(DateTimeFormatter.ofPattern("dd MMM yyyy • HH:mm",locale))
    }.getOrElse { iso.take(19) }
}
private fun formatNumber(num:Double):String=String.format(Locale.US,"%.1f",num)
private fun shortWeatherTime(s:String)=s.takeLast(5)
/** Show only one detail at a time; network requests are launched in the selected window. */
@Composable internal fun TodayDetailWindow(
    kind:String,onClose:()->Unit,clock:java.time.ZonedDateTime,
    weather:TodayFeed<TodayWeather>?,prayer:TodayFeed<TodayPrayer>?,
    coins:TodayFeed<List<TodayCoin>>?,github:TodayFeed<TodayCommit>?,
    location:Location?,city:String?,detailRepo:TodayDetailRepository,
    onNavigate:(String)->Unit={},
    onPrayerZoneSelected:(String)->Unit={}
) {
    var forecast by remember(kind,location?.latitude,location?.longitude) {
        mutableStateOf<TodayFeed<TodayForecast>?>(null)
    }
    var monthly by remember(kind,prayer?.value?.zone) {
        mutableStateOf<TodayFeed<List<TodayPrayerDate>>?>(null)
    }
    var dev by remember(kind) { mutableStateOf<TodayDevelopment?>(null) }
    val marketContext=LocalContext.current
    val marketRepo=remember(marketContext) { TodayMarketQuotes(marketContext) }
    var market by remember(kind) { mutableStateOf<TodayMarketResult?>(null) }
    var btcTrend by remember(kind) { mutableStateOf<TodayFeed<List<Double>>?>(null) }
    LaunchedEffect(kind,location?.latitude,location?.longitude) {
        if(kind=="weather" && location!=null)
            forecast=detailRepo.forecast(location.latitude,location.longitude)
    }
    LaunchedEffect(kind,prayer?.value?.zone) {
        val zone=prayer?.value?.zone
        if(kind=="prayer" && !zone.isNullOrBlank())monthly=detailRepo.prayerMonth(zone)
    }
    LaunchedEffect(kind) {
        if(kind=="development")dev=detailRepo.development()
        if(kind=="crypto") {
            launch { market=marketRepo.quotes() }
            launch { btcTrend=detailRepo.btcHistory() }
        }
    }
    val title=when(kind) {
        "clock"->uiLabel("Time & Calendar","Masa & Kalendar")
        "weather"->uiLabel("Weather & Forecast","Cuaca & Ramalan")
        "map"->"AKSARA MAP"
        "prayer"->uiLabel("Prayer Times & Reflections","Waktu Solat & Tazkirah")
        "crypto"->uiLabel("Crypto Market & Shariah","Pasaran Kripto & Syariah")
        "development"->uiLabel("Development Activity","Aktiviti Pembangunan")
        else->"AKSARA TODAY"
    }
    var showDiagnostics by remember(kind){mutableStateOf(false)}
    AksaraGlassModal(onClose=onClose,preferredHeight=if(kind=="map")840.dp else 720.dp) {
        Column(Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement=Arrangement.spacedBy(12.dp)) {
            AksaraDialogHeader(title,onClose)
            if(kind=="map") {
                TodayFullMap(location,city,Modifier.weight(1f))
            } else {
                Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    val activeFeed:TodayFeed<*>?=when(kind) {
                        "weather" -> weather
                        "prayer" -> prayer
                        "crypto" -> coins
                        "development" -> github
                        else -> null
                    }
                    if(activeFeed?.freshness==TodayFreshness.STALE)AksaraText(uiLabel("Stale data","Data lama"),size=11f,color=AksaraSemanticColour.warning)
                    when(kind) {
                        "clock" -> ClockCalendarDetail(clock,prayer?.value?.hijri,location)
                        "weather" -> WeatherDetail(weather,forecast,city,location!=null,
                            onOpenMap={ onNavigate("map") })
                        "prayer" -> PrayerDetail(prayer,monthly,clock.toLocalTime(),onPrayerZoneSelected)
                        "crypto" -> CryptoDetail(coins,market,btcTrend)
                        "development" -> DevelopmentDetail(github,dev)
                    }
                    if(kind in setOf("clock","weather","prayer","crypto","development")) {
                        AksaraButton(if(showDiagnostics)uiLabel("Hide data information","Sembunyikan maklumat data") else uiLabel("Data information","Maklumat data"),{showDiagnostics=!showDiagnostics},Modifier.fillMaxWidth(),height=36.dp)
                    }
                    if(showDiagnostics && kind in setOf("clock","weather","prayer","crypto","development")) {
                        GlassSection(uiLabel("Data information","Maklumat data")) {
                            WindowLine(uiLabel("Source","Sumber"),when(kind) {
                                "clock" -> "Malaysia Holiday API · JPM"
                                "weather" -> "Open-Meteo"
                                "prayer" -> "JAKIM e-Solat"
                                "crypto" -> "CoinGecko · CoinPaprika · SC Malaysia"
                                else -> "GitHub API"
                            })
                            if(kind=="crypto"&&(market?.cached==true||coins?.fromCache==true))DetailNote(uiLabel("Cached prices","Harga cache"))
                            if(kind=="crypto")DetailNote("SC Malaysia · sc.com.my/digital-assets · "+TodayShariahReference.checkedOn+". Asset status does not certify leveraged products or platforms. MATIC and POL require separate verification. Not investment advice or a fatwa.")
                            if(kind=="weather")DetailNote("Open-Meteo forecast; not an official METMalaysia warning.")
                            if(kind=="clock")DetailNote("Holiday dates may change; verify official announcements.")
                            if(kind!="clock")WindowLine(uiLabel("Status","Status"),when(activeFeed?.freshness) {
                                TodayFreshness.LIVE -> uiLabel("Received from source","Diterima daripada sumber")
                                TodayFreshness.CACHED -> uiLabel("Fresh cache","Cache masih segar")
                                TodayFreshness.STALE -> uiLabel("Stale data; refresh failed","Data lama, refresh gagal")
                                else -> uiLabel("Unavailable","Tidak tersedia")
                            })
                            if(kind!="clock")WindowLine(uiLabel("Last updated","Kemas kini terakhir"),activeFeed?.updatedAt?.let {
                                Instant.ofEpochMilli(it).atZone(kl).format(
                                    DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm",ms))
                            } ?: uiLabel("Unknown","Tidak diketahui"))
                            activeFeed?.error?.takeIf { it.isNotBlank() }?.let {
                                DetailNote(uiLabel("Source error: ","Ralat sumber: ")+it)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun ClockCalendarDetail(clock:java.time.ZonedDateTime,hijri:String?,location:Location?) {
    val context=LocalContext.current
    val locale=if(uiLabel("en","ms")=="en") Locale.ENGLISH else ms
    var month by remember { mutableStateOf(YearMonth.from(clock)) }
    var selected by remember { mutableStateOf(clock.toLocalDate()) }
    val holidaysRepo=remember(context) { TodayHolidayRepository(context) }
    var stateCode by remember { mutableStateOf<String?>(null) }
    var holidays by remember(month.year,stateCode) {
        mutableStateOf<TodayHolidayFeed?>(null)
    }
    LaunchedEffect(location?.latitude,location?.longitude) {
        if(stateCode==null)stateCode=holidaysRepo.stateOf(context,location)
    }
    LaunchedEffect(month.year,stateCode) {
        val state=stateCode
        if(state!=null)holidays=holidaysRepo.fetch(month.year,state)
    }
    GlassSection("") {
        AksaraText(clock.format(DateTimeFormatter.ofPattern("HH:mm:ss")),
            size=38f,weight=650,tabularNums=true)
        AksaraText(clock.format(DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy",locale)),
            size=12f,color=muted)
        DetailNote(uiLabel("Device time · ","Waktu peranti • ")+clock.zone.id)
        if(!hijri.isNullOrBlank())AksaraText(formatDashboardHijri(hijri),size=13f,weight=550,color=muted)
    }
    GlassSection("") {
        val previousMonth=uiLabel("Previous month","Bulan sebelumnya")
        val nextMonth=uiLabel("Next month","Bulan seterusnya")
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.SpaceBetween) {
            AksaraButton("",{month=month.minusMonths(1);selected=month.atDay(1)},
                Modifier.size(44.dp).semantics{contentDescription=previousMonth},icon="arrow-left",height=44.dp,iconSize=19.dp)
            AksaraText(month.atDay(1).format(DateTimeFormatter.ofPattern("MMMM yyyy",locale)),
                size=13f,weight=650)
            AksaraButton("",{month=month.plusMonths(1);selected=month.atDay(1)},
                Modifier.size(44.dp).semantics{contentDescription=nextMonth},icon="arrow-right",height=44.dp,iconSize=19.dp)
        }
        Row {
            (if(uiLabel("en","ms")=="en")listOf("Mon","Tue","Wed","Thu","Fri","Sat","Sun") else listOf("Is","Se","Ra","Kh","Ju","Sa","Ah")).forEach {
                AksaraText(it,Modifier.weight(1f),size=10f,color=muted,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
        val pad=month.atDay(1).dayOfWeek.value-1
        val cells=List(pad) { 0 }+(1..month.lengthOfMonth()).toList()
        cells.chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(3.dp)) {
                (0 until 7).forEach { i ->
                    val day=week.getOrNull(i) ?: 0
                    val date=if(day>0)month.atDay(day) else null
                    val holiday=date?.let { d -> holidays?.entries?.any {it.date==d} }==true
                    AksaraGlassSurface(Modifier.weight(1f).height(37.dp)
                        .aksaraBouncyClick(enabled=date!=null) { if(date!=null)selected=date },
                        radius=10.dp,role=LiquidGlassRole.Row,border=Color.Transparent,
                        surfaceTint=if(date==selected)AksaraUnifiedGlass.primary.copy(alpha=.20f) else null) {
                        if(day>0)AksaraText(day.toString(),Modifier.align(Alignment.Center),
                            size=11f,color=if(date==selected)AksaraSemanticColour.primary else AksaraColors.text)
                        if(holiday)Box(Modifier.align(Alignment.BottomCenter).padding(bottom=3.dp).size(4.dp).background(AksaraSemanticColour.success,RoundedCornerShape(50)))
                    }
                }
            }
        }
        if(selected!=clock.toLocalDate())DetailNote(uiLabel("Selected: ","Dipilih: ")+selected.format(DateTimeFormatter.ofPattern("d MMMM yyyy",locale)))
    }
    GlassSection(uiLabel("Public Holidays","Cuti umum Malaysia • negeri")) {
        my.aksara.nativeapp.feature.chat.AksaraGlobalSelector(MalaysiaHolidayStates.all.values.toList(),stateCode?.let{MalaysiaHolidayStates.all[it]}.orEmpty(),horizontalScroll=true){choice->
            stateCode=MalaysiaHolidayStates.all.entries.first{it.value==choice}.key
        }
        val state=stateCode
        when {
            state==null -> DetailNote(uiLabel("Choose a state.","Pilih negeri untuk memaparkan cuti umum."))
            holidays==null -> DetailNote(uiLabel("Loading holidays for ","Memuatkan cuti ")+(MalaysiaHolidayStates.all[state] ?: state)+"…")
            holidays!!.entries.isEmpty() -> DetailNote(uiLabel("No published holiday data for this state and year.","Tiada data cuti yang diterbitkan untuk tahun dan negeri ini."))
            else -> {
                val onDay=holidays!!.entries.filter { it.date==selected }
                if(onDay.isNotEmpty()) {
                    onDay.forEach { item ->
                        AksaraText(localizedHolidayName(item.name,locale.language=="en")+" • "+selected.format(
                            DateTimeFormatter.ofPattern("d MMMM yyyy",locale)),
                            size=11f,weight=650,color=AksaraSemanticColour.primary)
                        if(item.tentative)DetailNote(uiLabel("Tentative date.","Tarikh tertakluk pada perubahan."))
                    }
                } else DetailNote(uiLabel("No public holiday on the selected date.","Tiada cuti umum pada tarikh dipilih."))
                val inMonth=holidays!!.entries.filter { YearMonth.from(it.date)==month }
                inMonth.take(20).forEach { item ->
                    WindowLine(item.date.format(DateTimeFormatter.ofPattern("d MMM",locale)),
                        localizedHolidayName(item.name,locale.language=="en")+(if(item.tentative)uiLabel(" (tentative)"," (tentatif)") else ""))
                }
            }
        }
        holidays?.entries?.filter { it.date>=LocalDate.now(kl) }
            ?.minByOrNull { it.date }?.let { upcoming ->
                DetailNote(uiLabel("Next holiday: ","Cuti seterusnya: ")+localizedHolidayName(upcoming.name,locale.language=="en")+" · "+
                    upcoming.date.format(DateTimeFormatter.ofPattern("d MMM yyyy",locale)))
            }
    }

}

/** Format a supplied JAKIM date only; no estimated lunar date is generated. */
internal fun formatDashboardHijri(raw:String):String {
    val parts=raw.trim().split("-","/").map{it.toIntOrNull()}
    if(parts.size!=3||parts.any{it==null})return raw
    val first=parts[0]?:return raw
    val month=parts[1]?:return raw
    val last=parts[2]?:return raw
    val year=if(first>=1000)first else last
    val day=if(first>=1000)last else first
    val names=listOf("Muharam","Safar","Rabiulawal","Rabiulakhir","Jamadilawal","Jamadilakhir","Rejab","Syaaban","Ramadan","Syawal","Zulkaedah","Zulhijjah")
    return if(year in 1300..1600&&day in 1..30&&month in 1..12) "$day ${names[month-1]} $year H" else raw
}

/** Inspect only actual source samples. Buttons provide the same navigation as tapping the plot. */
@Composable private fun DashboardSampleChart(values:List<Double>,labels:List<String>,startAtFirst:Boolean=false,format:(Double)->String){
    if(values.size<2||labels.size!=values.size||values.any{!it.isFinite()})return
    var selected by remember(values,labels,startAtFirst){mutableIntStateOf(if(startAtFirst)0 else values.lastIndex)}
    val low=values.minOrNull()?:return
    val high=values.maxOrNull()?:return
    val span=(high-low).coerceAtLeast(0.000001)
    val ink=AksaraSemanticColour.primary
    val marker=AksaraSemanticColour.information
    val previousSample=uiLabel("Previous sample","Sampel sebelumnya")
    val nextSample=uiLabel("Next sample","Sampel seterusnya")
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
        AksaraButton("",{selected=(selected-1).coerceAtLeast(0)},Modifier.size(44.dp).semantics{contentDescription=previousSample},icon="arrow-left",enabled=selected>0)
        Column(horizontalAlignment=Alignment.CenterHorizontally){
            AksaraRoleText(format(values[selected]),AksaraTypeRole.METRIC,tabularNums=true)
            DetailNote(labels[selected])
        }
        AksaraButton("",{selected=(selected+1).coerceAtMost(values.lastIndex)},Modifier.size(44.dp).semantics{contentDescription=nextSample},icon="arrow-right",enabled=selected<values.lastIndex)
    }
    Canvas(Modifier.fillMaxWidth().height(90.dp).pointerInput(values){
        detectTapGestures{position->selected=(position.x/size.width.coerceAtLeast(1)*values.lastIndex+0.5f).toInt().coerceIn(0,values.lastIndex)}
    }){
        val inset=5.dp.toPx()
        fun point(index:Int):Offset=Offset(inset+(size.width-2*inset)*index/values.lastIndex,
            inset+(size.height-2*inset)*(1f-((values[index]-low)/span).toFloat()))
        val path=Path()
        values.indices.forEach{index->val p=point(index);if(index==0)path.moveTo(p.x,p.y)else path.lineTo(p.x,p.y)}
        drawPath(path,color=ink,style=Stroke(width=2.dp.toPx(),cap=StrokeCap.Round))
        val p=point(selected)
        drawLine(marker.copy(alpha=.45f),Offset(p.x,0f),Offset(p.x,size.height),strokeWidth=1.dp.toPx())
        drawCircle(marker,radius=4.dp.toPx(),center=p)
    }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
        DetailNote(uiLabel("Min: ","Min: ")+format(low));DetailNote(uiLabel("Max: ","Maks: ")+format(high))
    }
}

/** Actual Open-Meteo temperature samples, never a synthetic activity sparkline. */
@Composable private fun HourlyTemperatureChart(hours:List<TodayForecastHour>) {
    val values=hours
    if(values.size<2)return
    DashboardSampleChart(values.map{it.celsius},values.map{it.time.replace("T"," • ")},startAtFirst=true){formatNumber(it)+"°C"}
}

@Composable private fun WeatherDetail(
    current:TodayFeed<TodayWeather>?,forecast:TodayFeed<TodayForecast>?,
    city:String?,hasLocation:Boolean,onOpenMap:()->Unit
) {
    GlassSection("") {
        AksaraText(city ?: uiLabel("Area name unavailable","Nama kawasan tidak tersedia"),size=13f,weight=650)
        if(current?.value!=null) {
            AksaraText(formatNumber(current.value.celsius)+"°C",size=36f,weight=650,color=AksaraSemanticColour.primary,tabularNums=true)
            current.value.feelsLike?.let{WindowLine("Feels like",formatNumber(it)+"°C")}
            current.value.humidity?.let{WindowLine("Humidity","$it%")}
            WindowLine(uiLabel("Wind","Angin"),formatNumber(current.value.windKmh)+uiLabel(" km/h"," km/j"))
            current.value.rainChance?.let { WindowLine(uiLabel("Daily rain chance","Potensi hujan harian"),it.toString()+"%") }
            current.value.rainNext3Hours?.let { WindowLine(uiLabel("3-hour rain chance","Potensi hujan 3 jam"),it.toString()+"%") }
            current.value.temperatureTrend3Hours?.let {
                WindowLine(uiLabel("3-hour temperature change","Perubahan suhu 3 jam"),String.format(Locale.US,"%+.1f°C",it))
            }
        } else DetailNote(if(!hasLocation)uiLabel("Location permission required.","Lokasi belum dibenarkan.") else uiLabel("Current readings unavailable.","Bacaan semasa belum tersedia."))

    }
    val data=forecast?.value
    if(data==null) {
        GlassSection(uiLabel("Forecast","Ramalan")) {
            DetailNote(if(!hasLocation)uiLabel("Allow Dashboard location access for forecasts.","Benarkan lokasi di dashboard untuk mendapatkan ramalan.")
                else if(forecast==null)uiLabel("Loading forecast…","Memuatkan ramalan sebenar…") else uiLabel("Forecast unavailable.","Ramalan tidak tersedia. Cuba semula kemudian."))
        }
        return
    }
    GlassSection(uiLabel("Hourly Forecast","Ramalan setiap jam")) {
        val now=LocalDateTime.now(kl).toString().take(16)
        val hours=data.hours.filter { it.time.take(16)>=now }.take(18)
            .ifEmpty { data.hours.take(12) }
        HourlyTemperatureChart(hours)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            hours.forEach { hour ->
                Column(Modifier.width(106.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                    DetailNote(hour.time.replace("T"," • "))
                    AksaraText(formatNumber(hour.celsius)+"°C",size=18f,weight=650,tabularNums=true)
                    DetailNote(uiLabel("Rain ","Hujan ")+hour.rain+"%")
                    DetailNote(uiLabel("Feels like ","Terasa ")+formatNumber(hour.feels)+"°C")
                    DetailNote(uiLabel("Humidity ","Kelembapan ")+hour.humidity+"%")
                }
            }
        }
    }
    GlassSection(uiLabel("7-Day Forecast","Ramalan 7 hari")) {
        data.days.forEach { item ->
            WindowLine(item.date,
                formatNumber(item.low)+"–"+formatNumber(item.high)+"°C • "+item.rain+uiLabel("% rain","% hujan"))
        }
    }
}

private val reminders=listOf(
    "Periksa niat sebelum memulakan tugas. Perkara kecil juga bernilai apabila dibuat dengan amanah.",
    "Luangkan beberapa minit untuk menilai cara kita melayani orang lain hari ini.",
    "Jangan biarkan kesibukan menenggelamkan rasa syukur atas perkara yang sudah ada.",
    "Waktu yang berlalu tak kembali. Pilih satu kebaikan yang boleh dilakukan hari ini.",
    "Berhenti seketika daripada gangguan, kemudian sambung tanggungjawab dengan lebih teliti.",
    "Teguran yang lembut lebih mudah menjadi ruang untuk seseorang belajar dan berubah."
)
@Composable private fun PrayerDetail(
    prayer:TodayFeed<TodayPrayer>?,month:TodayFeed<List<TodayPrayerDate>>?,
    now:java.time.LocalTime,onManualZone:(String)->Unit
) {
    val data=prayer?.value
    GlassSection(uiLabel("Today's Prayer Times","Jadual waktu solat hari ini")) {
        if(data==null){DetailNote(uiLabel("Prayer times unavailable. Allow location or select a JAKIM zone.","Waktu solat tidak tersedia. Benarkan lokasi atau pilih zon JAKIM."));prayer?.error?.let{DetailNote(it)}}
        else {
            DetailNote(uiLabel("Zone ","Zon ")+data.zone+" • "+formatDashboardHijri(data.hijri))
            val next=nextPrayer(data,now,uiLabel("en","ms")=="en")
            if(next!=null){
                DetailNote(uiLabel("Next Prayer","Seterusnya"))
                AksaraText(next.first,size=26f,weight=650)
                AksaraText(next.second+uiLabel(" remaining"," lagi"),size=18f,weight=600,tabularNums=true)
            }else DetailNote(uiLabel("Next prayer unavailable","Waktu seterusnya tidak tersedia"))
            data.times.forEach { (name,time)->WindowLine(name,time) }
            prayerTimelineProgress(data,now)?.let { fraction ->
                Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(4.dp)).background(AksaraSemanticColour.secondary.copy(alpha=.20f))) {
                    Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(AksaraSemanticColour.primary))
                }
            }
            DetailNote(uiLabel("Source: ","Sumber: ")+data.source.replace("melalui",uiLabel("via","melalui")))
        }
    }
    var zoneInput by remember { mutableStateOf(prayer?.value?.zone.orEmpty()) }
    var manualError by remember { mutableStateOf(false) }
    GlassSection(uiLabel("Manual Prayer Zone","Zon solat manual")) {
        DetailNote(uiLabel("Use a JAKIM zone code if GPS or automatic detection fails. Example: SGR01.","Gunakan kod zon JAKIM jika GPS atau pengesanan automatik gagal. Contoh: SGR01."))
        AksaraGlassSurface(Modifier.fillMaxWidth().height(42.dp),radius=12.dp) {
            BasicTextField(zoneInput,{zoneInput=it.uppercase(Locale.US).take(5)},
                Modifier.fillMaxSize().padding(12.dp),singleLine=true,
                textStyle=AksaraTypography.style(12f,17f,color=uiTextColor(AksaraUnifiedGlass.primary)).copy(fontFamily=FluidityTypography.body,color=uiTextColor(AksaraUnifiedGlass.primary)),
                cursorBrush=SolidColor(AksaraSemanticColour.primary),
                decorationBox={inner->Box {
                    if(zoneInput.isBlank())AksaraText(uiLabel("JAKIM zone code","Kod zon JAKIM"),size=11f,color=muted)
                    inner()
                }})
        }
        if(manualError)DetailNote(uiLabel("Use a zone code such as SGR01 or WLY01.","Kod zon perlu berbentuk SGR01, WLY01 dan sebagainya."))
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            AksaraButton(uiLabel("Apply zone","Guna zon"),{
                val code=zoneInput.trim()
                manualError=!code.matches(Regex("[A-Z]{3}0[1-9]"))
                if(!manualError)onManualZone(code)
            },Modifier.weight(1f),height=36.dp,size=10f)
            AksaraButton(uiLabel("Automatic zone","Zon automatik"),{
                manualError=false
                onManualZone("")
            },Modifier.weight(1f),height=36.dp,size=10f)
        }
    }
    var verseIndex by remember { mutableIntStateOf(LocalDate.now(kl).dayOfYear%reminders.size) }
    GlassSection(uiLabel("Short Reflection","Tazkirah ringkas")) {
        val englishReminders=listOf(
            "Check your intentions before starting a task. Small things matter when done with care.",
            "Take a few minutes to reflect on how you treat others today.",
            "Do not let busyness obscure gratitude for what you already have.",
            "Time does not return. Choose one good thing you can do today.",
            "Pause distractions briefly, then return to your responsibilities with greater care.",
            "Gentle advice makes it easier for someone to learn and change.")
        AksaraText(uiLabel(englishReminders[verseIndex],reminders[verseIndex]),size=12f,line=19f)
        DetailNote(uiLabel("Aksara editorial reflection. Not a Quranic verse, hadith or fatwa.","Renungan editorial Aksara. Bukan ayat al-Quran, hadis atau fatwa."))
        AksaraButton(uiLabel("Another reflection","Renungan lain"),{
            verseIndex=(verseIndex+1+Random.nextInt(reminders.size-1))%reminders.size
        },Modifier.fillMaxWidth(),height=35.dp,size=10f)
    }
    var allDays by remember { mutableStateOf(false) }
    GlassSection(uiLabel("Monthly Prayer Calendar","Takwim solat bulanan")) {
        val entries=month?.value
        if(entries.isNullOrEmpty()) DetailNote(if(data==null)uiLabel("Zone unknown.","Zon belum diketahui.")
            else if(month==null)uiLabel("Loading monthly prayer times…","Mendapatkan jadual bulanan…") else uiLabel("Monthly prayer times unavailable from source.","Jadual bulanan belum tersedia daripada sumber."))
        else {
            (if(allDays)entries else entries.take(7)).forEach { entry ->
                AksaraText(entry.date+" • "+formatDashboardHijri(entry.hijri),size=10.5f,color=AksaraSemanticColour.primary)
                AksaraText(entry.times.joinToString("   ") { it.first+": "+it.second },
                    size=9.5f,line=15f)
            }
            if(entries.size>7)AksaraButton(if(allDays)uiLabel("Show less","Ringkaskan") else uiLabel("Show all","Lihat semua")+" "+entries.size+" "+uiLabel("days","hari"),
                {allDays=!allDays},Modifier.fillMaxWidth(),height=34.dp,size=10f)
        }
    }
}

/** Only genuine BTC/USD historical samples may be plotted. */
@Composable private fun MarketPriceChart(prices:List<Double>) {
    if(prices.size<2)return
    DashboardSampleChart(prices,prices.indices.map{"Sample ${it+1} / ${prices.size}"}){String.format(Locale.US,"USD %,.2f",it)}
}

@Composable private fun CryptoDetail(
    coins:TodayFeed<List<TodayCoin>>?,market:TodayMarketResult?,
    trend:TodayFeed<List<Double>>?
) {
    var search by remember { mutableStateOf("") }
    var onlySc by remember { mutableStateOf(true) }
    GlassSection("") {

        AksaraGlobalSearchField(search,{search=it},contentDescription=uiLabel("Search assets","Cari aset"),maxLength=60)
        val sc=uiLabel("SC Listed","SC sahaja");val allAssets=uiLabel("All Assets","Semua aset")
        my.aksara.nativeapp.feature.chat.AksaraGlobalSelector(listOf(sc,allAssets),if(onlySc)sc else allAssets){onlySc=it==sc}
    }
    GlassSection(uiLabel("BTC · 24H","Graf BTC 24 jam")) {
        val prices=trend?.value
        if(prices==null)DetailNote(if(trend==null)uiLabel("Loading BTC history…","Memuatkan sejarah harga CoinGecko…")
            else uiLabel("Price history unavailable.","Sejarah harga tidak tersedia. Graf tidak direka secara sintetik."))
        else {
            MarketPriceChart(prices)

        }
    }
    val known=TodayShariahReference.listed+TodayShariahReference.unverified
    // SC status and public market prices are separate independently sourced records.
    val extras=coins?.value.orEmpty().filter { coin -> known.none{it.symbol==coin.symbol} }
        .map { TodayShariahCoin(it.symbol,it.symbol,"") }
    val all=(known+extras).filter {
        (it.symbol.contains(search,true)||it.name.contains(search,true)) &&
            (!onlySc || TodayShariahReference.status(it.symbol).startsWith("Patuh"))
    }
    GlassSection(uiLabel("Digital Assets","Aset digital")+" ("+all.size+")") {
        if(all.isEmpty())DetailNote(uiLabel("No matching assets.","Tiada aset sepadan dengan carian."))
        all.forEach { asset ->
            val quote=market?.quotes?.get(asset.symbol)
            val fallback=coins?.value?.firstOrNull { it.symbol==asset.symbol }
            val usd=quote?.usd ?: fallback?.usd
            val change=quote?.change24h ?: fallback?.change24h
            Column(verticalArrangement=Arrangement.spacedBy(3.dp)) {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    AksaraText(asset.name+" ("+asset.symbol+")",Modifier.weight(1f),
                        size=11.5f,weight=650)
                    AksaraText(usd?.let{String.format(Locale.US,
                        if(it<0.01)"$%.6f" else if(it<1)"$%.4f" else "$%.2f",it)}
                        ?: uiLabel("Price unavailable","Harga tiada"),size=10f,color=muted)
                    if(change!=null)CryptoChangeText(change)
                }
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    val status=TodayShariahReference.status(asset.symbol)
                    AksaraText(if(status.startsWith("Patuh"))uiLabel("Shariah Compliant","Patuh Syariah") else uiLabel("Not verified","Belum disahkan"),Modifier.weight(1f),size=10.5f,color=muted)
                }
                if(asset.symbol=="MATIC")DetailNote(uiLabel("MATIC and POL require separate status verification.","Token MATIC lama telah beralih kepada POL. Status Syariah POL perlu semakan berasingan; harga POL tidak dipaparkan sebagai MATIC."))
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable private fun DevelopmentDetail(
    current:TodayFeed<TodayCommit>?,development:TodayDevelopment?
) {
    val commits=uiLabel("Commits","Komit")
    val releases=uiLabel("Releases","Keluaran")
    var showReleases by remember { mutableStateOf(false) }
    val selected=if(showReleases)releases else commits
    my.aksara.nativeapp.feature.chat.AksaraGlobalSelector(listOf(commits,releases),selected){showReleases=it==releases}
    GlassSection(uiLabel("Installed APK","APK dipasang")){
        AksaraText("Aksara Beta",size=16f,weight=650)
        if(BuildConfig.BUILD_RUN_NUMBER.isNotBlank())WindowLine(uiLabel("Build","Binaan"),BuildConfig.BUILD_RUN_NUMBER)
        else WindowLine(uiLabel("Version code","Kod versi"),BuildConfig.VERSION_CODE.toString())
        val knownSha=BuildConfig.SOURCE_COMMIT_SHA
        WindowLine(uiLabel("Source SHA","SHA sumber"),knownSha.take(10).ifBlank{uiLabel("Not reported","Tidak dilaporkan")})
        if(knownSha.isNotBlank()&&current?.value!=null)
            WindowLine(uiLabel("Source match","Padanan sumber"),if(knownSha.equals(current.value.sha,ignoreCase=true))uiLabel("Current commit","Komit semasa") else uiLabel("Different commit","Komit berbeza"))
    }
    if(!showReleases){
        GlassSection(uiLabel("Latest Android commit","Komit Android terkini")){
            val row=current?.value
            if(row==null)DetailNote(uiLabel("Not verified","Belum disahkan"))
            else{
                AksaraText(row.displayMessage,size=12f,weight=650)
                if(!BuildConfig.SOURCE_COMMIT_SHA.equals(row.sha,ignoreCase=true))WindowLine("SHA",row.sha.take(10))
                WindowLine(uiLabel("CI (same SHA)","CI (SHA sama)"),if(row.ci=="Lulus")uiLabel("Passed","Lulus") else row.ci)
                WindowLine("Release APK",if(row.releaseApk=="Lulus")uiLabel("Passed","Lulus") else row.releaseApk)
                if(row.author!=null&&!row.displayMessage.contains("merged by",ignoreCase=true))DetailNote(row.author)
            }
        }
        GlassSection(uiLabel("Android commits","Komit Android")){
            if(development==null)DetailNote(uiLabel("Loading…","Memuatkan…"))
            else if(development.android.isEmpty())DetailNote(uiLabel("No commit history available","Sejarah komit tidak tersedia"))
            else development.android.distinctBy{it.sha}.sortedByDescending{it.date}.forEach { rev ->
                AksaraText(rev.message,size=11.5f,weight=600)
                DetailNote(rev.sha.take(8)+" · "+rev.author+" · "+readableDate(rev.date))
                Spacer(Modifier.height(5.dp))
            }
        }
    }else{
        GlassSection(uiLabel("GitHub Releases & APK","Keluaran GitHub & APK")){
            if(development==null)DetailNote(uiLabel("Loading…","Memuatkan…"))
            else if(development.releases.isEmpty())DetailNote(uiLabel("No releases available","Tiada keluaran tersedia"))
            else development.releases.distinctBy{it.tag}.sortedByDescending{it.date}.forEach { release ->
                AksaraText(release.title,size=11.5f,weight=650)
                DetailNote(release.tag+" · "+readableDate(release.date)+" · "+if(release.prerelease)uiLabel("Prerelease","Pratonton") else uiLabel("Release","Keluaran"))
                AksaraText(if(release.apkPublished)uiLabel("APK published","APK diterbitkan") else uiLabel("No APK asset","Tiada aset APK"),size=10.5f,color=AksaraSemanticColour.status(if(release.apkPublished)"Ready" else "Unverified"))
                Spacer(Modifier.height(5.dp))
            }
        }
    }
}
