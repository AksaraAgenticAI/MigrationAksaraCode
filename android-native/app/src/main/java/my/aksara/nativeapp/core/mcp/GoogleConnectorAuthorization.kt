package my.aksara.nativeapp.core.mcp

import android.content.Context
import android.content.Intent
import android.accounts.Account
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit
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
        return (service.read + if (write) service.write else emptyList()).map { BASE + it }.toSet() + setOf("openid",BASE+"userinfo.email")
    }
    internal fun supportsWrite(id: String) = serviceScopes[id]?.write?.isNotEmpty() == true
    internal fun canonicalScopes(scopes:Set<String>)=scopes.map { when(it){ "email"->BASE+"userinfo.email"; "profile"->BASE+"userinfo.profile"; else->it } }.toSet()
    internal fun validScopes(id:String,granted:Set<String>):Boolean = id in serviceScopes &&
        (granted==scopes(id,false)||supportsWrite(id)&&granted==scopes(id,true))
    private val http by lazy { my.aksara.nativeapp.core.network.SharedHttp.builder().dns(McpEndpointPolicy.dns(false)).followRedirects(false)
        .followSslRedirects(false).retryOnConnectionFailure(false).callTimeout(15,TimeUnit.SECONDS).build() }

    internal data class Consent(val connectorId: String, val requested: Set<String>, val epoch: Long,
        val account:McpServerRegistry.GoogleGrant?=null)
    internal data class PendingConsent(val ticket:String,val consent:Consent,val expiresAt:Long){
        override fun toString()="PendingGoogleConsent(<redacted>)"
    }
    internal fun encodePending(row:PendingConsent):ByteArray=JSONObject().put("ticket",row.ticket)
        .put("id",row.consent.connectorId).put("scopes",org.json.JSONArray(row.consent.requested.sorted()))
        .put("epoch",row.consent.epoch).put("expiresAt",row.expiresAt)
        .put("account",row.consent.account?.let{JSONObject().put("subject",it.subject).put("email",it.email)
            .put("scopes",org.json.JSONArray(it.scopes.sorted()))}?:JSONObject.NULL).toString().toByteArray(Charsets.UTF_8)
    internal fun decodePending(bytes:ByteArray):PendingConsent {
        val j=JSONObject(String(bytes,Charsets.UTF_8))
        fun scopes(a:org.json.JSONArray)=(0 until a.length()).map{a.getString(it)}.toSet()
        val id=j.getString("id");val requested=scopes(j.getJSONArray("scopes"))
        val ticket=j.getString("ticket");val epoch=j.getLong("epoch")
        require(ticket.matches(Regex("[a-f0-9-]{36}"))&&epoch>=0&&validScopes(id,requested))
        val account=j.optJSONObject("account")?.let{row->
            val subject=row.getString("subject");val email=row.getString("email")
            require(subject.length in 1..128&&email.length in 3..320&&email.contains("@"))
            McpServerRegistry.GoogleGrant(subject,email,scopes(row.getJSONArray("scopes")))
        }
        return PendingConsent(ticket,Consent(id,requested,epoch,account),j.getLong("expiresAt"))
    }
    internal fun pendingMatches(row:PendingConsent,ticket:String,epoch:Long,now:Long)=
        row.ticket==ticket&&row.consent.epoch==epoch&&now<=row.expiresAt
    suspend fun stageResolution(context:Context,consent:Consent):String=withContext(Dispatchers.IO){
        val row=PendingConsent(java.util.UUID.randomUUID().toString(),consent,System.currentTimeMillis()+900_000L)
        McpIntegrationService.get(context).withAuthorizationEpoch(consent.epoch){
            McpServerRegistry(context).saveGoogleConsent(row)
        }
        row.ticket
    }
    suspend fun completeResolution(context:Context,ticket:String,result:Intent?){
        val consent=withContext(Dispatchers.IO){
            val service=McpIntegrationService.get(context)
            val epoch=service.authorizationEpoch()
            service.withAuthorizationEpoch(epoch){McpServerRegistry(context).consumeGoogleConsent(ticket,epoch)}
        }
        if(result!=null)persist(context,consent,fromIntent(context,result))
    }
    suspend fun cancelResolution(context:Context,ticket:String)=withContext(Dispatchers.IO){
        McpServerRegistry(context).discardGoogleConsent(ticket)
    }
    fun consent(context: Context, id: String, write: Boolean): Consent {
        require(my.aksara.nativeapp.BuildConfig.GOOGLE_MCP_ANDROID_CLIENT_ID.endsWith(".apps.googleusercontent.com")) {
            "Configure the official Google Android OAuth client."
        }
        val service=McpIntegrationService.get(context)
        return Consent(id, scopes(id, write), service.authorizationEpoch(),service.googleAccount())
    }
    suspend fun request(context: Context, consent: Consent): AuthorizationResult = suspendCancellableCoroutine { continuation ->
        val request = AuthorizationRequest.builder()
            .setRequestedScopes(consent.requested.map(::Scope))
            .setOptOutIncludingGrantedScopes(true)
            .apply { if(consent.account!=null) setAccount(Account(consent.account.email,"com.google"))
                else setPrompt(AuthorizationRequest.Prompt.SELECT_ACCOUNT) }
            .build()
        Identity.getAuthorizationClient(context).authorize(request)
            .addOnSuccessListener { result -> if (continuation.isActive) continuation.resumeWith(Result.success(result)) }
            .addOnFailureListener { failure -> if (continuation.isActive) continuation.resumeWith(Result.failure(failure)) }
            .addOnCanceledListener { continuation.cancel() }
    }
    fun fromIntent(context: Context, intent: Intent): AuthorizationResult =
        Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(intent)

    private suspend fun verifiedGrant(consent:Consent,result:AuthorizationResult):Pair<String,McpServerRegistry.OAuthGrant> = withContext(Dispatchers.IO) {
        require(!result.hasResolution()) { "Google authorization requires user interaction." }
        val granted=canonicalScopes(result.grantedScopes.toSet())
        require(granted==consent.requested&&validScopes(consent.connectorId,granted)) { "Google returned different scopes; review authorization again." }
        val access=requireNotNull(result.accessToken)
        require(access.length in 1..4096&&access.none{it.isWhitespace()||it.isISOControl()})
        // Ask only Google's pinned UserInfo endpoint. No email or token goes to model providers.
        val info=http.newCall(Request.Builder().url("https://openidconnect.googleapis.com/v1/userinfo")
            .header("Authorization","Bearer "+access).header("Accept","application/json").build()).execute().use { response ->
            check(response.isSuccessful) { "Google account verification failed." }
            val source=checkNotNull(response.body).source()
            require(!source.request(32769L)) { "Google identity response too large." }
            JSONObject(source.readUtf8())
        }
        val subject=info.getString("sub")
        val email=info.getString("email")
        require(info.optBoolean("email_verified",false)&&subject.length in 1..128&&subject.all{it.isLetterOrDigit()||it in "-_"}&&
            email.length in 3..320&&email.contains("@")&&email.none{it.isWhitespace()||it.isISOControl()})
        consent.account?.let { require(subject==it.subject&&email.equals(it.email,true)) { "Google Workspace account changed; disconnect Workspace before switching." } }
        val entry=requireNotNull(McpConnectorCatalog.find(consent.connectorId))
        require(entry.authorization==McpConnectorCatalog.Authorization.GOOGLE_WORKSPACE_CLIENT)
        // This is a conservative local renewal deadline, not a claimed provider expiry time.
        val grant=McpServerRegistry.OAuthGrant("https://oauth2.googleapis.com/token",
            my.aksara.nativeapp.BuildConfig.GOOGLE_MCP_ANDROID_CLIENT_ID,null,
            System.currentTimeMillis()+45*60*1000L,entry.endpoint,McpServerRegistry.GoogleGrant(subject,email,granted))
        access to grant
    }

    suspend fun persist(context:Context,consent:Consent,result:AuthorizationResult) {
        val (access,grant)=verifiedGrant(consent,result)
        val entry=requireNotNull(McpConnectorCatalog.find(consent.connectorId))
        withContext(Dispatchers.IO) {
            McpIntegrationService.get(context).registerServer(entry.id,entry.name,entry.endpoint,
                access,emptySet(),grant,consent.epoch)
        }
    }

    private suspend fun clearCachedToken(context:Context,token:String):Unit=suspendCancellableCoroutine { continuation ->
        Identity.getAuthorizationClient(context).clearToken(ClearTokenRequest.builder().setToken(token).build())
            .addOnSuccessListener { if(continuation.isActive) continuation.resumeWith(Result.success(Unit)) }
            .addOnFailureListener { failure -> if(continuation.isActive) continuation.resumeWith(Result.failure(failure)) }
            .addOnCanceledListener { continuation.cancel() }
    }

    /** Renew only the original account and scope set. Never launch UI or replay an MCP call. */
    suspend fun renew(context:Context,row:McpServerRegistry.Registration):McpServerRegistry.Registration {
        val grant=requireNotNull(row.oauth)
        val account=requireNotNull(grant.google) { "Reauthorize Google Workspace to bind the account." }
        require(grant.clientId==my.aksara.nativeapp.BuildConfig.GOOGLE_MCP_ANDROID_CLIENT_ID&&validScopes(row.id,account.scopes))
        val consent=Consent(row.id,account.scopes,McpIntegrationService.get(context).authorizationEpoch(),account)
        clearCachedToken(context,requireNotNull(row.bearerToken))
        val result=request(context,consent)
        check(!result.hasResolution()) { "Google authorization requires user interaction. Open Connectors to reauthorize." }
        val (access,fresh)=verifiedGrant(consent,result)
        return row.copy(bearerToken=access,oauth=fresh)
    }
}
