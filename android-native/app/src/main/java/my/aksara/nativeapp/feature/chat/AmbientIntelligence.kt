package my.aksara.nativeapp.feature.chat

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.design.aksaraMotionEntrance
import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.feature.today.TodayParsers
import my.aksara.nativeapp.feature.today.TodayRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.async
import my.aksara.nativeapp.feature.today.TodayRefreshCoordinator
import my.aksara.nativeapp.feature.today.hasTodayLocationPermission
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.random.Random

/** Pure launch gate: ordinary backgrounding never opens a new entry. */
internal class AmbientEntryGate {
    private var opened=false
    fun started(main:Boolean):Boolean {
        if(!main||opened)return false
        opened=true
        return true
    }
    fun destroyed(main:Boolean,finishing:Boolean,changingConfigurations:Boolean,taskRoot:Boolean) {
        if(main&&finishing&&!changingConfigurations&&taskRoot)opened=false
    }
}

/** One greeting per fresh MainActivity task entry. */
internal object AmbientAppEntry : Application.ActivityLifecycleCallbacks {
    private val mutable=MutableStateFlow(0L)
    val epoch=mutable.asStateFlow()
    private val entry=AmbientEntryGate()
    private var installed=false
    fun install(app:Application) {
        if(installed)return
        installed=true
        app.registerActivityLifecycleCallbacks(this)
    }
    override fun onActivityStarted(activity:Activity) {
        if(entry.started(activity is my.aksara.nativeapp.MainActivity))mutable.value++
    }
    override fun onActivityStopped(activity:Activity){}
    override fun onActivityCreated(activity:Activity,savedInstanceState:Bundle?){}
    override fun onActivityResumed(activity:Activity){}
    override fun onActivityPaused(activity:Activity){}
    override fun onActivitySaveInstanceState(activity:Activity,outState:Bundle){}
    override fun onActivityDestroyed(activity:Activity){
        entry.destroyed(activity is my.aksara.nativeapp.MainActivity,activity.isFinishing,activity.isChangingConfigurations,activity.isTaskRoot)
    }
}

internal data class AmbientSentence(val id:String,val category:String,val gate:String,val topic:String,val question:Boolean,val text:String)
internal data class AmbientSnapshot(val now:ZonedDateTime,val weather:String?,val prayer:String?,val battery:Int?,
    val memoryAllowed:Boolean,val hasHistory:Boolean,val profile:AmbientProfile=AmbientProfile(),
    val prayerMinutes:Long?=null,val prayerKey:String?=null,val rainChance:Int?=null,val rainNow:Boolean=false,val heatForecast:Double?=null) {
    val dayPart:String get()=when(now.hour){in 0..4->"late";in 5..11->"morning";in 12..13->"noon";in 14..18->"afternoon";in 19..21->"evening";else->"night"}
    val timeLabel:String get()=if(profile.language=="en") now.format(java.time.format.DateTimeFormatter.ofPattern("h:mm a",Locale.US)) else
        "pukul "+now.format(java.time.format.DateTimeFormatter.ofPattern("h:mm",Locale.US))+" "+when(dayPart){"late","morning"->"pagi";"noon"->"tengah hari";"afternoon"->"petang";else->"malam"}
    val dayLabel:String get()=(if(profile.language=="en")listOf("Monday","Tuesday","Wednesday","Thursday","Friday","Saturday","Sunday")else listOf("Isnin","Selasa","Rabu","Khamis","Jumaat","Sabtu","Ahad"))[now.dayOfWeek.value-1]
}
internal data class AmbientBubble(val id:String,val text:String)
internal data class AmbientOpening(val epoch:Long,val anchor:String?,val at:Long,val bubbles:List<AmbientBubble>,
    val revealed:Int=0,val consumed:Boolean=false) {
    val visible:List<AmbientBubble> get()=bubbles.take(revealed)
    val typing:Boolean get()=!consumed&&revealed<bubbles.size
    fun freezeRevealed():AmbientOpening = if(typing&&revealed>0)copy(bubbles=visible)else this
    fun replyContext(anchorId:String?,question:String):String {
        if(consumed||anchor!=anchorId||visible.isEmpty()||question.isBlank()||question.trimStart().startsWith("/")||
            question.trimStart().startsWith("CAMERA_VISION_SEARCH:",true))return ""
        // Ordinary replies may refer to the just-shown message, but private or command text must not carry it.
        if(NativeSemanticRetrieval.isPrivate(question))return ""
        val latestQuestion=visible.lastOrNull{it.text.contains('?')}
        val normalized=question.trim().lowercase(Locale.ROOT)
        val shortReply=Regex("""^(?:ya|ye|yep|yes|no|tak|tidak|belum|dah|sudah|ok|okay|baik|boleh|sure|not yet|already|maybe|mungkin|nanti|never|betul|setuju|nak|mahu|teruskan|sambung|continue|go ahead)(?:\b|[,.!?])""").containsMatchIn(normalized)
        val refersToOpening=Regex("""\b(?:tadi|greeting|sambutan|mesej awal|soalan tadi|first message|what you said|your question|you asked)\b""").containsMatchIn(normalized)
        val words=ContextPolicy.conceptTokens(normalized)
        val matching=visible.filter{bubble->ContextPolicy.conceptTokens(bubble.text).intersect(words).size>=2}
        val freeformReply=normalized.length<=100&&normalized.split(Regex("\\s+")).size<=6&&
            !normalized.contains('?')&&!Regex("""^(?:apa|what|how|why|kenapa|mengapa|bagaimana|macam mana|tolong|please|buat|create|explain|terangkan|cari|search|siapa|who|where|bila|when|berapa|how much)\b""").containsMatchIn(normalized)
        val relevant=when {
            refersToOpening -> visible
            matching.isNotEmpty() -> matching
            (shortReply||freeformReply) && latestQuestion!=null -> listOf(latestQuestion)
            shortReply -> visible.takeLast(1)
            else -> emptyList()
        }
        return relevant.joinToString("\n"){it.text}.take(1200)
    }
}

internal object AmbientSelection {
    fun parse(line:String):AmbientSentence? {
        val fields=line.split('\t',limit=6)
        if(fields.size!=6||fields[0].isBlank()||fields[5].isBlank()||fields[4] !in setOf("Q","S"))return null
        return AmbientSentence(fields[0],fields[1],fields[2],fields[3],fields[4]=="Q",fields[5])
    }
    fun eligible(row:AmbientSentence,s:AmbientSnapshot):Boolean=when(row.category){
        "temporal"->row.gate==s.dayPart
        "weather"->s.weather!=null
        "prayer"->s.prayer!=null
        "device"->s.battery!=null&&s.battery in 0..20
        "memory","continuity"->s.memoryAllowed&&s.hasHistory
        else->true
    }
    fun render(row:AmbientSentence,s:AmbientSnapshot):String=row.text.replace("{time}",s.timeLabel)
        .replace("{day}",s.dayLabel).replace("{weather}",s.weather.orEmpty()).replace("{prayer}",s.prayer.orEmpty())
        .replace("{battery}",s.battery?.toString().orEmpty())
    private fun weight(row:AmbientSentence,snapshot:AmbientSnapshot):Int=
        (when(row.category){"prayer"->12;"device"->9;"temporal"->8;"weather"->6;"continuity"->4;"session"->4;else->2})+
        (if(row.category in snapshot.profile.preferredCategories)6 else 0)
    /** Compact non-conversational notification, never a question expecting chat context. */
    fun islandSentence(rows:List<AmbientSentence>,snapshot:AmbientSnapshot,recent:List<String>,random:Random=Random.Default):AmbientSentence? {
        val candidates=rows.filter{!it.question&&it.category !in setOf("prayer","weather","device","memory","continuity","session")&&eligible(it,snapshot)&&render(it,snapshot).length<=90}
        val fresh=candidates.filter{it.id !in recent}.ifEmpty{candidates}
        if(fresh.isEmpty())return null
        val preferred=fresh.filter{it.category in snapshot.profile.preferredCategories||it.category=="temporal"}
        return (if(preferred.isNotEmpty()&&random.nextBoolean())preferred else fresh).random(random)
    }
    internal fun similar(first:String,second:String):Boolean {
        val a=ContextPolicy.conceptTokens(first)
        val b=ContextPolicy.conceptTokens(second)
        return a.size>=4&&b.size>=4&&a.intersect(b).size.toDouble()/minOf(a.size,b.size)>=.80
    }

    fun select(rows:List<AmbientSentence>,snapshot:AmbientSnapshot,recent:List<String>,random:Random=Random.Default):List<AmbientSentence> {
        val pool=rows.filter{eligible(it,snapshot)}
        val selected=mutableListOf<AmbientSentence>()
        val recentIds=recent.toSet()
        val recentTopics=recent.takeLast(36).map{it.substringBeforeLast('-')}.toSet()
        val recentlyShown=recent.takeLast(6).map{it.removePrefix("en-").substringBefore('-')}.toSet()
        // Anchor the opening in actual time, then rotate contextual and conversational categories.
        val temporal=pool.filter{it.category=="temporal"}
        val first=temporal.filter{it.id !in recentIds&&it.id.substringBeforeLast('-') !in recentTopics}
            .ifEmpty{temporal.filter{it.id !in recentIds}}.ifEmpty{temporal}
        if(first.isNotEmpty())selected.add(first.random(random))
        repeat(3-selected.size) {
            val used=selected.map{it.category}.toSet()
            val candidates=pool.filter{it.category !in used&&selected.none{old->old.topic==it.topic}&&(!it.question||selected.none{old->old.question})&&
                (it.category !in setOf("prayer","device","health")||it.category !in recentlyShown)}
            val fresh=candidates.filter{it.id !in recentIds && it.id.substringBeforeLast('-') !in recentTopics && it.category !in recentlyShown}
                .ifEmpty{candidates.filter{it.id !in recentIds && it.id.substringBeforeLast('-') !in recentTopics}}
                .ifEmpty{candidates.filter{it.id !in recentIds}}.ifEmpty{candidates}
            if(fresh.isEmpty())return@repeat
            val grouped=fresh.groupBy{it.category}.values.toList()
            val total=grouped.sumOf{weight(it.first(),snapshot)}
            var draw=random.nextInt(total)
            val chosen=grouped.firstOrNull{group->draw-=weight(group.first(),snapshot);draw<0}?:grouped.last()
            val candidate=chosen.shuffled(random).take(16).firstOrNull{row->selected.none{similar(render(it,snapshot),render(row,snapshot))}}
            if(candidate!=null)selected.add(candidate)
        }
        // Place the only explicit question last, so a short reply has an obvious target.
        return selected.sortedBy{it.question}
    }
}

/** Cache reader plus foreground-only refresh via the existing Dashboard repository. */
internal object AmbientContextReader {
    /** Reuse Dashboard transport and TTLs. No new permission, active GPS or unrelated feeds. */
    suspend fun refresh(context:Context)=coroutineScope {
        val repository=TodayRepository(context)
        val manual=context.getSharedPreferences("aksara_today_prayer_zone",Context.MODE_PRIVATE)
            .getString("manual_zone",null)?.takeIf{it.matches(Regex("[A-Z]{3}0[1-9]"))}
        val location=withContext(Dispatchers.IO){
            if(!hasTodayLocationPermission(context))return@withContext null
            val manager=context.getSystemService(android.location.LocationManager::class.java)?:return@withContext null
            val now=System.currentTimeMillis()
            val candidates=listOf(android.location.LocationManager.NETWORK_PROVIDER,android.location.LocationManager.GPS_PROVIDER)
                .mapNotNull{provider->runCatching{if(manager.isProviderEnabled(provider))manager.getLastKnownLocation(provider)else null}.getOrNull()}
            val last=candidates.filter{now-it.time in 0L..TodayRefreshCoordinator.LOCATION_TTL_MS&&
                it.latitude in -90.0..90.0&&it.longitude in -180.0..180.0}.maxByOrNull{it.time}
            if(last!=null&&hasTodayLocationPermission(context)){
                context.getSharedPreferences("aksara_today_location",Context.MODE_PRIVATE).edit()
                    .putString("latitude",String.format(Locale.US,"%.3f",last.latitude))
                    .putString("longitude",String.format(Locale.US,"%.3f",last.longitude)).putLong("at",last.time).apply()
                last
            }else null
        }
        val weather=async{if(location!=null&&hasTodayLocationPermission(context))repository.weather(location);Unit}
        val prayer=async{if(manual!=null)repository.prayerByZone(manual)
            else if(location!=null&&hasTodayLocationPermission(context))repository.prayer(location);Unit}
        weather.await();prayer.await()
        Unit
    }
    fun read(context:Context,memory:Boolean,hasHistory:Boolean,profile:AmbientProfile=AmbientProfile()):AmbientSnapshot {
        val now=ZonedDateTime.now()
        val clock=System.currentTimeMillis()
        val cache=context.getSharedPreferences("aksara_today_v1",Context.MODE_PRIVATE)
        val location=context.getSharedPreferences("aksara_today_location",Context.MODE_PRIVATE)
        val permitted=hasTodayLocationPermission(context)
        val locationFresh=permitted && clock-location.getLong("at",0L) in 0L..TodayRefreshCoordinator.LOCATION_TTL_MS
        fun fresh(key:String,ttl:Long):String? {
            val at=cache.getLong(key+":at",0L)
            return if(at>0&&clock-at in 0L..ttl)cache.getString(key,null)else null
        }
        val lat=location.getString("latitude",null)
        val lon=location.getString("longitude",null)
        val weatherFeed=if(locationFresh&&lat!=null&&lon!=null)runCatching {
            fresh("weather:$lat:$lon",TodayRefreshCoordinator.WEATHER_TTL_MS)?.let(TodayParsers::weather)
                ?.takeIf{it.celsius.isFinite()&&it.celsius in -90.0..65.0}
        }.getOrNull()else null
        val rainNow=weatherFeed?.code?.let{it in 51..67||it in 80..82||it in 95..99}==true
        val weather=weatherFeed?.let{String.format(Locale.US,"%.0f°C",it.celsius)+(if(rainNow)if(profile.language=="en")" with reported rain" else " dengan hujan yang dilaporkan" else "")}
        val manual=context.getSharedPreferences("aksara_today_prayer_zone",Context.MODE_PRIVATE).getString("manual_zone",null)
        val automaticZone=if(locationFresh)runCatching {
            val manager=context.getSystemService(android.location.LocationManager::class.java)
            val provider=when {
                manager?.isProviderEnabled(android.location.LocationManager.NETWORK_PROVIDER)==true -> android.location.LocationManager.NETWORK_PROVIDER
                manager?.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER)==true -> android.location.LocationManager.GPS_PROVIDER
                else -> null
            }
            val last=provider?.let{manager?.getLastKnownLocation(it)}
                ?.takeIf{String.format(Locale.US,"%.3f",it.latitude)==lat&&String.format(Locale.US,"%.3f",it.longitude)==lon}
                ?:listOf(android.location.LocationManager.NETWORK_PROVIDER,android.location.LocationManager.GPS_PROVIDER)
                    .mapNotNull{p->runCatching{if(manager?.isProviderEnabled(p)==true)manager.getLastKnownLocation(p)else null}.getOrNull()}
                    .filter{String.format(Locale.US,"%.3f",it.latitude)==lat&&String.format(Locale.US,"%.3f",it.longitude)==lon}.maxByOrNull{it.time}
            if(last==null||clock-last.time !in 0L..TodayRefreshCoordinator.LOCATION_TTL_MS) null
            else {
                val preciseLat=String.format(Locale.US,"%.4f",last.latitude)
                val preciseLon=String.format(Locale.US,"%.4f",last.longitude)
                fresh("prayer-zone:$preciseLat:$preciseLon",24L*60L*60_000L)?.let(TodayParsers::zone)
            }
        }.getOrNull()else null
        val zone=manual?.takeIf{it.matches(Regex("[A-Z]{3}0[1-9]"))} ?: automaticZone
        // No active GPS request: only a fresh, exact cache-key match may supply an automatic zone.
        val kl=now.withZoneSameInstant(ZoneId.of("Asia/Kuala_Lumpur"))
        val prayerFeed=zone?.let{z->runCatching{
            fresh("prayer-v3:manual:$z:${kl.toLocalDate()}",TodayRefreshCoordinator.PRAYER_TTL_MS)
                ?.let{TodayParsers.prayer(it,z,kl.toLocalDate())}
        }.getOrNull()}
        val prayer=prayerFeed?.let{feed->
            val times=feed.times.map{(name,time)->Triple(name,kl.toLocalDate(),LocalTime.parse(time))}+
                listOfNotNull(feed.nextDaySubuh?.let{Triple("Subuh",kl.toLocalDate().plusDays(1),LocalTime.parse(it))})
            times.mapNotNull{(name,date,time)->
                val seconds=ChronoUnit.SECONDS.between(kl.toLocalDateTime(),date.atTime(time))
                if(seconds in 1..1800)Triple(name,(seconds+59)/60,"$zone:$date:$name")else null
            }.minByOrNull{it.second}
        }
        val battery=NativeResourceGovernor.batteryPercent(context)
        return AmbientSnapshot(now,weather,prayer?.first,battery,memory,hasHistory,profile,prayer?.second,prayer?.third,
            weatherFeed?.rainNext3Hours?.takeIf{it in 0..100},rainNow,weatherFeed?.maxTemperatureNext3Hours)
    }
}

internal object AmbientReadingDuration {
    fun millis(text:String):Long=(12_000L+text.trim().length*80L).coerceIn(12_000L,20_000L)
}

internal object AmbientIdleInterval {
    fun millis(random:Random=Random.Default):Long=random.nextLong(8_000L,16_001L)
}

/** Process-owned transient state; the only persisted information is recent sentence IDs. */
internal data class AmbientIslandPresentation(val text:String,val epoch:Long,val expiresAt:Long) {
    fun remaining(now:Long):Long=(expiresAt-now).coerceAtLeast(0L)
}
/** One selection per fresh-launch epoch, even when eligibility changes before publication. */
internal class AmbientLaunchSelection {
    private var selectedEpoch=0L
    private var selectedText:String?=null
    @Synchronized fun select(epoch:Long,choose:()->String):String? {
        if(epoch<=0L||epoch<selectedEpoch)return null
        if(epoch==selectedEpoch)return selectedText
        val text=choose()
        selectedEpoch=epoch
        selectedText=text
        return text
    }
    @Synchronized fun discardThrough(epoch:Long) {
        selectedEpoch=maxOf(selectedEpoch,epoch)
        selectedText=null
    }
}
internal class AmbientController(private val app:Application) {
    private val dayReminders=SaraDayReminders(app)
    private var pendingDayReminder:Triple<String,SaraDayReminder,String>?=null
    private var pendingCalendarReminder:Pair<String,SaraCalendarProjection.Candidate>?=null
    private val islandMutable=MutableStateFlow<AmbientIslandPresentation?>(null)
    val islandState=islandMutable.asStateFlow()
    fun currentIsland(now:Long=android.os.SystemClock.elapsedRealtime()):AmbientIslandPresentation? {
        val current=islandMutable.value ?: return null
        if(current.remaining(now)==0L){islandMutable.value=null;return null}
        return current
    }
    fun publishIsland(text:String,epoch:Long,now:Long=android.os.SystemClock.elapsedRealtime(),allowSaraReminders:Boolean=true) {
        if(epoch<latestEpoch||epoch<lastIslandEpoch||currentIsland(now)!=null)return
        val day=pendingDayReminder?.takeIf{it.first==text}
        val calendar=pendingCalendarReminder?.takeIf{it.first==text}
        if(day!=null&&(!allowSaraReminders||day.second !in dayReminders.due(ZonedDateTime.now())))return
        if(calendar!=null&&(!allowSaraReminders||!SaraCalendarProjection.undelivered(app,calendar.second)||SaraDayReminderPolicy.quiet(ZonedDateTime.now().hour)))return
        val presentation=AmbientIslandPresentation(text,epoch,now+AmbientReadingDuration.millis(text))
        islandMutable.value=presentation
        nextOrdinaryAt=presentation.expiresAt+AmbientIdleInterval.millis()
        day?.let{dayReminders.publish(it.second,it.third);dayReminders.markDelivered(it.second)}
        pendingDayReminder=null
        calendar?.let{SaraCalendarProjection.markDelivered(app,it.second)}
        pendingCalendarReminder=null
        markIslandDisplayed(epoch)
    }
    fun expireIsland(expected:AmbientIslandPresentation,now:Long=android.os.SystemClock.elapsedRealtime()) {
        if(islandMutable.value==expected&&expected.remaining(now)==0L)islandMutable.value=null
    }
    private val mutable=MutableStateFlow<AmbientOpening?>(null)
    val state=mutable.asStateFlow()
    private val libraries=mutableMapOf<String,List<AmbientSentence>>()
    private var latestEpoch=0L
    private var lastIslandEpoch=0L
    private val launchSelection=AmbientLaunchSelection()
    private var lastIslandAt:Long?=null
    private var nextOrdinaryAt=0L
    fun nextCheckDelay(now:Long=android.os.SystemClock.elapsedRealtime()):Long =
        (nextOrdinaryAt-now).takeIf{it>0L}?.coerceAtMost(15_000L)?:15_000L
    private var lastDashboardAttempt:Long?=null
    suspend fun refreshDashboardIfDue(){
        val elapsed=android.os.SystemClock.elapsedRealtime()
        if(lastDashboardAttempt?.let{elapsed-it<300_000L}==true)return
        lastDashboardAttempt=elapsed
        try{withTimeoutOrNull(25_000L){AmbientContextReader.refresh(app)}}
        catch(e:CancellationException){throw e}
        catch(_:Exception){/* Fresh cache or no reminder; never substitute a guess. */}
    }
    /** Read fresh authorized Dashboard cache only. No chat, memory writes, cloud inference or new GPS request. */
    suspend fun nextIsland(epoch:Long,profile:AmbientProfile,allowSaraReminders:Boolean=false):String? {
        pendingDayReminder=null
        pendingCalendarReminder=null
        if(epoch<=0)return null
        val generation=invalidation
        val language=if(profile.language=="en")"en" else "ms"
        val en=language=="en"
        val cached=libraries[language]
        val (snapshot,rows)=withContext(Dispatchers.IO){
            val context=try{AmbientContextReader.read(app,false,false,profile)}catch(e:CancellationException){throw e}catch(_:Exception){AmbientSnapshot(ZonedDateTime.now(),null,null,null,false,false,profile)}
            val catalog=cached?:runCatching{app.assets.open("ambient/sentences-$language.tsv").bufferedReader().useLines{lines->lines.mapNotNull(AmbientSelection::parse).toList()}}.getOrDefault(emptyList())
            context to catalog
        }
        if(generation!=invalidation)return null
        libraries[language]=rows
        val elapsed=android.os.SystemClock.elapsedRealtime()
        val wall=System.currentTimeMillis()
        val prayerKey=snapshot.prayerKey
        val prayerMinutes=snapshot.prayerMinutes
        val prayer=snapshot.prayer
        val sentPrayer=prefs.getString("island-prayers","").orEmpty().split(",").filter{it.isNotBlank()}
        val rainAt=prefs.getLong("island-rain-at",0L)
        val batteryAt=prefs.getLong("island-battery-at",0L)
        val launchGreeting=if(epoch>lastIslandEpoch)withContext(Dispatchers.IO){
            SaraContentCatalog.read(app,"03_ambient")
        }else null
        if(generation!=invalidation)return null
        val due=if(allowSaraReminders&&epoch<=lastIslandEpoch)dayReminders.due(snapshot.now).firstOrNull() else null
        val calendar=if(allowSaraReminders&&epoch<=lastIslandEpoch)withContext(Dispatchers.IO){SaraCalendarProjection.read(app,snapshot.now).firstOrNull{SaraCalendarProjection.undelivered(app,it)}} else null
        val dayCatalogue=if(due!=null||calendar!=null)withContext(Dispatchers.IO){SaraContentCatalog.read(app,"07_your_day")} else null
        if(generation!=invalidation)return null
        val dayText=due?.takeIf{dayReminders.enabled(it)}?.let{kind->
            SaraContentCatalog.rows(dayCatalogue,"entries").firstOrNull{it.optString("id")==kind.id}
                ?.optJSONObject("surfaces")?.optJSONObject("dynamic_island")?.let{SaraContentCatalog.localized(it,en)}?.takeIf{it.isNotBlank()}
        }
        val calendarText=calendar?.let{candidate->SaraContentCatalog.rows(dayCatalogue,"entries").firstOrNull{it.optString("id")==candidate.id}
            ?.optJSONObject("surfaces")?.optJSONObject("dynamic_island")?.let{SaraContentCatalog.localized(it,en)}?.takeIf{it.isNotBlank()}}
        pendingCalendarReminder=null
        pendingDayReminder=null
        val text=when {
            epoch>lastIslandEpoch->launchSelection.select(epoch){
                val recent=prefs.getString("recent",null).orEmpty().split(",").filter{it.isNotBlank()}
                val greeting=SaraContentCatalog.freshGreeting(launchGreeting,snapshot.now,en,recent,recent.isNotEmpty()||lastIslandEpoch>0)
                if(greeting!=null){
                    prefs.edit().putString("recent",(recent.filterNot{it==greeting.first}+greeting.first).takeLast(180).joinToString(",")).apply()
                    greeting.second
                }else if(en)"I'm here for you." else "Saya ada di sini untuk awak."
            }
            prayerKey!=null&&prayerMinutes!=null&&prayer!=null&&prayerKey !in sentPrayer->{
                prefs.edit().putString("island-prayers",(sentPrayer+prayerKey).takeLast(24).joinToString(",")).apply()
                if(en)"$prayer prayer in $prayerMinutes min." else "Waktu $prayer dalam $prayerMinutes minit."
            }
            (snapshot.rainNow||(snapshot.rainChance?:0)>=70)&&wall-rainAt>=3L*60*60_000->{
                prefs.edit().putLong("island-rain-at",wall).apply()
                if(snapshot.rainNow)if(en)"Rain reported nearby." else "Hujan dilaporkan di kawasan kau."
                else if(en)"Rain chance ${snapshot.rainChance}% within 3 hours." else "Peluang hujan ${snapshot.rainChance}% dalam 3 jam."
            }
            snapshot.battery?.let{it in 0..15}==true&&wall-batteryAt>=60L*60_000->{
                prefs.edit().putLong("island-battery-at",wall).apply()
                if(en)"Battery low · ${snapshot.battery}%" else "Bateri rendah · ${snapshot.battery}%"
            }
            calendarText!=null&&calendar!=null->{pendingCalendarReminder=calendarText to calendar;calendarText}
            dayText!=null&&due!=null->{
                val copy=SaraContentCatalog.rows(dayCatalogue,"entries").firstOrNull{it.optString("id")==due.id}
                    ?.optJSONObject("surfaces")?.optJSONObject("notification")
                pendingDayReminder=Triple(dayText,due,SaraContentCatalog.localized(copy,en))
                dayText
            }
            elapsed>=nextOrdinaryAt->{
                val recent=prefs.getString("recent",null).orEmpty().split(",").filter{it.isNotBlank()}
                AmbientSelection.islandSentence(rows,snapshot,recent)?.let{sentence->
                    prefs.edit().putString("recent",(recent.filterNot{it==sentence.id}+sentence.id).takeLast(180).joinToString(",")).apply()
                    AmbientSelection.render(sentence,snapshot)
                }
            }
            else->null
        }
        if(text!=null)lastIslandAt=elapsed
        return text
    }
    /** Publication consumes the epoch; interrupted pre-publication selection reuses the same text. */
    fun markIslandDisplayed(epoch:Long){lastIslandEpoch=maxOf(lastIslandEpoch,epoch)}
    private var invalidation=0L
    // Only in-memory, bounded by size and lifetime. Never stored in preferences or transcript.
    private val replyContexts=linkedMapOf<String,Pair<Long,String>>()
    private val prefs=app.getSharedPreferences("aksara_ambient_ids",Context.MODE_PRIVATE)
    suspend fun prepare(epoch:Long,anchor:String?,memoryAllowed:Boolean,hasHistory:Boolean,profile:AmbientProfile=AmbientProfile()) {
        if(epoch<=latestEpoch)return
        val generation=invalidation
        val language=if(profile.language=="en")"en"else "ms"
        val cached=libraries[language]
        val (rows,bubbles)=withContext(Dispatchers.IO){
            val catalog=cached?:runCatching{
                val path=if(language=="en")"ambient/sentences-en.tsv"else "ambient/sentences-ms.tsv"
                app.assets.open(path).bufferedReader().useLines{lines->lines.mapNotNull(AmbientSelection::parse).toList()}
            }.getOrDefault(emptyList())
            val snapshot=AmbientContextReader.read(app,memoryAllowed,hasHistory,profile)
            val recent=prefs.getString("recent",null).orEmpty().split(',').filter{it.isNotBlank()}
            catalog to AmbientSelection.select(catalog,snapshot,recent).map{AmbientBubble(it.id,AmbientSelection.render(it,snapshot))}
                .ifEmpty{listOf(AmbientBubble("fallback",if(language=="en")"Welcome back. What would you like to explore?"else "Selamat datang. Apa yang mahu kau terokai hari ini?"))}
        }
        if(epoch<=latestEpoch||generation!=invalidation)return
        libraries[language]=rows
        latestEpoch=epoch
        mutable.value=AmbientOpening(epoch,anchor,System.currentTimeMillis(),bubbles)
    }
    fun reveal(epoch:Long) {
        val current=mutable.value?:return
        if(current.epoch!=epoch||!current.typing)return
        val next=current.copy(revealed=current.revealed+1)
        mutable.value=next
        val id=next.visible.last().id
        if(id=="fallback")return
        val ids=prefs.getString("recent",null).orEmpty().split(',').filter{it.isNotBlank()}
        prefs.edit().putString("recent",(ids.filterNot{it==id}+id).takeLast(180).joinToString(",")).apply()
    }
    /** A menu visit must not resume an unseen tail of the same opening. Keep the visible reply context. */
    fun freezeVisible(epoch:Long) {
        val current=mutable.value?:return
        if(current.epoch==epoch&&current.typing&&current.revealed>0){
            mutable.value=current.freezeRevealed()
        }
    }
    fun consume(epoch:Long) {
        val current=mutable.value?:return
        if(current.epoch==epoch)mutable.value=current.copy(consumed=true)
    }
    fun rememberReply(userId:String,context:String) {
        if(context.isBlank())return
        val now=android.os.SystemClock.elapsedRealtime()
        replyContexts.entries.removeAll{now-it.value.first>30L*60_000L}
        replyContexts[userId]=now to context.take(1200)
        while(replyContexts.size>12)replyContexts.remove(replyContexts.keys.first())
    }
    fun replyForRetry(userId:String):String {
        val entry=replyContexts[userId]?:return ""
        if(android.os.SystemClock.elapsedRealtime()-entry.first>30L*60_000L){
            replyContexts.remove(userId);return ""
        }
        return entry.second
    }
    fun hide(epoch:Long) {
        invalidation++
        latestEpoch=maxOf(latestEpoch,epoch)
        if(mutable.value?.epoch==epoch)mutable.value=null
    }
    fun clearLocal() {
        invalidation++
        latestEpoch=maxOf(latestEpoch,AmbientAppEntry.epoch.value)
        mutable.value=null
        islandMutable.value=null
        replyContexts.clear()
        pendingDayReminder=null
        pendingCalendarReminder=null
        SaraDayReminder.values().forEach{dayReminders.setNotify(it,false)}
        SaraCalendarProjection.setEnabled(app,false)
        lastIslandEpoch=AmbientAppEntry.epoch.value
        launchSelection.discardThrough(lastIslandEpoch)
        lastIslandAt=android.os.SystemClock.elapsedRealtime()
        nextOrdinaryAt=android.os.SystemClock.elapsedRealtime()+AmbientIdleInterval.millis()
        prefs.edit().clear().apply()
    }
}

/** Render in the existing list slot; never add an indexed transcript row. */
@Composable internal fun AmbientBubbles(opening:AmbientOpening,fixedTimestamp:Long?) {
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(14.dp)) {
        opening.visible.forEach { bubble ->
            androidx.compose.runtime.key(bubble.id) {
                Column(Modifier.fillMaxWidth().aksaraMotionEntrance(bubble.id)) {
                    AksaraChatBubble(Message("welcome-ambient-"+bubble.id,"assistant",bubble.text,opening.at),
                        fixedTimestamp=fixedTimestamp,initial=true)
                }
            }
        }
        if(opening.typing) AksaraChatBubble(Message("welcome-ambient-typing","assistant","",opening.at),fixedTimestamp=fixedTimestamp,initial=true)
    }
}
