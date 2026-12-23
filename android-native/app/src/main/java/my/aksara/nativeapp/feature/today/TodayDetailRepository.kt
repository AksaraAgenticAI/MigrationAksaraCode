package my.aksara.nativeapp.feature.today

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.network.awaitBoundedText
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.time.YearMonth
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/** The nullable fields are absent in a response cached before they were requested, or when the source has no value. */
internal data class TodayForecastHour(
    val time:String,val celsius:Double,val feels:Double,val humidity:Int,val rain:Int,
    val code:Int?=null,val rainMm:Double?=null,val windKmh:Double?=null,val gustKmh:Double?=null,
    val windFrom:Int?=null,val uv:Double?=null,val isDay:Boolean?=null
)
internal data class TodayForecastDay(
    val date:String,val high:Double,val low:Double,val rain:Int,
    val code:Int?=null,val rainMm:Double?=null,val windKmh:Double?=null,val uv:Double?=null,
    val sunrise:String?=null,val sunset:String?=null
)
internal data class TodayForecast(
    val hours:List<TodayForecastHour>,val days:List<TodayForecastDay>,val utcOffsetSeconds:Int?=null
)
internal data class TodayPrayerDate(val date:String,val hijri:String,val times:List<Pair<String,String>>)
internal data class TodayRevision(val sha:String,val message:String,val author:String,val date:String)
internal data class TodayRelease(
    val tag:String,val title:String,val date:String,val prerelease:Boolean,val apkPublished:Boolean
)
internal data class TodayDevelopment(
    val android:List<TodayRevision>,val web:List<TodayRevision>,val releases:List<TodayRelease>
)

/** No fabricated live weather, prayer time, CI status, or release information. */
internal object TodayDetailParsers {
    private fun JSONObject?.numbers(key:String):(Int)->Double? {
        val values=this?.optJSONArray(key)
        return { i -> values?.optDouble(i,Double.NaN)?.takeIf { it.isFinite() } }
    }
    private fun JSONObject?.texts(key:String):(Int)->String? {
        val values=this?.optJSONArray(key)
        return { i -> values?.takeIf { !it.isNull(i) }?.optString(i)?.takeIf(String::isNotBlank) }
    }
    fun forecast(raw:String,maxHours:Int=72):TodayForecast {
        val root=JSONObject(raw)
        val hourly=root.getJSONObject("hourly")
        val times=hourly.getJSONArray("time")
        val temps=hourly.getJSONArray("temperature_2m")
        val apparent=hourly.getJSONArray("apparent_temperature")
        val humidities=hourly.getJSONArray("relative_humidity_2m")
        val rain=hourly.getJSONArray("precipitation_probability")
        val n=listOf(times.length(),temps.length(),apparent.length(),humidities.length(),rain.length())
            .minOrNull() ?: 0
        require(n>0) { "No hourly forecast" }
        val code=hourly.numbers("weather_code");val rainMm=hourly.numbers("precipitation")
        val wind=hourly.numbers("wind_speed_10m");val gust=hourly.numbers("wind_gusts_10m")
        val from=hourly.numbers("wind_direction_10m");val uv=hourly.numbers("uv_index");val light=hourly.numbers("is_day")
        // Far hours can lose a core reading; the series ends there rather than inventing one.
        val hours=(0 until n.coerceAtMost(maxHours)).takeWhile { i ->
            i<72 || listOf(temps,apparent,humidities,rain).none { it.isNull(i) }
        }.map { i ->
            TodayForecastHour(times.getString(i),temps.getDouble(i),
                apparent.getDouble(i),humidities.getInt(i),rain.getInt(i),
                code(i)?.toInt(),rainMm(i),wind(i),gust(i),from(i)?.toInt(),uv(i),light(i)?.let { it>0.0 })
        }
        val daily=root.getJSONObject("daily")
        val dates=daily.getJSONArray("time")
        val high=daily.getJSONArray("temperature_2m_max")
        val low=daily.getJSONArray("temperature_2m_min")
        val rainfall=daily.getJSONArray("precipitation_probability_max")
        val d=listOf(dates.length(),high.length(),low.length(),rainfall.length()).minOrNull() ?: 0
        require(d>0) { "No daily forecast" }
        val dayCode=daily.numbers("weather_code");val dayRain=daily.numbers("precipitation_sum")
        val dayWind=daily.numbers("wind_speed_10m_max");val dayUv=daily.numbers("uv_index_max")
        val sunrise=daily.texts("sunrise");val sunset=daily.texts("sunset")
        val days=(0 until d.coerceAtMost(7)).map { i ->
            TodayForecastDay(dates.getString(i),high.getDouble(i),low.getDouble(i),rainfall.getInt(i),
                dayCode(i)?.toInt(),dayRain(i),dayWind(i),dayUv(i),sunrise(i),sunset(i))
        }
        return TodayForecast(hours,days,if(root.has("utc_offset_seconds"))root.optInt("utc_offset_seconds") else null)
    }
    /** Historical BTC/USD prices from CoinGecko; no synthetic chart when unavailable. */
    fun btcHistory(raw:String):List<Double> {
        val rows=JSONObject(raw).getJSONArray("prices")
        val values=(0 until rows.length().coerceAtMost(1000)).mapNotNull { i ->
            rows.optJSONArray(i)?.optDouble(1,Double.NaN)?.takeIf { it.isFinite() && it>0.0 }
        }
        require(values.size>=2) { "Not enough BTC price history" }
        val limited=values.takeLast(300)
        val step=((limited.size+47)/48).coerceAtLeast(1)
        return limited.filterIndexed { index,_ -> index%step==0 }.let { sampled ->
            if(sampled.last()!=limited.last()) sampled+limited.last() else sampled
        }
    }
    fun prayerMonth(raw:String):List<TodayPrayerDate> {
        val root=JSONObject(raw)
        val entries=root.optJSONArray("prayerTime") ?: root.optJSONArray("data")
            ?: root.optJSONObject("data")?.optJSONArray("prayerTime")
            ?: throw IllegalArgumentException("Monthly timetable format is not recognised")
        val result=mutableListOf<TodayPrayerDate>()
        for(i in 0 until entries.length()) {
            val item=entries.optJSONObject(i) ?: continue
            val times=listOf("Subuh" to "fajr","Zohor" to "dhuhr","Asar" to "asr",
                "Maghrib" to "maghrib","Isyak" to "isha")
                .map { (label,key) -> label to item.optString(key).take(5) }
            if(times.any { !it.second.matches(Regex("(?:[01][0-9]|2[0-3]):[0-5][0-9]")) })continue
            val date=item.optString("date")
            if(date.isNotBlank()) result+=TodayPrayerDate(date,item.optString("hijri"),times)
        }
        require(result.isNotEmpty()) { "Jadual bulanan kosong" }
        return result.take(31)
    }
    fun commits(raw:String):List<TodayRevision> {
        val values=JSONArray(raw)
        return (0 until values.length().coerceAtMost(20)).mapNotNull { i ->
            val o=values.optJSONObject(i) ?: return@mapNotNull null
            val meta=o.optJSONObject("commit") ?: return@mapNotNull null
            val sha=o.optString("sha")
            val message=meta.optString("message").lineSequence().firstOrNull().orEmpty()
            if(sha.length<7 || message.isBlank())return@mapNotNull null
            TodayRevision(sha,message,meta.optJSONObject("author")?.optString("name")
                .orEmpty().ifBlank { "Tidak diketahui" },
                meta.optJSONObject("committer")?.optString("date").orEmpty())
        }
    }
    fun releases(raw:String):List<TodayRelease> {
        val values=JSONArray(raw)
        return (0 until values.length().coerceAtMost(15)).mapNotNull { i ->
            val o=values.optJSONObject(i) ?: return@mapNotNull null
            if(o.optBoolean("draft",false))return@mapNotNull null
            val tag=o.optString("tag_name")
            if(tag.isBlank())return@mapNotNull null
            val assets=o.optJSONArray("assets") ?: JSONArray()
            val apk=(0 until assets.length()).any { j ->
                assets.optJSONObject(j)?.optString("name")?.endsWith(".apk",true)==true
            }
            TodayRelease(tag,o.optString("name").ifBlank { tag },
                o.optString("published_at"),o.optBoolean("prerelease",false),apk)
        }
    }
}

/** Fetches only when a detail window opens; 15s network cap and stale-cache fallback. */
internal class TodayDetailRepository(context:Context) {
    private val prefs=context.applicationContext.getSharedPreferences("aksara_today_v2_extra",Context.MODE_PRIVATE)
    private companion object {
        val client=my.aksara.nativeapp.core.network.SharedHttp.builder().connectTimeout(7,TimeUnit.SECONDS)
            .readTimeout(11,TimeUnit.SECONDS).callTimeout(15,TimeUnit.SECONDS).build()
    }
    private suspend fun get(url:String,accept:String="application/json"):String=withContext(Dispatchers.IO) {
        client.newCall(Request.Builder().url(url).header("Accept",accept)
            .header("User-Agent","AksaraTodayAndroid/2.0").build()).awaitBoundedText(2_000_000).let { response ->
            if(!response.isSuccessful)throw IllegalStateException("HTTP "+response.code)
            response.text.takeIf(String::isNotBlank)
                ?: throw IllegalStateException("Respons kosong")
        }
    }
    private suspend fun <T> cached(
        key:String,ttl:Long,parser:(String)->T,force:Boolean=false,request:suspend()->String
    ):TodayFeed<T> = withContext(Dispatchers.IO) {
        val raw=prefs.getString(key,null)
        val at=prefs.getLong("$key:at",0L)
        val old=raw?.let { runCatching { parser(it) }.getOrNull() }
        val now=System.currentTimeMillis()
        if(!force && old!=null && at>0L && now>=at && now-at<ttl)
            return@withContext TodayFeed(old,true,at,TodayFreshness.CACHED)
        try {
            val text=request()
            val result=parser(text)
            val received=System.currentTimeMillis()
            prefs.edit().putString(key,text).putLong("$key:at",received).apply()
            if(key.startsWith("forecast:")||key.startsWith("month:")) {
                val prefix=key.substringBefore(':')+":"
                val expired=prefs.all.keys.filter{it.startsWith(prefix)&&!it.endsWith(":at")}.sortedByDescending{prefs.getLong("$it:at",0L)}.drop(8)
                prefs.edit().apply{expired.forEach{remove(it);remove("$it:at")}}.apply()
            }
            TodayFeed(result,false,received,TodayFreshness.LIVE)
        } catch (e:Exception) {
            if (e is CancellationException) throw e
            TodayFeed(old,old!=null,at.takeIf { it>0L },
                if(old==null)TodayFreshness.UNAVAILABLE else TodayFreshness.STALE,
                e.message?.take(100) ?: "Source is unavailable")
        }
    }
    fun clearLocationData() {
        val keys=prefs.all.keys.filter { it.startsWith("forecast:") }
        prefs.edit().apply { keys.forEach { remove(it) } }.apply()
    }

    suspend fun forecast(lat:Double,lon:Double,force:Boolean=false,maxHours:Int=72):TodayFeed<TodayForecast> {
        val a=String.format(Locale.US,"%.3f",lat)
        val b=String.format(Locale.US,"%.3f",lon)
        return cached("forecast:$a:$b",30L*60_000L,{ TodayDetailParsers.forecast(it,maxHours) },force) {
            get("https://api.open-meteo.com/v1/forecast?latitude=$a&longitude=$b"+
                "&hourly=temperature_2m,apparent_temperature,relative_humidity_2m,precipitation_probability"+
                ",weather_code,precipitation,wind_speed_10m,wind_gusts_10m,wind_direction_10m,uv_index,is_day"+
                "&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max"+
                ",weather_code,precipitation_sum,wind_speed_10m_max,uv_index_max,sunrise,sunset"+
                "&timezone=auto&forecast_days=7")
        }
    }

    suspend fun btcHistory():TodayFeed<List<Double>> =
        cached("btc-history-24h",15L*60_000L,TodayDetailParsers::btcHistory) {
            get("https://api.coingecko.com/api/v3/coins/bitcoin/market_chart?vs_currency=usd&days=1")
        }

    suspend fun prayerMonth(zone:String):TodayFeed<List<TodayPrayerDate>> {
        require(zone.matches(Regex("[A-Z]{3}0[1-9]")))
        val month=YearMonth.now(ZoneId.of("Asia/Kuala_Lumpur"))
        return cached("month:$zone:$month",12L*60L*60_000L,TodayDetailParsers::prayerMonth) {
            get("https://solat.my/api/monthly/$zone/"+month.monthValue)
        }
    }
    suspend fun development():TodayDevelopment=withContext(Dispatchers.IO) {
        val base=TodayDevelopmentSource.ANDROID_REPO
        // Independent feeds load concurrently, retaining individual TTL and stale fallback.
        val android=async { cached("commits:migrated-android-development",20L*60_000L,TodayDetailParsers::commits) {
            get("$base/commits?sha=${TodayDevelopmentSource.encodedBranch}&per_page=12")
        } }
        val web=async { cached("commits:legacy-web-main",60L*60_000L,TodayDetailParsers::commits) {
            get("${TodayDevelopmentSource.WEB_REPO}/commits?sha=main&per_page=10")
        } }
        val releases=async { cached("releases:migrated-android",30L*60_000L,TodayDetailParsers::releases) {
            get("$base/releases?per_page=12")
        } }
        TodayDevelopment(android.await().value.orEmpty(),web.await().value.orEmpty(),releases.await().value.orEmpty())
    }
}

/** Source: Securities Commission Malaysia digital-assets page, reviewed 11 Nov 2026.
 * "Belum disahkan" MUST be used for coins absent from the explicit SC list. */
internal data class TodayShariahCoin(val symbol:String,val name:String,val sacDate:String)
internal object TodayShariahReference {
    const val sourceUrl="https://www.sc.com.my/digital-assets"
    const val checkedOn="11 November 2026"
    val listed=listOf(
        TodayShariahCoin("BTC","Bitcoin","20 Jul 2020"),
        TodayShariahCoin("ETH","Ethereum","20 Jul 2020"),
        TodayShariahCoin("XRP","Ripple","20 Jul 2020"),
        TodayShariahCoin("LTC","Litecoin","20 Jul 2020"),
        TodayShariahCoin("BCH","Bitcoin Cash","23 Ogos 2021"),
        TodayShariahCoin("SOL","Solana","12 Jan 2023"),
        TodayShariahCoin("ADA","Cardano","12 Jan 2023"),
        TodayShariahCoin("LINK","Chainlink","9 Feb 2023"),
        TodayShariahCoin("UNI","Uniswap","9 Feb 2023"),
        TodayShariahCoin("MATIC","Polygon","10 Ogos 2023"),
        TodayShariahCoin("AVAX","Avalanche","10 Ogos 2023"),
        TodayShariahCoin("DOT","Polkadot","16 Mei 2024"),
        TodayShariahCoin("ATOM","Cosmos","16 Mei 2024"),
        TodayShariahCoin("WLD","Worldcoin","11 Jun 2024"),
        TodayShariahCoin("XLM","Stellar","10 Dis 2024")
    )
    // SC's tradeable-assets page also lists these without an explicit compliant status.
    // Never promote them into the compliant group without an SAC determination.
    val unverified=listOf(
        TodayShariahCoin("SNX","Synthetix",""),
        TodayShariahCoin("MKR","Maker",""),
        TodayShariahCoin("CRV","Curve DAO",""),
        TodayShariahCoin("AAVE","Aave",""),
        TodayShariahCoin("NEAR","Near",""),
        TodayShariahCoin("ALGO","Algorand",""),
        TodayShariahCoin("HBAR","Hedera",""),
        TodayShariahCoin("GRT","The Graph","")
    )
    fun status(symbol:String):String=if(listed.any { it.symbol.equals(symbol,true) })
        "Patuh Syariah menurut SC" else "Belum disahkan"
}
