package my.aksara.nativeapp.feature.today

import java.time.LocalDate
import java.time.format.DateTimeFormatter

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
}
