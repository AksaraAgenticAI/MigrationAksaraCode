package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test

class AksaraAdaptiveLearningTest {
    @Test fun disabledNeverWritesOrRevealsSkills() {
        val existing="[Kemahiran Aksara] Kotlin => gunakan coroutine"
        assertNull(AksaraAdaptiveLearning.command("belajar: Kotlin => baharu",false,existing)?.notes)
        assertFalse(AksaraAdaptiveLearning.command("kemahiran tersimpan",false,existing)!!.reply.contains("coroutine"))
    }
    @Test fun updatesSameTopicAndRetainsPersonalNotes() {
        val first=AksaraAdaptiveLearning.command("belajar: Kotlin => guna coroutine",true,"Bahasa Melayu")!!.notes!!
        val next=AksaraAdaptiveLearning.command("pembetulan kekal: kotlin => gunakan structured concurrency",true,first)!!.notes!!
        assertTrue(next.contains("Bahasa Melayu"))
        assertFalse(next.contains("guna coroutine"))
        assertEquals(1,next.lines().count{it.startsWith("[Kemahiran Aksara]")})
        assertTrue(ContextPolicy.selectMemory(next,"Kotlin").contains("structured concurrency"))
        val deleted=AksaraAdaptiveLearning.command("lupakan kemahiran: Kotlin",true,next)!!.notes
        assertEquals("Bahasa Melayu",deleted)
    }
    @Test fun ordinaryChatAndInvalidInputDoNotWrite() {
        assertNull(AksaraAdaptiveLearning.command("Apakah Kotlin?",true,""))
        assertNull(AksaraAdaptiveLearning.command("belajar: tiada pemisah",true,"")!!.notes)
        assertNull(AksaraAdaptiveLearning.command("belajar: Kotlin => guna coroutine",true,"x".repeat(my.aksara.nativeapp.core.storage.NativeMemoryDefaults.MAX_NOTE_CHARS))!!.notes)
    }
}
