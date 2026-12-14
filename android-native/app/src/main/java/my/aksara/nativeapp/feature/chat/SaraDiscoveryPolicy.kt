package my.aksara.nativeapp.feature.chat

internal data class SaraDiscoveryAnswer(val topic:String,val stage:String,val prompt:String,val detail:String)

/** Voluntary local discovery: text is not itself permission to store or send. */
internal object SaraDiscoveryPolicy {
    private val refusal=Regex("^(?:no|no thanks|skip|stop|not now|prefer not to say|tidak|tak|tak nak|tak mahu|tak perlu|jangan|langkau|berhenti|bukan sekarang)[.! ]*$",RegexOption.IGNORE_CASE)
    fun canContinue(detail:String):Boolean=detail.trim().let{it.length in 2..280&&!refusal.matches(it)}
    fun nextStage(stage:String,detail:String):String?=if(!canContinue(detail))null else when(stage){
        "invitation"->"followup_1"
        "followup_1"->"followup_2"
        else->null
    }
    fun canOfferSave(detail:String):Boolean=canContinue(detail)&&detail.trim().length>=2&&
        !NativeSemanticRetrieval.isPrivate(detail)&&NativeMemoryIntegrity.eligibleNote(detail)&&
        !detail.any{it in charArrayOf('\n','\r','[',']','?','"')}&&!detail.contains("=>")
    private val topics=setOf("about_me","my_interests","my_dreams","my_favourite_things","my_experiences","my_preferences","important_moments","something_else")
    fun canSave(answers:List<SaraDiscoveryAnswer>):Boolean =
        answers.size in 1..3&&answers.map{it.stage}.distinct().size==answers.size&&answers.map{it.topic}.distinct().size==1&&
        answers.all{it.topic in topics&&it.stage in setOf("invitation","followup_1","followup_2")&&
            it.prompt.length in 2..180&&NativeMemoryIntegrity.eligibleNote(it.prompt)&&
            !NativeSemanticRetrieval.isPrivate(it.prompt)&&!it.prompt.contains("=>")&&canOfferSave(it.detail)}
}
