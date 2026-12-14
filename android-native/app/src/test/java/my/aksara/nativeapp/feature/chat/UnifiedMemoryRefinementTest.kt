package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test

class UnifiedMemoryRefinementTest {
    @Test fun physicalPreferencesAccumulateAndCorrectOnlyMatchingSubject(){
        var notes=AksaraMemoryProfile.learn("","nama aku epul umur 29 , duk selangor , kerja admin")
        notes=AksaraMemoryProfile.learn(notes,"aku suka makan ayam , kau suka makan apa")
        notes=AksaraMemoryProfile.learn(notes,"aku kurang gemar ikan")
        notes=AksaraMemoryProfile.learn(notes,"aku suka memancing")
        assertEquals(7,AksaraMemoryProfile.sections(notes).sumOf{it.entries.size})
        assertTrue(notes.contains("Identiti => epul"))
        assertTrue(notes.contains("Umur => 29 tahun"))
        assertTrue(notes.contains("Lokasi => selangor"))
        assertTrue(notes.contains("Peranan => admin"))
        val selected=ContextPolicy.selectMemory(notes,"apa yang aku suka")
        assertTrue(selected.contains("Suka makan ayam"))
        assertTrue(selected.contains("Kurang gemar ikan"))
        assertTrue(selected.contains("Suka memancing"))
        assertTrue(ContextPolicy.selectMemory(notes,"apa yang aku suka",enabled=false).isEmpty())
        val updated=AksaraMemoryProfile.learn(notes,"aku tak suka memancing")
        assertFalse(updated.contains("Suka memancing"))
        assertTrue(updated.contains("Kurang gemar memancing"))
        assertTrue(updated.contains("Suka makan ayam"))
        assertEquals(notes,AksaraMemoryProfile.learn(notes,"kalau aku suka ikan"))
    }
    @Test fun preferenceRevisionAndForgetExcludeSupersededTurns(){
        val old=AksaraMemoryProfile.learn("","aku suka memancing")
        val before=my.aksara.nativeapp.core.storage.SavedConversationContext(memoryNotes=old)
        val changed=AksaraMemoryProfile.learn(old,"aku tak suka memancing")
        val after=AksaraContinuousLearning.stampFactChanges(before,changed,20,"new")
        val oldPair=listOf(my.aksara.nativeapp.core.storage.Message("u","user","aku suka memancing",at=10),
            my.aksara.nativeapp.core.storage.Message("a","assistant","Noted",at=11))
        assertTrue(ContextPolicy.withoutSupersededPairs(oldPair,after.learning.factStamps).isEmpty())
        val forgotten=AksaraContinuousLearning.stampFactChanges(after,"",30)
        assertTrue(forgotten.learning.factStamps.single().forgotten)
        assertTrue(ContextPolicy.withoutSupersededPairs(oldPair,forgotten.learning.factStamps).isEmpty())
        assertEquals("My Memory",SaraContentCatalog.memoryLabel("My Story"))
        assertEquals("Memori Saya",SaraContentCatalog.memoryLabel("Kisah Saya"))
    }
    @Test fun discoverySavesShortAnswersAtomicallyAndPreservesQuestionContext(){
        val topic="my_favourite_things"
        val answers=listOf(SaraDiscoveryAnswer(topic,"invitation","Apa sesuatu yang awak suka?","tulis puisi"),
            SaraDiscoveryAnswer(topic,"followup_1","Apa yang awak suka tentangnya?","sastera"),
            SaraDiscoveryAnswer(topic,"followup_2","Kerap menikmatinya atau baru?","petikan indah"))
        val notes=AksaraMemoryProfile.learnDiscovery("",answers)!!
        assertTrue(notes.contains("tulis puisi"))
        assertTrue(notes.contains("sastera"))
        assertTrue(notes.contains("petikan indah"))
        assertEquals(notes,AksaraMemoryProfile.learnDiscovery(notes,answers))
        assertNull(AksaraMemoryProfile.learnDiscovery(notes,answers+answers.first()))
        assertNull(AksaraMemoryProfile.learnDiscovery(notes,answers.map{it.copy(detail="password")}))
        assertNull(AksaraMemoryProfile.learnDiscovery(notes,answers.map{it.copy(detail="tak nak")}))
        val selected=ContextPolicy.selectMemory(notes,"apa yang aku suka")
        assertTrue(selected.contains("tulis puisi"))
        assertTrue(selected.contains("sastera"))
        assertTrue(selected.contains("petikan indah"))
    }
}
