package my.aksara.nativeapp.feature.chat
import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject
import java.time.LocalDate

class SaraTaskProjectionTest {
    @Test fun onlyExplicitDeadlinesOnOpenTasks(){
        val page=JSONObject("""{"tasks":[{"id":"a","deadlineDate":"2026-12-14"},{"id":"b","deadlineDate":"2026-12-13"},{"id":"c","deadlineDate":"2026-12-13","completed":true},{"id":"d","scheduledDate":"2026-12-13"},{"id":"e","deadlineDate":"2026-12-13","deleted":true},{"id":"a","deadlineDate":"2026-12-14"}],"nextPageToken":"more"}""")
        val summary=SaraTaskProjection.summarize(listOf(page),LocalDate.parse("2026-12-14"))
        assertEquals(1,summary.due);assertEquals(1,summary.overdue);assertFalse(summary.complete)
    }
}
