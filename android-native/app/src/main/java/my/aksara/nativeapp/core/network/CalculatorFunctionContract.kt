package my.aksara.nativeapp.core.network

import org.json.JSONArray
import org.json.JSONObject

/** The shared calculator performs arithmetic in Gateway. A model call is evidence of
 * tool selection only, not proof that arithmetic ran. Never execute model-supplied code. */
internal object CalculatorFunctionContract {
    const val NAME="aksara_calculate"
    private val expressionPattern=Regex("[0-9.+*/()% \\t-]{1,100}")
    fun valid(expression:String)=expressionPattern.matches(expression)&&expression.any(Char::isDigit)
    fun schema()=JSONObject().put("type","object")
        .put("properties",JSONObject().put("expression",JSONObject().put("type","string")))
        .put("required",JSONArray().put("expression")).put("additionalProperties",false)
    fun matches(args:JSONObject?,expected:String):Boolean {
        if(!valid(expected)||args==null||args.keys().asSequence().toSet()!=setOf("expression"))return false
        val expression=args.opt("expression") as? String ?:return false
        return valid(expression)&&expression.filterNot(Char::isWhitespace)==expected.filterNot(Char::isWhitespace)
    }
    data class Observation(val provider:String,val model:String,val matched:Boolean,val usage:ProviderUsage?)
}
