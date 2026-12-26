package my.aksara.nativeapp

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.location.Location
import android.os.Bundle
import android.text.format.DateFormat
import android.widget.RemoteViews
import androidx.work.*
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Date
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import my.aksara.nativeapp.core.design.backgroundUiLabel
import my.aksara.nativeapp.feature.prayer.PrayerAlarms
import my.aksara.nativeapp.feature.today.TodayPrayer
import my.aksara.nativeapp.feature.today.TodayRepository
import my.aksara.nativeapp.feature.today.TodayWeather
import my.aksara.nativeapp.feature.today.hasTodayLocationPermission
import my.aksara.nativeapp.feature.weather.SkyCondition
import my.aksara.nativeapp.feature.weather.skyCondition
import org.json.JSONObject

/** The timetable as the source dated it. A day is right for as long as it lasts, however old the download is. */
internal data class WidgetPrayer(val zone:String,val days:Map<LocalDate,List<String>>){
    data class Moment(val index:Int,val at:ZonedDateTime){val name get()=names[index];val time get()="%02d:%02d".format(at.hour,at.minute)}
    data class Now(val today:List<String>,val next:Moment?,val after:Moment?)
    /** Null without today's times. Next is missing only when the last prayer has passed and tomorrow is unknown. */
    fun at(now:ZonedDateTime):Now?{
        val local=now.withZoneSameInstant(malaysia);val date=local.toLocalDate()
        val today=days[date]?:return null
        val coming=listOf(date,date.plusDays(1)).flatMap{day->days[day].orEmpty().mapIndexed{i,time->Moment(i,day.atTime(LocalTime.parse(time)).atZone(malaysia))}}
            .filter{it.at.isAfter(local)}
        return Now(today,coming.getOrNull(0),coming.getOrNull(1))
    }
    fun json():String=JSONObject().put("zone",zone).put("days",JSONObject().apply{days.forEach{(day,times)->put(day.toString(),times.joinToString(","))}}).toString()
    companion object{
        val names=listOf("Subuh","Zohor","Asar","Maghrib","Isyak")
        val malaysia:ZoneId=ZoneId.of("Asia/Kuala_Lumpur")
        fun parse(raw:String?):WidgetPrayer?=runCatching{
            val root=JSONObject(raw!!);val days=root.getJSONObject("days")
            WidgetPrayer(root.getString("zone"),days.keys().asSequence().associate{day->
                LocalDate.parse(day) to days.getString(day).split(",").also{times->require(times.size==names.size);times.forEach(LocalTime::parse)}
            })
        }.getOrNull()
    }
}

/** What the widgets show. Today and Weather write it, and so does the refresh in the background. */
internal object AksaraWidgetSnapshot {
    private const val PREF="aksara_widget_snapshot"
    /** The widget prints the time of the reading, so an older one stays readable instead of leaving a gap. */
    const val MAX_WEATHER_AGE=3*60*60_000L
    private const val SAME_PLACE_METRES=1_500f
    fun fresh(now:Long,at:Long,maxAge:Long)=at>0&&now>=at&&now-at<=maxAge
    private fun prefs(context:Context)=context.getSharedPreferences(PREF,Context.MODE_PRIVATE)
    fun manualZone(context:Context):String?=context.getSharedPreferences("aksara_today_prayer_zone",Context.MODE_PRIVATE).getString("manual_zone",null)
    /** The coarse position that Today and Weather keep; no new one is ever taken for a widget. */
    fun place(context:Context,now:Long,maxAge:Long):Location?{
        if(!hasTodayLocationPermission(context))return null
        val saved=context.getSharedPreferences("aksara_today_location",Context.MODE_PRIVATE)
        val at=saved.getLong("at",0L)
        if(!fresh(now,at,maxAge))return null
        val lat=saved.getString("latitude",null)?.toDoubleOrNull()?.takeIf{it in -90.0..90.0}?:return null
        val lon=saved.getString("longitude",null)?.toDoubleOrNull()?.takeIf{it in -180.0..180.0}?:return null
        return Location("aksara-widget-cache").apply{latitude=lat;longitude=lon;time=at}
    }

    fun publishPrayer(context:Context,prayer:TodayPrayer){
        val date=prayer.date?:return
        val days=prayer.days+(date to prayer.times.map{it.second})
        prefs(context).edit().putString("timetable",WidgetPrayer(prayer.zone,days).json()).apply()
        AksaraHomeWidget.refresh(context,AksaraTodayWidget(),AksaraPrayerWidget())
        PrayerAlarms.schedule(context)
    }
    fun publishWeather(context:Context,weather:TodayWeather,city:String?,at:Long,where:Location?=null){
        val prefs=prefs(context)
        if(!hasTodayLocationPermission(context)||at<prefs.getLong("readingAt",0L))return
        // A refresh in the background has no area name. The one from Weather holds while the position is the same.
        val known=prefs.getString("city",null)?.takeIf{where!=null}?.takeIf{
            val lat=prefs.getString("cityLat",null)?.toDoubleOrNull();val lon=prefs.getString("cityLon",null)?.toDoubleOrNull()
            lat!=null&&lon!=null&&Location("").apply{latitude=lat;longitude=lon}.distanceTo(where!!)<=SAME_PLACE_METRES
        }
        prefs.edit().putInt("celsius",weather.celsius.roundToInt()).putInt("code",weather.code).putLong("readingAt",at).apply{
            if(city!=null){
                val place=place(context,System.currentTimeMillis(),MAX_WEATHER_AGE)
                putString("city",city).putString("cityLat",place?.latitude?.toString()).putString("cityLon",place?.longitude?.toString())
            }else if(known==null)remove("city")
        }.apply()
        AksaraHomeWidget.refresh(context,AksaraTodayWidget(),AksaraWeatherWidget())
    }
    data class Weather(val celsius:Int,val code:Int,val city:String?,val at:Long)
    fun weather(context:Context):Weather?{
        val p=prefs(context);val at=p.getLong("readingAt",0L)
        return if(hasTodayLocationPermission(context)&&fresh(System.currentTimeMillis(),at,MAX_WEATHER_AGE))Weather(p.getInt("celsius",0),p.getInt("code",-1),p.getString("city",null),at) else null
    }
    fun prayer(context:Context):WidgetPrayer?=if(hasTodayLocationPermission(context)||manualZone(context)!=null)WidgetPrayer.parse(prefs(context).getString("timetable",null)) else null
}

abstract class AksaraHomeWidget:AppWidgetProvider(){
    protected abstract fun views(context:Context):RemoteViews
    internal open val showsData get()=false
    override fun onUpdate(context:Context,manager:AppWidgetManager,ids:IntArray){
        draw(context,manager,ids)
        if(showsData)AksaraWidgetWeatherWorker.reconcile(context)
    }
    private fun draw(context:Context,manager:AppWidgetManager,ids:IntArray){
        if(ids.isEmpty())return
        val views=views(context)
        ids.forEach{id->manager.updateAppWidget(id,views)}
        // The marked prayer moves on when its time comes. Not exact on purpose: that needs a permission of its own.
        if(this is AksaraTodayWidget||this is AksaraPrayerWidget)AksaraWidgetSnapshot.prayer(context)?.at(ZonedDateTime.now())?.next?.let{next->
            context.getSystemService(AlarmManager::class.java)?.set(AlarmManager.RTC,next.at.toInstant().toEpochMilli()+1_000L,redraw(context))
        }
    }
    private fun redraw(context:Context)=PendingIntent.getBroadcast(context,70,Intent(context,javaClass).setAction(REDRAW),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    override fun onReceive(context:Context,intent:Intent){if(intent.action==REDRAW)refresh(context,this) else super.onReceive(context,intent)}
    override fun onAppWidgetOptionsChanged(context:Context,manager:AppWidgetManager,id:Int,newOptions:Bundle)=draw(context,manager,intArrayOf(id))
    override fun onDisabled(context:Context){
        super.onDisabled(context)
        if(!showsData)return
        context.getSystemService(AlarmManager::class.java)?.cancel(redraw(context))
        AksaraWidgetWeatherWorker.reconcile(context)
    }
    protected fun open(context:Context,target:String,code:Int):PendingIntent=PendingIntent.getActivity(context,code,NativeEntry.intent(context,target),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    internal companion object{
        private const val REDRAW="my.aksara.nativeapp.WIDGET_REDRAW"
        val all get()=listOf(AksaraTodayWidget(),AksaraClockWidget(),AksaraWeatherWidget(),AksaraPrayerWidget(),AksaraQuickAccessWidget())
        fun ids(context:Context,widget:AksaraHomeWidget):IntArray=
            AppWidgetManager.getInstance(context)?.getAppWidgetIds(ComponentName(context,widget.javaClass))?:intArrayOf()
        fun refresh(context:Context,vararg widgets:AksaraHomeWidget){
            val manager=AppWidgetManager.getInstance(context)?:return
            widgets.forEach{it.draw(context,manager,ids(context,it))}
        }
        /** After the app language changes, the words on every widget follow it. */
        fun refreshAll(context:Context)=refresh(context,*all.toTypedArray())
    }
}

private fun conditionText(context:Context,code:Int)=when(skyCondition(code)){
    SkyCondition.CLEAR->backgroundUiLabel(context,"Clear","Cerah")
    SkyCondition.PARTLY->backgroundUiLabel(context,"Partly cloudy","Sebahagiannya berawan")
    SkyCondition.CLOUDY->backgroundUiLabel(context,"Cloudy","Berawan")
    SkyCondition.FOG->backgroundUiLabel(context,"Fog","Berkabus")
    SkyCondition.DRIZZLE->backgroundUiLabel(context,"Drizzle","Gerimis")
    SkyCondition.RAIN->backgroundUiLabel(context,"Rain","Hujan")
    SkyCondition.SNOW->backgroundUiLabel(context,"Snow","Salji")
    SkyCondition.THUNDER->backgroundUiLabel(context,"Thunderstorm","Ribut petir")
    SkyCondition.UNKNOWN->""
}

class AksaraTodayWidget:AksaraHomeWidget(){
    override val showsData get()=true
    override fun views(context:Context):RemoteViews{
        val now=AksaraWidgetSnapshot.prayer(context)?.at(ZonedDateTime.now())
        return RemoteViews(context.packageName,R.layout.aksara_today_widget).apply{
            setTextViewText(R.id.widget_weather,AksaraWidgetSnapshot.weather(context)?.let{"${it.celsius}°"}.orEmpty())
            setTextViewText(R.id.widget_prayer,now?.next?.let{"${it.name} ${it.time}"}?:backgroundUiLabel(context,"Prayer times","Waktu solat"))
            setTextViewText(R.id.widget_prayer_after,if(now?.next==null)backgroundUiLabel(context,"Open Today to update","Buka Today untuk kemas kini")
                else now.after?.let{backgroundUiLabel(context,"Then","Kemudian")+" ${it.name} ${it.time}"}.orEmpty())
            setOnClickPendingIntent(android.R.id.background,open(context,"today",52))
        }
    }
}
class AksaraClockWidget:AksaraHomeWidget(){
    override fun views(context:Context)=RemoteViews(context.packageName,R.layout.aksara_clock_widget).apply{
        setOnClickPendingIntent(android.R.id.background,open(context,"today",53))
    }
}
class AksaraWeatherWidget:AksaraHomeWidget(){
    override val showsData get()=true
    override fun views(context:Context):RemoteViews{
        val weather=AksaraWidgetSnapshot.weather(context)
        return RemoteViews(context.packageName,R.layout.aksara_weather_widget).apply{
            setTextViewText(R.id.widget_weather_place,weather?.city?:backgroundUiLabel(context,"Weather","Cuaca"))
            setTextViewText(R.id.widget_weather_value,weather?.let{"${it.celsius}°"}?:"—")
            setTextViewText(R.id.widget_weather_condition,weather?.let{conditionText(context,it.code)}?:backgroundUiLabel(context,"No recent reading","Tiada bacaan terkini"))
            setTextViewText(R.id.widget_weather_status,weather?.let{DateFormat.getTimeFormat(context).format(Date(it.at))}?:backgroundUiLabel(context,"Open to update","Buka untuk kemas kini"))
            setOnClickPendingIntent(android.R.id.background,open(context,"weather",54))
        }
    }
}
class AksaraPrayerWidget:AksaraHomeWidget(){
    override val showsData get()=true
    override fun views(context:Context):RemoteViews{
        val timetable=AksaraWidgetSnapshot.prayer(context);val now=timetable?.at(ZonedDateTime.now())
        return RemoteViews(context.packageName,R.layout.aksara_prayer_widget).apply{
            setTextViewText(R.id.widget_prayer_next,now?.next?.let{"${it.name} ${it.time}"}?:backgroundUiLabel(context,"Prayer times","Waktu solat"))
            setTextViewText(R.id.widget_prayer_zone,if(now==null)backgroundUiLabel(context,"Open Today","Buka Today") else timetable.zone)
            columns.forEachIndexed{i,(column,time)->
                setTextViewText(time,now?.today?.getOrNull(i)?:"—")
                setInt(column,"setBackgroundResource",if(now?.next?.index==i)R.drawable.aksara_widget_tile else 0)
            }
            setOnClickPendingIntent(android.R.id.background,open(context,"today",55))
        }
    }
    private companion object{
        val columns=listOf(R.id.widget_prayer_0 to R.id.widget_prayer_time_0,R.id.widget_prayer_1 to R.id.widget_prayer_time_1,
            R.id.widget_prayer_2 to R.id.widget_prayer_time_2,R.id.widget_prayer_3 to R.id.widget_prayer_time_3,R.id.widget_prayer_4 to R.id.widget_prayer_time_4)
    }
}
class AksaraQuickAccessWidget:AksaraHomeWidget(){
    override fun views(context:Context)=RemoteViews(context.packageName,R.layout.aksara_quick_access_widget).apply{
        setTextViewText(R.id.widget_voice_label,backgroundUiLabel(context,"Voice","Suara"))
        setTextViewText(R.id.widget_today_label,backgroundUiLabel(context,"Today","Hari Ini"))
        setOnClickPendingIntent(R.id.widget_chat,open(context,"chat",61))
        setOnClickPendingIntent(R.id.widget_voice,open(context,"voice",62))
        setOnClickPendingIntent(R.id.widget_linux,open(context,"linux",63))
        setOnClickPendingIntent(R.id.widget_today,open(context,"today",64))
    }
}

/** Refreshes weather and prayer times only while a widget that shows them exists, with the coarse position Today
 * or Weather already keeps, or the zone chosen by hand. No background location permission, wake lock or new position.
 * The class name is stored by WorkManager on every phone with a widget, so it stays. */
class AksaraWidgetWeatherWorker(context:Context,params:WorkerParameters):CoroutineWorker(context,params){
    override suspend fun doWork():Result{
        val context=applicationContext
        if(!hasWidgets(context))return Result.success()
        val repository=TodayRepository(context)
        return try{
            val zone=AksaraWidgetSnapshot.manualZone(context)?:AksaraWidgetSnapshot.prayer(context)?.zone
            if(zone!=null&&placed(context,AksaraTodayWidget(),AksaraPrayerWidget()))
                repository.prayerByZone(zone).value?.let{AksaraWidgetSnapshot.publishPrayer(context,it)}
            val place=AksaraWidgetSnapshot.place(context,System.currentTimeMillis(),MAX_PLACE_AGE)
            if(place!=null&&placed(context,AksaraTodayWidget(),AksaraWeatherWidget())){
                val feed=repository.weather(place,false);val at=feed.updatedAt
                feed.value?.let{if(at!=null)AksaraWidgetSnapshot.publishWeather(context,it,null,at,place)}
            }
            Result.success()
        }catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(_:Exception){Result.retry()}
    }
    companion object{
        private const val NAME="aksara-widget-weather"
        private const val MAX_PLACE_AGE=3*24*60*60_000L
        private fun placed(context:Context,vararg widgets:AksaraHomeWidget)=widgets.any{AksaraHomeWidget.ids(context,it).isNotEmpty()}
        private fun hasWidgets(context:Context)=placed(context,*AksaraHomeWidget.all.filter{it.showsData}.toTypedArray())
        internal fun reconcile(context:Context){
            val work=WorkManager.getInstance(context.applicationContext)
            if(!hasWidgets(context)){work.cancelUniqueWork(NAME);return}
            val constraints=Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build()
            val request=PeriodicWorkRequestBuilder<AksaraWidgetWeatherWorker>(30,TimeUnit.MINUTES).setConstraints(constraints).build()
            work.enqueueUniquePeriodicWork(NAME,ExistingPeriodicWorkPolicy.KEEP,request)
        }
    }
}
