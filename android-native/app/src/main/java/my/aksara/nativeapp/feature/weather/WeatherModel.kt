package my.aksara.nativeapp.feature.weather

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import kotlin.math.abs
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

/** The mark of a condition. At night a clear sky has a moon; a cloud looks the same at every hour. */
internal fun skyIcon(condition:SkyCondition,hour:Int?):String {
    val dark=hour!=null&&(hour<7||hour>=19)
    return when(condition){
        SkyCondition.CLEAR->if(dark)"moon" else "sun"
        SkyCondition.PARTLY->if(dark)"sky-cloudy" else "sky-partly"
        SkyCondition.FOG->"sky-fog"
        SkyCondition.DRIZZLE->"sky-drizzle"
        SkyCondition.RAIN->"sky-rain"
        SkyCondition.SNOW->"sky-snow"
        SkyCondition.THUNDER->"sky-thunder"
        SkyCondition.CLOUDY,SkyCondition.UNKNOWN->"sky-cloudy"
    }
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
    /** This hour and the ones after it, as far as the response reaches. */
    fun ahead(now:Instant,count:Int):IntRange {
        val first=nowIndex(now)?:return IntRange.EMPTY
        return first..minOf(first+count-1,forecast.hours.lastIndex)
    }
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
