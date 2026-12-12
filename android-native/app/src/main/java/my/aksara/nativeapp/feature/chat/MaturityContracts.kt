package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.network.NativeCognitivePlan
import my.aksara.nativeapp.core.storage.Message

/** Fixed local fixtures, no network calls, no owner data and no model-quality claims. */
internal object MaturityContracts {
    fun evaluate():List<Pair<String,Boolean>> {
        val notes="[Kemahiran Aksara] Kotlin => uji secara terasing\n[Pengetahuan pengguna] Kotlin coroutine => kajian\n[Pengetahuan pengguna] Kotlin coroutine => versi baharu"
        val skill=SkillMetric("Kotlin",1,0,0,2,false)
        val list=Message("list","assistant","1. Mula\n12. System maturity")
        val history=listOf(Message("q","user","cadangan pembangunan"),list)+
            (1..12).map{Message("u$it","user","topik biasa $it")}
        val nodes=MaturityKnowledgeGraph.nodes(notes,listOf(skill.copy(negative=0)))
        val hubRoutes=AksaraHubDestinations.map{it.route}
        return listOf(
            "Adaptive Thinking tinggi untuk audit" to (NativeCognitivePlan.adaptiveEffort("audit Kotlin","technical","normal","default","cahaya")=="high"),
            "Audit mendalam dengan format ringkas" to (NativeCognitivePlan.adaptiveEffort("audit Kotlin","technical","deep","one_sentence","gelap")=="high"&&NativeCognitivePlan.plan("audit Kotlin",null,"high","gelap").budget>=1000&&NativeCognitivePlan.plan("jawab dalam satu ayat",null,"high","gelap").budget==1000),
            "Rujukan pilihan 12" to ContextPolicy.selectHistory(history,"betulkan nombor 12").any{it.id=="list"},
            "Memori nilai terakhir" to (NativeMemoryIntegrity.consolidate(notes).contains("versi baharu")&&!NativeMemoryIntegrity.consolidate(notes).contains("=> kajian")),
            "Voice kuarantin" to !NativeMemoryIntegrity.voiceNotes(notes,LearningSnapshot(detail=listOf(skill))).contains("Kemahiran Aksara"),
            "Graf hubungan berjenis" to MaturityKnowledgeGraph.edges(nodes).any{it.first.kind!=it.second.kind},
            "Agent setempat tidak dihantar semula" to NativeEpisodicMemory.cloudHistory(listOf(Message("x","user","audit peranti"),Message("y","assistant","private",model="native-agent"))).isEmpty(),
            "Retry hanya alat bacaan" to (NativeRuntimePlanner.retrySafe(NativeToolRouter.Tool.MONITOR)&&!NativeRuntimePlanner.retrySafe(NativeToolRouter.Tool.STUDIO_GENERATE)&&!NativeRuntimePlanner.retrySafe(NativeToolRouter.Tool.RESEARCH)),
            "Alias workspace setempat" to (NativeRuntimePlanner.plan(LiveExecutionIntent.nativeQuestion("semak workspace"))?.requests?.singleOrNull()?.tool==NativeToolRouter.Tool.EXPLORER),
            "Alias Studio hanya sejarah" to (NativeRuntimePlanner.plan(LiveExecutionIntent.nativeQuestion("semak sejarah studio"))?.requests?.singleOrNull()?.tool==NativeToolRouter.Tool.STUDIO),
            "Gelap menggunakan effort sederhana pada penerangan" to (NativeCognitivePlan.adaptiveEffort("jelaskan entropi","general","normal","default","gelap")=="medium"),
            "Gelap menggunakan strategi analisis" to (NativeCognitivePlan.plan("jelaskan entropi",null,"high","gelap").reasoning=="analysis"),
            "Cahaya penerangan biasa" to (NativeCognitivePlan.plan("jelaskan entropi",null,"high","cahaya").reasoning=="direct"),
            "Sapaan menggunakan effort ringan" to (NativeCognitivePlan.adaptiveEffort("hai","general","normal","default","gelap")=="low"&&NativeCognitivePlan.adaptiveEffort("hai","general","normal","default","cahaya")=="low"),
            "Gabungan pemerhatian setempat" to (NativeRuntimePlanner.plan("status peranti; semak workspace; status studio")?.requests?.size==3),
            "Tiada campuran private dan cloud automatik" to (NativeRuntimePlanner.plan("status peranti; jana imej: bulan")==null),
            "Hub enam aplikasi mengekalkan destinasi media dan Connectors" to (hubRoutes==listOf("browser","literary-notice","music-player","video-editor","studio","connectors")&&AksaraHubDestinations[2].title=="Music Player"&&AksaraHubDestinations[2].icon=="audio"&&AksaraHubDestinations[3].title=="Video Editor"&&AksaraHubDestinations[3].icon=="video"&&AksaraHubDestinations[4].title=="Image Generation"&&AksaraHubDestinations[4].description=="FLUX · Cloudflare Workers AI"&&AksaraHubDestinations[4].icon=="image"&&
                AksaraHubDestinations[5].title=="Connectors"&&AksaraHubDestinations[5].icon=="attachment-connector")
        )
    }
}
