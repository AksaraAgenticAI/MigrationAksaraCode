package my.aksara.nativeapp.feature.chat

import org.json.JSONObject

/** Both real chat and synthetic diagnostics verify the same isolated execution receipt.
 * Gateway output is not evidence of model-native function calling. */
internal object SharedCalculatorReceipt {
    fun request(expression:String):JSONObject=JSONObject()
        .put("question","kira "+expression).put("calculatorOnly",true).put("contextFallback",false)

    fun verified(response:JSONObject?,expression:String):String? {
        if(response==null||response.optInt("nativeProtocol")!=1||
            response.optString("provider")!="aksara_local"||response.optString("model")!="native-calculator")return null
        val receipt=response.optJSONObject("calculation")?:return null
        val value=(receipt.opt("value") as? Number)?.toDouble()?.takeIf{it.isFinite()}?:return null
        val tools=response.optJSONArray("toolsUsed")?:return null
        if(receipt.optString("expression")!=expression||tools.length()!=1||tools.optString(0)!="native_calculator")return null
        val reply=response.optString("reply")
        return reply.takeIf{it.toDoubleOrNull()==value}
    }
}
