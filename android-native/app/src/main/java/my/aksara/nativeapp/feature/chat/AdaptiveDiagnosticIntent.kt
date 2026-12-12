package my.aksara.nativeapp.feature.chat

import java.util.Locale

/** Ordered imperative only. Short keywords stay exact to avoid broad accidental matches. */
internal object AdaptiveDiagnosticIntent {
    fun matches(text:String):Boolean {
        if(text.length>100||text.any{it.isISOControl()}||text.contains('?'))return false
        val words=text.trim().trimEnd('.','!').lowercase(Locale.ROOT)
            .split(Regex("\\s+")).let{if(it.firstOrNull()=="tolong")it.drop(1)else it}
        return words.size==4&&words[0]=="uji"&&near(words[1],"adaptive")&&
            words[2]=="ai"&&near(words[3],"aksara")
    }

    private fun near(actual:String,expected:String):Boolean {
        if(actual==expected)return true
        if(actual.any{it !in 'a'..'z'}||kotlin.math.abs(actual.length-expected.length)>1)return false
        if(actual.length==expected.length){
            val differences=actual.indices.filter{actual[it]!=expected[it]}
            return differences.size==1 || differences.size==2&&differences[1]==differences[0]+1&&
                actual[differences[0]]==expected[differences[1]]&&actual[differences[1]]==expected[differences[0]]
        }
        val longer=if(actual.length>expected.length)actual else expected
        val shorter=if(actual.length>expected.length)expected else actual
        return longer.indices.any{longer.removeRange(it,it+1)==shorter}
    }
}
