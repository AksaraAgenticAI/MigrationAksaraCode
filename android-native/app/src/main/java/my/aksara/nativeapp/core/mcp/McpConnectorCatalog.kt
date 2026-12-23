package my.aksara.nativeapp.core.mcp

/** Ordered owner-approved connector identities. Endpoint evidence is not connection evidence.
 * This is metadata for the shared MCP registry, not another credential store or tool engine.
 */
internal object McpConnectorCatalog {
    enum class Authorization { DISCOVERED_PUBLIC_CLIENT, REGISTERED_GITHUB_APP }
    data class Entry(val id:String,val name:String,val endpoint:String,val authorization:Authorization)

    val entries = listOf(
        Entry("connector-github","GitHub","https://api.githubcopilot.com/mcp/",Authorization.REGISTERED_GITHUB_APP),
        Entry("connector-netlify","Netlify","https://mcp.netlify.com/mcp",Authorization.DISCOVERED_PUBLIC_CLIENT),
        Entry("connector-sentry","Sentry","https://mcp.sentry.dev/mcp",Authorization.DISCOVERED_PUBLIC_CLIENT),
        Entry("connector-notion","Notion","https://mcp.notion.com/mcp",Authorization.DISCOVERED_PUBLIC_CLIENT)
    )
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
