package my.aksara.nativeapp.feature.chat

import androidx.compose.runtime.Composable
import my.aksara.nativeapp.core.design.uiLabel

/** No raw prompt or credential data in ephemeral presentation state. */
internal enum class WorkspaceNoticeKind { SESSION_RESTORED, RESPONSE_RECOVERED, RESPONSE_STOPPED, RESPONSE_INTERRUPTED, MESSAGE_REMOVED, UNDO_UNAVAILABLE, ARCHIVE_EXPORTED, ARCHIVE_IMPORTED, AUDIO_UNAVAILABLE, ATTACHMENTS_PENDING, DRAFT_SAVE_FAILED, SESSION_BUSY, SESSION_DELETED, SESSION_DELETE_FAILED, SESSION_MARK_FAILED, MCP_AUTH_REQUIRED, MCP_CONNECTION_FAILED, MCP_CONNECTED, DIAGNOSTIC_EXPIRED, BROWSER_UNAVAILABLE, REFRESH_FAILED }
internal data class WorkspaceNotice(val kind:WorkspaceNoticeKind,val expiresAt:Long){
    fun remaining(now:Long):Long=(expiresAt-now).coerceAtLeast(0L)
}
@Composable internal fun workspaceNoticeLabel(kind:WorkspaceNoticeKind):String=when(kind){
    WorkspaceNoticeKind.SESSION_RESTORED->uiLabel("Session restored","Sesi dipulihkan")
    WorkspaceNoticeKind.RESPONSE_RECOVERED->uiLabel("Interrupted response recovered","Respons terganggu dipulihkan")
    WorkspaceNoticeKind.RESPONSE_STOPPED->uiLabel("Response stopped","Respons dihentikan")
    WorkspaceNoticeKind.RESPONSE_INTERRUPTED->uiLabel("Response interrupted","Respons terganggu")
    WorkspaceNoticeKind.MESSAGE_REMOVED->uiLabel("Message removed locally","Mesej dipadam setempat")
    WorkspaceNoticeKind.UNDO_UNAVAILABLE->uiLabel("Undo unavailable","Buat asal tidak tersedia")
    WorkspaceNoticeKind.ARCHIVE_EXPORTED->uiLabel("Archive exported","Arkib dieksport")
    WorkspaceNoticeKind.ARCHIVE_IMPORTED->uiLabel("Sessions imported","Sesi diimport")
    WorkspaceNoticeKind.AUDIO_UNAVAILABLE->uiLabel("Audio unavailable","Audio tidak tersedia")
    WorkspaceNoticeKind.ATTACHMENTS_PENDING->uiLabel("Finish or remove pending attachments","Selesaikan atau buang lampiran tertunda")
    WorkspaceNoticeKind.DRAFT_SAVE_FAILED->uiLabel("Draft not saved; session kept","Draf tidak disimpan; sesi dikekalkan")
    WorkspaceNoticeKind.SESSION_MARK_FAILED->uiLabel("Change not saved","Perubahan tidak disimpan")
    WorkspaceNoticeKind.SESSION_BUSY->uiLabel("Session is busy","Sesi sedang sibuk")
    WorkspaceNoticeKind.SESSION_DELETED->uiLabel("Session deleted","Sesi dipadam")
    WorkspaceNoticeKind.SESSION_DELETE_FAILED->uiLabel("Deletion failed; archive kept","Pemadaman gagal; arkib dikekalkan")
    WorkspaceNoticeKind.MCP_AUTH_REQUIRED->uiLabel("MCP authorization required","Kebenaran MCP diperlukan")
    WorkspaceNoticeKind.MCP_CONNECTION_FAILED->uiLabel("MCP connection failed","Sambungan MCP gagal")
    WorkspaceNoticeKind.MCP_CONNECTED->uiLabel("MCP connected","MCP disambungkan")
    WorkspaceNoticeKind.DIAGNOSTIC_EXPIRED->uiLabel("Diagnostic expired","Diagnostik tamat tempoh")
    WorkspaceNoticeKind.REFRESH_FAILED->uiLabel("Refresh failed","Gagal memuat semula")
    WorkspaceNoticeKind.BROWSER_UNAVAILABLE->uiLabel("Browser unavailable","Pelayar tidak tersedia")
}

internal fun undoDraftNeedsConfirmation(draft:String,editing:Boolean,recalled:String):Boolean = editing || (draft.isNotBlank()&&draft!=recalled)

/** The offer expires independently of rendering. The VM must separately match its active request ID. */
internal data class SentTurnUndo(val requestId:String,val userId:String,val assistantId:String,val expiresAt:Long){
    fun remaining(now:Long):Long=(expiresAt-now).coerceAtLeast(0L)
    fun available(state:ChatState,now:Long):Boolean {
        if(remaining(now)==0L||!state.busy||state.executionTools.isNotEmpty()||
            state.responsePhase !in setOf("saving","context","recall","connecting","semantic_intent"))return false
        val tail=state.messages.takeLast(2)
        return tail.size==2&&tail[0].id==userId&&tail[0].role=="user"&&tail[1].id==assistantId&&
            tail[1].role=="assistant"&&tail[1].incomplete&&tail[1].text.isBlank()
    }
}
