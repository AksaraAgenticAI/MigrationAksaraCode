package my.aksara.nativeapp.core.storage

import org.json.JSONArray
import org.json.JSONObject

/** Local-only pins and names for saved conversations, keyed by session start id. The archive format is untouched. */
data class SessionMarks(val pinned:List<String> = emptyList(),val titles:Map<String,String> = emptyMap()) {
    /** The latest pin comes first. */
    fun withPinned(id:String,on:Boolean):SessionMarks=
        copy(pinned=(if(on)listOf(id) else emptyList())+pinned.filterNot{it==id})
    /** A blank name returns the conversation to its derived title. */
    fun withTitle(id:String,title:String):SessionMarks {
        val clean=cleanTitle(title)
        return copy(titles=if(clean.isEmpty())titles-id else titles+(id to clean))
    }
    /** A session's id is its first message, so deleting that message moves the marks; a missing session loses them. */
    fun remapped(target:(String)->String?):SessionMarks=SessionMarks(
        pinned.mapNotNull(target).distinct(),
        titles.entries.mapNotNull{(id,title)->target(id)?.let{it to title}}.toMap()
    )
    fun encode():String=JSONObject().put("schema",1).put("pinned",JSONArray(pinned))
        .put("titles",JSONObject().apply{titles.forEach{(id,title)->put(id,title)}}).toString()
    companion object {
        const val TITLE_MAX=80
        private val whitespace=Regex("\\s+")
        fun cleanTitle(value:String):String=value.replace(whitespace," ").trim().take(TITLE_MAX).trim()
        fun decode(value:String):SessionMarks {
            val json=JSONObject(value)
            require(json.getInt("schema")==1){"Session marks format is not recognised."}
            val pins=json.getJSONArray("pinned")
            val names=json.getJSONObject("titles")
            return SessionMarks(
                (0 until pins.length()).map{pins.getString(it)}.filter{it.isNotBlank()}.distinct(),
                names.keys().asSequence().associateWith{cleanTitle(names.getString(it))}.filterValues{it.isNotEmpty()}
            )
        }
    }
}
