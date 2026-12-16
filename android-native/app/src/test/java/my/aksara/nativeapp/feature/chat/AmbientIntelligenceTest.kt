package my.aksara.nativeapp.feature.chat

import java.io.File
import java.time.ZonedDateTime
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class AmbientIntelligenceTest {
    @Test fun ordinaryAmbientIdleIntervalStaysWithinEightToSixteenSeconds(){
        val random=Random(19)
        repeat(200){assertTrue(AmbientIdleInterval.millis(random) in 8_000L..16_000L)}
    }

    @Test fun readingHoldIsBoundedAndLengthAware(){
        assertEquals(12_000L,AmbientReadingDuration.millis(""))
        assertTrue(AmbientReadingDuration.millis("A longer greeting")>AmbientReadingDuration.millis("Hi"))
        assertEquals(20_000L,AmbientReadingDuration.millis("a".repeat(200)))
    }
    private val snapshot=AmbientSnapshot(ZonedDateTime.parse("2026-12-08T13:00:00+08:00[Asia/Kuala_Lumpur]"),null,null,null,false,false)

    private fun catalog():List<AmbientSentence> {
        val file=listOf(File("src/main/assets/ambient/sentences-ms.tsv"),File("app/src/main/assets/ambient/sentences-ms.tsv"),File("android-native/app/src/main/assets/ambient/sentences-ms.tsv")).first{it.isFile}
        return file.readLines().map{requireNotNull(AmbientSelection.parse(it))}
    }
    @Test fun warmResumeAndOwnedActivityDoNotRegenerateOpening() {
        val gate=AmbientEntryGate()
        assertFalse(gate.started(false))
        assertTrue(gate.started(true))
        repeat(10){assertFalse(gate.started(true));assertFalse(gate.started(false))}
        gate.destroyed(true,false,true,true)
        assertFalse(gate.started(true))
        gate.destroyed(false,true,false,true)
        assertFalse(gate.started(true))
        gate.destroyed(true,true,false,true)
        assertTrue(gate.started(true))
        assertFalse(gate.started(true))
    }
    @Test fun selfInventoryDoesNotTreatUnrelatedQuestionsAsLocal() {
        assertEquals("capabilities",AksaraIntelligenceV8.inventoryIntent("Senaraikan semua kemampuan kau sekarang."))
        assertEquals("models",AksaraIntelligenceV8.inventoryIntent("Apakah model AI offline yang disokong oleh Aksara?"))
        assertNull(AksaraIntelligenceV8.inventoryIntent("Cari berita terkini."))
        assertNull(AksaraIntelligenceV8.inventoryIntent("Senaraikan semua kemampuan kau sekarang.\nCari berita hari ini."))
    }
    @Test fun catalogHasExactCountsAndUniqueIdsAndText() {
        val rows=catalog()
        assertEquals(3000,rows.size)
        assertEquals(3000,rows.map{it.id}.toSet().size)
        assertEquals(3000,rows.map{it.text}.toSet().size)
        assertEquals(mapOf("temporal" to 350,"philosophy" to 300,"emotional" to 300,"health" to 250,
            "creative" to 250,"science" to 250,"weather" to 200,"prayer" to 200,"humour" to 200,"memory" to 150,
            "continuity" to 150,"calendar" to 150,"session" to 100,"device" to 100,"reflection" to 50),
            rows.groupingBy{it.category}.eachCount())
    }
    @Test fun offlineOpeningDoesNotInventWeatherPrayerOrPersonalMemory() {
        val rows=catalog()
        repeat(50){seed->
            val selected=AmbientSelection.select(rows,snapshot,emptyList(),Random(seed))
            assertTrue(selected.size in 1..3)
            assertTrue(selected.any{it.category=="temporal"})
            assertTrue(selected.none{it.category in setOf("weather","prayer","device","memory","continuity")})
            assertTrue(selected.count{it.question}<=1)
            assertEquals(selected.size,selected.map{it.category}.distinct().size)
            assertTrue(selected.all{!AmbientSelection.render(it,snapshot).contains("{")})
            assertTrue(selected.filter{it.category=="temporal"}.all{it.gate=="noon"})
        }
    }
    @Test fun contextEligibilityRequiresActualEvidenceAndMemoryConsent() {
        val rows=catalog()
        val available=snapshot.copy(weather="27°C",prayer="Asar",battery=12,memoryAllowed=true,hasHistory=true)
        for(category in listOf("weather","prayer","device","memory","continuity")){
            val row=rows.first{it.category==category}
            assertFalse(AmbientSelection.eligible(row,snapshot))
            assertTrue(AmbientSelection.eligible(row,available))
            assertFalse(AmbientSelection.render(row,available).contains("{"))
        }
        assertFalse(AmbientSelection.eligible(rows.first{it.category=="memory"},available.copy(memoryAllowed=false)))
    }
    @Test fun recentSentencesAreNotImmediatelyRepeated() {
        val rows=catalog()
        val first=AmbientSelection.select(rows,snapshot,emptyList(),Random(1))
        val second=AmbientSelection.select(rows,snapshot,first.map{it.id},Random(1))
        assertTrue(first.map{it.id}.intersect(second.map{it.id}.toSet()).isEmpty())
        assertTrue(first.map{it.topic}.intersect(second.map{it.topic}.toSet()).isEmpty())
    }
    @Test fun adaptiveLanguageAndMemoryPolicyAreLocal() {
        assertEquals("en",AmbientProfile.language(listOf("Could you explain this to me please?")))
        assertEquals("ms",AmbientProfile.language(listOf("Aku nak kau terangkan perkara ni.")))
        assertEquals("ms",AmbientProfile.language(listOf("OK")))
        val user=my.aksara.nativeapp.core.storage.Message("u","user","Aku suka sains dan puisi.")
        val active=ChatState(messages=listOf(user),memoryEnabled=true)
        assertTrue(AmbientProfile.derive(active).preferredCategories.containsAll(setOf("science","creative")))
        assertTrue(AmbientProfile.derive(active.copy(memoryEnabled=false)).preferredCategories.isEmpty())
        val en=snapshot.copy(profile=AmbientProfile("en"))
        assertEquals("Tuesday",en.dayLabel)
        assertEquals("1:00 PM",en.timeLabel)
    }

    @Test fun responseBridgeContainsOnlyRevealedCurrentOpening() {
        val opening=AmbientOpening(1,"assistant-1",0,listOf(AmbientBubble("a","Dah makan?"),AmbientBubble("b","Belum dipaparkan")),revealed=1)
        assertEquals("Dah makan?",opening.replyContext("assistant-1","Belum"))
        assertEquals("",opening.replyContext("other","Belum"))
        assertEquals("Dah makan?",opening.replyContext("assistant-1","nasi lemak"))
        assertEquals("",opening.replyContext("assistant-1","Bagaimana nak bina aplikasi Android?"))
        assertEquals("",opening.replyContext("assistant-1","/umum berita"))
        assertEquals("",opening.replyContext("assistant-1","kata laluan rahsia"))
        assertEquals("",opening.copy(consumed=true).replyContext("assistant-1","Belum"))
        assertEquals("",opening.copy(revealed=0).replyContext("assistant-1","Belum"))
    }
    @Test fun internalNavigationFreezesVisibleOpeningAndKeepsReplyContext() {
        val opening=AmbientOpening(7,"assistant-1",10,listOf(AmbientBubble("a","Dah makan?"),AmbientBubble("b","Belum dipaparkan")),revealed=1)
        val frozen=opening.freezeRevealed()
        assertEquals(7L,frozen.epoch)
        assertEquals(opening.anchor,frozen.anchor)
        assertEquals(opening.at,frozen.at)
        assertEquals(opening.visible,frozen.visible)
        assertFalse(frozen.typing)
        assertFalse(frozen.consumed)
        assertEquals("Dah makan?",frozen.replyContext("assistant-1","Belum"))
        assertEquals(frozen,frozen.freezeRevealed())
        assertEquals(opening.copy(revealed=0),opening.copy(revealed=0).freezeRevealed())
    }
    @Test fun requestOnlyHistoryPreservesOriginalAndBudget() {
        val original=listOf(my.aksara.nativeapp.core.storage.Message("a","assistant","Jawapan asal"))
        val result=WebBrainBridge.ambientHistory(original,"Dah makan?",1000,24)
        assertEquals(1,result.size)
        assertTrue(result.single().text.endsWith("Dah makan?"))
        assertEquals("Jawapan asal",original.single().text)
        assertEquals(original,WebBrainBridge.ambientHistory(original,"Dah makan?",10,24))
        val fresh=WebBrainBridge.ambientHistory(emptyList(),"Dah makan?",1000,24)
        assertEquals("assistant",fresh.single().role)
        assertEquals("ambient-request-only",fresh.single().id)
        assertEquals(emptyList<my.aksara.nativeapp.core.storage.Message>(),WebBrainBridge.ambientHistory(emptyList(),"",1000,24))
    }
    @Test fun islandSelectsOneCompactNonConversationalSentence(){
        val rows=catalog()
        val first=requireNotNull(AmbientSelection.islandSentence(rows,snapshot,emptyList(),Random(5)))
        val second=requireNotNull(AmbientSelection.islandSentence(rows,snapshot,listOf(first.id),Random(5)))
        assertNotEquals(first.id,second.id)
        for(row in listOf(first,second)){
            assertFalse(row.question)
            assertTrue(AmbientSelection.render(row,snapshot).length<=90)
            assertFalse(row.category in setOf("prayer","weather","device","memory","continuity","session"))
        }
    }
}
