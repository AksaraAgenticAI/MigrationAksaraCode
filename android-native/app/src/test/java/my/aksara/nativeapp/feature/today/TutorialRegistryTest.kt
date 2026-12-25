package my.aksara.nativeapp.feature.today

import org.junit.Assert.*
import org.junit.Test
import my.aksara.nativeapp.feature.chat.AutonomousCore
import my.aksara.nativeapp.feature.chat.AutonomousTaskQueue

class TutorialRegistryTest {
    private fun check(example:TutorialRegistry.Example):Pair<String,String> {
        val q=example.text
        return try {
            when(example.route) {
                TutorialRegistry.Route.STATUS->{require(AutonomousCore.isStatus(q));"PASS" to "status"}
                TutorialRegistry.Route.CONTROL->{require(AutonomousTaskQueue.isControl(q));"PASS" to "queue control"}
                TutorialRegistry.Route.AGENT->{AutonomousCore.parse(q);"PASS" to "agent"}
                TutorialRegistry.Route.TEMPLATE->if(q.startsWith("/agent artifact:"))"MANUAL" to "needs a real artifact" else {
                    AutonomousCore.parse(q.replace(Regex("ID_(?:PROJEK|QUEUE|ARTIFAK|VIDEO)"),"12345678-1234-1234-1234-123456789abc"));"PASS" to "template"
                }
                else->"MANUAL" to "chat or UI"
            }
        } catch(e:Exception) {"FAIL" to e.message.orEmpty()}
    }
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
        assertEquals("V24",TutorialRegistry.VERSION)
    }
    /** A new Dashboard card needs its lesson, and a removed one takes its lesson with it. */
    @Test fun everyDashboardCardHasItsLesson(){
        val lessons=TutorialRegistry.categories.single{it.id=="apps"}.lessons
        assertEquals(my.aksara.nativeapp.feature.dashboard.DashboardModules.all.map{"app-"+it.id to it.primary},lessons.map{it.id to it.title})
        for(card in my.aksara.nativeapp.feature.dashboard.DashboardModules.all)
            assertTrue(card.primary,TutorialRegistry.search(card.primary).take(3).any{it.lesson.id=="app-"+card.id})
    }
    @Test fun examplesTrackActualParser(){
        val checks=TutorialRegistry.lessons.flatMap{it.examples}.map{it.text to check(it)}
        assertTrue(checks.isNotEmpty())
        val failures=checks.filter{it.second.first=="FAIL"}
        assertTrue(failures.joinToString("\n"){it.first+": "+it.second.second},failures.isEmpty())
        assertTrue(checks.any{it.second.first=="PASS"})
        assertTrue(checks.any{it.second.first=="MANUAL"})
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
        assertNotNull(TutorialIntelligence.answer("tutorial: video",true))
        assertNotNull(TutorialIntelligence.answer("tutorial aksara",false))
        assertNull(TutorialIntelligence.answer("/agent buat video neuron 10 saat",true))
        assertNull(TutorialIntelligence.answer("buat video neuron 10 saat",true))
        val english=TutorialIntelligence.answer("tutorial: navigation",true).orEmpty()
        val malay=TutorialIntelligence.answer("tutorial: navigasi",false).orEmpty()
        assertTrue(english,"Aksara navigation" in english&&"How: " in english&&"Panduan" !in english)
        assertTrue(malay,"Navigasi Aksara" in malay&&"Cara: " in malay)
    }
    @Test fun controlAndTemplateRemainExplicit(){
        assertTrue(AutonomousTaskQueue.isControl("/agent queue add: buat PDF tentang neuron"))
        assertTrue(check(TutorialRegistry.Example("/agent artifact: ID_ARTIFAK",TutorialRegistry.Route.TEMPLATE)).first=="MANUAL")
        assertTrue(check(TutorialRegistry.Example("/agent pause",TutorialRegistry.Route.CONTROL)).first=="PASS")
        assertTrue(check(TutorialRegistry.Example("/agent run team: bina kalkulator")).first=="PASS")
        assertTrue(check(TutorialRegistry.Example("/agent team: bina kalkulator")).first=="FAIL")
    }
}
