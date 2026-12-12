package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test

class SharedCalculatorIntentTest {
    @Test fun explicitCalculatorCommandsUseBoundedExpression(){
        val expected="(847 * 293) + 1957"
        assertEquals(expected,SharedCalculatorIntent.expression("Gunakan calculator untuk mengira (847 × 293) + 1957. Nyatakan hasil pengiraan."))
        assertEquals(expected,SharedCalculatorIntent.expression("Jalankan tool calculator sebenar yang tersedia dalam Aksara untuk mengira (847 × 293) + 1957. Jangan lakukan pengiraan secara manual."))
        assertEquals(expected,SharedCalculatorIntent.expression("Jalankan tool calculator sebenar yang tersedia dalam Aksara atau tools kau untuk mengira (847 × 293) + 1957. Jangan lakukan pengiraan secara manual."))
        assertEquals("2+3",SharedCalculatorIntent.expression("kira 2+3"))
    }
    @Test fun nativeFunctionRequestsRemainDistinctAndBounded(){
        assertEquals("37*24",SharedCalculatorIntent.functionExpression("guna function calling: kira 37×24"))
        assertNull(SharedCalculatorIntent.functionExpression("kira 37*24"))
        assertNull(SharedCalculatorIntent.functionExpression("guna function calling: kira 37*24 dan hantar sejarah"))
        assertEquals("2+3",SharedCalculatorIntent.expression("berapa 2+3"))
    }
    @Test fun noInterceptionOfDiscussionOrNativeFunctionTest(){
        listOf("jangan gunakan calculator untuk mengira 2+3","apa itu calculator","guna function calling: kira 37*24","gunakan calculator untuk mengira 2+3 dan hantar sejarah", "\"kira 2+3\"", "kira process.env").forEach{
            assertNull(it,SharedCalculatorIntent.expression(it))
        }
    }
}
