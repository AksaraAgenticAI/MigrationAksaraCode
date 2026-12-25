package my.aksara.nativeapp.feature.today

import org.junit.Assert.*
import org.junit.Test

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
        assertEquals("V25",TutorialRegistry.VERSION)
    }
    /** A new Dashboard card needs its lesson, and a removed one takes its lesson with it. */
    @Test fun everyDashboardCardHasItsLesson(){
        val lessons=TutorialRegistry.categories.single{it.id=="apps"}.lessons
        assertEquals(my.aksara.nativeapp.feature.dashboard.DashboardModules.all.map{"app-"+it.id to it.primary},lessons.map{it.id to it.title})
        for(card in my.aksara.nativeapp.feature.dashboard.DashboardModules.all)
            assertTrue(card.primary,TutorialRegistry.search(card.primary).take(3).any{it.lesson.id=="app-"+card.id})
    }
    /** Everything is asked for in ordinary sentences: no lesson teaches a typed command that no longer exists. */
    @Test fun examplesAreOrdinaryChat(){
        val text=TutorialRegistry.lessons.flatMap{listOf(it.title,it.purpose,it.steps,it.trouble)+it.examples}+
            TutorialRegistry.categoriesForLanguage(true).flatMap{it.lessons}.flatMap{listOf(it.title,it.purpose,it.steps,it.trouble)}
        assertTrue(text.none{"/agent" in it||"/autonomous" in it})
        assertEquals(setOf("/umum"),TutorialRegistry.lessons.flatMap{it.examples}.filter{it.startsWith("/")}.map{it.substringBefore(' ')}.toSet())
    }
    @Test fun naturalIntentSearchAndOfflineKnowledge(){
        assertTrue(TutorialRegistry.search("macam mana nak buat video").take(12).any{it.lesson.id=="animation"})
        assertTrue(TutorialRegistry.search("spreadsheet").take(8).any{it.lesson.id=="tables"})
        assertTrue(TutorialRegistry.search("sambung checkpoint").take(10).any{it.lesson.id=="resume-project"})
        assertTrue(TutorialRegistry.search("zxqwv123").isEmpty())
        assertNotNull(TutorialIntelligence.answer("tutorial: video",true))
        assertNotNull(TutorialIntelligence.answer("tutorial aksara",false))
        assertNull(TutorialIntelligence.answer("buat video neuron 10 saat",true))
        val english=TutorialIntelligence.answer("tutorial: navigation",true).orEmpty()
        val malay=TutorialIntelligence.answer("tutorial: navigasi",false).orEmpty()
        assertTrue(english,"Aksara navigation" in english&&"How: " in english&&"Panduan" !in english)
        assertTrue(malay,"Navigasi Aksara" in malay&&"Cara: " in malay)
    }
}
