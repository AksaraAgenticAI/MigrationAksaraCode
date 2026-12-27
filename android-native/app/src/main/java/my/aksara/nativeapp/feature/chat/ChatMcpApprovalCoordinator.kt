package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/** The UI and a worker can finish or cancel an approval concurrently. */
internal class ChatMcpApprovalCoordinator(private val timeoutMs: Long = 120_000L) {
    private val mcpApprovalState = MutableStateFlow<McpChatTools.Approval?>(null)
    val approval = mcpApprovalState.asStateFlow()
    private var pending: CompletableDeferred<Boolean>? = null

    @Synchronized private fun claim(approval:McpChatTools.Approval,decision:CompletableDeferred<Boolean>):Boolean {
        if(pending!=null)return false
        pending=decision
        mcpApprovalState.value=approval
        return true
    }

    @Synchronized fun resolve(id:String,approved:Boolean):Boolean {
        if(mcpApprovalState.value?.id!=id)return false
        val decision=pending?:return false
        mcpApprovalState.value=null
        return decision.complete(approved)
    }

    /**
     * A connector's offer expires. A local agent's question does not: its task is paused on it and ends with its own
     * chat turn, so silence is never passed on as the owner's refusal, and it waits for a card already on the screen.
     */
    suspend fun await(approval: McpChatTools.Approval): Boolean {
        val decision = CompletableDeferred<Boolean>()
        while(!claim(approval,decision)){
            if(!approval.engineering)return false
            // The previous question is still being cleared for a moment after its card is gone.
            mcpApprovalState.first{it==null};delay(50)
        }
        return try { if(approval.engineering)decision.await() else withTimeoutOrNull(timeoutMs) { decision.await() } ?: false }
        finally {
            synchronized(this){
                if(pending===decision){
                    pending=null
                    mcpApprovalState.value=null
                }
            }
        }
    }
}
