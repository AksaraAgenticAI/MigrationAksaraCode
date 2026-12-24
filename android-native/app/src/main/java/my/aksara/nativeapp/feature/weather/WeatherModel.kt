package my.aksara.nativeapp.feature.weather

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import my.aksara.nativeapp.feature.today.TodayForecast
import my.aksara.nativeapp.feature.today.TodayForecastHour

internal enum class SkyCondition { CLEAR, PARTLY, CLOUDY, FOG, DRIZZLE, RAIN, SNOW, THUNDER, UNKNOWN }

/** WMO weather interpretation codes, as Open-Meteo reports them. */
internal fun skyCondition(code:Int?):SkyCondition = when(code) {
    0->SkyCondition.CLEAR
    1,2->SkyCondition.PARTLY
    3->SkyCondition.CLOUDY
    45,48->SkyCondition.FOG
    51,53,55,56,57->SkyCondition.DRIZZLE
    61,63,65,66,67,80,81,82->SkyCondition.RAIN
    71,73,75,77,85,86->SkyCondition.SNOW
    95,96,99->SkyCondition.THUNDER
    else->SkyCondition.UNKNOWN
}

/**
 * What the scene draws, each value 0..1 except [drift] (-1 leftwards .. 1 rightwards) and [sunX].
 * Falling water or snow appears only for a condition that has it; a chance of rain alone never makes it rain.
 */
internal data class WeatherScene(val condition:SkyCondition,val daylight:Float,val sunX:Float,val sunHeight:Float,
    val cloud:Float,val rain:Float,val snow:Float,val fog:Float,val wind:Float,val drift:Float) {
    val thunder get()=condition==SkyCondition.THUNDER
}

private fun minutes(time:String?):Int? {
    val clock=time?.substringAfter('T',"")?.take(5)?:return null
    val hour=clock.substringBefore(':').toIntOrNull()?:return null
    return hour*60+(clock.substringAfter(':',"0").toIntOrNull()?:0)
}

internal fun weatherScene(code:Int?,minuteOfDay:Int,isDay:Boolean?,sunrise:String?,sunset:String?,
    windKmh:Double?,windFrom:Int?,rainMm:Double?):WeatherScene {
    val condition=skyCondition(code)
    val rise=minutes(sunrise)?:420;val set=(minutes(sunset)?:1140).coerceAtLeast(rise+60)
    val day=isDay?:(minuteOfDay in rise until set)
    val travel=if(day)(minuteOfDay-rise).toFloat()/(set-rise)
        else ((minuteOfDay-set+1440)%1440).toFloat()/(1440-(set-rise))
    val along=travel.coerceIn(0f,1f)
    val cloud=when(condition){
        SkyCondition.CLEAR->0f;SkyCondition.PARTLY->.42f;SkyCondition.CLOUDY->.9f;SkyCondition.FOG->.55f
        SkyCondition.DRIZZLE->.75f;SkyCondition.RAIN->.92f;SkyCondition.SNOW->.8f;SkyCondition.THUNDER->1f;SkyCondition.UNKNOWN->.3f
    }
    val coded=when(code){51,56->.15f;53->.25f;55,57->.35f;61,80->.4f;63,66,81->.65f;65,67,82->.95f;95->.7f;96,99->.95f
        71,85->.35f;73,77->.6f;75,86->.95f;else->0f}
    val measured=rainMm?.takeIf{it>0.0}?.let{(it/8.0).toFloat().coerceIn(.12f,1f)}
    val falling=if(coded==0f)0f else (measured?:coded)
    val snowing=condition==SkyCondition.SNOW
    val strength=((windKmh?:0.0)/60.0).toFloat().coerceIn(0f,1f)
    val across=if(windFrom==null)1f else -sin(windFrom*PI/180.0).toFloat()
    // Wind straight towards or away from the viewer still moves things a little.
    val drift=strength*(if(abs(across)<.25f)(if(across<0f)-.25f else .25f) else across)
    return WeatherScene(condition,if(day)1f else 0f,along,sin(along*PI).toFloat(),cloud,
        if(snowing)0f else falling,if(snowing)falling else 0f,if(condition==SkyCondition.FOG)1f else 0f,strength,drift)
}

/** Hours and days of one real forecast response, addressed by the place's own clock. */
internal class ForecastTimeline(val forecast:TodayForecast) {
    private val times=forecast.hours.map{runCatching{LocalDateTime.parse(it.time)}.getOrNull()}
    fun localNow(now:Instant):LocalDateTime =
        forecast.utcOffsetSeconds?.let{LocalDateTime.ofInstant(now,ZoneOffset.ofTotalSeconds(it))}?:LocalDateTime.ofInstant(now,ZoneId.systemDefault())
    /** Null when the saved forecast no longer covers this hour; an old hour is never presented as now. */
    fun nowIndex(now:Instant):Int? {
        val hour=localNow(now).truncatedTo(ChronoUnit.HOURS)
        return times.indexOf(hour).takeIf{it>=0}
    }
    fun time(index:Int):LocalDateTime?=times.getOrNull(index)
    fun hour(index:Int):TodayForecastHour?=forecast.hours.getOrNull(index)
    /** Contiguous hour indices of one calendar day; empty for a day beyond the hourly range. */
    fun hoursOf(date:String):IntRange {
        val first=forecast.hours.indexOfFirst{it.time.startsWith(date)}
        return if(first<0)IntRange.EMPTY else first..forecast.hours.indexOfLast{it.time.startsWith(date)}
    }
    fun dayOf(index:Int):Int=forecast.hours.getOrNull(index)?.let{hour->forecast.days.indexOfFirst{hour.time.startsWith(it.date)}}?:-1
    /** Opening today returns to the present; another day opens at the hour already being looked at. */
    fun openDay(day:Int,current:Int,now:Int?):Int? {
        val range=forecast.days.getOrNull(day)?.let{hoursOf(it.date)}?:return null
        if(range.isEmpty())return null
        if(now!=null&&now in range)return now
        val clock=times.getOrNull(current)?.hour?:12
        return range.minByOrNull{abs((times[it]?.hour?:0)-clock)}
    }
}

/** Maps a finger position to an hour: the first and last hours sit on the edges of the plot. */
internal fun scrubIndex(x:Float,width:Float,range:IntRange):Int {
    if(range.isEmpty())return range.first
    val count=range.last-range.first
    if(width<=0f||count==0)return range.first
    return range.first+(x/width*count+.5f).toInt().coerceIn(0,count)
}

internal enum class WeatherMetric(val icon:String,val english:String,val malay:String,val unit:String) {
    TEMPERATURE("thermometer","Temperature","Suhu","°"),
    RAIN("rain-drops","Rain","Hujan","%"),
    WIND("wind","Wind","Angin"," km/h"),
    UV("uv-index","UV","UV",""),
    HUMIDITY("ink-drop","Humidity","Kelembapan","%");
    fun value(hour:TodayForecastHour):Double? = when(this){
        TEMPERATURE->hour.celsius;RAIN->hour.rain.toDouble();WIND->hour.windKmh;UV->hour.uv;HUMIDITY->hour.humidity.toDouble()
    }
    /** Percentages and UV start at zero so a small value looks small; temperature uses the day's own span. */
    fun bounds(values:List<Double>):Pair<Double,Double> = when(this){
        RAIN,HUMIDITY->0.0 to 100.0
        UV->0.0 to maxOf(11.0,values.maxOrNull()?:0.0)
        WIND->0.0 to maxOf(20.0,values.maxOrNull()?:0.0)
        TEMPERATURE->{val low=values.minOrNull()?:0.0;val high=values.maxOrNull()?:1.0;if(high-low<4.0)(low-(4.0-(high-low))/2) to (high+(4.0-(high-low))/2) else low to high}
    }
}
/** Only the readings this response actually contains for the day. */
internal fun availableMetrics(hours:List<TodayForecastHour>):List<WeatherMetric> =
    WeatherMetric.entries.filter{metric->hours.count{metric.value(it)!=null}>=2}

internal fun dayLabel(date:String,today:LocalDate,locale:java.util.Locale,todayLabel:String):String {
    val day=runCatching{LocalDate.parse(date)}.getOrNull()?:return date
    return if(day==today)todayLabel else day.format(java.time.format.DateTimeFormatter.ofPattern("EEE",locale))
}
