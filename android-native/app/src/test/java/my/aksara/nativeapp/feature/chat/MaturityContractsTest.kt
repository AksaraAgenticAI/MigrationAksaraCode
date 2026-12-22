package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.network.NativeCognitivePlan
import my.aksara.nativeapp.core.storage.Message
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fixed local fixtures: no network calls, no owner data and no model-quality claims. */
class MaturityContractsTest {
    @Test fun fixedLocalFixtures(){
        val notes="[Kemahiran Aksara] Kotlin => uji secara terasing\n[Pengetahuan pengguna] Kotlin coroutine => kajian\n[Pengetahuan pengguna] Kotlin coroutine => versi baharu"
        val skill=SkillMetric("Kotlin",1,0,0,2,false)
        val list=Message("list","assistant","1. Mula\n12. System maturity")
        val history=listOf(Message("q","user","cadangan pembangunan"),list)+
            (1..12).map{Message("u$it","user","topik biasa $it")}
        val nodes=MaturityKnowledgeGraph.nodes(notes,listOf(skill.copy(negative=0)))
        val hubRoutes=AksaraHubDestinations.map{it.route}
        assertTrue("Rujukan pilihan 12",ContextPolicy.selectHistory(history,"betulkan nombor 12").any{it.id=="list"})
        assertTrue("Memori nilai terakhir",NativeMemoryIntegrity.consolidate(notes).contains("versi baharu")&&!NativeMemoryIntegrity.consolidate(notes).contains("=> kajian"))
        assertTrue("Voice kuarantin",!NativeMemoryIntegrity.voiceNotes(notes,LearningSnapshot(detail=listOf(skill))).contains("Kemahiran Aksara"))
        assertTrue("Graf hubungan berjenis",MaturityKnowledgeGraph.edges(nodes).any{it.first.kind!=it.second.kind})
        assertTrue("Agent setempat tidak dihantar semula",NativeEpisodicMemory.cloudHistory(listOf(Message("x","user","audit peranti"),Message("y","assistant","private",model="native-agent"))).isEmpty())
        assertTrue("Gelap menggunakan strategi analisis, cahaya langsung",NativeCognitivePlan.plan("jelaskan entropi","high","gelap").reasoning=="analysis"&&NativeCognitivePlan.plan("jelaskan entropi","high","cahaya").reasoning=="direct")
        assertTrue("Retry hanya alat bacaan",NativeRuntimePlanner.retrySafe(NativeToolRouter.Tool.MONITOR)&&!NativeRuntimePlanner.retrySafe(NativeToolRouter.Tool.STUDIO_GENERATE)&&!NativeRuntimePlanner.retrySafe(NativeToolRouter.Tool.RESEARCH))
        assertTrue("Alias workspace setempat",NativeRuntimePlanner.plan("/native explorer.list")?.requests?.singleOrNull()?.tool==NativeToolRouter.Tool.EXPLORER)
        assertTrue("Alias Studio hanya sejarah",NativeRuntimePlanner.plan("/native studio.history")?.requests?.singleOrNull()?.tool==NativeToolRouter.Tool.STUDIO)
        assertTrue("Gabungan pemerhatian setempat",NativeRuntimePlanner.plan("/native system.monitor; /native explorer.list; /native studio.history")?.requests?.size==3)
        assertTrue("Tiada campuran private dan cloud automatik",NativeRuntimePlanner.plan("/native system.monitor; /native studio.generate bulan")==null)
        assertTrue("Hub empat aplikasi mengikut susunan dikunci",hubRoutes==listOf("browser","literary-notice","studio","studio-video")&&AksaraHubDestinations.map{it.title}==listOf("Browser","Literature","Generate Image","Generate Video"))
    }
}
