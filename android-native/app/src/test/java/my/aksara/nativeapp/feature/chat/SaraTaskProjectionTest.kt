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
    @Test fun structuredResponseTakesPrecedenceOverHumanSummary(){
        val structured=JSONObject("""{"tasks":[{"id":"a","deadlineDate":"2026-12-14"}]}""")
        val result=my.aksara.nativeapp.core.mcp.StreamableMcpClient.ToolResult(org.json.JSONArray(),false,structured)
        assertSame(structured,SaraTaskProjection.page(result))
        assertTrue(runCatching{SaraTaskProjection.page(result.copy(isError=true))}.isFailure)
    }
    @Test fun malformedStateCannotProduceFalseDeadline(){
        for(raw in listOf("""{"tasks":[{"id":"a","deadlineDate":"2026-12-14","completed":"no"}]}""",
            """{"tasks":{} }""","""{"nextPageToken":12}""","""{"items":[]}""")){
            assertTrue(runCatching{SaraTaskProjection.summarize(listOf(JSONObject(raw)),LocalDate.parse("2026-12-14"))}.isFailure)
        }
    }
}
