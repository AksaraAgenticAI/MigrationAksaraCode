package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test

class AutonomousCoreTest{
    @Test fun explicitAgentConsent(){
        assertTrue(runCatching{AutonomousCore.parse("/agent hermes: buat laporan")}.isFailure)
        assertEquals(AutonomousCore.Agent.HERMES,AutonomousCore.parse("/agent run hermes: buat laporan").agent)
        assertEquals(AutonomousCore.Agent.OPENCODE,AutonomousCore.parse("/agent run opencode: tulis pelan").agent)
    }
    @Test fun explicitCodeExecutionUsesProjectAgent(){
        assertEquals(AutonomousCore.Agent.PROJECT_AGENT,AutonomousCore.parse("/agent buat skrip Python dan jalankan ujian").agent)
        assertEquals(AutonomousCore.Agent.GATEWAY,AutonomousCore.parse("/agent buat skrip Python tentang kalkulator").agent)
    }
    @Test fun broaderExplicitDeliverablesUseExistingProjectRuntime(){
        listOf("/agent buat dashboard inventori","/agent buat game JavaScript","/agent hasilkan fail SQL untuk inventori","/agent buat audio WAV","/agent tulis skrip Bash dan uji","/agent kompil program C dan hasilkan laporan ujian").forEach{assertEquals(it,AutonomousCore.Agent.PROJECT_AGENT,AutonomousCore.parse(it).agent)}
        assertEquals(AutonomousCore.Agent.GATEWAY,AutonomousCore.parse("/agent buat PDF tentang inventori").agent)
        assertEquals(AutonomousCore.Agent.MEDIA_AGENT,AutonomousCore.parse("/agent video: wanita bergaun ayu 10 saat").agent)
        assertEquals(AutonomousCore.Agent.LOCAL,AutonomousCore.parse("/agent video: animasi neuron 10 saat").agent)
        assertNull(NativeRuntimePlanner.autonomousObservation("/agent buat PDF tentang RAM"))
        assertNull(NativeRuntimePlanner.autonomousObservation("/agent status"))
        assertNull(NativeRuntimePlanner.autonomousObservation("/agent run project: bina aplikasi"))
        assertEquals(NativeToolRouter.Tool.MONITOR,NativeRuntimePlanner.autonomousObservation("/agent status peranti")?.requests?.singleOrNull()?.tool)
        assertEquals(NativeToolRouter.Tool.WEATHER,NativeRuntimePlanner.autonomousObservation("/agent semak cuaca hari ini")?.requests?.singleOrNull()?.tool)
        assertEquals(NativeToolRouter.Tool.RESEARCH,NativeRuntimePlanner.autonomousObservation("/agent deep research tentang relativiti")?.requests?.singleOrNull()?.tool)
        assertEquals(NativeToolRouter.Tool.EXPLORER,NativeRuntimePlanner.autonomousObservation("/agent senarai fail python")?.requests?.singleOrNull()?.tool)
    }
    @Test fun characterVideoUsesExistingMediaExecutionRoute(){
        assertEquals(AutonomousCore.Agent.MEDIA_AGENT,AutonomousCore.parse("/agent buat video wanita bergaun ayu 10 saat").agent)
        assertEquals(AutonomousCore.Agent.LOCAL,AutonomousCore.parse("/agent buat video animasi neuron 10 saat").agent)
        assertEquals(AutonomousCore.Agent.LOCAL,AutonomousCore.parse("/agent buat video diagram manusia 10 saat").agent)
    }
    @Test fun typedModelPlan(){
        assertEquals(AutonomousCore.Kind.PDF,AutonomousCore.parsePlan("{\"kind\":\"PDF\"}","topic").kind)
        assertTrue(runCatching{AutonomousCore.parsePlan("{\"kind\":\"PDF\",\"agent\":\"HERMES\"}","topic")}.isFailure)
        assertTrue(runCatching{AutonomousCore.parsePlan("{\"kind\":\"SHELL\"}","topic")}.isFailure)
        assertEquals(AutonomousCore.Agent.GATEWAY,AutonomousCore.parse("/agent Buat PDF tentang Aksara").agent)
    }
    @Test fun prefixedMalayRequests(){
        assertEquals(AutonomousCore.Kind.VIDEO,AutonomousCore.parse("/agent Aksara, buat video pasal Aksara AI 20 saat").kind)
        assertEquals(AutonomousCore.Kind.DOCX,AutonomousCore.parse("/agent Aku nak buat dokumen Word tentang Aksara").kind)
        assertEquals(AutonomousCore.Kind.PDF,AutonomousCore.parse("/agent Boleh kau buatkan PDF tentang Aksara").kind)
        assertEquals(AutonomousCore.Agent.AUTO,AutonomousCore.parse("/agent Buatkan fail mengenai seni bina Aksara").agent)
        assertEquals(AutonomousCore.Agent.HERMES,AutonomousCore.parse("/agent Guna Hermes untuk terangkan AI").agent)
        assertEquals(AutonomousCore.Agent.OPENCODE,AutonomousCore.parse("/AGENT Jalankan OpenCode untuk rancang kalkulator").agent)
        val report=AutonomousCore.parse("/agent Buat PDF tentang Aksara guna Hermes")
        assertEquals(AutonomousCore.Agent.HERMES,report.agent)
        assertEquals(AutonomousCore.Kind.PDF,report.kind)
        assertTrue(AutonomousCore.isStatus("/agent status"))
        assertTrue(AutonomousCore.isStatus("/agent Semak status Autonomous"))
        assertEquals(AutonomousCore.Kind.VIDEO,AutonomousCore.parse("/agent Sambung tugasan autonomous 12345678-1234-1234-1234-123456789abc").kind)
    }
    @Test fun noImplicitExecution(){
        listOf("Buat PDF tentang Aksara","Guna Hermes untuk terangkan AI","Buat video Aksara AI 20 saat","Apa itu Hermes?","/agentx buat PDF","Tolong /agent buat PDF","/autonomous run hermes: buat laporan","/agent native: status linux").forEach{
            assertFalse(it,AutonomousCore.isRequest(it))
            assertTrue(it,runCatching{AutonomousCore.parse(it)}.isFailure)
        }
        listOf("/agent","/agent Apa itu Hermes?","/agent Jangan jalankan Hermes untuk tugas ini").forEach{
            assertTrue(it,AutonomousCore.isRequest(it))
            assertTrue(it,runCatching{AutonomousCore.parse(it)}.isFailure)
        }
        val excluded=AutonomousCore.parse("/agent Buat PDF tentang Aksara tanpa guna Hermes")
        assertEquals(AutonomousCore.Kind.PDF,excluded.kind)
        assertEquals(AutonomousCore.Agent.GATEWAY,excluded.agent)
        assertTrue(AutonomousCore.isLegacy("/autonomous status"))
        assertFalse(AutonomousCore.isStatus("status autonomous"))
    }
    @Test fun masterNaturalTasks(){
        val neuron=AutonomousCore.parse("/agent buat video animasi neuron 10 saat")
        assertEquals(AutonomousCore.Kind.VIDEO,neuron.kind)
        assertEquals(AutonomousCore.Agent.LOCAL,neuron.agent)
        assertEquals(AutonomousCore.Kind.VIDEO,AutonomousCore.parse("/agent hasilkan animasi sistem suria").kind)
        assertEquals(AutonomousCore.Agent.AUTO,AutonomousCore.parse("/agent buat visual kustom").agent)
        val auto=AutonomousCore.parse("/agent guna agent untuk buat skrip Python tentang kalkulator")
        assertEquals(AutonomousCore.Agent.AGENTIC_AUTO,auto.agent)
        assertEquals(AutonomousHeadlessAgent.preferred(auto),AutonomousCore.Agent.OPENCODE)
        val video=AutonomousCore.parse("/agent buat video animasi neuron 10 saat guna Hermes")
        assertEquals(AutonomousCore.Agent.HERMES,video.agent)
        assertEquals(AutonomousCore.Kind.VIDEO,video.kind)
        assertTrue(runCatching{AutonomousCore.parse("/agent autoagent: buat laporan")}.isFailure)
        assertTrue(runCatching{AutonomousCore.parse("/agent apa itu guna Hermes")}.isFailure)
        assertTrue(runCatching{AutonomousCore.parsePlan("""{"kind":"UNSUPPORTED"}""","unknown")}.isFailure)
        assertTrue(runCatching{AutonomousCore.parsePlan("""{"kind":"VIDEO","command":"run"}""","unknown")}.isFailure)
    }
    @Test fun deviceAcceptanceNaturalLanguage(){
        val video="/agent Cipta video animasi abstrak bertemakan Aksara AI selama 10 saat menggunakan FFmpeg, 720p, 24fps, 16:9. Simpan dalam Download."
        assertEquals(AutonomousCore.Kind.VIDEO,AutonomousCore.parse(video).kind)
        assertEquals(AutonomousCore.Agent.LOCAL,AutonomousCore.parse(video).agent)
        val data="/agent Cipta dataset CSV jualan rekaan selama 12 bulan, analisis menggunakan Python dan hasilkan graf PNG."
        assertEquals(AutonomousCore.Agent.PROJECT_AGENT,AutonomousCore.parse(data).agent)
        val research="/agent Buka https://www.python.org, baca kandungan halaman dan hasilkan laporan Markdown berserta sumber."
        assertEquals(AutonomousCore.Agent.PROJECT,AutonomousCore.parse(research).agent)
        val pdf="/agent Cipta laporan PDF dua halaman tentang seni bina sistem Linux dan simpan dalam Download."
        assertEquals(AutonomousCore.Kind.PDF,AutonomousCore.parse(pdf).kind)
        assertTrue(AutonomousCore.parse(pdf).objective.contains("dua halaman"))
        assertEquals(2,AutonomousCore.requestedPdfPages(AutonomousCore.parse(pdf).objective))
        assertTrue(AutonomousDownload.requested(pdf))
        assertFalse(AutonomousDownload.requested("/agent terangkan Download dalam laporan"))
        assertFalse(AutonomousDownload.requested("/agent jangan simpan dalam Download"))
        assertFalse(AutonomousWorkspace.multipleOutputs("Cipta laporan PDF dua halaman dan simpan dalam Download"))
        assertTrue(AutonomousWorkspace.multipleOutputs("Buat PDF dan PPTX"))
        assertTrue(AutonomousWorkspace.directWebReport(research.removePrefix("/agent ")))
        assertEquals(setOf("csv","png"),AutonomousAgentBundle.requiredFormats(data))
        assertEquals(AutonomousCore.Agent.AUTO,AutonomousCore.parse("/agent Susun maklumat inventori dalam jadual").agent)
        assertEquals(AutonomousCore.Agent.PROJECT,AutonomousCore.semanticPlan("""{"kind":"WORKSPACE"}""","research").agent)
        assertEquals(AutonomousCore.Agent.PROJECT_AGENT,AutonomousCore.semanticPlan("""{"kind":"EXECUTION"}""","compute").agent)
        assertTrue(runCatching{AutonomousCore.semanticPlan("""{"kind":"EXECUTION","command":"rm"}""","x")}.isFailure)
        assertTrue(runCatching{AutonomousCore.semanticPlan("""{"kind":"IMAGE"}""","buat laporan")}.isFailure)
        assertEquals(AutonomousCore.Agent.GATEWAY,AutonomousCore.parse("/agent buat PDF tentang analisis data").agent)
    }
    @Test fun developerExecutionRequiresExplicitRun(){
        val python=AutonomousCore.parse("/agent run python: print(2+2)")
        assertEquals(AutonomousCore.Agent.PYTHON,python.agent)
        assertEquals("print(2+2)",python.objective)
        val media=AutonomousCore.parse("/agent run media: buat animasi 3D dengan audio")
        assertEquals(AutonomousCore.Agent.MEDIA_AGENT,media.agent)
        assertEquals(AutonomousCore.Kind.VIDEO,media.kind)
        assertTrue(runCatching{AutonomousCore.parse("/agent python: print(2+2)")}.isFailure)
        assertTrue(runCatching{AutonomousCore.parse("/agent media: buat video")}.isFailure)
    }

    @Test fun paidMediaCannotBeInferredOrQueued(){
        val image="/agent run premiumimage: gpt-image-1.5 1024x1024 low: a garden"
        val video="/agent run premiumvideo: gemini-omni-1.2-flash 3 360p 16:9: a garden"
        val imageTask=AutonomousCore.parse(image);val videoTask=AutonomousCore.parse(video)
        assertEquals(AutonomousCore.Kind.IMAGE,imageTask.kind)
        assertEquals(AutonomousCore.Kind.VIDEO,videoTask.kind)
        assertNotNull(imageTask.personalMedia);assertNotNull(videoTask.personalMedia)
        assertNull(AutonomousRuntimeCatalog.setupWarning(videoTask,false,false,false,false,false))
        assertTrue(runCatching{AutonomousCore.parse(image.replace("run ",""))}.isFailure)
        assertTrue(runCatching{AutonomousTaskQueue.parse(image)}.isFailure)
        assertNull(AutonomousCore.semanticPlan("""{"kind":"IMAGE"}""","buat gambar taman").personalMedia)
    }
}
