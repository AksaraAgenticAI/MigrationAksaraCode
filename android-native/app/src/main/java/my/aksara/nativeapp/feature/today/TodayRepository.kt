package my.aksara.nativeapp.feature.today

import my.aksara.nativeapp.core.design.appText
import my.aksara.nativeapp.core.concurrency.runCatchingCancellable
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.network.awaitBoundedText
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.ZoneId
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

// No API credentials, no inference calls, and no app-specific backend changes.
internal object TodayDevelopmentSource {
    const val ANDROID_BRANCH="main"
    const val ANDROID_REPO="https://api.github.com/repos/AksaraAgenticAI/MigrationAksaraCode"
    const val WEB_REPO="https://api.github.com/repos/ShaifulRidhwan/shaifulridhwan-penulispuisigayabebas"
    const val GATEWAY_BRANCH="native-gateway"
}
internal enum class TodayFreshness { LIVE, CACHED, STALE, UNAVAILABLE }
internal data class TodayFeed<T>(
    val value:T?, val fromCache:Boolean, val updatedAt:Long?,
    val freshness:TodayFreshness=if(value==null) TodayFreshness.UNAVAILABLE
        else if(fromCache) TodayFreshness.CACHED else TodayFreshness.LIVE,
    val error:String?=null
)
internal data class TodayWeather(
    val celsius:Double,val code:Int,val windKmh:Double,val rainChance:Int?,
    val feelsLike:Double?=null,val humidity:Int?=null,
    val rainNext3Hours:Int?=null, val temperatureTrend3Hours:Double?=null,val maxTemperatureNext3Hours:Double?=null
)
internal data class TodayPrayer(val zone:String,val hijri:String,val times:List<Pair<String,String>>,val nextDaySubuh:String?=null,val date:LocalDate?=null,val source:String="JAKIM e-Solat",
    /** Every dated day the source sent, today included, so a widget still has tomorrow without a network. */
    val days:Map<LocalDate,List<String>> = emptyMap())
internal data class TodayCoin(val symbol:String,val usd:Double,val change24h:Double,val updatedAt:String)
internal data class TodayCommit(
    val sha:String,val message:String,val date:String,val url:String,val ci:String,val ciUrl:String?,
    val author:String?,val pushedBy:String?,val pushCount:Int?,val pushedAt:String?,
    val pullRequest:TodayPullRequest?=null,val releaseApk:String="Belum disahkan"
) {
    val displayMessage:String get()=pullRequest?.displayMessage ?: message
    val dashboardMessage:String get()=pullRequest?.dashboardMessage ?: message
}

internal data class TodayPullRequest(val number:Int,val author:String?,val merger:String?,val approvers:List<String>,val title:String="") {
    val dashboardMessage:String get()=buildString {
        append("PR #").append(number)
        val names=approvers.map(::todayGitHubDisplayName).distinct()
        val mergedBy=merger?.let(::todayGitHubDisplayName)
        if(mergedBy!=null && names==listOf(mergedBy)) append(" • Approved & merged by ").append(mergedBy)
        else {
            if(names.isNotEmpty()) append(" • ").append(names.joinToString(", ")).append(" approved")
            if(mergedBy!=null) append(" • ").append(mergedBy).append(" merged")
        }
    }
    val displayMessage:String get()=buildString {
        append("PR #").append(number)
        author?.let { append(" · ").append(todayGitHubDisplayName(it)) }
        val names=approvers.map(::todayGitHubDisplayName).distinct()
        val mergedBy=merger?.let(::todayGitHubDisplayName)
        if(mergedBy!=null && names==listOf(mergedBy)) append(" · Approved & merged by ").append(mergedBy)
        else {
            if(names.isNotEmpty())append(" · Approved by ").append(names.joinToString(", "))
            append(" · Merged")
            mergedBy?.let { append(" by ").append(it) }
        }
    }
}

private fun todayGitHubDisplayName(login:String):String=when(login.lowercase(Locale.ROOT)) {
    "aksaraagenticai", "shaifulridhwan-aksara-ai.dev" -> "Aksara Agent"
    "shaifulridhwan-penulispuisigayabebas", "shaifulridhwan" -> "Shaiful Ridhwan"
    else -> login
}

/** Never equate a green CI check with a published APK. Only the exact SHA-tagged release qualifies. */
internal fun publishedApkStatus(root:JSONObject,sha:String,ci:String):String {
    val releases=root.optJSONArray("releases")
    if(releases!=null)for(i in 0 until releases.length()){
        val release=releases.optJSONObject(i)?:continue
        val tag=release.optString("tag_name")
        if(release.optBoolean("draft")||release.optString("target_commitish")!=sha||
            listOf("aksara-","cortex-qa-").none{tag.startsWith("$it$sha-")}||release.optString("published_at").isBlank()||release.isNull("published_at"))continue
        val assets=release.optJSONArray("assets")?:continue
        for(j in 0 until assets.length()){
            val asset=assets.optJSONObject(j)?:continue
            if(asset.optString("name").endsWith(".apk",ignoreCase=true)&&asset.optString("state")=="uploaded"&&asset.optLong("size")>0L)
                return "Lulus"
        }
    }
    return if(ci=="Sedang berjalan")"Sedang berjalan" else "Belum disahkan"
}

private fun todayPullRequestNumber(message:String):Int?=Regex("^Merge pull request #([0-9]+)(?:\\s|$)")
    .find(message)?.groupValues?.get(1)?.toIntOrNull()?.takeIf{it>0}

internal object TodayParsers {
    fun weather(text:String):TodayWeather {
        val root=JSONObject(text)
        val now=root.getJSONObject("current")
        require(now.has("temperature_2m")) { "No temperature in the weather response" }
        val rain=root.optJSONObject("daily")?.optJSONArray("precipitation_probability_max")
            ?.takeIf { it.length()>0 && !it.isNull(0) }?.optInt(0)
        val hourly=root.optJSONObject("hourly")
        val rainHours=hourly?.optJSONArray("precipitation_probability")
        val tempHours=hourly?.optJSONArray("temperature_2m")
        val shortRain=rainHours?.let { array ->
            (0 until minOf(3,array.length())).mapNotNull { i ->
                if(array.isNull(i)) null else array.optInt(i,-1).takeIf { it in 0..100 }
            }.maxOrNull()
        }
        val trend=if(tempHours!=null && tempHours.length()>=4 &&
            !tempHours.isNull(0) && !tempHours.isNull(3)) {
            val first=tempHours.optDouble(0,Double.NaN)
            val last=tempHours.optDouble(3,Double.NaN)
            (last-first).takeIf { it.isFinite() }
        } else null
        return TodayWeather(
            now.getDouble("temperature_2m"),now.optInt("weather_code",-1),
            now.optDouble("wind_speed_10m",0.0),rain,
            now.optDouble("apparent_temperature",Double.NaN).takeIf { it.isFinite() },
            now.optInt("relative_humidity_2m",-1).takeIf { it in 0..100 },
            shortRain,trend,tempHours?.let{array->(0 until minOf(3,array.length())).mapNotNull{i->array.optDouble(i,Double.NaN).takeIf{it.isFinite()&&it in -90.0..65.0}}.maxOrNull()}
        )
    }

    private val jakimDateFormat=DateTimeFormatter.ofPattern("dd-MMM-yyyy",Locale.ENGLISH)
    internal fun jakimDate(text:String):LocalDate?=listOf(jakimDateFormat,DateTimeFormatter.ISO_LOCAL_DATE).firstNotNullOfOrNull { format ->
        runCatching { LocalDate.parse(text.trim(),format) }.getOrNull()
    }

    /** Normalize Waktu Solat v2 epoch-second rows to the existing strict dated schema.
     * Never derive a date from the request alone; verify returned zone, month and epoch dates. */
    internal fun normalizePrayerPayload(text:String,zone:String,requested:LocalDate):String {
        val root=JSONObject(text)
        val entries=root.optJSONArray("prayers") ?: return text
        require(root.optString("zone").uppercase(Locale.US)==zone) { "Timetable zone does not match" }
        require(root.optInt("year")==requested.year && root.optInt("month_number")==requested.monthValue) {
            appText("The timetable is for another month or year","Bulan atau tahun jadual tidak sepadan")
        }
        val malaysia=ZoneId.of("Asia/Kuala_Lumpur")
        val rows=JSONArray()
        for(i in 0 until entries.length()){
            val entry=entries.getJSONObject(i)
            val day=LocalDate.of(requested.year,requested.monthValue,entry.getInt("day"))
            val row=JSONObject().put("date",day.toString()).put("hijri",entry.optString("hijri"))
            for(key in listOf("fajr","dhuhr","asr","maghrib","isha")){
                val time=java.time.Instant.ofEpochSecond(entry.getLong(key)).atZone(malaysia)
                require(time.toLocalDate()==day) { "Timetable epoch date does not match" }
                row.put(key,time.format(DateTimeFormatter.ofPattern("HH:mm",Locale.US)))
            }
            rows.put(row)
        }
        return JSONObject().put("zone",zone).put("prayerTime",rows).toString()
    }

    fun prayer(text:String,zone:String,today:LocalDate=LocalDate.now(ZoneId.of("Asia/Kuala_Lumpur"))):TodayPrayer {
        val root=JSONObject(text)
        val reportedZone=root.optString("zone").uppercase(Locale.US)
        require(reportedZone.isBlank() || reportedZone==zone) { "Timetable zone does not match" }
        val rows=root.optJSONArray("prayerTime") ?: root.optJSONObject("data")?.optJSONArray("prayerTime") ?: root.optJSONArray("data") ?: throw IllegalArgumentException("Prayer times are unavailable")
        require(rows.length()>0) { "Prayer time is unavailable" }
        val indexed=(0 until rows.length()).map { rows.getJSONObject(it) }
        // For week responses, never silently use yesterday's or tomorrow's timetable.
        val item=indexed.firstOrNull { jakimDate(it.optString("date"))==today }
            ?: throw IllegalArgumentException("The JAKIM timetable does not match today's date")
        val fields=listOf("Subuh" to "fajr","Zohor" to "dhuhr","Asar" to "asr",
            "Maghrib" to "maghrib","Isyak" to "isha")
        val values=fields.map { (name,key) -> name to item.optString(key).take(5) }
        require(values.all { it.second.matches(Regex("(?:[01][0-9]|2[0-3]):[0-5][0-9]")) }) {
            appText("A prayer time is not valid","Format waktu solat tidak sah")
        }
        val tomorrow=indexed.firstOrNull { jakimDate(it.optString("date"))==today.plusDays(1) }
            ?.optString("fajr")?.take(5)?.takeIf {
                it.matches(Regex("(?:[01][0-9]|2[0-3]):[0-5][0-9]"))
            }
        val clock=Regex("(?:[01][0-9]|2[0-3]):[0-5][0-9]")
        val days=indexed.mapNotNull { row ->
            val date=jakimDate(row.optString("date"))?.takeIf { it>=today } ?: return@mapNotNull null
            date to fields.map { (_,key) -> row.optString(key).take(5) }.also { if(!it.all(clock::matches))return@mapNotNull null }
        }.toMap()
        return TodayPrayer(zone,item.optString("hijri"),values,tomorrow,today,root.optString("aksaraSource").ifBlank{"JAKIM e-Solat"},days)
    }

    fun zone(text:String):String {
        val root=JSONObject(text)
        val nested=root.optJSONObject("data") ?: root.optJSONObject("location")
        val zoneObject=root.optJSONObject("zone") ?: nested?.optJSONObject("zone")
        val value=listOf(root.optString("zone"),root.optString("code"),
            nested?.optString("zone").orEmpty(),nested?.optString("code").orEmpty(),
            root.optString("jakimCode"),nested?.optString("jakimCode").orEmpty(),zoneObject?.optString("code").orEmpty())
            .map { it.trim().uppercase(Locale.US) }.firstOrNull { it.matches(Regex("[A-Z]{3}0[1-9]")) }
        return value
            ?: throw IllegalArgumentException("Prayer zone not found")
    }

    fun coins(text:String):List<TodayCoin> {
        val values=JSONArray(text)
        return (0 until values.length()).map { index ->
            val item=values.getJSONObject(index)
            val quote=item.getJSONObject("quotes").getJSONObject("USD")
            TodayCoin(item.getString("symbol"),quote.getDouble("price"),
                quote.getDouble("percent_change_24h"),item.optString("last_updated"))
        }.also { require(it.isNotEmpty()) { "Asset price is unavailable" } }
    }

    fun commit(text:String):TodayCommit {
        val root=JSONObject(text)
        val commit=root.getJSONArray("commits").getJSONObject(0)
        val sha=commit.getString("sha")
        val branch=root.optString("branch",TodayDevelopmentSource.ANDROID_BRANCH)
        val details=commit.getJSONObject("commit")
        val message=details.optString("message").lineSequence().firstOrNull().orEmpty()
        val date=details.optJSONObject("committer")?.optString("date").orEmpty()
        require(sha.length>=7 && message.isNotBlank()) { "Commit is incomplete" }
        val runs=root.optJSONArray("workflow_runs")
        var ci="Belum disahkan"
        var ciUrl:String?=null
        if (runs!=null) for(index in 0 until runs.length()) {
            val run=runs.optJSONObject(index) ?: continue
            if(run.optString("head_sha")!=sha)continue
            // Other checks (web audits, previews, game tests) must not masquerade as the Android build.
            val workflowName=run.optString("name")
            val workflowPath=run.optString("path")
            val androidBuild=workflowName.contains("Android Full Linux",ignoreCase=true) ||
                workflowName.contains("Android Native",ignoreCase=true) ||
                workflowPath.contains("aksara-android-native.yml") ||
                workflowPath.contains("aksara-today-chat-v2-linux-owner.yml") ||
                workflowName.contains("AKSARA TODAY V3",ignoreCase=true) ||
                workflowPath.contains("aksara-today-v3-full-linux-owner.yml") ||
                workflowPath.substringBefore('@').endsWith("aksara-cortex-preview.yml") ||
                // Since releases build only on request, this one builds and tests every commit of main.
                workflowPath.substringBefore('@').endsWith("android-source-check.yml") ||
                workflowName.contains("Cortex APK QA",ignoreCase=true) || workflowName=="Aksara Cortex Foundation QA"
            if(!androidBuild)continue
            ci=when {
                run.optString("status")!="completed" -> "Sedang berjalan"
                run.optString("conclusion")=="success" -> "Lulus"
                run.optString("conclusion")=="failure" -> "Gagal"
                run.optString("conclusion")=="cancelled" -> "Dibatalkan"
                else -> "Tidak diketahui"
            }
            ciUrl=run.optString("html_url").takeIf { it.startsWith("https://github.com/") }
            break
        }
        // A GitHub commit author is NOT necessarily the person who pushed it.
        val author=details.optJSONObject("author")?.optString("name")?.takeIf { it.isNotBlank() }
            ?: commit.optJSONObject("author")?.optString("login")?.takeIf { it.isNotBlank() }
        var pushedBy:String?=null
        var pushCount:Int?=null
        var pushedAt:String?=null
        val events=root.optJSONArray("events") ?: JSONArray()
        for(index in 0 until events.length()) {
            val event=events.optJSONObject(index) ?: continue
            if(event.optString("type")!="PushEvent")continue
            val payload=event.optJSONObject("payload") ?: continue
            if(payload.optString("ref")!="refs/heads/$branch")continue
            // Only attribute a push when its head matches the displayed branch commit.
            val head=payload.optString("head").ifBlank { payload.optString("after") }
            if(head!=sha)continue
            val login=event.optJSONObject("actor")?.optString("login").orEmpty()
            if(login.isBlank())continue
            val eventAt=event.optString("created_at").takeIf { it.isNotBlank() }
            // Event feeds can contain multiple matching pushes; prefer the newest timestamp.
            if(pushedAt!=null && (eventAt==null || eventAt<=pushedAt!!))continue
            pushedBy=login
            pushCount=payload.optInt("size",-1).takeIf { it>0 }
            pushedAt=eventAt
        }
        return TodayCommit(sha,message,date,commit.optString("html_url"),ci,ciUrl,
            author,pushedBy,pushCount,pushedAt,parsePullRequest(root,sha,message),publishedApkStatus(root,sha,ci))
    }

    private fun parsePullRequest(root:JSONObject,sha:String,message:String):TodayPullRequest? {
        val pr=root.optJSONObject("pull_request") ?: return null
        val number=todayPullRequestNumber(message) ?: return null
        if(pr.optInt("number")!=number || !pr.optBoolean("merged") || pr.optString("merge_commit_sha")!=sha)return null
        fun login(obj:JSONObject?,key:String)=obj?.optJSONObject(key)?.optString("login")?.takeIf{it.isNotBlank()}
        val latest=linkedMapOf<String,String>()
        val reviews=root.optJSONArray("pull_request_reviews")
        if(reviews!=null && reviews.length()<100)for(i in 0 until reviews.length()) {
            val review=reviews.optJSONObject(i) ?: continue
            val reviewer=login(review,"user") ?: continue
            val state=review.optString("state")
            if(state in setOf("APPROVED","CHANGES_REQUESTED","DISMISSED")) latest[reviewer]=state
        }
        return TodayPullRequest(number,login(pr,"user"),login(pr,"merged_by"),latest.filterValues{it=="APPROVED"}.keys.toList(),pr.optString("title").trim())
    }
}

internal fun hasTodayLocationPermission(context:Context)=
    ContextCompat.checkSelfPermission(context,Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED ||
    ContextCompat.checkSelfPermission(context,Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED

internal suspend fun todayLocation(context:Context):Location? {
    if(!hasTodayLocationPermission(context))return null
    val manager=context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    val provider=when {
        manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
        manager.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
        else -> return null
    }
    val locationPrefs=context.getSharedPreferences("aksara_today_location",Context.MODE_PRIVATE)
    val now=System.currentTimeMillis()
    fun rememberCoarse(found:Location) {
        locationPrefs.edit()
            .putString("latitude",String.format(Locale.US,"%.3f",found.latitude))
            .putString("longitude",String.format(Locale.US,"%.3f",found.longitude))
            .putLong("at",found.time.coerceAtMost(System.currentTimeMillis())).apply()
    }
    val last=runCatching { manager.getLastKnownLocation(provider) }.getOrNull()
    if(last!=null && last.time in (now-60L*60_000L)..now &&
        last.latitude in -90.0..90.0 && last.longitude in -180.0..180.0) {
        rememberCoarse(last)
        return last
    }
    val current=suspendCancellableCoroutine<Location?> { continuation ->
        val cancellation=CancellationSignal()
        continuation.invokeOnCancellation { cancellation.cancel() }
        try {
            manager.getCurrentLocation(provider,cancellation,context.mainExecutor) { found ->
                if(continuation.isActive) continuation.resume(found)
            }
        } catch (_:Exception) {
            if(continuation.isActive) continuation.resume(null)
        }
    }
    if (!hasTodayLocationPermission(context)) {
        locationPrefs.edit().clear().apply()
        return null
    }
    if(current!=null && current.time > 0L && current.latitude in -90.0..90.0 && current.longitude in -180.0..180.0) {
        // Store only coarse coordinates for recovery, not full GPS precision.
        rememberCoarse(current)
        return current
    }
    val savedAt=locationPrefs.getLong("at",0L)
    if(savedAt<=0L || now-savedAt !in 0L..(6L*60L*60_000L))return null
    val lat=locationPrefs.getString("latitude",null)?.toDoubleOrNull()
    val lon=locationPrefs.getString("longitude",null)?.toDoubleOrNull()
    return if(lat!=null && lon!=null && lat in -90.0..90.0 && lon in -180.0..180.0)
        Location("aksara-coarse-cache").apply { latitude=lat;longitude=lon;time=savedAt;accuracy=150f }
    else null
}

internal class TodayRepository(context:Context) {
    private val marketQuotes=TodayMarketQuotes(context)
    private val prefs=context.applicationContext.getSharedPreferences("aksara_today_v1",Context.MODE_PRIVATE)
    private companion object {
        val client=my.aksara.nativeapp.core.network.SharedHttp.builder().connectTimeout(8,TimeUnit.SECONDS)
            .readTimeout(10,TimeUnit.SECONDS).callTimeout(14,TimeUnit.SECONDS).build()
    }

    private suspend fun request(url:String):String=withContext(Dispatchers.IO) {
        client.newCall(Request.Builder().url(url).header("Accept","application/json")
            .header("User-Agent","AksaraTodayAndroid/1.0").build()).awaitBoundedText(1_000_000).let { response ->
            if(!response.isSuccessful)throw IllegalStateException("HTTP "+response.code)
            response.text.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Respons kosong")
        }
    }

    // Cache first: a failed refresh must not replace a working snapshot with fake data.
    private suspend fun <T> cached(
        key:String, ttlMs:Long, force:Boolean=false, parser:(String)->T, loader:suspend()->String
    ):TodayFeed<T> = withContext(Dispatchers.IO) {
        val raw=prefs.getString(key,null)
        val updated=prefs.getLong(key+":at",0L)
        val previous=raw?.let { runCatching { parser(it) }.getOrNull() }
        val now=System.currentTimeMillis()
        if(!force && previous!=null && updated>0L && now>=updated && now-updated<ttlMs)
            return@withContext TodayFeed(previous,true,updated,TodayFreshness.CACHED)
        try {
            val response=loader()
            val value=parser(response)
            val received=System.currentTimeMillis()
            prefs.edit().putString(key,response).putLong(key+":at",received).apply()
            if(key.startsWith("prayer-v3:") || key.startsWith("prayer-zone:") || key.startsWith("weather:")) {
                // Bound coordinate/date-based entries; no indefinite location history.
                val prefix=key.substringBefore(':')+":"
                val keys=prefs.all.keys.filter { it.startsWith(prefix) && !it.endsWith(":at") }
                keys.sortedByDescending { prefs.getLong(it+":at",0L) }.drop(8).forEach {
                    prefs.edit().remove(it).remove(it+":at").apply()
                }
            }
            my.aksara.nativeapp.feature.chat.NativeRuntimeBus.publish("today."+key.substringBefore(':'),"live")
            TodayFeed(value,false,received,TodayFreshness.LIVE)
        } catch (e:Exception) {
            if(e is CancellationException) throw e
            TodayFeed(previous,previous!=null,updated.takeIf { it>0L },
                if(previous==null)TodayFreshness.UNAVAILABLE else TodayFreshness.STALE,
                e.message?.take(100) ?: "Source is unavailable")
        }
    }

    /** The timetable of a [zone] chosen by hand says nothing about a location, and stays for use without a network. */
    fun clearLocationData(zone:String?=null) {
        val keys=prefs.all.keys.filter {
            if(zone!=null&&it.startsWith("prayer-v3:manual:$zone:"))return@filter false
            it.startsWith("weather:") || it.startsWith("prayer:")
                || it.startsWith("prayer-v3:") || it.startsWith("prayer-zone:")
        }
        prefs.edit().apply { keys.forEach { remove(it) } }.apply()
    }

    suspend fun weather(location:Location,force:Boolean=false):TodayFeed<TodayWeather> {
        val lat=String.format(Locale.US,"%.3f",location.latitude)
        val lon=String.format(Locale.US,"%.3f",location.longitude)
        val url="https://api.open-meteo.com/v1/forecast?latitude="+lat+"&longitude="+lon+
            "&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,wind_speed_10m"+
            "&daily=precipitation_probability_max&hourly=precipitation_probability,temperature_2m"+
            "&forecast_hours=6&timezone=auto&forecast_days=1"
        return cached("weather:"+lat+":"+lon,TodayRefreshCoordinator.WEATHER_TTL_MS,force,TodayParsers::weather) { request(url) }
    }

    // Prefer official e-Solat; the existing Solat.my provider mirrors JAKIM data.
    // Each candidate must pass the same date, zone and five-prayer validation.
    private suspend fun prayerTimetable(zone:String,today:LocalDate):String {
        suspend fun candidate(url:String,source:String,date:LocalDate):JSONObject {
            val root=JSONObject(TodayParsers.normalizePrayerPayload(request(url),zone,date)).put("aksaraSource",source)
            TodayParsers.prayer(root.toString(),zone,date)
            return root
        }
        fun rows(root:JSONObject)=root.optJSONArray("prayerTime") ?: root.optJSONObject("data")?.optJSONArray("prayerTime") ?: root.optJSONArray("data")
        val official="JAKIM e-Solat"
        val solatMy="JAKIM melalui Solat.my"
        val waktu="JAKIM melalui Waktu Solat API"
        fun officialUrl()="https://www.e-solat.gov.my/index.php?r=esolatApi/takwimsolat&period=week&zone="+zone
        fun solatUrl(date:LocalDate)=if(date.year!=today.year) "https://solat.my/api/yearly/$zone/"+date.year else "https://solat.my/api/monthly/$zone/"+date.monthValue
        fun waktuUrl(date:LocalDate)="https://api.waktusolat.app/v2/solat/$zone?year=${date.year}&month=${date.monthValue}"
        val tomorrow=today.plusDays(1)
        var best:String?=null
        var lastError:Exception?=null
        for(source in listOf(official,solatMy,waktu)){
            try {
                val url=when(source){official->officialUrl();solatMy->solatUrl(today);else->waktuUrl(today)}
                val root=candidate(url,source,today)
                if(best==null)best=root.toString()
                if(TodayParsers.prayer(root.toString(),zone,today).nextDaySubuh!=null)return root.toString()
                if(source!=official && tomorrow.month!=today.month){
                    try {
                        val next=candidate(if(source==solatMy)solatUrl(tomorrow) else waktuUrl(tomorrow),source,tomorrow)
                        val target=rows(root)
                        val extra=rows(next)
                        if(target!=null && extra!=null)for(i in 0 until extra.length()){
                            val row=extra.optJSONObject(i)?:continue
                            if(TodayParsers.jakimDate(row.optString("date"))==tomorrow)target.put(row)
                        }
                        if(TodayParsers.prayer(root.toString(),zone,today).nextDaySubuh!=null)return root.toString()
                    }catch(e:Exception){if(e is CancellationException)throw e;lastError=e}
                }
            }catch(e:Exception){if(e is CancellationException)throw e;lastError=e}
        }
        return best ?: throw (lastError ?: IllegalStateException("Prayer times are unavailable"))
    }

    // Zone detection needs ~10 m precision near JAKIM boundaries; coordinates go only to the zone service.
    private suspend fun detectZone(location:Location,force:Boolean):TodayFeed<String> {
        val lat=String.format(Locale.US,"%.4f",location.latitude)
        val lon=String.format(Locale.US,"%.4f",location.longitude)
        // Independent zone cache survives timetable refresh failures and midnight.
        return cached("prayer-zone:$lat:$lon",24L*60*60_000L,force,TodayParsers::zone) {
            request("https://solat.my/api/detect?latitude="+lat+"&longitude="+lon)
        }
    }
    /** JAKIM zone code for the device location, so other lookups can send a zone instead of coordinates. */
    suspend fun prayerZone(location:Location):String? = detectZone(location,false).value

    suspend fun prayer(location:Location,force:Boolean=false):TodayFeed<TodayPrayer> {
        val detected=detectZone(location,force)
        val zone=detected.value ?: return TodayFeed(null,false,null,error=detected.error)
        val result=prayerByZone(zone,force)
        return if(detected.freshness==TodayFreshness.STALE && result.value!=null)
            result.copy(fromCache=true,freshness=TodayFreshness.STALE,error=detected.error) else result
    }

    suspend fun prayerByZone(input:String,force:Boolean=false):TodayFeed<TodayPrayer> {
        val zone=input.uppercase(Locale.US).trim()
        require(zone.matches(Regex("[A-Z]{3}0[1-9]"))) { "Kod zon solat tidak sah" }
        val today=LocalDate.now(ZoneId.of("Asia/Kuala_Lumpur"))
        return cached("prayer-v3:manual:$zone:$today",TodayRefreshCoordinator.PRAYER_TTL_MS,force,
            { TodayParsers.prayer(it,zone,today) }) {
            prayerTimetable(zone,today)
        }
    }

    suspend fun crypto(force:Boolean=false):TodayFeed<List<TodayCoin>> =
        cached("crypto",TodayRefreshCoordinator.CRYPTO_TTL_MS,force,TodayParsers::coins) {
            val result=JSONArray()
            // Independent quotes run in parallel; awaitAll preserves BTC/ETH/SOL order.
            coroutineScope {
                listOf("btc-bitcoin","eth-ethereum","sol-solana").map { id ->
                    async {
                        try { JSONObject(request("https://api.coinpaprika.com/v1/tickers/"+id)).also{TodayParsers.coins(JSONArray().put(it).toString())} }
                        catch(cancelled:kotlinx.coroutines.CancellationException){throw cancelled}
                        catch(_:Exception){null}
                    }
                }.awaitAll().filterNotNull().forEach { quote -> result.put(quote) }
            }
            val present=(0 until result.length()).map{result.getJSONObject(it).optString("symbol")}.toSet()
            val missing=listOf("BTC","ETH","SOL").filterNot{it in present}
            if(missing.isNotEmpty()){
                val fallback=marketQuotes.quotes(force=force)
                if(!fallback.cached)missing.forEach{symbol->
                    val quote=fallback.quotes[symbol]?:return@forEach
                    val change=quote.change24h?:return@forEach
                    result.put(JSONObject().put("symbol",symbol).put("last_updated",quote.updatedAt?.let{java.time.Instant.ofEpochSecond(it).toString()}.orEmpty()).put("quotes",JSONObject().put("USD",JSONObject().put("price",quote.usd).put("percent_change_24h",change))))
                }
            }
            result.toString()
        }

    suspend fun github(force:Boolean=false):TodayFeed<TodayCommit> = github(force,TodayDevelopmentSource.ANDROID_BRANCH)

    suspend fun github(force:Boolean,branch:String):TodayFeed<TodayCommit> {
        require(branch in setOf(TodayDevelopmentSource.ANDROID_BRANCH,TodayDevelopmentSource.GATEWAY_BRANCH))
        val encoded=java.net.URLEncoder.encode(branch,"UTF-8")
        return cached(if(branch==TodayDevelopmentSource.ANDROID_BRANCH)"github-android-main-current" else "github-native-gateway-current",TodayRefreshCoordinator.GITHUB_TTL_MS,force,TodayParsers::commit) {
            val base=if(branch==TodayDevelopmentSource.ANDROID_BRANCH) TodayDevelopmentSource.ANDROID_REPO else TodayDevelopmentSource.WEB_REPO
            val commits=JSONArray(request(base+"/commits?sha="+encoded+"&per_page=1"))
            require(commits.length()>0) { "No commits" }
            // CI may be temporarily unavailable; preserve the real commit and mark CI unknown.
            val runs=runCatchingCancellable {
                JSONObject(request(base+"/actions/runs?branch="+encoded+"&head_sha="+commits.getJSONObject(0).getString("sha")+"&per_page=30"))
                    .optJSONArray("workflow_runs") ?: JSONArray()
            }.getOrDefault(JSONArray())
            // Public events are optional: rate limits must not hide a confirmed commit.
            val events=runCatchingCancellable {
                JSONArray(request(base+"/events?per_page=30"))
            }.getOrDefault(JSONArray())
            val payload=JSONObject().put("branch",branch).put("commits",commits).put("workflow_runs",runs).put("events",events)
            val head=commits.getJSONObject(0)
            if(branch==TodayDevelopmentSource.ANDROID_BRANCH){
                val releases=try { JSONArray(request(base+"/releases?per_page=30")) }
                    catch(cancelled:kotlinx.coroutines.CancellationException){throw cancelled}
                    catch(_:Exception){null}
                if(releases!=null)payload.put("releases",releases)
            }
            val message=head.optJSONObject("commit")?.optString("message").orEmpty().lineSequence().firstOrNull().orEmpty()
            todayPullRequestNumber(message)?.let { number ->
                val pr=try { JSONObject(request(base+"/pulls/"+number)) }
                    catch(cancelled:kotlinx.coroutines.CancellationException){throw cancelled}
                    catch(_:Exception){null}
                if(pr!=null && pr.optBoolean("merged") && pr.optString("merge_commit_sha")==head.optString("sha")) {
                    payload.put("pull_request",pr)
                    val reviews=try { JSONArray(request(base+"/pulls/"+number+"/reviews?per_page=100")) }
                        catch(cancelled:kotlinx.coroutines.CancellationException){throw cancelled}
                        catch(_:Exception){null}
                    if(reviews!=null)payload.put("pull_request_reviews",reviews)
                }
            }
            payload.toString()
        }
    }
}
