package my.aksara.nativeapp

import my.aksara.nativeapp.core.mcp.*
import org.junit.Assert.*
import org.junit.Test

class GoogleReadToolPolicyTest {
    @Test fun onlyPinnedReviewedReadToolsUnderExactReadScopesQualify(){
        val entry=requireNotNull(McpConnectorCatalog.find("connector-gmail"))
        val read=GoogleConnectorAuthorization.scopes(entry.id,false)
        val write=GoogleConnectorAuthorization.scopes(entry.id,true)
        val row=McpIntegrationService.ServerSummary(entry.id,entry.name,entry.endpoint,
            setOf("search_threads","send_message","get_unknown"),1L,"reviewed",true)
        assertTrue(GoogleReadToolPolicy.eligible(row,"search_threads",read))
        assertFalse(GoogleReadToolPolicy.eligible(row,"send_message",read))
        assertFalse(GoogleReadToolPolicy.eligible(row,"get_unknown",read))
        assertFalse(GoogleReadToolPolicy.eligible(row,"search_threads",write))
        assertFalse(GoogleReadToolPolicy.eligible(row,"search_threads",null))
        assertFalse(GoogleReadToolPolicy.eligible(row.copy(endpoint="https://example.invalid/mcp"),"search_threads",read))
        assertFalse(GoogleReadToolPolicy.eligible(row.copy(allowedTools=emptySet()),"search_threads",read))
        assertFalse(GoogleReadToolPolicy.eligible(row.copy(authenticated=false),"search_threads",read))
        assertFalse(GoogleReadToolPolicy.eligible(row.copy(authorizationRevision=""),"search_threads",read))
    }
}
