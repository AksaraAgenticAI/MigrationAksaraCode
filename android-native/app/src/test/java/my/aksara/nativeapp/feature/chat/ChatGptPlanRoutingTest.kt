package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.Message
import org.junit.Assert.*
import org.junit.Test

class ChatGptPlanRoutingTest {
    private fun row(id:String,role:String,text:String)=Message(id,role,text)
    @Test fun privateResearchAndCommandsKeepExistingRoute(){
        assertTrue(ChatGptPlanRouting.eligible("Write a short poem about rain"))
        for(q in listOf("/local hi","/agent native: check","my password","https://example.com","cari web berita terkini","CAMERA_VISION_SEARCH: identify")){
            assertFalse(q,ChatGptPlanRouting.eligible(q))
        }
    }
    @Test fun contextExcludesEntireSensitiveTurnAndAttachments(){
        val history=listOf(row("1","user","my password"),row("2","assistant","excluded-answer"),
            row("3","user","read this [Lampiran: file]"),row("4","assistant","excluded-file-answer"),
            row("5","user","rain"),row("6","assistant","a quiet morning"))
        val input=ChatGptPlanRouting.input("Write a short poem about rain",history,"token secret",true,"gelap").toString()
        assertFalse(input.contains("excluded-answer"))
        assertFalse(input.contains("excluded-file-answer"))
        assertFalse(input.contains("token secret"))
        assertTrue(input.contains("a quiet morning"))
        assertTrue(input.contains("careful"))
    }
    @Test fun disabledMemoryHasNoHistoryOrNotes(){
        val input=ChatGptPlanRouting.input("Write a poem",listOf(row("1","user","hidden-note")),"other-note",false,"cahaya").toString()
        assertFalse(input.contains("hidden-note"));assertFalse(input.contains("other-note"))
        assertTrue(input.contains("concisely"))
    }
}
