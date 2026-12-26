package my.aksara.nativeapp.feature.chat

import kotlin.random.Random
import my.aksara.nativeapp.core.storage.VectorMath
import my.aksara.nativeapp.core.storage.hex
import org.junit.Assert.assertEquals
import org.junit.Test

class TextWordsTest {
    @Test fun wordsAreTheLongestRunsOfLettersAndDigits() {
        val pattern=Regex("[\\p{L}\\p{N}]+")
        val pieces=listOf("kucing","C++","x²","café","cafe\u0301","🙂","名前","𝒳y","٣٤","Ⅳ","½","a_b","-","\n"," ","İ","ß","\uD83D","12","ⓐ","ـ")
        repeat(5_000){seed->
            val random=Random(seed)
            val text=List(random.nextInt(0,9)){pieces.random(random)}.joinToString("")
            val found=ArrayList<Pair<String,Int>>()
            TextWords.each(text){word,letters->found+=word to letters}
            assertEquals(text,pattern.findAll(text).map{it.value to it.value.codePointCount(0,it.value.length)}.toList(),found)
        }
    }

    @Test fun digestsKeepTheirStoredForm() {
        assertEquals("00017f80ff0a",byteArrayOf(0,1,127,-128,-1,10).hex())
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",VectorMath.sourceHash("abc"))
    }
}
