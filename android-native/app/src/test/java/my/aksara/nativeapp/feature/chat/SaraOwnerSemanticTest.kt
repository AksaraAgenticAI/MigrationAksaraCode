package my.aksara.nativeapp.feature.chat
import org.junit.Assert.*
import org.junit.Test

class SaraOwnerSemanticTest {
    @Test fun webAndResearchAreNotInferredFromIntent(){
        assertNull(SaraContentCatalog.chatStatusId("connecting",false,mapOf("web.search" to "queued")))
        assertEquals("sara.di.web_search.search",SaraContentCatalog.chatStatusId("native_tool",false,mapOf("web.search" to "running")))
        assertEquals("sara.di.web_search.open",SaraContentCatalog.chatStatusId("native_tool",false,mapOf("web.page.open" to "running")))
        assertEquals("sara.di.research.verify",SaraContentCatalog.chatStatusId("native_tool",false,mapOf("research.verify" to "running")))
        assertEquals("sara.di.research.compare",SaraContentCatalog.chatStatusId("native_tool",false,mapOf("research.compare" to "running")))
        assertNull(SaraContentCatalog.chatStatusId("native_tool",false,mapOf("research.verify" to "returned")))
    }
    @Test fun memoryValidationAndImageOcrHaveDistinctOwners(){
        assertEquals("sara.di.memory_retrieval.match",SaraContentCatalog.chatStatusId("recall_validate",false))
        val ocr=requireNotNull(cameraActivity("ocr"))
        assertNull(saraCameraActivity(ocr,"ocr",false).saraStatusId)
        assertEquals("sara.di.image.text",saraCameraActivity(ocr,"ocr",true).saraStatusId)
    }
    @Test fun retryConnectivityAndValidationRequireOwnerPhase(){
        assertEquals("sara.di.retry.queued",SaraContentCatalog.chatStatusId("native_tool",false,mapOf("native.read.retry" to "queued")))
        assertEquals("sara.di.retry.active",SaraContentCatalog.chatStatusId("native_tool",false,mapOf("native.read.retry" to "running")))
        assertEquals("sara.di.tool_execution.result",SaraContentCatalog.chatStatusId("native_tool",false,mapOf("native.result.validate" to "running")))
        assertEquals("sara.di.offline.needed",SaraContentCatalog.chatStatusId("native_tool",false,mapOf("autonomous.queue.network" to "running")))
        assertNull(SaraContentCatalog.chatStatusId("native_tool",false,mapOf("native.read.retry" to "idle")))
    }
}
