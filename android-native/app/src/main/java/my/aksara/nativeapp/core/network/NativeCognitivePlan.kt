package my.aksara.nativeapp.core.network

import org.json.JSONArray

/**
 * Structural request planning only. What a turn needs (search, a URL read, a tool, a format, how much
 * reasoning) is decided by the selected provider (its native web tool, or the gateway's structured intent route), not by
 * phrase lists. The only inputs read here are the owner's thinking mode and the size of the message.
 */
internal object NativeCognitivePlan {
    fun budgetFor(effort:String)=when(effort){"high"->4400;"medium"->2500;else->1600}
    fun effortFor(thoughtMode:String)=when(thoughtMode){"gelap"->"high";"cahaya"->"low";else->"medium"}
    fun reasoningFor(effort:String,thoughtMode:String)=if(thoughtMode=="gelap"&&effort!="low")"analysis" else "direct"

    /** The mode the owner chose under Thinking Mode. */
    fun savedMode(context:android.content.Context)=context.getSharedPreferences("aksara_native_thinking",android.content.Context.MODE_PRIVATE)
        .getString("mode",null)?.takeIf{it in setOf("cahaya","adaptive","gelap")}?:"adaptive"

    /** "adaptive" thinking: the provider receives the owner's mode; only message size is used locally. */
    fun resolveMode(mode:String,question:String,history:JSONArray?):String {
        if(mode!="adaptive")return if(mode=="gelap")"gelap" else "cahaya"
        return if(question.trim().length>220||(history?.length()?:0)>=40)"gelap" else "cahaya"
    }
}
