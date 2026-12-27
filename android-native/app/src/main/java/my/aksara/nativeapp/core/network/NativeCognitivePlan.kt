package my.aksara.nativeapp.core.network

/**
 * Structural request planning only. What a turn needs (search, a URL read, a tool, a format, how much
 * reasoning) is decided by the selected provider (its native web tool, or the gateway's structured intent route), not by
 * phrase lists. The only input read here is the owner's thinking mode. Autonomous stays
 * Autonomous on the way to the provider: the model weighs how hard a question is, and its length says nothing about that.
 */
internal object NativeCognitivePlan {
    fun budgetFor(effort:String)=when(effort){"high"->4400;"medium"->2500;else->1600}
    fun effortFor(thoughtMode:String)=when(thoughtMode){"gelap"->"high";"cahaya"->"low";else->"medium"}
    fun reasoningFor(effort:String,thoughtMode:String)=if(thoughtMode=="gelap"&&effort!="low")"analysis" else "direct"

    /** The mode the owner chose under Thinking Mode. */
    fun savedMode(context:android.content.Context)=context.getSharedPreferences("aksara_native_thinking",android.content.Context.MODE_PRIVATE)
        .getString("mode",null)?.takeIf{it in modes}?:"adaptive"

    private val modes=setOf("cahaya","adaptive","gelap")
    /** A mode this app does not know asks for the least. */
    fun known(mode:String)=if(mode in modes)mode else "cahaya"
}
