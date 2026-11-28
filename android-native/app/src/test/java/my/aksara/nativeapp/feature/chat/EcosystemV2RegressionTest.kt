package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.ByteArrayInputStream
import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.core.network.ChatEvent

class EcosystemV2RegressionTest {
    @get:Rule val tmp=TemporaryFolder()

    @Test fun workspaceImportNeverOverwrites(){
        val root=tmp.newFolder("workspace")
        WorkspaceOperations.importFile(root,emptyList(),"hello.txt",ByteArrayInputStream("original".toByteArray()))
        assertTrue(runCatching{WorkspaceOperations.importFile(root,emptyList(),"hello.txt",ByteArrayInputStream("overwrite".toByteArray()))}.isFailure)
        assertEquals("original",File(root,"hello.txt").readText())
        assertTrue(WorkspaceOperations.inspect(File(root,"hello.txt")).contains("SHA-256:"))
    }

    @Test fun rejectArchiveTraversalAndAbsolutePaths(){
        for(path in listOf("../escape","/absolute","a/../../b","a\\b","a//b","")){
            assertTrue("must reject "+path,runCatching{WorkspaceArchives.segments(path)}.isFailure)
        }
        assertEquals(listOf("project","file.txt"),WorkspaceArchives.segments("project/file.txt"))
    }

    @Test fun retainOlderRelevantHistoryWithinActiveSession(){
        val turns=mutableListOf(Message("old","user","topik aurorazeta unik"),Message("answer","assistant","aurorazeta diterangkan"))
        repeat(120){i->turns.add(Message("u"+i,"user","perkara umum nombor "+i))}
        val selected=ContextPolicy.selectHistory(turns,"jelaskan aurorazeta")
        assertTrue(selected.any{it.id=="old"||it.id=="answer"})
        assertTrue(selected.size<=24)
        assertTrue(selected.sumOf{it.text.length}<=28000)
    }

    @Test fun bilingualCuratedConceptsAreGrounded(){
        val corpus="""{"schema_version":1,"entries":[{"id":"explorer","title":"pengurus fail","aliases":["file manager"],"facts":["Fakta terbatas."]}]}"""
        assertEquals("explorer",LocalKnowledgeEngine.retrieve("pengurus file",corpus)?.id)
        assertNull(LocalKnowledgeEngine.retrieve("ramalan saham",corpus))
    }

    @Test fun researchReportNeverCallsDomainsIndependentVerification(){
        val result=ChatEvent.Done("dapatan","gemini",listOf("A" to "https://a.example/1","B" to "https://b.example/2"),evidenceLevel="search_excerpt")
        val findings=listOf(DeepResearchEngine.Finding(DeepResearchEngine.angles.first(),result))
        val report=DeepResearchEngine.report("topik",findings,null,listOf("timeout"))
        assertTrue(report.contains("Domain sumber berbeza: 2"))
        assertTrue(report.contains("bukan bukti kebebasan"))
        assertTrue(report.contains("timeout"))
    }

    @Test fun interruptedAnswerHasExplicitReplayWithoutSplicing(){
        val user=Message("q","user","hello")
        val answer=Message("a","assistant","partial",incomplete=true)
        assertEquals(user,ChatBranching.questionForRegeneration(listOf(user,answer),"a"))
    }
}
