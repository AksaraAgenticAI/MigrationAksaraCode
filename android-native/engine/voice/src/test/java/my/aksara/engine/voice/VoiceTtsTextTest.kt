package my.aksara.engine.voice

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceTtsTextTest {
    @Test fun emojiAreSeenAndNeverSaid() {
        assertEquals("Okay, cuba ni \u2014 test satu, dua, tiga!\nNampak tak?",VoiceTtsText.live("Okay, cuba ni \u2014 test satu, dua, tiga! \uD83E\uDD8A\uD83C\uDF19\u2728\n\nNampak tak? \uD83D\uDE04"))
        assertEquals("Keluarga pergi. Pukul 1",VoiceTtsText.live("Keluarga \uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67 pergi. \u23F0 Pukul 1\uFE0F\u20E3"))
        assertEquals("",VoiceTtsText.live(" \uD83D\uDE02\uD83D\uDE02 \u2764\uFE0F "))
    }
    @Test fun marksAreNotSpelledOutAndWordsStay() {
        assertEquals("Senarai\nKopi panas\nRoti bakar",VoiceTtsText.live("## Senarai\n- **Kopi** *panas*\n* `Roti` bakar\n---"))
        assertEquals("2*3 dan 2 * 3, -5 darjah, 30% \u00A9 Aksara",VoiceTtsText.live("2*3 dan 2 * 3, -5 darjah, 30% \u00A9 Aksara"))
        assertEquals("\u4F60\u597D\uFF0C\u4E16\u754C\u3002",VoiceTtsText.live("\u4F60\u597D\uFF0C\u4E16\u754C\u3002\uD83D\uDE0A"))
    }
}
