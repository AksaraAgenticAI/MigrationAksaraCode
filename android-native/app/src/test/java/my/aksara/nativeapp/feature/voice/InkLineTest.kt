package my.aksara.nativeapp.feature.voice

import org.junit.Assert.*
import org.junit.Test

class InkLineTest {
    private fun InkLine.hear(seconds:Double,level:Float){repeat((seconds*60).toInt()){write(1/60.0,level)}}
    @Test fun silenceIsAStraightLineAndAVoiceIsNot() {
        val line=InkLine();line.hear(3.0,0f);assertTrue(line.still);assertEquals(0f,line.loudness(5f),0f)
        line.hear(.5,.8f);assertFalse(line.still);assertTrue(line.loudness(1f)>.5f);assertEquals(0f,line.loudness(40f),.01f)
        line.hear(4.0,0f);assertTrue(line.still)
    }
    @Test fun whatWasSaidTravelsAwayWithoutAJump() {
        val line=InkLine();var before=FloatArray(0);var most=0f
        repeat(600){n->
            line.write(1/60.0,if(n/30%3==0).9f else .1f)
            val now=FloatArray(44){line.loudness(it.toFloat())*line.wave(it.toFloat())}
            if(before.isNotEmpty()&&n>200)for(i in now.indices)most=maxOf(most,kotlin.math.abs(now[i]-before[i]))
            before=now
        }
        assertTrue("$most",most<.45f)
    }
    @Test fun aCaptionStartsAtAWord() {
        assertEquals("satu dua",voiceCaption(" satu dua ",20));assertEquals("tiga empat",voiceCaption("satu dua tiga empat",12))
        assertEquals("2. Voice context Ia kekal 3 * 4",voiceCaption("**2. Voice context**\n\nIa *kekal* 3 * 4",130))
        assertEquals("context** tamat. Seterusnya".replace("**",""),voiceCaption("context** tamat. **Seterusnya",130))
    }
}
