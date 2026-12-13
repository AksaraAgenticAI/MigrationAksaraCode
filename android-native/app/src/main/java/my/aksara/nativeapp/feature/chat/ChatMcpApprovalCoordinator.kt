package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull

/** The UI and a worker can finish or cancel an approval concurrently. */
internal class ChatMcpApprovalCoordinator(private val timeoutMs: Long = 120_000L) {
    private val mcpApprovalState = MutableStateFlow<McpChatTools.Approval?>(null)
    val approval = mcpApprovalState.asStateFlow()
    private var pending: CompletableDeferred<Boolean>? = null

    @Synchronized fun resolve(id:String,approved:Boolean):Boolean {
        if(mcpApprovalState.value?.id!=id)return false
        val decision=pending?:return false
        mcpApprovalState.value=null
        return decision.complete(approved)
    }

    suspend fun await(approval: McpChatTools.Approval): Boolean {
        val decision = CompletableDeferred<Boolean>()
        synchronized(this){
            if(pending!=null)return false
            pending=decision
            mcpApprovalState.value=approval
        }
        return try { withTimeoutOrNull(timeoutMs) { decision.await() } ?: false }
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
