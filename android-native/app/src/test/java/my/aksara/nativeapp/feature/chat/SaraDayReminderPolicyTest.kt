package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test
import java.time.ZonedDateTime

class SaraDayReminderPolicyTest {
    private val now=ZonedDateTime.parse("2026-12-14T18:05:00+08:00")
    private val wall=now.toInstant().toEpochMilli()
    @Test fun intervalRequiresOptInAndElapsedTime(){
        assertFalse(SaraDayReminderPolicy.due(SaraDayReminder.HYDRATION,0,0,now))
        assertFalse(SaraDayReminderPolicy.due(SaraDayReminder.HYDRATION,wall-60_000,0,now))
        assertTrue(SaraDayReminderPolicy.due(SaraDayReminder.HYDRATION,wall-120*60_000,0,now))
        assertFalse(SaraDayReminderPolicy.due(SaraDayReminder.HYDRATION,wall-120*60_000,wall-60_000,now))
    }
    @Test fun dailyWindowAndDedup(){
        assertTrue(SaraDayReminderPolicy.due(SaraDayReminder.WORK_STOP,wall-3600_000,0,now))
        assertFalse(SaraDayReminderPolicy.due(SaraDayReminder.WORK_STOP,wall-3600_000,wall,now))
        assertFalse(SaraDayReminderPolicy.due(SaraDayReminder.WORK_STOP,wall,0,now))
        assertFalse(SaraDayReminderPolicy.due(SaraDayReminder.WORK_STOP,wall-3600_000,0,now.plusHours(1)))
    }
    @Test fun quietHoursAndForecastValidation(){
        assertFalse(SaraDayReminderPolicy.due(SaraDayReminder.BREAK,wall-3600_000,0,now.plusHours(6)))
        assertFalse(SaraDayReminderPolicy.heatForecast(null))
        assertFalse(SaraDayReminderPolicy.heatForecast(Double.NaN))
        assertTrue(SaraDayReminderPolicy.heatForecast(35.0))
    }
}
