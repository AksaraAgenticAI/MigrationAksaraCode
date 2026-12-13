package my.aksara.nativeapp.feature.chat

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.CalendarContract
import java.time.ZonedDateTime
import java.security.MessageDigest

/** Explicitly opted-in, read-only projection of the existing Android Calendar provider.
 * Never reads titles, descriptions, attendees, locations or account names. No connector sync. */
internal object SaraCalendarProjection {
    data class Event(val id:Long,val begin:Long,val end:Long,val recurring:Boolean)
    data class Candidate(val id:String,val key:String)
    private const val WINDOW=30*60_000L
    private const val HORIZON=7*24*60*60_000L
    private val lock=Any()
    private var previous:Map<Long,Event> = emptyMap()
    private var changes:Map<Long,Pair<Event,Long>> = emptyMap()
    fun permitted(context:Context)=context.checkSelfPermission(Manifest.permission.READ_CALENDAR)==PackageManager.PERMISSION_GRANTED
    private fun prefs(context:Context)=context.getSharedPreferences("aksara_ambient_ids",Context.MODE_PRIVATE)
    fun enabled(context:Context)=prefs(context).getBoolean("sara-calendar-enabled",false)&&permitted(context)
    fun setEnabled(context:Context,value:Boolean):Boolean{
        if(value&&!permitted(context))return false
        val result=prefs(context).edit().putBoolean("sara-calendar-enabled",value).remove("sara-calendar-delivered").commit()
        clearObservation()
        return result
    }
    private fun clearObservation(){synchronized(lock){previous=emptyMap();changes=emptyMap()}}
    private fun key(kind:String,event:Event):String =
        MessageDigest.getInstance("SHA-256").digest("$kind:${event.id}:${event.begin}".toByteArray(Charsets.UTF_8))
            .joinToString(""){"%02x".format(it)}
    internal fun upcoming(events:List<Event>,now:Long)=events.filter{it.begin-now in 0..WINDOW&&it.end>now}.minByOrNull{it.begin}
    internal fun changed(before:Map<Long,Event>,after:List<Event>):List<Event> = after.filter{event->
        !event.recurring&&before[event.id]?.let{!it.recurring&&it.begin!=event.begin}==true
    }
    fun read(context:Context,now:ZonedDateTime):List<Candidate> {
        if(!enabled(context)){clearObservation();return emptyList()}
        if(SaraDayReminderPolicy.quiet(now.hour))return emptyList()
        val wall=now.toInstant().toEpochMilli()
        val uri=CalendarContract.Instances.CONTENT_URI.buildUpon().apply{
            ContentUris.appendId(this,wall)
            ContentUris.appendId(this,wall+HORIZON)
        }.build()
        val events=try{
            val rows=mutableListOf<Event>()
            context.contentResolver.query(uri,arrayOf("event_id","begin","end","rrule","rdate"),
                "visible=1 AND allDay=0 AND eventStatus=1 AND (selfAttendeeStatus IS NULL OR selfAttendeeStatus!=2)",null,"begin ASC")?.use{cursor->
                while(cursor.moveToNext()&&rows.size<256){
                    val start=cursor.getLong(1);val end=cursor.getLong(2)
                    if(start>=wall&&end>start)rows+=Event(cursor.getLong(0),start,end,!cursor.getString(3).isNullOrBlank()||!cursor.getString(4).isNullOrBlank())
                }
            }?:return emptyList()
            rows
        }catch(_:Exception){clearObservation();return emptyList()}
        if(!enabled(context)){clearObservation();return emptyList()}
        return synchronized(lock){
            val current=events.filterNot{it.recurring}.associateBy{it.id}
            changes=(changes.filter{(id,pair)->wall-pair.second in 0..WINDOW&&current[id]?.begin==pair.first.begin}+
                changed(previous,events).associate{it.id to (it to wall)})
            previous=current
            buildList{
                changes.values.minByOrNull{it.first.begin}?.first?.let{add(Candidate("sara.day.upcoming_events.changed",key("changed",it)))}
                upcoming(events,wall)?.let{add(Candidate("sara.day.upcoming_events.soon",key("soon",it)))}
            }
        }
    }
    fun undelivered(context:Context,candidate:Candidate):Boolean =
        enabled(context)&&candidate.key !in prefs(context).getString("sara-calendar-delivered","").orEmpty().split(',')
    fun markDelivered(context:Context,candidate:Candidate){
        if(!enabled(context))return
        val p=prefs(context)
        val keys=p.getString("sara-calendar-delivered","").orEmpty().split(',').filter{it.isNotBlank()}
        p.edit().putString("sara-calendar-delivered",(keys+candidate.key).distinct().takeLast(64).joinToString(",")).apply()
    }
    fun openSchedule(context:Context):Boolean=runCatching{
        val uri=CalendarContract.CONTENT_URI.buildUpon().appendPath("time").apply{ContentUris.appendId(this,System.currentTimeMillis())}.build()
        context.startActivity(Intent(Intent.ACTION_VIEW,uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)
}
