package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.network.PersonalMediaRequest
import org.junit.Assert.*
import org.junit.Test

class AutonomousCoreTest{
    @Test fun everyTaskModeAModelMayProposeHasAnExecutor(){
        for(mode in my.aksara.nativeapp.core.network.NativeActionSchema.taskModes){
            val task=AutonomousCore.typed(mode,"Objektif")
            assertEquals("Objektif",task.objective)
            assertNull(task.personalMedia);assertNull(task.continues)
        }
        // A model can never name the agent, a resume or a shell.
        for(mode in listOf("opencode","team","python","setup","resume","media","shell",""))
            assertTrue(mode,runCatching{AutonomousCore.typed(mode,"x")}.isFailure)
        assertTrue(runCatching{AutonomousCore.typed("pdf","x".repeat(4001))}.isFailure)
    }
    @Test fun aVideoTheRendererCannotDrawGoesToTheMediaAgent(){
        for(goal in listOf("wanita bergaun ayu 10 saat","neuron 3D dengan audio","sinematik kota malam","a man walking"))
            assertEquals(goal,AutonomousCore.Agent.MEDIA_AGENT,AutonomousCore.typed("video",goal).agent)
        for(goal in listOf("animasi neuron 10 saat","diagram manusia 10 saat","kubus 3D 10 saat","sistem suria tanpa audio"))
            assertEquals(goal,AutonomousCore.Agent.LOCAL,AutonomousCore.typed("video",goal).agent)
    }
    @Test fun typedModelPlan(){
        assertEquals(AutonomousCore.Kind.PDF,AutonomousCore.parsePlan("{\"kind\":\"PDF\"}","topic").kind)
        for(raw in listOf("""{"kind":"PDF","agent":"OPENCODE"}""","""{"kind":"SHELL"}""","""{"kind":"ZIP"}""","""{"kind":"UNSUPPORTED"}""","""{"kind":"VIDEO","command":"run"}""","""{"kind":"AUDIO"}"""))
            assertTrue(raw,runCatching{AutonomousCore.parsePlan(raw,"topic")}.isFailure)
        assertEquals(AutonomousCore.Agent.PROJECT,AutonomousCore.semanticPlan("""{"kind":"WORKSPACE"}""","research").agent)
        // A planned video takes the same engine as a typed one, so a request with sound is not sent to the silent renderer.
        assertEquals(AutonomousCore.Agent.MEDIA_AGENT,AutonomousCore.semanticPlan("""{"kind":"VIDEO"}""","video pantai dengan muzik").agent)
        assertEquals(AutonomousCore.Agent.LOCAL,AutonomousCore.semanticPlan("""{"kind":"VIDEO"}""","animasi gelombang sinus tanpa muzik").agent)
        // The planner can say so itself, in any language and without a listed word.
        AutonomousCore.semanticPlan("""{"kind":"MEDIA"}""","klip ombak dengan bunyi laut").let{assertEquals(AutonomousCore.Kind.VIDEO to AutonomousCore.Agent.MEDIA_AGENT,it.kind to it.agent)}
        assertEquals(AutonomousCore.Agent.PROJECT_AGENT,AutonomousCore.semanticPlan("""{"kind":"EXECUTION"}""","compute").agent)
        assertTrue(runCatching{AutonomousCore.semanticPlan("""{"kind":"EXECUTION","command":"rm"}""","x")}.isFailure)
        // A visual deliverable named without a listed keyword is still the model's image decision.
        assertEquals(AutonomousCore.Kind.IMAGE,AutonomousCore.semanticPlan("""{"kind":"IMAGE"}""","reka poster kempen derma darah").kind)
    }
    @Test fun objectiveDetailsReachTheExporter(){
        val pdf="Cipta laporan PDF dua halaman tentang seni bina sistem Linux dan simpan dalam Download."
        assertEquals(2,AutonomousCore.requestedPdfPages(AutonomousCore.typed("pdf",pdf).objective))
        assertTrue(AutonomousDownload.requested(pdf))
        assertFalse(AutonomousDownload.requested("terangkan Download dalam laporan"))
        assertFalse(AutonomousDownload.requested("jangan simpan dalam Download"))
        assertTrue(AutonomousWorkspace.directWebReport("Buka https://www.python.org, baca kandungan halaman dan hasilkan laporan Markdown berserta sumber."))
        assertEquals(setOf("csv","png"),AutonomousAgentBundle.requiredFormats("Cipta dataset CSV jualan rekaan selama 12 bulan, analisis menggunakan Python dan hasilkan graf PNG."))
    }
    @Test fun paidMediaIsNeverInferred(){
        val image=AutonomousCore.media(PersonalMediaRequest("openai","gpt-image-1.5","a garden","1024x1024","low"))
        val video=AutonomousCore.media(PersonalMediaRequest("gemini","gemini-omni-1.2-flash","a garden","360p","16:9",3))
        assertEquals(AutonomousCore.Kind.IMAGE,image.kind)
        assertEquals(AutonomousCore.Kind.VIDEO,video.kind)
        assertNotNull(image.personalMedia);assertNotNull(video.personalMedia)
        assertNull(AutonomousRuntimeCatalog.setupWarning(video,false,false,false))
        assertNull(AutonomousCore.semanticPlan("""{"kind":"IMAGE"}""","buat gambar taman").personalMedia)
        assertNull(AutonomousCore.typed("image","buat gambar taman").personalMedia)
        val recovery=AutonomousCore.media(PersonalMediaRequest.recovery("123e4567-e89b-12d3-a456-426614174000"))
        assertEquals(AutonomousCore.Kind.VIDEO,recovery.kind)
    }
}
