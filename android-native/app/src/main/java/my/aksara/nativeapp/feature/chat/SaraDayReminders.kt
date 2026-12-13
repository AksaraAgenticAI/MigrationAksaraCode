package my.aksara.nativeapp.feature.chat

import android.content.Context
import android.content.SharedPreferences
import java.time.ZonedDateTime

/** Settings and eligibility only. AmbientController remains the sole foreground delivery owner. */
internal enum class SaraDayReminder(val id:String,val intervalMinutes:Int=0,val hour:Int=-1) {
    HYDRATION("sara.day.hydration.opt_in",120),
    BREAK("sara.day.work_breaks.due",50),
    WORK_STOP("sara.day.work_life.boundary",hour=18),
    CHECKIN("sara.day.wellbeing.checkin",hour=19),
    BEDTIME("sara.day.sleep.routine",hour=22)
}

internal object SaraDayReminderPolicy {
    fun quiet(hour:Int)=hour>=23||hour<7
    fun due(kind:SaraDayReminder,enabledAt:Long,lastDelivered:Long,now:ZonedDateTime):Boolean {
        val wall=now.toInstant().toEpochMilli()
        if(enabledAt<=0||enabledAt>wall||lastDelivered>wall||quiet(now.hour))return false
        if(kind.intervalMinutes>0){
            return wall-maxOf(enabledAt,lastDelivered)>=kind.intervalMinutes*60_000L
        }
        val slot=now.toLocalDate().atTime(kind.hour,0).atZone(now.zone).toInstant().toEpochMilli()
        return wall-slot in 0 until 60*60_000L&&enabledAt<=slot&&lastDelivered<slot
    }
    fun heatForecast(celsius:Double?)=celsius!=null&&celsius.isFinite()&&celsius in 35.0..65.0
}

internal class SaraDayReminders(context:Context){
    private val prefs=context.getSharedPreferences("aksara_ambient_ids",Context.MODE_PRIVATE)
    private fun enabledKey(kind:SaraDayReminder)="sara-day-enabled-"+kind.name
    private fun deliveredKey(kind:SaraDayReminder)="sara-day-delivered-"+kind.name
    fun enabled(kind:SaraDayReminder)=prefs.getLong(enabledKey(kind),0L)>0L
    fun setEnabled(kind:SaraDayReminder,value:Boolean,wall:Long=System.currentTimeMillis()):Boolean =
        prefs.edit().remove(deliveredKey(kind)).apply{
            if(value)putLong(enabledKey(kind),wall) else remove(enabledKey(kind))
        }.commit()
    fun due(now:ZonedDateTime)=SaraDayReminder.values().filter{kind->
        SaraDayReminderPolicy.due(kind,prefs.getLong(enabledKey(kind),0L),prefs.getLong(deliveredKey(kind),0L),now)
    }
    fun markDelivered(kind:SaraDayReminder,wall:Long=System.currentTimeMillis()){
        if(enabled(kind))prefs.edit().putLong(deliveredKey(kind),wall).apply()
    }
    fun observe(listener:SharedPreferences.OnSharedPreferenceChangeListener)=prefs.registerOnSharedPreferenceChangeListener(listener)
    fun unobserve(listener:SharedPreferences.OnSharedPreferenceChangeListener)=prefs.unregisterOnSharedPreferenceChangeListener(listener)
}
