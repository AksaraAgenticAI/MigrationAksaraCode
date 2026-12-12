package my.aksara.nativeapp.feature.today

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class MalaysiaCalendarEventsTest {
    @Test fun parsesAllDayEventsAndSelectsUpcoming(){
        val fixture="""BEGIN:VCALENDAR
BEGIN:VEVENT
DTSTART;VALUE=DATE:20261101
SUMMARY:Past
END:VEVENT
BEGIN:VEVENT
DTSTART;VALUE=DATE:20261225
SUMMARY:Christmas Day
END:VEVENT
BEGIN:VEVENT
DTSTART;VALUE=DATE:20270101
SUMMARY:New Year
END:VEVENT
END:VCALENDAR"""
        val events=MalaysiaCalendarEvents.parse(fixture)
        assertEquals(3,events.size)
        assertEquals("Christmas Day",MalaysiaCalendarEvents.next(events,LocalDate.of(2026,11,28))?.title)
        assertEquals("Christmas Day",MalaysiaCalendarEvents.next(events,LocalDate.of(2026,12,25))?.title)
        assertNull(MalaysiaCalendarEvents.next(events,LocalDate.of(2027,1,2)))
    }
    @Test fun excludesPersonalCalendars(){
        assertTrue(MalaysiaCalendarEvents.isMalaysiaHolidayCalendar("Holidays in Malaysia",""))
        assertTrue(MalaysiaCalendarEvents.isMalaysiaHolidayCalendar("Cuti Malaysia",""))
        assertFalse(MalaysiaCalendarEvents.isMalaysiaHolidayCalendar("Personal","person@example.com"))
        assertFalse(MalaysiaCalendarEvents.isMalaysiaHolidayCalendar("Malaysia work","person@example.com"))
    }
    @Test fun holidayCountdownUsesActualCalendarDaysAndLanguage(){
        val holiday=TodayHoliday(LocalDate.of(2026,12,25),"Christmas Day",false)
        assertEquals("Christmas Day · 13 days away",holidayCountdownLabel(holiday,LocalDate.of(2026,12,12),true))
        assertEquals("Hari Krismas · 13 hari lagi",holidayCountdownLabel(holiday,LocalDate.of(2026,12,12),false))
        assertEquals("Christmas Day · 1 day away",holidayCountdownLabel(holiday,LocalDate.of(2026,12,24),true))
        assertEquals("Christmas Day · Today",holidayCountdownLabel(holiday,holiday.date,true))
    }
}
