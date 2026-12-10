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
            AksaraText(title,size=12.5f,weight=600,color=AksaraUnifiedGlass.primary)
            content()
        }
    }
}
private fun readableDate(iso:String):String=runCatching {
    Instant.parse(iso).atZone(kl)
        .format(DateTimeFormatter.ofPattern("dd MMM yyyy • HH:mm",ms))
}.getOrElse { iso.take(19) }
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
                    if(kind in setOf("weather","prayer","crypto","development")) {
                        AksaraButton(if(showDiagnostics)"Hide data information" else "Data information",{showDiagnostics=!showDiagnostics},Modifier.fillMaxWidth(),height=36.dp)
                    }
                    if(activeFeed?.freshness==TodayFreshness.STALE)DetailNote("Data cache terakhir; sumber mungkin tidak dapat dihubungi.")
                    if(showDiagnostics && kind in setOf("weather","prayer","crypto","development")) {
                        GlassSection("Diagnostik sumber data") {
                            WindowLine("Sumber",when(kind) {
                                "weather" -> "Open-Meteo"
                                "prayer" -> "JAKIM e-Solat"
                                "crypto" -> "CoinPaprika"
                                else -> "GitHub API"
                            })
                            WindowLine("Keadaan",when(activeFeed?.freshness) {
                                TodayFreshness.LIVE -> "Diterima daripada sumber"
                                TodayFreshness.CACHED -> "Cache masih segar"
                                TodayFreshness.STALE -> "Data lama, refresh gagal"
                                else -> "Tidak tersedia"
                            })
                            WindowLine("Kemas kini terakhir",activeFeed?.updatedAt?.let {
                                Instant.ofEpochMilli(it).atZone(kl).format(
                                    DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm",ms))
                            } ?: "Tidak diketahui")
                            activeFeed?.error?.takeIf { it.isNotBlank() }?.let {
                                DetailNote("Ralat sumber: "+it)
                            }
                        }
                    }
                    when(kind) {
                        "clock" -> ClockCalendarDetail(clock,prayer?.value?.hijri,location)
                        "weather" -> WeatherDetail(weather,forecast,city,location!=null,
                            onOpenMap={ onNavigate("map") })
                        "prayer" -> PrayerDetail(prayer,monthly,clock.toLocalTime(),onPrayerZoneSelected)
                        "crypto" -> CryptoDetail(coins,market,btcTrend)
                        "development" -> DevelopmentDetail(github,dev)
                    }
                }
            }
        }
    }
}

@Composable private fun ClockCalendarDetail(clock:java.time.ZonedDateTime,hijri:String?,location:Location?) {
    val context=LocalContext.current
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
    GlassSection("Masa semasa") {
        AksaraText(clock.format(DateTimeFormatter.ofPattern("HH:mm:ss")),
            size=38f,weight=650,tabularNums=true)
        AksaraText(clock.format(DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy",ms)),
            size=12f,color=muted)
        DetailNote("Waktu peranti • "+clock.zone.id)
        if(!hijri.isNullOrBlank())AksaraText(formatDashboardHijri(hijri),size=13f,weight=550,color=muted)
    }
    GlassSection(uiLabel("Monthly Calendar","Kalendar bulanan")) {
        val previousMonth=uiLabel("Previous month","Bulan sebelumnya")
        val nextMonth=uiLabel("Next month","Bulan seterusnya")
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.SpaceBetween) {
            AksaraButton("",{month=month.minusMonths(1);selected=month.atDay(1)},
                Modifier.size(44.dp).semantics{contentDescription=previousMonth},icon="arrow-left",height=44.dp,iconSize=19.dp)
            AksaraText(month.atDay(1).format(DateTimeFormatter.ofPattern("MMMM yyyy",ms)),
                size=13f,weight=650)
            AksaraButton("",{month=month.plusMonths(1);selected=month.atDay(1)},
                Modifier.size(44.dp).semantics{contentDescription=nextMonth},icon="arrow-right",height=44.dp,iconSize=19.dp)
        }
        Row {
            listOf("Is","Se","Ra","Kh","Ju","Sa","Ah").forEach {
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
        DetailNote("Dipilih: "+selected.format(DateTimeFormatter.ofPattern("d MMMM yyyy",ms)))
    }
    GlassSection("Cuti umum Malaysia • negeri") {
        DetailNote("Tarikh cuti boleh berubah mengikut pengumuman kerajaan.")
        my.aksara.nativeapp.feature.chat.AksaraGlobalSelector(MalaysiaHolidayStates.all.values.toList(),stateCode?.let{MalaysiaHolidayStates.all[it]}.orEmpty(),horizontalScroll=true){choice->
            stateCode=MalaysiaHolidayStates.all.entries.first{it.value==choice}.key
        }
        val state=stateCode
        when {
            state==null -> DetailNote("Pilih negeri untuk memaparkan cuti umum.")
            holidays==null -> DetailNote("Memuatkan cuti "+(MalaysiaHolidayStates.all[state] ?: state)+"…")
            holidays!!.entries.isEmpty() -> DetailNote("Tiada data cuti yang diterbitkan untuk tahun dan negeri ini.")
            else -> {
                val onDay=holidays!!.entries.filter { it.date==selected }
                if(onDay.isNotEmpty()) {
                    onDay.forEach { item ->
                        AksaraText(item.name+" • "+selected.format(
                            DateTimeFormatter.ofPattern("d MMMM yyyy",ms)),
                            size=11f,weight=650,color=AksaraSemanticColour.primary)
                        if(item.tentative)DetailNote("Tarikh tertakluk pada perubahan.")
                    }
                } else DetailNote("Tiada cuti umum pada tarikh dipilih.")
                val inMonth=holidays!!.entries.filter { YearMonth.from(it.date)==month }
                inMonth.take(20).forEach { item ->
                    WindowLine(item.date.format(DateTimeFormatter.ofPattern("d MMM",ms)),
                        item.name+(if(item.tentative)" (tentatif)" else ""))
                }
            }
        }
        holidays?.entries?.filter { it.date>=LocalDate.now(kl) }
            ?.minByOrNull { it.date }?.let { upcoming ->
                DetailNote("Cuti seterusnya: "+upcoming.name+" · "+
                    upcoming.date.format(DateTimeFormatter.ofPattern("d MMM yyyy",ms)))
            }
        DetailNote("Sumber: Malaysia Holiday API, rekod disemak daripada dokumen JPM. "+
            (if(holidays?.cached==true)"Data cache/luar talian. " else "")+
            "Sahkan pengumuman rasmi sebelum membuat urusan penting.")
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
@Composable private fun DashboardSampleChart(values:List<Double>,labels:List<String>,format:(Double)->String){
    if(values.size<2||labels.size!=values.size||values.any{!it.isFinite()})return
    var selected by remember(values){mutableIntStateOf(values.lastIndex)}
    val low=values.minOrNull()?:return
    val high=values.maxOrNull()?:return
    val span=(high-low).coerceAtLeast(0.000001)
    val ink=AksaraSemanticColour.primary
    val marker=AksaraSemanticColour.information
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
        AksaraButton("",{selected=(selected-1).coerceAtLeast(0)},Modifier.size(44.dp).semantics{contentDescription="Previous sample"},icon="arrow-left",enabled=selected>0)
        Column(horizontalAlignment=Alignment.CenterHorizontally){
            AksaraRoleText(format(values[selected]),AksaraTypeRole.METRIC,tabularNums=true)
            DetailNote(labels[selected])
        }
        AksaraButton("",{selected=(selected+1).coerceAtMost(values.lastIndex)},Modifier.size(44.dp).semantics{contentDescription="Next sample"},icon="arrow-right",enabled=selected<values.lastIndex)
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
        DetailNote(format(low));DetailNote(format(high))
    }
}

/** Actual Open-Meteo temperature samples, never a synthetic activity sparkline. */
@Composable private fun HourlyTemperatureChart(hours:List<TodayForecastHour>) {
    val values=hours.take(12)
    if(values.size<2)return
    DashboardSampleChart(values.map{it.celsius},values.map{it.time.replace("T"," • ")}){formatNumber(it)+"°C"}
}

@Composable private fun WeatherDetail(
    current:TodayFeed<TodayWeather>?,forecast:TodayFeed<TodayForecast>?,
    city:String?,hasLocation:Boolean,onOpenMap:()->Unit
) {
    GlassSection("Cuaca setempat") {
        AksaraText(city ?: "Nama kawasan tidak tersedia",size=13f,weight=650)
        if(current?.value!=null) {
            AksaraText(formatNumber(current.value.celsius)+"°C",size=36f,weight=650,color=AksaraSemanticColour.primary,tabularNums=true)
            current.value.feelsLike?.let{WindowLine("Feels like",formatNumber(it)+"°C")}
            current.value.humidity?.let{WindowLine("Humidity","$it%")}
            WindowLine("Angin",formatNumber(current.value.windKmh)+" km/j")
            current.value.rainChance?.let { WindowLine("Potensi hujan harian",it.toString()+"%") }
            current.value.rainNext3Hours?.let { WindowLine("Potensi hujan 3 jam",it.toString()+"%") }
            current.value.temperatureTrend3Hours?.let {
                WindowLine("Perubahan suhu 3 jam",String.format(Locale.US,"%+.1f°C",it))
            }
        } else DetailNote(if(!hasLocation)"Lokasi belum dibenarkan." else "Bacaan semasa belum tersedia.")
        DetailNote("Sumber: Open-Meteo. Ramalan, bukan amaran rasmi METMalaysia.")
        if(hasLocation) {
            AksaraButton(uiLabel("Open map & navigation","Buka peta & navigasi"),onOpenMap,
                Modifier.fillMaxWidth(),icon="location",height=38.dp,size=11f)
        }
    }
    val data=forecast?.value
    if(data==null) {
        GlassSection("Ramalan") {
            DetailNote(if(!hasLocation)"Benarkan lokasi di dashboard untuk mendapatkan ramalan."
                else if(forecast==null)"Memuatkan ramalan sebenar…" else "Ramalan tidak tersedia. Cuba semula kemudian.")
        }
        return
    }
    GlassSection("Ramalan setiap jam") {
        val now=LocalDateTime.now(kl).toString().take(16)
        val hours=data.hours.filter { it.time.take(16)>=now }.take(18)
            .ifEmpty { data.hours.take(12) }
        HourlyTemperatureChart(hours)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            hours.forEach { hour ->
                Column(Modifier.width(106.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                    DetailNote(hour.time.replace("T"," • "))
                    AksaraText(formatNumber(hour.celsius)+"°C",size=18f,weight=650,tabularNums=true)
                    DetailNote("Hujan "+hour.rain+"%")
                    DetailNote("Terasa "+formatNumber(hour.feels)+"°C")
                    DetailNote("Kelembapan "+hour.humidity+"%")
                }
            }
        }
    }
    GlassSection("Ramalan 7 hari") {
        data.days.forEach { item ->
            WindowLine(item.date,
                formatNumber(item.low)+"–"+formatNumber(item.high)+"°C • "+item.rain+"% hujan")
        }
    }
    if(forecast.fromCache)DetailNote("Paparan data cache terakhir; sumber mungkin tidak dapat dihubungi.")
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
    GlassSection("Jadual waktu solat hari ini") {
        if(data==null){DetailNote("Waktu solat tidak tersedia. Benarkan lokasi atau pilih zon JAKIM.");prayer?.error?.let{DetailNote(it)}}
        else {
            DetailNote("Zon "+data.zone+" • "+formatDashboardHijri(data.hijri))
            val next=nextPrayer(data,now)
            if(next!=null){
                DetailNote("Seterusnya")
                AksaraText(next.first,size=26f,weight=650)
                AksaraText(next.second+" lagi",size=18f,weight=600,tabularNums=true)
            }else DetailNote("Waktu seterusnya tidak tersedia")
            data.times.forEach { (name,time)->WindowLine(name,time) }
            prayerTimelineProgress(data,now)?.let { fraction ->
                Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(4.dp)).background(Color(0x443D5470))) {
                    Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(AksaraSemanticColour.primary))
                }
            }
            DetailNote("Sumber: "+data.source)
        }
    }
    var zoneInput by remember { mutableStateOf(prayer?.value?.zone.orEmpty()) }
    var manualError by remember { mutableStateOf(false) }
    GlassSection("Zon solat manual") {
        DetailNote("Gunakan kod zon JAKIM jika GPS atau pengesanan automatik gagal. Contoh: SGR01.")
        AksaraGlassSurface(Modifier.fillMaxWidth().height(42.dp),radius=12.dp) {
            BasicTextField(zoneInput,{zoneInput=it.uppercase(Locale.US).take(5)},
                Modifier.fillMaxSize().padding(12.dp),singleLine=true,
                textStyle=AksaraTypography.style(12f,17f).copy(fontFamily=FluidityTypography.body,color=uiTextColor(AksaraUnifiedGlass.primary)),
                cursorBrush=SolidColor(AksaraSemanticColour.primary),
                decorationBox={inner->Box {
                    if(zoneInput.isBlank())AksaraText(uiLabel("JAKIM zone code","Kod zon JAKIM"),size=11f,color=muted)
                    inner()
                }})
        }
        if(manualError)DetailNote("Kod zon perlu berbentuk SGR01, WLY01 dan sebagainya.")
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
    GlassSection("Tazkirah ringkas") {
        AksaraText(reminders[verseIndex],size=12f,line=19f)
        DetailNote("Renungan editorial Aksara. Bukan ayat al-Quran, hadis atau fatwa.")
        AksaraButton(uiLabel("Another reflection","Renungan lain"),{
            verseIndex=(verseIndex+1+Random.nextInt(reminders.size-1))%reminders.size
        },Modifier.fillMaxWidth(),height=35.dp,size=10f)
    }
    var allDays by remember { mutableStateOf(false) }
    GlassSection("Takwim solat bulanan") {
        val entries=month?.value
        if(entries.isNullOrEmpty()) DetailNote(if(data==null)"Zon belum diketahui."
            else if(month==null)"Mendapatkan jadual bulanan…" else "Jadual bulanan belum tersedia daripada sumber.")
        else {
            (if(allDays)entries else entries.take(7)).forEach { entry ->
                AksaraText(entry.date+" • "+formatDashboardHijri(entry.hijri),size=10.5f,color=AksaraSemanticColour.primary)
                AksaraText(entry.times.joinToString("   ") { it.first+": "+it.second },
                    size=9.5f,line=15f)
            }
            if(entries.size>7)AksaraButton(if(allDays)"Ringkaskan" else "Lihat semua "+entries.size+" hari",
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
    GlassSection("Pasaran & semakan Syariah") {
        DetailNote("Sumber Syariah: Suruhanjaya Sekuriti Malaysia, sc.com.my/digital-assets. Disemak "+TodayShariahReference.checkedOn+". Status tertakluk pada skop dan perubahan keputusan SAC.")
        AksaraGlobalSearchField(search,{search=it},contentDescription="Search assets",maxLength=60)
        my.aksara.nativeapp.feature.chat.AksaraGlobalSelector(listOf("SC sahaja","Semua aset"),if(onlySc)"SC sahaja" else "Semua aset"){onlySc=it=="SC sahaja"}
    }
    GlassSection("Graf BTC 24 jam") {
        val prices=trend?.value
        if(prices==null)DetailNote(if(trend==null)"Memuatkan sejarah harga CoinGecko…"
            else "Sejarah harga tidak tersedia. Graf tidak direka secara sintetik.")
        else {
            MarketPriceChart(prices)
            DetailNote((if(trend.fromCache)"Data cache • " else "Data CoinGecko • ")+
                "Pergerakan BTC, bukan gambaran keseluruhan pasaran.")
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
    GlassSection("Aset digital ("+all.size+")") {
        if(all.isEmpty())DetailNote("Tiada aset sepadan dengan carian.")
        all.forEach { asset ->
            val quote=market?.quotes?.get(asset.symbol)
            val fallback=coins?.value?.firstOrNull { it.symbol==asset.symbol }
            val usd=quote?.usd ?: fallback?.usd
            val change=quote?.change24h ?: fallback?.change24h
            Column(verticalArrangement=Arrangement.spacedBy(3.dp)) {
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                    AksaraText(asset.name+" ("+asset.symbol+")",Modifier.weight(1f),
                        size=11.5f,weight=650)
                    AksaraText(usd?.let{String.format(Locale.US,
                        if(it<0.01)"$%.6f" else if(it<1)"$%.4f" else "$%.2f",it)}
                        ?: "Harga tiada",size=10f,color=muted)
                }
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    AksaraText(TodayShariahReference.status(asset.symbol)+(if(asset.sacDate.isNotBlank())" • SAC "+asset.sacDate else ""),Modifier.weight(1f),size=10.5f,color=muted)
                    if(change!=null) AksaraText(String.format(Locale.US,"%+.2f%%",change),size=11f,color=if(change>=0)AksaraSemanticColour.success else AksaraSemanticColour.error,tabularNums=true,textAlign=androidx.compose.ui.text.style.TextAlign.End)
                }
                if(asset.symbol=="MATIC")DetailNote("Token MATIC lama telah beralih kepada POL. Status Syariah POL perlu semakan berasingan; harga POL tidak dipaparkan sebagai MATIC.")
            }
            Spacer(Modifier.height(6.dp))
        }
    }
    coins?.updatedAt?.let { timestamp ->
        DetailNote("BTC/ETH/SOL · "+(if(coins.fromCache)"data cache • " else "data diterima • ")+
            runCatching { Instant.ofEpochMilli(timestamp).atZone(kl)
                .format(DateTimeFormatter.ofPattern("dd MMM HH:mm",ms)) }.getOrDefault("masa tidak diketahui"))
    }
    DetailNote("Harga: CoinGecko (berkumpulan), fallback BTC/ETH/SOL: CoinPaprika. "+
        (if(market?.cached==true)"Paparan data cache; " else "")+
        "Harga/24j mungkin lewat atau tiada. Bukan nasihat pelaburan atau fatwa. Status aset tidak bermakna semua platform atau produk leverage patuh Syariah.")
}

@Composable private fun DevelopmentDetail(
    current:TodayFeed<TodayCommit>?,development:TodayDevelopment?
) {
    GlassSection("APK dipasang pada peranti") {
        WindowLine("Versi",BuildConfig.VERSION_NAME.take(50))
        val knownSha=BuildConfig.SOURCE_COMMIT_SHA
        WindowLine("SHA sumber",if(knownSha.isBlank())"Tidak dilaporkan" else knownSha.take(10))
        if(knownSha.isNotBlank() && current?.value!=null) {
            DetailNote(if(knownSha.equals(current.value.sha,ignoreCase=true))
                "SHA APK sama dengan commit branch pembangunan terkini."
                else "SHA APK berbeza daripada commit terkini; build pratonton dan branch mungkin berlainan.")
        } else DetailNote("Tiada inferens versi terkini dibuat tanpa SHA sumber APK.")
    }
    GlassSection("Commit Android terbaru") {
        if(current?.value==null)DetailNote("Belum dapat mengesahkan commit terkini.")
        else {
            AksaraText(current.value.displayMessage,size=12f,weight=650)
            if(current.value.displayMessage!=current.value.message)DetailNote(current.value.message)
            WindowLine("SHA",current.value.sha.take(10))
            WindowLine("CI (SHA sama)",current.value.ci)
            WindowLine("Release APK",current.value.releaseApk)
            DetailNote("Penulis: "+(current.value.author ?: "Tidak tersedia"))
        }
    }
    if(development==null) {
        GlassSection("Sejarah pembangunan") { DetailNote("Memuatkan sejarah GitHub…") }
        return
    }
    GlassSection("Android • branch pembangunan") {
        if(development.android.isEmpty())DetailNote("Sejarah commit tidak tersedia.")
        development.android.distinctBy{it.sha}.sortedByDescending{it.date}.forEach { rev ->
            AksaraText(rev.message,size=11.5f,weight=600)
            DetailNote(rev.sha.take(8)+" • "+rev.author+" • "+readableDate(rev.date))
            Spacer(Modifier.height(5.dp))
        }
    }
    GlassSection("Bilik Antara • branch main") {
        DetailNote("Ini sejarah commit branch main, bukan bukti web sudah di-deploy.")
        if(development.web.isEmpty())DetailNote("Sejarah branch main tidak tersedia.")
        development.web.forEach { rev ->
            AksaraText(rev.message,size=11.5f,weight=600)
            DetailNote(rev.sha.take(8)+" • "+readableDate(rev.date))
            Spacer(Modifier.height(5.dp))
        }
    }
    GlassSection("GitHub Releases & APK") {
        if(development.releases.isEmpty())DetailNote("Senarai releases tidak tersedia.")
        development.releases.distinctBy{it.tag}.sortedByDescending{it.date}.forEach { release ->
            AksaraText(release.title,size=11.5f,weight=650)
            DetailNote(release.tag+" • "+readableDate(release.date)+
                (if(release.prerelease)" • Pratonton" else " • Release"))
            DetailNote(if(release.apkPublished)"Aset .apk diterbitkan"
                else "Tiada fail .apk dalam release ini")
            Spacer(Modifier.height(5.dp))
        }
        DetailNote("Commit, CI, prerelease, release dan APK ialah status berlainan. Tiada APK direka atau ditandakan berjaya tanpa aset sebenar.")
    }
}
