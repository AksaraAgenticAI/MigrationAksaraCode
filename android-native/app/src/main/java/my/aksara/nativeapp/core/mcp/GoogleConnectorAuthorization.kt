package my.aksara.nativeapp.core.mcp

import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * Native Google Identity authorization. The registered Android client must be agent-enabled
 * and match this APK's package/signing certificate. No app secret or gateway token forwarding.
 * Reauthorize on expiry; offline server refresh and Google elicitation are separate work.
 */
internal object GoogleConnectorAuthorization {
    private const val BASE = "https://www.googleapis.com/auth/"
    private data class ServiceScopes(val read: List<String>, val write: List<String> = emptyList())
    private val serviceScopes = mapOf(
        "connector-gmail" to ServiceScopes(listOf("gmail.readonly"), listOf("gmail.modify", "gmail.send")),
        "connector-drive" to ServiceScopes(listOf("drive.readonly"), listOf("drive.file")),
        "connector-calendar" to ServiceScopes(listOf("calendar.readonly"), listOf("calendar.events")),
        "connector-docs" to ServiceScopes(listOf("documents.readonly"), listOf("documents")),
        "connector-sheets" to ServiceScopes(listOf("spreadsheets.readonly"), listOf("spreadsheets")),
        "connector-slides" to ServiceScopes(listOf("presentations.readonly"), listOf("presentations")),
        "connector-chat" to ServiceScopes(listOf("chat.messages.readonly","chat.spaces.readonly","chat.memberships.readonly"), listOf("chat.messages")),
        "connector-tasks" to ServiceScopes(listOf("tasks.readonly"), listOf("tasks")),
        "connector-contacts" to ServiceScopes(listOf("contacts.readonly","userinfo.profile","userinfo.email"))
    )
    internal fun scopes(id: String, write: Boolean): Set<String> {
        val service = requireNotNull(serviceScopes[id])
        require(!write || service.write.isNotEmpty())
        return (service.read + if (write) service.write else emptyList()).map { BASE + it }.toSet()
    }
    internal fun supportsWrite(id: String) = serviceScopes[id]?.write?.isNotEmpty() == true

    internal data class Consent(val connectorId: String, val requested: Set<String>, val epoch: Long)
    fun consent(context: Context, id: String, write: Boolean): Consent {
        require(my.aksara.nativeapp.BuildConfig.GOOGLE_MCP_ANDROID_CLIENT_ID.endsWith(".apps.googleusercontent.com")) {
            "Configure the official Google Android OAuth client."
        }
        return Consent(id, scopes(id, write), McpIntegrationService.get(context).authorizationEpoch())
    }
    suspend fun request(context: Context, consent: Consent): AuthorizationResult = suspendCancellableCoroutine { continuation ->
        val request = AuthorizationRequest.builder()
            .setRequestedScopes(consent.requested.map(::Scope))
            .setOptOutIncludingGrantedScopes(true)
            .build()
        Identity.getAuthorizationClient(context).authorize(request)
            .addOnSuccessListener { result -> if (continuation.isActive) continuation.resumeWith(Result.success(result)) }
            .addOnFailureListener { failure -> if (continuation.isActive) continuation.resumeWith(Result.failure(failure)) }
            .addOnCanceledListener { continuation.cancel() }
    }
    fun fromIntent(context: Context, intent: Intent): AuthorizationResult =
        Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(intent)

    suspend fun persist(context: Context, consent: Consent, result: AuthorizationResult) = withContext(Dispatchers.IO) {
        require(!result.hasResolution())
        val granted = result.grantedScopes.toSet()
        require(granted == consent.requested) { "Google returned different scopes; review authorization again." }
        val access = requireNotNull(result.accessToken)
        require(access.length in 1..4096 && access.none { it.isWhitespace() || it.isISOControl() })
        val entry = requireNotNull(McpConnectorCatalog.find(consent.connectorId))
        require(entry.authorization == McpConnectorCatalog.Authorization.GOOGLE_WORKSPACE_CLIENT)
        // Google Identity owns its token cache. The registry keeps a conservative local
        // reauthorization deadline; a server 401 may invalidate the token earlier.
        val grant = McpServerRegistry.OAuthGrant("https://oauth2.googleapis.com/token",
            my.aksara.nativeapp.BuildConfig.GOOGLE_MCP_ANDROID_CLIENT_ID, null,
            System.currentTimeMillis() + 45 * 60 * 1000L, entry.endpoint)
        McpIntegrationService.get(context).registerServer(entry.id, entry.name, entry.endpoint,
            access, emptySet(), grant, consent.epoch)
    }
}
