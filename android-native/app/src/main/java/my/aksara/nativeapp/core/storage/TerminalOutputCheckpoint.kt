package my.aksara.nativeapp.core.storage

import org.json.JSONObject

/** An explicitly saved read-only transcript, not a shell session or replay script. */
internal data class TerminalOutputCheckpoint(val slot:String,val text:String,val savedAt:Long,val truncated:Boolean) {
    fun encode():String=JSONObject().put("schema",1).put("slot",slot).put("text",text).put("at",savedAt).put("truncated",truncated).toString()
    companion object {
        const val MAX_CHARS=65536
        val slots=setOf("MAIN","OPENCODE","HERMES")
        fun capture(slot:String,text:String,now:Long=System.currentTimeMillis()):TerminalOutputCheckpoint {
            require(slot in slots)
            return TerminalOutputCheckpoint(slot,text.takeLast(MAX_CHARS),now,text.length>MAX_CHARS)
        }
        fun decode(raw:String):TerminalOutputCheckpoint {
            require(raw.length<=MAX_CHARS*6+1024)
            val j=JSONObject(raw)
            require(j.getInt("schema")==1)
            val slot=j.getString("slot");val text=j.getString("text")
            require(slot in slots && text.length<=MAX_CHARS)
            return TerminalOutputCheckpoint(slot,text,j.getLong("at"),j.getBoolean("truncated"))
        }
    }
}
