package my.aksara.engine.voice

/**
 * Whether a transcript can be what the user said, judged from what was measured. The one list of words is that of the
 * sounds a body makes, which a recogniser spells out as if they had been said.
 * A recogniser writes something for every sound it is given; only text that fits the sound may start a turn.
 */
object TranscriptEvidence {
    enum class Doubt { EMPTY, SOUND_LABEL, OTHER_LANGUAGE, MORE_THAN_SPOKEN, OWN_ANSWER }
    sealed interface Verdict {
        data class Said(val text:String):Verdict
        data class Doubtful(val why:Doubt):Verdict
    }

    /** [answer] is what Aksara was saying while the sound was heard, or nothing. */
    fun judge(transcript:String,evidence:SpeechEvidence,language:String,answer:String=""):Verdict {
        val text=withoutLabels(transcript)
        if(text.none(Char::isLetterOrDigit))
            return Verdict.Doubtful(if(transcript.any(Char::isLetterOrDigit))Doubt.SOUND_LABEL else Doubt.EMPTY)
        if(!evidence.held&&onlyNoise(text,language,answer.isNotBlank()))return Verdict.Doubtful(Doubt.SOUND_LABEL)
        if(!fits(text,language))return Verdict.Doubtful(Doubt.OTHER_LANGUAGE)
        if(effort(text)>evidence.spanMs/1000f*LETTERS_PER_SECOND+SPARE_LETTERS)return Verdict.Doubtful(Doubt.MORE_THAN_SPOKEN)
        if(!evidence.held&&answer.isNotBlank()&&repeats(text,answer))return Verdict.Doubtful(Doubt.OWN_ANSWER)
        return Verdict.Said(text)
    }

    /** Recognisers write sounds as "[fan]", "(music)", "*wind*" or between notes. */
    private fun withoutLabels(text:String):String {
        val kept=StringBuilder()
        var closing:Char?=null
        var from=0
        for(c in text){
            val end=closing
            if(end!=null){
                if(c==end){closing=null;kept.setLength(from);kept.append(' ')} else kept.append(c)
                continue
            }
            val pair=when(c){'['->']';'('->')';'（'->'）';'【'->'】';'<'->'>';'*'->'*';'♪'->'♪';'♫'->'♫';else->null}
            if(pair!=null){closing=pair;from=kept.length;kept.append(c)} else kept.append(c)
        }
        // A mark that is never closed is an ordinary character, such as a multiplication sign.
        return kept.toString().replace(WHITE," ").trim()
    }

    /** "cough cough" is a cough. In English one such word alone can be an answer, as long as nobody is spoken over. */
    private fun onlyNoise(text:String,language:String,overAnswer:Boolean):Boolean {
        val said=words(text)
        return said.all{it in NOISES}&&(overAnswer||language!="en"||said.size>1||said[0] !in NAMES)
    }

    /** The chosen language can be mixed with names and words of another, but its own script carries the sentence. */
    private fun fits(text:String,language:String):Boolean {
        // "你不能cost": two scripts inside one word is a recogniser that lost its way, not a borrowed word.
        if(language!="zh"&&MIXED_WORD.containsMatchIn(text))return false
        var own=0;var other=0
        text.codePoints().forEach{c->
            if(Character.isLetter(c))when(Character.UnicodeScript.of(c)){
                Character.UnicodeScript.LATIN->own++
                Character.UnicodeScript.COMMON,Character.UnicodeScript.INHERITED->Unit
                Character.UnicodeScript.HAN->if(language=="zh")own+=2 else other+=2
                else->other++
            }
        }
        return other<=own
    }

    /** A Han character takes about as long to say as three and a half Latin letters. */
    private fun effort(text:String):Float {
        var letters=0f
        text.codePoints().forEach{c->
            if(Character.isLetterOrDigit(c))letters+=if(Character.UnicodeScript.of(c)==Character.UnicodeScript.HAN)3.5f else 1f
        }
        return letters
    }

    /** At least three words, and nearly all of them next to each other in the answer. */
    private fun repeats(text:String,answer:String):Boolean {
        val said=words(text)
        if(said.size<3)return false
        val own=words(answer)
        val pairs=own.zipWithNext().toHashSet()
        val shared=said.zipWithNext().count{it in pairs}
        return shared>=(said.size-1)*.75f
    }
    /** Chinese is written without spaces, so each character counts as a word. */
    private fun words(text:String)=text.lowercase().replace(HAN," $0 ").split(NOT_WORD).filter{it.isNotEmpty()}

    private val NAMES=setOf("cough","coughs","coughing","sneeze","sneezes","sneezing","sniff","sniffs","sniffling")
    private val NOISES=NAMES+setOf("ahem","ehem","achoo","hachoo","uhuk","hm","hmm","hmmm","mm","mmm","um","umm","uh","uhh","er","erm","咳","嗯")
    private val WHITE=Regex("""\s+""")
    private val MIXED_WORD=Regex("""[\p{L}&&[^\p{IsLatin}]]\p{IsLatin}|\p{IsLatin}[\p{L}&&[^\p{IsLatin}]]""")
    private val HAN=Regex("""\p{IsHan}""")
    private val NOT_WORD=Regex("""[^\p{L}\p{N}]+""")
    /** FLEURS Malay speakers reach 15 letters a second; excited speech about 22. */
    private const val LETTERS_PER_SECOND=25f
    private const val SPARE_LETTERS=10f
}
