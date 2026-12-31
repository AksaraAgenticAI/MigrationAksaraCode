package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.Message

/** Accept only the answer adjacent to the exact admitted user turn.
 * A new request always creates a fresh classroom UUID. No latest-answer fallback. */
internal fun matchingClassroomReply(messages:List<Message>,prompt:String):String{
    val index=messages.indexOfLast{it.role=="user"&&it.text==prompt}
    if(index<0)return ""
    return messages.getOrNull(index+1)?.takeIf{
        it.role=="assistant"&&!it.incomplete&&it.failureClass==null&&it.text.isNotBlank()&&
            it.researchStatus?.contains("partial",ignoreCase=true)!=true&&
            it.researchStatus?.contains("unavailable",ignoreCase=true)!=true
    }?.text.orEmpty()
}
