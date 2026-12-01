package my.aksara.nativeapp.core.storage

import org.json.JSONObject

/** Encrypted presentation checkpoint, never an executable request. */
data class WorkspaceCheckpoint(val sessionId:String,val lastMessageId:String,val draft:String,
    val index:Int,val offset:Int,val follow:Boolean,val capturedAt:Long) {
    fun matches(messages:List<Message>,archive:List<Message>):Boolean {
        if(sessionId.isBlank())return messages.isEmpty()&&archive.none{it.at>capturedAt}
        return messages.firstOrNull()?.id==sessionId&&messages.lastOrNull()?.id==lastMessageId
    }
    fun encode():String=JSONObject().put("schema",1).put("session",sessionId).put("last",lastMessageId)
        .put("draft",draft).put("index",index).put("offset",offset).put("follow",follow).put("at",capturedAt).toString()
    companion object {
        fun capture(messages:List<Message>,draft:String,index:Int,offset:Int,follow:Boolean)=WorkspaceCheckpoint(
            messages.firstOrNull()?.id.orEmpty(),messages.lastOrNull()?.id.orEmpty(),draft.take(20000),
            index.coerceAtLeast(0),offset.coerceAtLeast(0),follow,System.currentTimeMillis())
        fun decode(raw:String):WorkspaceCheckpoint {
            require(raw.length<=150000)
            val j=JSONObject(raw)
            require(j.getInt("schema")==1)
            val draft=j.getString("draft");require(draft.length<=20000)
            return WorkspaceCheckpoint(j.getString("session").take(200),j.getString("last").take(200),draft,
                j.getInt("index").coerceAtLeast(0),j.getInt("offset").coerceIn(0,1000000),j.getBoolean("follow"),j.getLong("at"))
        }
    }
}
