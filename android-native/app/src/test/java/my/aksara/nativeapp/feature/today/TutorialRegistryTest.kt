package my.aksara.nativeapp.feature.today

import org.junit.Assert.*
import org.junit.Test
import my.aksara.nativeapp.feature.chat.AutonomousCore
import my.aksara.nativeapp.feature.chat.AutonomousVideo
import my.aksara.nativeapp.feature.chat.AutonomousTaskQueue

class TutorialRegistryTest {
    @Test fun tutorialLocaleKeepsAllExecutionContracts(){
        val malay=TutorialRegistry.categoriesForLanguage(false).flatMap{it.lessons}
        val english=TutorialRegistry.categoriesForLanguage(true).flatMap{it.lessons}
        assertEquals(malay.map{it.id}.toSet(),TutorialEnglish.lessonIds)
        assertEquals(malay.map{it.id},english.map{it.id})
        assertEquals(malay.map{it.examples},english.map{it.examples})
        assertEquals(malay.map{it.requirements},english.map{it.requirements})
        assertEquals("Aksara navigation",english.first{it.id=="navigation"}.title)
        assertTrue(english.all{it.purpose.isNotBlank()&&it.steps.isNotBlank()})
        assertTrue(TutorialRegistry.search("Aksara navigation",true).any{it.lesson.id=="navigation"})
    }
    @Test fun registryIntegrity(){
        val categories=TutorialRegistry.categories
        val lessons=TutorialRegistry.lessons
        assertEquals(20,categories.size)
        assertEquals(categories.size,categories.map{it.id}.distinct().size)
        assertEquals(lessons.size,lessons.map{it.id}.distinct().size)
        assertTrue(lessons.all{it.title.isNotBlank()&&it.purpose.isNotBlank()&&it.steps.isNotBlank()&&it.engine.isNotBlank()})
        assertTrue(TutorialIntelligence.fixes.all{fix->lessons.any{it.id==fix.lesson}})
        assertEquals("Master the Intelligence",TutorialRegistry.SUBTITLE)
        assertEquals("V23",TutorialRegistry.VERSION)
    }
    @Test fun tutorialGlyphsCoverAllCategoriesAndTools(){
        val ids=TutorialRegistry.categories.map{it.icon}+tutorialTools.map{it.first}
        assertEquals(25,ids.size)
        assertEquals(ids.toSet(),TutorialGlyphs.paths.keys)
        assertEquals(ids.size,TutorialGlyphs.paths.values.distinct().size)
        TutorialGlyphs.paths.values.forEach{shape->
            shape.split("|").forEach{segment->
                val points=segment.split(" ")
                assertTrue(points.size>=2)
                points.forEach{p->
                    val xy=p.split(",").map{it.toFloat()}
                    assertEquals(2,xy.size)
                    assertTrue(xy.all{it in 0f..24f})
                }
            }
        }
    }
    @Test fun builderSetupMatchesExecutionRoutes(){
        val need=TutorialRegistry.Need.KALI
        assertFalse(need in TutorialIntelligence.builderNeeds(TutorialIntelligence.Builder.DOCX))
        assertFalse(need in TutorialIntelligence.builderNeeds(TutorialIntelligence.Builder.RESEARCH))
        assertTrue(need in TutorialIntelligence.builderNeeds(TutorialIntelligence.Builder.PROJECT))
        assertTrue(TutorialIntelligence.builderNeeds(TutorialIntelligence.Builder.TEAM).containsAll(setOf(need,TutorialRegistry.Need.HERMES,TutorialRegistry.Need.OPENCODE)))
        assertTrue(TutorialRegistry.Need.FFMPEG in TutorialIntelligence.builderNeeds(TutorialIntelligence.Builder.VIDEO))
        assertTrue(TutorialRegistry.Need.PYTHON in TutorialIntelligence.builderNeeds(TutorialIntelligence.Builder.PYTHON))
        val error=runCatching{TutorialIntelligence.build(TutorialIntelligence.Request(TutorialIntelligence.Builder.DOCX,""))}.exceptionOrNull()
        assertTrue(error?.message?.contains("Masukkan")==true)
    }
    @Test fun examplesTrackActualParser(){
        val checks=TutorialIntelligence.checks()
        assertTrue(checks.isNotEmpty())
        val failures=checks.filter{it.result=="FAIL"}
        assertTrue(failures.joinToString("\n"){it.command+": "+it.detail},failures.isEmpty())
        assertTrue(checks.any{it.result=="PASS"})
        assertTrue(checks.any{it.result=="MANUAL"})
        val kinds=TutorialRegistry.lessons.flatMap{it.examples}.filter{it.route==TutorialRegistry.Route.AGENT}
            .mapNotNull{AutonomousCore.parse(it.text).kind}.toSet()
        assertEquals("Document newly added artifact kinds in the central registry",AutonomousCore.Kind.entries.toSet(),kinds)
        val agents=TutorialRegistry.lessons.flatMap{it.examples}.filter{it.route==TutorialRegistry.Route.AGENT}
            .map{AutonomousCore.parse(it.text).agent}.toSet()
        assertTrue(agents.containsAll(setOf(AutonomousCore.Agent.PROJECT_TEAM,AutonomousCore.Agent.PROJECT_AGENT,AutonomousCore.Agent.QUEUE,AutonomousCore.Agent.BENCHMARK,AutonomousCore.Agent.SETUP,AutonomousCore.Agent.PYTHON)))
    }
    @Test fun naturalIntentSearchAndOfflineKnowledge(){
        assertTrue(TutorialRegistry.search("macam mana nak buat video").take(12).any{it.lesson.id=="animation"})
        assertTrue(TutorialRegistry.search("spreadsheet").take(8).any{it.lesson.id=="tables"})
        assertTrue(TutorialRegistry.search("sambung checkpoint").take(10).any{it.lesson.id=="resume-project"})
        assertTrue(TutorialRegistry.search("zxqwv123").isEmpty())
        assertNotNull(TutorialIntelligence.answer("tutorial: video"))
        assertNotNull(TutorialIntelligence.answer("tutorial aksara"))
        assertNull(TutorialIntelligence.answer("/agent buat video neuron 10 saat"))
        assertNull(TutorialIntelligence.answer("buat video neuron 10 saat"))
    }
    @Test fun builderUsesActualVideoProfiles(){
        for(resolution in listOf("720p","1080p"))for(ratio in listOf("16:9","9:16"))for(fps in listOf(24,30)){
            val command=TutorialIntelligence.build(TutorialIntelligence.Request(TutorialIntelligence.Builder.VIDEO,"neuron",10,resolution,fps,ratio))
            val task=AutonomousCore.parse(command)
            assertEquals(AutonomousCore.Kind.VIDEO,task.kind)
            val spec=AutonomousVideo.spec(task.objective)
            assertTrue(AutonomousVideo.valid(spec))
            assertEquals(10,spec.seconds);assertEquals(fps,spec.fps)
        }
        val base=TutorialIntelligence.Request(TutorialIntelligence.Builder.VIDEO,"neuron")
        listOf(base.copy(resolution="4K"),base.copy(resolution="1440p"),base.copy(fps=60),base.copy(ratio="1:1")).forEach{assertTrue(runCatching{TutorialIntelligence.build(it)}.isFailure)}
        for(type in TutorialIntelligence.Builder.entries.filter{it!=TutorialIntelligence.Builder.VIDEO}){
            val command=TutorialIntelligence.build(TutorialIntelligence.Request(type,if(type==TutorialIntelligence.Builder.PYTHON)"print(2+2)" else "sistem solar"))
            assertTrue(AutonomousCore.isRequest(command))
        }
        assertTrue(runCatching{TutorialIntelligence.build(TutorialIntelligence.Request(TutorialIntelligence.Builder.VIDEO,"neuron",301))}.isFailure)
        assertTrue(runCatching{TutorialIntelligence.build(TutorialIntelligence.Request(TutorialIntelligence.Builder.VIDEO,"neuron 99 saat",10))}.isFailure)
        assertTrue(runCatching{TutorialIntelligence.build(TutorialIntelligence.Request(TutorialIntelligence.Builder.PDF,""))}.isFailure)
    }
    @Test fun controlAndTemplateRemainExplicit(){
        assertTrue(AutonomousTaskQueue.isControl("/agent queue add: buat PDF tentang neuron"))
        assertTrue(TutorialIntelligence.check(TutorialRegistry.Example("/agent artifact: ID_ARTIFAK",TutorialRegistry.Route.TEMPLATE)).first=="MANUAL")
        assertTrue(TutorialIntelligence.check(TutorialRegistry.Example("/agent pause",TutorialRegistry.Route.CONTROL)).first=="PASS")
        assertTrue(TutorialIntelligence.check(TutorialRegistry.Example("/agent run team: bina kalkulator")).first=="PASS")
        assertTrue(TutorialIntelligence.check(TutorialRegistry.Example("/agent team: bina kalkulator")).first=="FAIL")
    }
}
