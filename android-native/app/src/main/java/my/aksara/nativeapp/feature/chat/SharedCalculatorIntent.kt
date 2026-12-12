package my.aksara.nativeapp.feature.chat

/** Recognize an explicit shared calculator request, not a provider-native function test.
 * Only the bounded expression may leave the conversation context. The existing
 * gateway owns arithmetic execution and returns the execution evidence. */
internal object SharedCalculatorIntent {
    private val direct=Regex("""^(?:tolong\s+)?(?:kira|hitung|calculate|berapa)\s*:?\s*([0-9.+*/()% \t-]+)\??$""",RegexOption.IGNORE_CASE)
    private val explicit=Regex("""^(?:tolong\s+)?(?:guna(?:kan)?|jalankan|use|run)\s+(?:the\s+)?(?:tool\s+)?calculator(?:\s+sebenar)?(?:\s+yang\s+tersedia\s+dalam\s+aksara(?:\s+atau\s+tools?\s+kau)?)?\s+(?:untuk\s+)?(?:mengira|kira|calculate)\s*:?\s*([0-9.+*/()% \t-]+?)(?:[.!?]\s*(?:nyatakan hasil pengiraan|jangan lakukan pengiraan secara manual)[.!?]?)?[.!?]?$""",RegexOption.IGNORE_CASE)
    private val functionCall=Regex("""^(?:guna|use)\s+function calling\s*[:,-]?\s*(?:kira|calculate)\s*:?\s*([0-9.+*/()% \t-]+)\??$""",RegexOption.IGNORE_CASE)
    fun functionExpression(question:String):String? {
        if(question.length>300||question.any{it.isISOControl()&&it!='\t'})return null
        val normalized=question.trim().replace('×','*').replace('÷','/').replace('−','-')
        return functionCall.matchEntire(normalized)?.groupValues?.get(1)?.trim()
            ?.takeIf{my.aksara.nativeapp.core.network.CalculatorFunctionContract.valid(it)}
    }
    fun expression(question:String):String? {
        if(question.length>300||question.any{it.isISOControl()&&it!='\t'})return null
        val q=question.trim().replace('×','*').replace('÷','/').replace('−','-')
        val value=(direct.matchEntire(q)?:explicit.matchEntire(q))?.groupValues?.get(1)?.trim()?:return null
        return value.takeIf{it.length in 1..100&&it.any(Char::isDigit)}
    }
}
