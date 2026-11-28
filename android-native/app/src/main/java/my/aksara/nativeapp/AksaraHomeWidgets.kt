package my.aksara.nativeapp

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.widget.RemoteViews
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import androidx.work.*
import java.util.concurrent.TimeUnit
import android.location.Location
import my.aksara.nativeapp.feature.today.TodayRepository
import my.aksara.nativeapp.feature.today.hasTodayLocationPermission

internal object AksaraWidgetSnapshot {
    private const val PREF="aksara_widget_snapshot"
    private val malaysia=ZoneId.of("Asia/Kuala_Lumpur")
    const val MAX_WEATHER_AGE=30*60_000L
    const val MAX_PRAYER_AGE=6*60*60_000L
    fun fresh(now:Long,at:Long,maxAge:Long)=at>0&&now>=at&&now-at<=maxAge
    fun sameDay(now:Long,at:Long)=Instant.ofEpochMilli(now).atZone(malaysia).toLocalDate()==Instant.ofEpochMilli(at).atZone(malaysia).toLocalDate()
    fun publish(context:Context,weather:String?,prayer:String?,weatherAt:Long?,prayerAt:Long?){
        context.getSharedPreferences(PREF,Context.MODE_PRIVATE).edit()
            .putString("weather",weather.orEmpty()).putString("prayer",prayer.orEmpty())
            .putLong("weatherAt",weatherAt?:0L).putLong("prayerAt",prayerAt?:0L)
            .putString("date",LocalDate.now(malaysia).toString()).apply()
        val manager=AppWidgetManager.getInstance(context)
        listOf(AksaraTodayWidget(),AksaraWeatherWidget(),AksaraPrayerWidget()).forEach{provider->
            provider.onUpdate(context,manager,manager.getAppWidgetIds(ComponentName(context,provider.javaClass)))
        }
    }
    fun publishWeather(context:Context,weather:String,weatherAt:Long){
        if(!hasTodayLocationPermission(context))return
        val prefs=context.getSharedPreferences(PREF,Context.MODE_PRIVATE)
        if(weatherAt<prefs.getLong("weatherAt",0L))return
        prefs.edit().putString("weather",weather).putLong("weatherAt",weatherAt).apply()
        val manager=AppWidgetManager.getInstance(context)
        listOf(AksaraTodayWidget(),AksaraWeatherWidget()).forEach{provider->
            provider.onUpdate(context,manager,manager.getAppWidgetIds(ComponentName(context,provider.javaClass)))
        }
    }
    data class Data(val weather:String,val prayer:String)
    fun read(context:Context):Data{
        val p=context.getSharedPreferences(PREF,Context.MODE_PRIVATE)
        val now=System.currentTimeMillis()
        val loc=my.aksara.nativeapp.feature.today.hasTodayLocationPermission(context)
        val manual=context.getSharedPreferences("aksara_today_prayer_zone",Context.MODE_PRIVATE).getString("manual_zone",null)!=null
        val w=p.getLong("weatherAt",0L);val s=p.getLong("prayerAt",0L)
        return Data(if(loc&&fresh(now,w,MAX_WEATHER_AGE))p.getString("weather","").orEmpty()else "",
            if((loc||manual)&&fresh(now,s,MAX_PRAYER_AGE)&&sameDay(now,s)&&p.getString("date","")==LocalDate.now(malaysia).toString())p.getString("prayer","").orEmpty()else "")
    }
}
abstract class AksaraHomeWidget:AppWidgetProvider(){
    protected abstract fun views(context:Context):RemoteViews
    override fun onUpdate(context:Context,manager:AppWidgetManager,ids:IntArray){
        ids.forEach{id->manager.updateAppWidget(id,views(context))}
        if(this is AksaraTodayWidget || this is AksaraWeatherWidget) AksaraWidgetWeatherWorker.reconcile(context)
    }
    override fun onAppWidgetOptionsChanged(context:Context,manager:AppWidgetManager,id:Int,newOptions:Bundle){
        manager.updateAppWidget(id,views(context))
    }
    override fun onDisabled(context:Context){super.onDisabled(context);if(this is AksaraTodayWidget || this is AksaraWeatherWidget) AksaraWidgetWeatherWorker.reconcile(context)}
    protected fun open(context:Context,target:String,code:Int)=PendingIntent.getActivity(context,code,NativeEntry.intent(context,target),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
}
class AksaraTodayWidget:AksaraHomeWidget(){
    override fun views(context:Context):RemoteViews{
        val data=AksaraWidgetSnapshot.read(context)
        return RemoteViews(context.packageName,R.layout.aksara_today_widget).apply{
            setTextViewText(R.id.widget_weather,data.weather.ifBlank{"Cuaca · buka Today"})
            setTextViewText(R.id.widget_prayer,data.prayer.ifBlank{"Waktu solat · buka Today"})
            setOnClickPendingIntent(android.R.id.background,open(context,"today",52))
        }
    }
    companion object{
        internal fun publish(context:Context,weather:String?,prayer:String?,weatherAt:Long?,prayerAt:Long?)=
            AksaraWidgetSnapshot.publish(context,weather,prayer,weatherAt,prayerAt)
    }
}
class AksaraClockWidget:AksaraHomeWidget(){
    override fun views(context:Context)=RemoteViews(context.packageName,R.layout.aksara_clock_widget).apply{
        setOnClickPendingIntent(android.R.id.background,open(context,"today",53))
    }
}
class AksaraWeatherWidget:AksaraHomeWidget(){
    override fun views(context:Context):RemoteViews{
        val weather=AksaraWidgetSnapshot.read(context).weather
        return RemoteViews(context.packageName,R.layout.aksara_weather_widget).apply{
            setTextViewText(R.id.widget_weather_value,weather.ifBlank{"— °C"})
            setTextViewText(R.id.widget_weather_status,if(weather.isBlank())"Buka Today untuk kemas kini" else "Dikemas kini · cache")
            setOnClickPendingIntent(android.R.id.background,open(context,"today",54))
        }
    }
}
class AksaraPrayerWidget:AksaraHomeWidget(){
    override fun views(context:Context):RemoteViews{
        val prayer=AksaraWidgetSnapshot.read(context).prayer
        return RemoteViews(context.packageName,R.layout.aksara_prayer_widget).apply{
            setTextViewText(R.id.widget_prayer_value,prayer.ifBlank{"Jadual belum tersedia"})
            setTextViewText(R.id.widget_prayer_status,if(prayer.isBlank())"Buka Today untuk kemas kini" else "Jadual hari ini · MYT")
            setOnClickPendingIntent(android.R.id.background,open(context,"today",55))
        }
    }
}
class AksaraQuickAccessWidget:AksaraHomeWidget(){
    override fun views(context:Context)=RemoteViews(context.packageName,R.layout.aksara_quick_access_widget).apply{
        setOnClickPendingIntent(R.id.widget_chat,open(context,"chat",61))
        setOnClickPendingIntent(R.id.widget_voice,open(context,"voice",62))
        setOnClickPendingIntent(R.id.widget_linux,open(context,"linux",63))
        setOnClickPendingIntent(R.id.widget_today,open(context,"today",64))
    }
}

/** Refresh only while a relevant widget exists, using previously consented coarse Today coordinates.
 * No background location permission, wake lock, or new GPS acquisition. */
class AksaraWidgetWeatherWorker(context:Context,params:WorkerParameters):CoroutineWorker(context,params){
    override suspend fun doWork():Result{
        val context=applicationContext
        if(!hasWidgets(context)||!hasTodayLocationPermission(context))return Result.success()
        val prefs=context.getSharedPreferences("aksara_today_location",Context.MODE_PRIVATE)
        val at=prefs.getLong("at",0L)
        val now=System.currentTimeMillis()
        if(at<=0L||now-at !in 0L..(6L*60L*60_000L))return Result.success()
        val lat=prefs.getString("latitude",null)?.toDoubleOrNull()?:return Result.success()
        val lon=prefs.getString("longitude",null)?.toDoubleOrNull()?:return Result.success()
        if(lat !in -90.0..90.0||lon !in -180.0..180.0)return Result.success()
        val location=Location("aksara-widget-cache").apply{latitude=lat;longitude=lon;time=at}
        return try{
            val feed=TodayRepository(context).weather(location,false)
            val weather=feed.value
            val updated=feed.updatedAt
            if(weather!=null&&updated!=null&&AksaraWidgetSnapshot.fresh(System.currentTimeMillis(),updated,AksaraWidgetSnapshot.MAX_WEATHER_AGE)&&hasTodayLocationPermission(context)&&hasWidgets(context)){
                AksaraWidgetSnapshot.publishWeather(context,"Cuaca "+weather.celsius.toInt()+" °C · cache",updated)
            }
            Result.success()
        }catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(_:Exception){Result.retry()}
    }
    companion object{
        private const val NAME="aksara-widget-weather"
        private fun hasWidgets(context:Context):Boolean{
            val manager=AppWidgetManager.getInstance(context)
            return listOf(AksaraTodayWidget::class.java,AksaraWeatherWidget::class.java).any{manager.getAppWidgetIds(ComponentName(context,it)).isNotEmpty()}
        }
        internal fun reconcile(context:Context){
            val work=WorkManager.getInstance(context.applicationContext)
            if(!hasWidgets(context)){work.cancelUniqueWork(NAME);return}
            val constraints=Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build()
            val request=PeriodicWorkRequestBuilder<AksaraWidgetWeatherWorker>(30,TimeUnit.MINUTES).setConstraints(constraints).build()
            work.enqueueUniquePeriodicWork(NAME,ExistingPeriodicWorkPolicy.KEEP,request)
        }
    }
}
