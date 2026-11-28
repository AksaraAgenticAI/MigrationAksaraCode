package my.aksara.nativeapp.feature.today

import android.content.ContentUris
import android.content.Context
import android.provider.CalendarContract
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

internal data class MalaysiaCalendarEvent(val date:LocalDate,val title:String)
internal object MalaysiaCalendarEvents {
    const val publicFeed="https://calendar.google.com/calendar/ical/en.malaysia%23holiday%40group.v.calendar.google.com/public/basic.ics"
    const val officialReference="https://www.kabinet.gov.my/hari-kelepasan-am/"
    fun next(events:List<MalaysiaCalendarEvent>,today:LocalDate):MalaysiaCalendarEvent? =
        events.filter{!it.date.isBefore(today)}.sortedWith(compareBy<MalaysiaCalendarEvent>{it.date}.thenBy{it.title}).firstOrNull()
    fun parse(raw:String):List<MalaysiaCalendarEvent>{
        val unfolded=raw.replace(Regex("\\r?\\n[ \\t]"),"")
        require(unfolded.contains("BEGIN:VCALENDAR")){"Format kalendar tidak sah"}
        val events=mutableListOf<MalaysiaCalendarEvent>()
        var date:LocalDate?=null
        var title=""
        var active=false
        for(line in unfolded.lineSequence()){
            val text=line.trimEnd('\r')
            when{
                text=="BEGIN:VEVENT"->{active=true;date=null;title=""}
                text=="END:VEVENT"->{
                    if(active&&date!=null&&title.isNotBlank())events+=MalaysiaCalendarEvent(date!!,title.take(120))
                    active=false
                }
                active&&text.startsWith("DTSTART") -> {
                    val value=text.substringAfter(':',"").take(8)
                    date=runCatching{LocalDate.parse(value,DateTimeFormatter.BASIC_ISO_DATE)}.getOrNull()
                }
                active&&text.startsWith("SUMMARY") -> title=text.substringAfter(':',"").replace("\\,",",").replace("\\;",";").replace("\\n"," ").replace("\\N"," ").trim()
            }
        }
        require(events.isNotEmpty()){"Kalendar tidak memulangkan acara"}
        return events.distinct()
    }
    // Only subscribed Malaysian holiday calendars, never personal appointments.
    fun isMalaysiaHolidayCalendar(name:String,account:String):Boolean{
        val n=name.lowercase(Locale.ROOT)
        val a=account.lowercase(Locale.ROOT)
        return ("malaysia" in n&&listOf("holiday","cuti","kelepasan","perayaan").any{it in n})||
            ("malaysia" in a&&"#holiday" in a)
    }
    suspend fun deviceEvents(context:Context,today:LocalDate):List<MalaysiaCalendarEvent> = withContext(Dispatchers.IO){
        try{
            val resolver=context.contentResolver
            val ids=mutableListOf<Long>()
            resolver.query(CalendarContract.Calendars.CONTENT_URI,
                arrayOf(CalendarContract.Calendars._ID,CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,CalendarContract.Calendars.ACCOUNT_NAME),null,null,null)?.use{cursor->
                while(cursor.moveToNext()){
                    if(isMalaysiaHolidayCalendar(cursor.getString(1).orEmpty(),cursor.getString(2).orEmpty()))ids+=cursor.getLong(0)
                }
            }
            if(ids.isEmpty())return@withContext emptyList()
            val builder=CalendarContract.Instances.CONTENT_URI.buildUpon()
            ContentUris.appendId(builder,today.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
            ContentUris.appendId(builder,today.plusDays(370).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
            val events=mutableListOf<MalaysiaCalendarEvent>()
            val selection=CalendarContract.Instances.CALENDAR_ID+" IN ("+ids.joinToString(","){"?"}+")"
            resolver.query(builder.build(),arrayOf(CalendarContract.Instances.BEGIN,CalendarContract.Instances.TITLE),
                selection,ids.map{it.toString()}.toTypedArray(),CalendarContract.Instances.BEGIN+" ASC")?.use{cursor->
                while(cursor.moveToNext()&&events.size<512){
                    val date=Instant.ofEpochMilli(cursor.getLong(0)).atZone(ZoneOffset.UTC).toLocalDate()
                    val title=cursor.getString(1).orEmpty().trim()
                    if(title.isNotBlank())events+=MalaysiaCalendarEvent(date,title.take(120))
                }
            }
            events.distinct()
        }catch(e:CancellationException){throw e}catch(_:Exception){emptyList()}
    }
}
