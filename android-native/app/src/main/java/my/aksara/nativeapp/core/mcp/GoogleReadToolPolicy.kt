package my.aksara.nativeapp.core.mcp

/**
 * Reviewed subset of the official Workspace access table, 2026-12-12:
 * https://developers.google.com/workspace/guides/mcp-server-tools
 * Not inferred from a name prefix or server annotation. No writes, permission changes,
 * download URLs, or shared-drive enumeration in the automatic read subset.
 */
internal object GoogleReadToolPolicy {
    private val names=mapOf(
        "connector-gmail" to setOf("get_draft","get_message","get_thread","list_drafts","list_labels","search_threads"),
        "connector-drive" to setOf("get_file_metadata","list_recent_files","read_file_content","search_files"),
        "connector-docs" to setOf("read_doc"),
        "connector-sheets" to setOf("get_spreadsheet","get_values"),
        "connector-slides" to setOf("read_presentation","read_slide_page"),
        "connector-calendar" to setOf("get_event","list_calendars","list_events","search_events","suggest_time"),
        "connector-chat" to setOf("get_notification_settings","list_memberships","list_messages","search_conversations","search_messages"),
        "connector-tasks" to setOf("get_task","list_task_lists","list_tasks"),
        "connector-contacts" to setOf("get_user_profile","search_contacts")
    )
    fun eligible(server:McpIntegrationService.ServerSummary,tool:String,scopes:Set<String>?):Boolean {
        val entry=McpConnectorCatalog.find(server.id)?:return false
        return entry.authorization==McpConnectorCatalog.Authorization.GOOGLE_WORKSPACE_CLIENT&&
            server.authenticated&&server.authorizationRevision.isNotBlank()&&server.name==entry.name&&
            server.endpoint==entry.endpoint&&tool in server.allowedTools&&tool in names[server.id].orEmpty()&&
            scopes!=null&&scopes==GoogleConnectorAuthorization.scopes(server.id,false)
    }
}
