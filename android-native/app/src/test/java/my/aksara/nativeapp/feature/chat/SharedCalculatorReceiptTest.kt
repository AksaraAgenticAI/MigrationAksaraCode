package my.aksara.nativeapp.feature.chat

import org.json.JSONObject
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class SharedCalculatorReceiptTest {
    private val expression="(847 * 293) + 1957"
    private fun response()=JSONObject().put("nativeProtocol",1).put("provider","aksara_local")
        .put("model","native-calculator").put("reply","250128")
        .put("calculation",JSONObject().put("expression",expression).put("value",250128))
        .put("toolsUsed",JSONArray().put("native_calculator"))
    @Test fun receiptRequiresMatchingExpressionAndTool(){
        assertEquals("250128",SharedCalculatorReceipt.verified(response(),expression))
        assertNull(SharedCalculatorReceipt.verified(response(),"2+3"))
        assertNull(SharedCalculatorReceipt.verified(response().put("provider","gemini"),expression))
        assertNull(SharedCalculatorReceipt.verified(response().put("reply","250129"),expression))
        assertNull(SharedCalculatorReceipt.verified(response().put("toolsUsed",JSONArray()),expression))
        assertNull(SharedCalculatorReceipt.verified(response().put("nativeProtocol",0),expression))
        assertNull(SharedCalculatorReceipt.verified(null,expression))
    }
    @Test fun onlySyntheticOrExplicitExpressionIsSerialized(){
        val payload=SharedCalculatorReceipt.request(expression)
        assertEquals(setOf("question","calculatorOnly","contextFallback"),payload.keys().asSequence().toSet())
        assertFalse(payload.optBoolean("contextFallback"))
    }
}
