package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull

/** Request-scoped MCP approval owner; the existing chat scope controls cancellation. */
internal class ChatMcpApprovalCoordinator(private val timeoutMs: Long = 120_000L) {
    private val mcpApprovalState = MutableStateFlow<McpChatTools.Approval?>(null)
    val approval = mcpApprovalState.asStateFlow()
    private var mcpApprovalDecision: CompletableDeferred<Boolean>? = null
    fun resolve(id: String, approved: Boolean) {
        if (mcpApprovalState.value?.id != id) return
        mcpApprovalDecision?.complete(approved)
        mcpApprovalState.value = null
    }
    suspend fun await(approval: McpChatTools.Approval): Boolean {
        if(mcpApprovalDecision!=null)return false
        val decision = CompletableDeferred<Boolean>()
        mcpApprovalDecision = decision
        mcpApprovalState.value = approval
        return try { withTimeoutOrNull(timeoutMs) { decision.await() } ?: false }
        finally {
            if (mcpApprovalDecision === decision) {
                mcpApprovalDecision = null
                mcpApprovalState.value = null
            }
        }
    }
}
