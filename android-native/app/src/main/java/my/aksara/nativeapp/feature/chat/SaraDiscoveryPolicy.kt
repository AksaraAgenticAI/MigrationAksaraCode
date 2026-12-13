package my.aksara.nativeapp.feature.chat

/** Voluntary local discovery: text is not itself permission to store or send. */
internal object SaraDiscoveryPolicy {
    private val refusal=Regex("^(?:no|no thanks|skip|stop|not now|prefer not to say|tidak|tak|tak nak|tak mahu|tak perlu|jangan|langkau|berhenti|bukan sekarang)[.! ]*$",RegexOption.IGNORE_CASE)
    fun canContinue(detail:String):Boolean=detail.trim().let{it.length in 2..280&&!refusal.matches(it)}
    fun nextStage(stage:String,detail:String):String?=if(!canContinue(detail))null else when(stage){
        "invitation"->"followup_1"
        "followup_1"->"followup_2"
        else->null
    }
    fun canOfferSave(detail:String):Boolean=canContinue(detail)&&detail.trim().length>=8&&
        !NativeSemanticRetrieval.isPrivate(detail)&&NativeMemoryIntegrity.eligibleNote(detail)&&
        !detail.any{it in charArrayOf('\n','\r','[',']','?','"')}&&!detail.contains("=>")
}
