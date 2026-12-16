package my.aksara.nativeapp.core.mcp

/** Ordered owner-approved connector identities. Endpoint evidence is not connection evidence.
 * This is metadata for the shared MCP registry, not another credential store or tool engine.
 */
internal object McpConnectorCatalog {
    enum class Authorization { DISCOVERED_PUBLIC_CLIENT, REGISTERED_GITHUB_APP, GOOGLE_WORKSPACE_CLIENT }
    data class Entry(val id:String,val name:String,val endpoint:String,val authorization:Authorization)

    val entries = listOf(
        Entry("connector-github","GitHub","https://api.githubcopilot.com/mcp/",Authorization.REGISTERED_GITHUB_APP),
        Entry("connector-netlify","Netlify","https://mcp.netlify.com/mcp",Authorization.DISCOVERED_PUBLIC_CLIENT),
        Entry("connector-sentry","Sentry","https://mcp.sentry.dev/mcp",Authorization.DISCOVERED_PUBLIC_CLIENT),
        Entry("connector-notion","Notion","https://mcp.notion.com/mcp",Authorization.DISCOVERED_PUBLIC_CLIENT),
        Entry("connector-gmail","Gmail","https://gmailmcp.googleapis.com/mcp/v1",Authorization.GOOGLE_WORKSPACE_CLIENT),
        Entry("connector-drive","Google Drive","https://drivemcp.googleapis.com/mcp/v1",Authorization.GOOGLE_WORKSPACE_CLIENT),
        Entry("connector-calendar","Google Calendar","https://calendarmcp.googleapis.com/mcp/v1",Authorization.GOOGLE_WORKSPACE_CLIENT),
        Entry("connector-docs","Google Docs","https://docsmcp.googleapis.com/mcp/v1",Authorization.GOOGLE_WORKSPACE_CLIENT),
        Entry("connector-sheets","Google Sheets","https://sheetsmcp.googleapis.com/mcp/v1",Authorization.GOOGLE_WORKSPACE_CLIENT),
        Entry("connector-slides","Google Slides","https://slidesmcp.googleapis.com/mcp/v1",Authorization.GOOGLE_WORKSPACE_CLIENT),
        Entry("connector-chat","Google Chat","https://chatmcp.googleapis.com/mcp/v1",Authorization.GOOGLE_WORKSPACE_CLIENT),
        Entry("connector-tasks","Google Tasks","https://tasksmcp.googleapis.com/mcp/v1",Authorization.GOOGLE_WORKSPACE_CLIENT),
        Entry("connector-contacts","Google Contacts","https://people.googleapis.com/mcp/v1",Authorization.GOOGLE_WORKSPACE_CLIENT)
    )
    val googleEntries get() = entries.filter { it.authorization == Authorization.GOOGLE_WORKSPACE_CLIENT }
    // UI offering only. Existing authorized integrations remain manageable via
    // Workspace disconnect; do not revoke grants or break Sara's task projection.
    val offeredGoogleEntries get() = googleEntries.filterNot { it.id in setOf("connector-drive","connector-tasks","connector-chat","connector-contacts") }
    val standaloneEntries get() = entries.filter { it.authorization != Authorization.GOOGLE_WORKSPACE_CLIENT }
    fun isReserved(id:String):Boolean=id.startsWith("connector-")
    fun find(id:String):Entry?=entries.firstOrNull{it.id==id}

    fun requireRegistration(id:String,name:String,endpoint:String,authenticated:Boolean,hasOAuthGrant:Boolean,allowedTools:Set<String>){
        val entry=requireNotNull(find(id)){"Unknown connector identity."}
        require(entry.name==name&&entry.endpoint==endpoint){"Connector endpoint or identity mismatch."}
        require(authenticated&&hasOAuthGrant){"Connector requires authorized OAuth."}
        // Empty allowlist is an authorized, discovery-only registration, not execution permission.
        require(allowedTools.all { it.matches(Regex("[A-Za-z0-9_.-]{1,96}")) })
    }
}
