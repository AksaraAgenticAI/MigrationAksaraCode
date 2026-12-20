package my.aksara.nativeapp.core.network

import org.json.JSONArray

/**
 * Structural request planning only. What a turn needs (search, a URL read, a tool, a format, how much
 * reasoning) is decided by the selected provider through the gateway's structured intent route, not by
 * phrase lists. The only inputs read here are protocol facts: an explicit command prefix, a message that
 * is nothing but a URL, the owner's thinking mode and the size of the message.
 */
internal object NativeCognitivePlan {
    private val publicSearch=Regex("""^cari sumber awam:\s*(.+)$""",RegexOption.IGNORE_CASE)
    private val soleUrl=Regex("""^https://[^\s<>]+$""",RegexOption.IGNORE_CASE)
    private val urlPattern=Regex("https?://",RegexOption.IGNORE_CASE)

    /** A message that is only a public URL is an explicit request to read that page. */
    fun requestsUrlRead(question:String):Boolean=soleUrl.matches(question.trim())

    /** The explicit public-query envelope (`cari sumber awam: ...`) is a command prefix, not intent detection. */
    fun explicitPublicQuery(question:String):String? =
        publicSearch.matchEntire(question.trim())?.groupValues?.get(1)?.trim()
            ?.takeIf{it.length in 4..180&&!NativeSensitiveInput.detected(it)&&!urlPattern.containsMatchIn(it)}

    data class Strategy(val continuity:Boolean,val correction:Boolean,val budget:Int,val publicQuery:String?,val reasoning:String)
    fun budgetFor(effort:String)=when(effort){"high"->4400;"medium"->2500;else->1600}
    fun effortFor(thoughtMode:String)=when(thoughtMode){"gelap"->"high";"cahaya"->"low";else->"medium"}
    fun plan(question:String,effort:String,mode:String="cahaya")=
        Strategy(false,false,budgetFor(effort),explicitPublicQuery(question),if(mode=="gelap"&&effort!="low")"analysis" else "direct")

    /** "adaptive" thinking: the provider receives the owner's mode; only message size is used locally. */
    fun resolveMode(mode:String,question:String,history:JSONArray?):String {
        if(mode!="adaptive")return if(mode=="gelap")"gelap" else "cahaya"
        return if(question.trim().length>220||(history?.length()?:0)>=40)"gelap" else "cahaya"
    }
}
