package my.aksara.nativeapp.feature.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MalaySlangTest {
    /** The same pairs as in memory_retrieval_fixtures.py, which are measured with the real E5 model. */
    @Test fun shortFormsAreWrittenOut() {
        mapOf(
            "dok mana weh aku skang" to "duduk mana aku sekarang",
            "aku keje ape" to "aku kerja apa",
            "air fevret aku ape" to "air kegemaran aku apa",
            "aku x leh mkn ape" to "aku tidak boleh makan apa",
            "Keje aku ape ek?" to "kerja aku apa ?",
            "camne nk gi umah kwn" to "macam mana nak pergi rumah kawan"
        ).forEach{(typed,full)->assertEquals(full,MalaySlang.spelled(typed))}
    }
    @Test fun aQuestionInFullWordsIsNotTouched() {
        for(question in listOf("Siapa nama kucing saya?","What is my cat called?","  dua  ruang  ","3 x 4 berapa","iphone x warna ungu","printer HP","",
            "apa kerja Katrina"))assertSame(question,MalaySlang.spelled(question))
    }
    @Test fun aSavedNoteIsFoundByAQuestionInShortForms() {
        val notes=listOf("pekerjaan => jurutera","hobi => memancing","telefon => Pixel 8").joinToString("\n"){"[Pengetahuan pengguna] $it"}
        assertTrue(ContextPolicy.selectMemory(notes,"aku keje ape").lines().first().contains("jurutera"))
        assertTrue(ContextPolicy.selectMemory(notes,"fon aku model ape").lines().first().contains("Pixel 8"))
    }
}
