package my.aksara.nativeapp.core.network
import my.aksara.nativeapp.feature.chat.ContextPolicy
import my.aksara.nativeapp.core.storage.Message
import org.junit.Assert.*
import org.junit.Test
class PhysicalQaRegressionTest {
    @Test fun firstMessageSurvivesTheCloudWindowForNaturalRecall(){
        val rows=listOf(Message("first","user","Siapa Aksara?"),Message("a","assistant","Aksara Local",provider="aksara_local"))+(1..40).map{Message("u"+it,"user","Message "+it)}
        val history=ContextPolicy.selectHistory(rows,"apa mesej pertama aku")
        assertTrue(history.any{it.id=="first"})
        assertEquals("DeepSeek V4.1 Flash",PersonalProviderCatalog.displayName("deepseek","deepseek-flash"))
    }
}
