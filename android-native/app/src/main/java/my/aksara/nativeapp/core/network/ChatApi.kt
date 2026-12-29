package my.aksara.nativeapp.core.network

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import my.aksara.nativeapp.core.storage.ThoughtEntry
import my.aksara.nativeapp.core.storage.SESSION_MESSAGE_MAX_CHARS
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Validated typed proposal; never a shell command, URL or permission grant. A proposal is not authorization. */
data class NativeActionDirective(val action:String,val prompt:String,val provider:String,val model:String,val args:JSONObject=JSONObject()){
    companion object {
        fun parse(json:JSONObject?):NativeActionDirective?{
            if(json==null)return null
            val action=json.optString("action")
            val prompt=NativeActionSchema.promptOf(action,(json.opt("prompt") as? String)?.trim()?:return null)
            val args=NativeActionSchema.args(action,json)?:return null
            if(!NativeActionSchema.validPrompt(action,prompt))return null
            return NativeActionDirective(action,prompt,json.optString("provider").take(64),json.optString("model").take(100),args)
        }
    }
}
sealed interface ChatEvent {
    data class Delta(val text: String) : ChatEvent
    /** [refused]: why the attempt before this stage ended, when another route is asked instead. */
    data class Stage(val phase:String,val refused:InferenceFailure?=null,val audit:Map<String,String> = emptyMap()):ChatEvent
    data class Done(val reply: String, val provider: String, val sources: List<Pair<String, String>>,
        val model: String = "", val researchStatus: String = "", val toolsUsed: List<String> = emptyList(),
        val evidenceLevel: String = "no_external_evidence", val outputFormat: String = "",
        val thoughtLedger: List<ThoughtEntry> = emptyList(),
        val reviewApplied: Boolean? = null, val nativeAudit: Map<String,String> = emptyMap(), val evidenceLinks: List<NativeEvidenceLink> = emptyList(), val studioImageId:String?=null, val nativeAction:NativeActionDirective?=null, val actionTurn:NativeActionTurn?=null, val usage:ProviderUsage?=null, val quota:ProviderQuota?=null, val adaptiveTaskRouteVerified:Boolean=false,val partial:Boolean=false,
        /** Answered by a public endpoint this device asked itself: its action results return to that same conversation. */
        val direct:Boolean=false,val partialReason:String="") : ChatEvent
}
open class ApiFailure(val status: Int, message: String, val retryAfter: String? = null,
    /** A provider may already have worked on this request, so no other route may be asked. */
    val accepted: Boolean = false,
    /** How an accepted request ended without an answer, when the gateway or the stream says so. */
    val interruption: String = "",
    /** The gateway's own name for the failure. */
    val code: String = "") : IOException(message)
/** Every eligible route refused or is waiting. */
internal class RoutesExhausted(status:Int,message:String,retryAfter:String?=null):ApiFailure(status,message,retryAfter)
/** The connection ended after the request was delivered. The provider may have worked on it, so it is not repeated. */
internal class AnswerInterrupted(afterFirstToken:Boolean):IOException(StreamEnd.message(afterFirstToken))
internal const val NATIVE_FRAME_MAX_BYTES=1_000_000L
object Ndjson {
    fun parse(line: String): ChatEvent? {
        if (line.isBlank()) return null
        if (line.length > NATIVE_FRAME_MAX_BYTES) throw IOException("Response frame is too large.")
        val item = try { JSONObject(line) } catch (e: Exception) { throw IOException("The response stream was malformed.", e) }
        return when (item.optString("type")) {
            "delta" -> ChatEvent.Delta(item.getString("text"))
            "stage" -> item.optString("phase").takeIf{it in setOf("semantic_intent","provider_connecting","researching")}?.let{ChatEvent.Stage(it)}
            "done" -> {
                val reply = item.optString("reply").ifBlank { throw IOException("The provider returned an empty answer.") }
                if (reply.length > SESSION_MESSAGE_MAX_CHARS) throw IOException("Reply exceeds the limit.")
                val refs = item.optJSONArray("sources") ?: JSONArray()
                val urls = (0 until minOf(refs.length(),40)).mapNotNull { i ->
                    refs.optJSONObject(i)?.let { s -> s.optString("url").takeIf { uri ->
                        runCatching {
                            val u = java.net.URI(uri)
                            u.scheme == "https" && u.host != null && u.userInfo == null
                        }.getOrDefault(false)
                    }?.let { link -> s.optString("title", link).take(180) to link } }
                }
                val uniqueUrls = urls.distinctBy { it.second }
                val tools = item.optJSONArray("toolsUsed") ?: JSONArray()
                val toolNames=(0 until minOf(tools.length(),24)).mapNotNull { index ->
                    tools.optString(index).takeIf { it.isNotBlank() }?.take(70)
                }
                ChatEvent.Done(reply, item.optString("provider").take(64), uniqueUrls,
                    model = item.optString("model").take(if(item.optBoolean("adaptiveTaskRouteVerified"))140 else 100),
                    adaptiveTaskRouteVerified = item.optBoolean("adaptiveTaskRouteVerified"),
                    partial = item.optBoolean("partial"),
                    partialReason = item.optString("partialReason").takeIf { it in setOf("gateway_deadline","provider_output_limit","session_limit","unknown") }.orEmpty(),
                    researchStatus = item.optString("researchStatus").take(65),
                    toolsUsed = toolNames,
                    evidenceLevel = EvidenceIntegrity.normalizeLevel(
                        item.optJSONObject("evidenceProfile")?.optString("level").orEmpty(),
                        toolNames,uniqueUrls.size),
                    outputFormat = item.optString("outputFormat").take(30),
                    nativeAudit = NativeResponseAudit.parse(item),
                    usage = ProviderUsage.parse(item.optJSONObject("providerUsage")),
                    quota = ProviderQuota.parse(item.optJSONObject("providerQuota")),
                    nativeAction = NativeActionDirective.parse(item.optJSONObject("nativeAction")),
                    actionTurn = NativeActionTurn.fromGateway(item.optJSONArray("nativeCalls")),
                    evidenceLinks = NativeEvidenceLinks.parse(item,uniqueUrls.mapTo(HashSet()){it.second}),
                    reviewApplied = if(item.has("reviewApplied") && !item.isNull("reviewApplied"))
                        item.optBoolean("reviewApplied") else null,
                    thoughtLedger = (item.optJSONArray("thoughtLedger") ?: JSONArray()).let { ideas ->
                        (0 until minOf(ideas.length(),6)).mapNotNull { i -> ideas.optJSONObject(i)?.let { entry ->
                            (entry.opt("idea") as? String)?.trim()?.take(170)?.takeIf { it.isNotEmpty() }
                                ?.let { ThoughtEntry(it,entry.optString("status","premis").take(35)) }
                        } }
                    }
                )
            }
            "error" -> throw ApiFailure(item.optInt("status", 502), item.optString("error", "The request failed."),
                item.optInt("retryAfterSeconds",0).takeIf { it>0 }?.toString(),
                accepted = item.optString("code").let{code->code=="STREAM_INTERRUPTED"||code.isBlank()&&item.optInt("status",502) !in setOf(429,503)},
                interruption = item.optString("interruption").take(20), code = item.optString("code"))
            else -> null // forward-compatible heartbeat / metadata frames
        }
    }
}
private fun retryAfter(response: Response, payload: JSONObject): String? =
    payload.optInt("retryAfterSeconds", 0).takeIf { it > 0 }?.toString()
        ?: response.header("Retry-After")

/** Keep the caller watchdog aligned with the bounded HTTP call. */
internal object ChatTransportBudget {
    const val CALL_TIMEOUT_SECONDS = 170L
    const val COLLECTION_TIMEOUT_MS = (CALL_TIMEOUT_SECONDS + 20L) * 1000L
    private const val PREVIEW_CALL_TIMEOUT_SECONDS = 350L
    val previewGatewayEnabled: Boolean get() = BackendRoutes.configuredOrigin != BackendRoutes.PRODUCTION
    val gatewayCollectionTimeoutMs: Long
        get() = if (previewGatewayEnabled) (PREVIEW_CALL_TIMEOUT_SECONDS + 20L) * 1000L else COLLECTION_TIMEOUT_MS

    fun extendPreviewCall(call: Call, origin: String) {
        if (previewGatewayEnabled && origin == BackendRoutes.configuredOrigin) {
            call.timeout().timeout(PREVIEW_CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        }
    }
    // Long direct inference is distinct from connection setup and short gateway requests.
    const val DIRECT_INFERENCE_TIMEOUT_SECONDS = 35L * 60L
    const val DIRECT_COLLECTION_TIMEOUT_MS = (DIRECT_INFERENCE_TIMEOUT_SECONDS + 20L) * 1000L
}
/** Diagnostics are best-effort and must never change HTTP or inference results.
 * The Android logger may be unavailable in a host JVM or fail independently of transport. */
internal fun emitChatTiming(message:String, sink:(String)->Unit={ value ->
    android.util.Log.d("AksaraChatTiming",value)
    RuntimeTelemetry.chatTiming(value)
}) {
    try { sink(message) } catch (_:RuntimeException) {
        // Preserve the request, including status, redirect policy and cancellation.
    }
}
private class ChatConnectionTiming:Dispatch.Listener(){
    private val start=System.nanoTime()
    private var dnsStart=0L;private var dnsMs=0L
    private var connectStart=0L;private var connectMs=0L
    private var tlsStart=0L;private var tlsMs=0L
    private var requestEnd=0L
    private fun elapsed(since:Long)=if(since==0L)0L else (System.nanoTime()-since)/1_000_000L
    override fun dnsStart(call:Call,domainName:String){dnsStart=System.nanoTime()}
    override fun dnsEnd(call:Call,domainName:String,inetAddressList:List<java.net.InetAddress>){dnsMs+=elapsed(dnsStart)}
    override fun connectStart(call:Call,inetSocketAddress:java.net.InetSocketAddress,proxy:java.net.Proxy){connectStart=System.nanoTime()}
    override fun secureConnectStart(call:Call){tlsStart=System.nanoTime()}
    override fun secureConnectEnd(call:Call,handshake:Handshake?){tlsMs+=elapsed(tlsStart)}
    override fun connectEnd(call:Call,inetSocketAddress:java.net.InetSocketAddress,proxy:java.net.Proxy,protocol:Protocol?){connectMs+=elapsed(connectStart)}
    override fun delivered(){requestEnd=System.nanoTime()}
    override fun responseHeadersEnd(call:Call,response:Response){
        emitChatTiming("headersMs="+elapsed(start)+" dnsMs="+dnsMs+" connectMs="+connectMs+" tlsMs="+tlsMs+" afterRequestMs="+elapsed(requestEnd)+" newConnection="+(connectStart!=0L))
    }
}
private val sharedChatClient = my.aksara.nativeapp.core.network.SharedHttp.builder()
    .addInterceptor(InstallationToken.interceptor)
    .eventListenerFactory{ChatConnectionTiming()}
    .connectTimeout(20, TimeUnit.SECONDS).readTimeout(165, TimeUnit.SECONDS).callTimeout(ChatTransportBudget.CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
    .retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false).build()

internal fun publicEvidenceEligible(question:String):Boolean{
    if(question.isBlank()||question.length>4000)return false
    // The explicit /umum command is the owner's request; this only enforces the privacy boundary.
    return !NativeRequestPolicy.prepare(JSONObject().put("question",question)).getJSONObject("nativePlan").optBoolean("private")
}

// Validate the complete original topic before any angle prompt can truncate it.
internal fun publicResearchTopicEligible(topic:String):Boolean =
    topic.isNotBlank()&&topic.length<=1800&&
        !NativeRequestPolicy.prepare(JSONObject().put("question",topic)).getJSONObject("nativePlan").optBoolean("private")

internal fun publicEvidencePayload(question:String):JSONObject {
    require(publicEvidenceEligible(question)){"Public evidence requires a non-private standalone query."}
    return JSONObject().put("question",question).put("thoughtMode","gelap")
        .put("contextFallback",false).put("publicEvidence",true)
}

/** [direct]: the device asked this public endpoint itself, so only the device can continue there. */
internal data class TaskInferenceRoute(val provider:String,val model:String,val direct:Boolean=false){
    init{require((if(direct)provider in PublicProviderCatalog.ids&&!PublicProviderCatalog.standaloneOnly(provider) else provider in AdaptiveCredentialProviders.taskRouteIds)&&
        model.length<=140&&PersonalProviderCatalog.validModel(model))}
    fun encode()=JSONObject().put("provider",provider).put("model",model).also{if(direct)it.put("direct",true)}
    /** A project keeps its model. Only the main provider can run out between two steps: its paid model gives way to its plan's model, and
     * both give way to another provider. Nothing goes back. */
    fun mayBecome(next:TaskInferenceRoute)=this==next||provider==GatewayRouteMemory.MAIN&&(next.provider!=GatewayRouteMemory.MAIN||next.model==GatewayRouteMemory.MAIN_PLAN)
    /** The route as the gateway needs it, which has to know that this app can record the change to the plan. */
    fun request()=encode().also{if(provider==GatewayRouteMemory.MAIN)it.put("planTakeover",true)}
    companion object {
        fun decode(row:JSONObject)=TaskInferenceRoute(row.getString("provider"),row.getString("model"),row.optBoolean("direct"))
    }
}
/** Serialize the first model selection and persist its identity before delivering its result. */
internal class TaskInferenceBinding(initial:TaskInferenceRoute?,private val persist:suspend (TaskInferenceRoute)->Unit,private val parent:TaskInferenceBinding?=null){
    private val mutex=Mutex()
    // All children of a task share its dispatch lock. Otherwise siblings can
    // both observe an unbound parent and send different first-model requests.
    private val dispatchMutex:Mutex=parent?.dispatchMutex?:Mutex()
    private var selected=initial
    private suspend fun current():TaskInferenceRoute?=mutex.withLock{selected?:parent?.current()}
    private suspend fun record(route:TaskInferenceRoute):Unit=mutex.withLock{
        val prior=selected
        check(prior==null||prior.mayBecome(route)){"Task inference model changed."}
        parent?.record(route)
        if(prior!=route){persist(route);selected=route}
    }
    suspend fun query(payload:JSONObject,dispatch:suspend (JSONObject)->ChatEvent.Done):ChatEvent.Done=dispatchMutex.withLock{
        queryLocked(payload,dispatch)
    }
    private suspend fun queryLocked(payload:JSONObject,dispatch:suspend (JSONObject)->ChatEvent.Done):ChatEvent.Done=mutex.withLock{
        val inherited=parent?.current()
        check(inherited==null||selected?.mayBecome(inherited)!=false||inherited.mayBecome(selected!!)){"Nested task inference model changed."}
        if(inherited!=null&&selected?.mayBecome(inherited)!=false&&selected!=inherited){persist(inherited);selected=inherited}
        selected?.let{parent?.record(it)}
        val request=JSONObject(payload.toString()).put("adaptiveTaskInference",true).put("equalProviderPool",true)
        selected?.let{request.put("adaptiveTaskRoute",it.request())}
        val result=dispatch(request)
        if(result.provider=="aksara_local")return@withLock result
        check(result.adaptiveTaskRouteVerified){"Gateway did not verify a resumable model identity."}
        val observed=TaskInferenceRoute(result.provider,result.model,result.direct)
        val prior=selected
        check(prior==null||prior.mayBecome(observed)){"Project inference model changed; result rejected."}
        if(prior!=observed){parent?.record(observed);persist(observed);selected=observed}
        result
    }
}
class ChatApi(val origin: String, private val client: OkHttpClient = sharedChatClient) {
    private var personalSession:PersonalInferenceSession?=null
    private var adaptiveVault:PersonalProviderVault?=null
    private var adaptiveDraft:PersonalProviderVault.Credential?=null
    private var taskBinding:TaskInferenceBinding?=null
    private var publicEngine:PublicInferenceEngine?=null
    private var taskScoped=false
    internal fun withTaskInference(initial:TaskInferenceRoute?,persist:suspend (TaskInferenceRoute)->Unit):ChatApi=
        ChatApi(origin,client).also{
            it.personalSession=personalSession;it.adaptiveVault=adaptiveVault;it.adaptiveDraft=adaptiveDraft
            it.taskScoped=true;it.publicEngine=publicEngine
            if(personalSession==null)it.taskBinding=TaskInferenceBinding(initial,persist,taskBinding)
        }
    internal suspend fun withTaskInferencePayload(payload:JSONObject,dispatch:suspend (JSONObject)->ChatEvent.Done):ChatEvent.Done=
        taskBinding?.query(payload,dispatch)?:dispatch(payload)
    private class AdaptiveCredentialDispatch
    internal fun withAdaptiveDraft(provider:String,key:String,accountId:String=""):ChatApi {
        require(AdaptiveCredentialProviders.valid(provider,key,accountId))
        return ChatApi(origin,client).also {
            it.adaptiveDraft=PersonalProviderVault.Credential(PersonalProviderVault.Profile(provider,"adaptive"),key,accountId,java.util.UUID.randomUUID().toString())
        }
    }
    internal fun withAdaptiveVault(context:android.content.Context):ChatApi = apply {
        adaptiveVault=PersonalProviderVault(context.applicationContext)
    }
    /** Lets Adaptive work use approved public endpoints beside the gateway. */
    internal fun withPublicInference(engine:PublicInferenceEngine):ChatApi = apply{publicEngine=engine}
    /** A model asked Android for public evidence. Only the isolated query travels, never the conversation. */
    internal fun publicSearch(query:String):Flow<ChatEvent>{
        check(personalSession==null)
        return ChatApi(origin,client).also{it.adaptiveVault=adaptiveVault}.chat(publicEvidencePayload(query))
    }
    /** Opens one public page through the gateway's own reader. Only the address travels, never the conversation. */
    internal fun publicPage(address:String):Flow<ChatEvent>{
        check(personalSession==null)
        return ChatApi(origin,client).also{it.adaptiveVault=adaptiveVault}
            .chat(publicEvidencePayload("Report what this public page says, with its key facts: $address").put("publicPage",address))
    }
    internal fun withPersonal(session:PersonalInferenceSession):ChatApi =
        ChatApi(origin,client).also{it.personalSession=session}
    // Only a new, standalone public query can cross into the existing gateway.
    // The personal session, credentials, history and attachments never accompany it.
    internal fun publicEvidenceChat(question:String):Flow<ChatEvent> {
        val personal=requireNotNull(personalSession){"No personal inference session."}
        check(personal.publicResearchAllowed){
            "Public research requires an enabled public-evidence permission."
        }
        // Return only the isolated query's response, never an unrestricted
        // gateway transport that another caller could reuse with private context.
        return ChatApi(origin,client).chat(publicEvidencePayload(question))
    }
    internal fun canSharePublicResearchTopic(topic:String):Boolean =
        personalSession?.publicResearchAllowed==true&&publicResearchTopicEligible(topic)
    internal fun usesPersonalInference()=personalSession!=null
    internal fun usesPublicInference()=personalSession==null&&!taskScoped&&publicEngine!=null
    // Persist only the route fingerprint; no credentials or account identity in a checkpoint.
    internal fun autonomousRouteBinding():String {
        val personal=personalSession
        val revisions=adaptiveDraft?.let{mapOf(it.profile.provider to it.revision)}
            ?:adaptiveVault?.adaptiveRevisions().orEmpty()
        val kind=if(personal!=null)"personal" else if(revisions.isEmpty())"adaptive" else "adaptive-owned"
        val material=JSONObject().put("origin",origin)
            .put("personal",personal?.autonomousBindingMaterial()?:JSONObject.NULL)
            .put("adaptive",JSONObject().apply{revisions.toSortedMap().forEach{(id,revision)->put(id,revision)}})
        return kind+":"+java.security.MessageDigest.getInstance("SHA-256").digest(material.toString().toByteArray(Charsets.UTF_8))
            .joinToString(""){(it.toInt() and 255).toString(16).padStart(2,'0')}
    }
    internal suspend fun generatePersonalMedia(task:PersonalMediaRequest,beforePost:()->Unit={},onReceipt:(PersonalVideoReceipt)->Unit={},image:PersonalImageInput?=null,audioInput:PersonalAudioInput?=null,videoTarget:PersonalVideoTarget?=null):PersonalMediaResult{
        val personal=requireNotNull(personalSession){"Activate BYOK or Hybrid with the matching provider first. No paid call was sent."}
        return NativeInferenceScheduler.runNetwork{personal.generateMedia(task,beforePost,onReceipt,image,audioInput,videoTarget)}
    }
    internal suspend fun recoverPersonalMedia(task:PersonalMediaRequest,receipt:PersonalVideoReceipt,videoTarget:PersonalVideoTarget?=null,onReceipt:(PersonalVideoReceipt)->Unit={}):PersonalMediaResult{
        val personal=requireNotNull(personalSession){"Activate BYOK or Hybrid with the original media provider."}
        return NativeInferenceScheduler.runNetwork{personal.recoverMedia(task,receipt,videoTarget,onReceipt)}
    }
    private suspend fun request(path: String, payload: JSONObject):Request {
        val inference=inference(path)
        // The policy reads the whole payload with regular expressions, and screens ask from the main thread.
        val body=kotlinx.coroutines.withContext(Dispatchers.Default){
            if(inference) NativeRequestPolicy.prepare(payload) else JSONObject(payload.toString())
        }
        if(inference&&body.optBoolean("textSuffix")){
            val provider=body.getJSONObject("adaptiveTaskRoute").getString("provider")
            val plan=body.getJSONObject("nativePlan")
            val admitted=plan.getJSONArray("providers")
            require((0 until admitted.length()).any{admitted.getString(it)==provider})
            plan.put("providers",JSONArray().put(provider))
        }
        var adaptiveDispatch=false
        var routeKeys:GatewayRouteKeys?=null
        // Added only at dispatch, after policy/context construction. Never written to a chat payload,
        // saved session, memory, diagnostics or telemetry. Only the configured HTTPS native gateway.
        if(personalSession==null&&(inference||path==BackendRoutes.MCP)&&
            origin==BackendRoutes.configuredOrigin&&origin.startsWith("https://")) {
            val credentials=try{
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){adaptiveDraft?.let{listOf(it)}?:adaptiveVault?.adaptiveCredentials().orEmpty()}
            }catch(e:CancellationException){throw e}
            catch(_:Exception){throw IOException("Encrypted credential vault unavailable")}
            if(body.optBoolean("textSuffix")&&credentials.isNotEmpty())throw IOException("Route changed")
            if(inference)gatewayRoutes()?.let{memory->
                val used=credentials.associate{it.profile.provider to it.revision}
                routeKeys=GatewayRouteKeys(used)
                body.put("adaptiveRouteMemory",kotlinx.coroutines.withContext(Dispatchers.IO){memory.rows(used)})
            }
            if(credentials.isNotEmpty()) {
                val rows=JSONObject()
                credentials.forEach { credential -> credential.useKey { key ->
                    rows.put(credential.profile.provider,JSONObject().put("key",key).put("accountId",credential.accountId).put("revision",credential.revision))
                } }
                body.put("adaptiveCredentials",rows)
                body.put("adaptiveRuntimeContinuity",true)
                adaptiveDispatch=true
            }
        }
        return Request.Builder().url(origin.trimEnd('/') + path)
            .header("Origin", origin).header("Accept", "application/x-ndjson, application/json")
            .apply{if(adaptiveDispatch)tag(AdaptiveCredentialDispatch::class.java,AdaptiveCredentialDispatch());routeKeys?.let{tag(GatewayRouteKeys::class.java,it)}}
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
    }
    /** Not while a key is only being tried out: that says nothing about the saved one. */
    private fun gatewayRoutes()=publicEngine?.gatewayRoutes?.takeIf{adaptiveDraft==null}
    private fun inference(path:String)=path==BackendRoutes.CHAT||path==BackendRoutes.STREAM
    private fun verifyNative(data:JSONObject,path:String,request:Request?=null){
        if(request?.tag(AdaptiveCredentialDispatch::class.java)!=null&&data.optInt("adaptiveCredentialRevision")!=1)
            throw IOException("Adaptive credential gateway unavailable")
        if(inference(path) && data.optInt("nativeProtocol")!=1)
            throw IOException("The gateway answered with another protocol version.")
        if(inference(path)&&personalSession==null)request?.tag(GatewayRouteKeys::class.java)?.let{
            // A gateway that does not say it is older than its main provider, so it has none.
            val routing=data.optJSONObject("routing")
            gatewayRoutes()?.learn(routing?.optJSONArray("memory"),it.revisions,routing?.optBoolean("mainReady")==true)}
    }
    /** Tool observations may include private external data. Never apply a general
     * inference fallback policy to the request-local tool selection dialogue. */
    internal fun remainingPinnedToolSelections():Int? = personalSession?.remainingInferenceCalls()

    internal fun pinnedPersonalToolRecipient(): String? = personalSession?.let { "${it.providerId} · ${it.modelId}" }

    internal fun nativeMcpSelectionAvailable():Boolean = personalSession?.nativeMcpSelectionAvailable() == true

    internal data class AdaptiveMcpRoute(val provider: String, val model: String, val origin: String) {
        val recipient get() = "Aksara Native Gateway ($origin) · $provider · $model"
    }

    /** Resolve a single recipient before disclosure. No user or connector data in discovery.
     * [without]: a provider that refused before any connector action. */
    internal suspend fun adaptiveMcpRoute(vision:Boolean=false,without:String?=null): AdaptiveMcpRoute? {
        if (personalSession != null) return null
        val result = postRaw(BackendRoutes.MCP, JSONObject().put("nativeMcpProtocol", 2).put("discover", true).apply{if(vision)put("vision",true);if(without!=null)put("avoid",without)})
        check(result.optInt("nativeProtocol") == 1 && result.optInt("nativeMcpProtocol") == 2)
        val provider = result.getString("provider")
        val model = result.getString("model")
        require(provider in AdaptiveCredentialProviders.chatIds&&provider!=without)
        require(Regex("[@a-zA-Z0-9_./:-]{1,140}").matches(model))
        require(!vision||result.optBoolean("vision"))
        return AdaptiveMcpRoute(provider, model, origin)
    }

    internal suspend fun postAdaptiveMcpSelection(
        route: AdaptiveMcpRoute, question: String, beforeDispatch: () -> Unit,
        nativeDecision: Boolean, continuation: JSONObject?, media:JSONArray?=null
    ): JSONObject {
        check(personalSession == null && route.origin == origin)
        require(question.isNotBlank() && question.length <= 32000 &&
            !NativeSensitiveInput.connectorPayloadDetected(question))
        val payload = JSONObject().put("nativeMcpProtocol", 2).put("recipient", route.provider)
            .put("model", route.model).put("disclosureApproved", true).put("question", question)
        if(media!=null)payload.put("media",media)
        if (nativeDecision) payload.put("nativeDecision", true)
        if (continuation != null) {
            require(continuation.getString("provider") == route.provider && continuation.getString("model") == route.model)
            payload.put("continuation", continuation)
        }
        return NativeInferenceScheduler.runNetwork {
            beforeDispatch()
            postRaw(BackendRoutes.MCP, payload).also { result ->
                check(result.optInt("nativeProtocol") == 1 && result.optInt("nativeMcpProtocol") == 2 &&
                    result.optString("provider") == route.provider && result.optString("model") == route.model &&
                    (media==null||result.optInt("mediaAccepted")==media.length()) && result.optBoolean("nativeDecision") == nativeDecision && !result.optBoolean("reviewApplied") &&
                    result.getJSONArray("toolsUsed").length() == 0) { "Protected MCP gateway protocol or recipient mismatch." }
            }
        }
    }

    internal suspend fun postPinnedToolSelection(payload: JSONObject, requirePersonal: Boolean = false, nativeMcp: Boolean = false,beforeDispatch:()->Unit={}): JSONObject {
        val personal = personalSession
        if (personal == null) {
            check(!requirePersonal) { "Private tool data requires a pinned personal provider." }
            beforeDispatch()
            return post(BackendRoutes.CHAT, payload)
        }
        return NativeInferenceScheduler.runNetwork {
            beforeDispatch()
            if(nativeMcp) personal.requestMcpSelection(payload) else personal.post(payload)
        }
    }

    suspend fun post(path: String, payload: JSONObject): JSONObject {
        val personal=personalSession
        if(personal!=null&&path==BackendRoutes.CHAT&&
            !payload.optBoolean("providerStatus")&&!payload.optBoolean("probe"))
            return NativeInferenceScheduler.runNetwork{
                try{personal.post(payload)}
                catch(e:IOException){
                    currentCoroutineContext().ensureActive()
                    if(taskScoped)throw e
                    val billing=e is ApiFailure&&e.status==402
                    val fallback=(if(billing)personal.billingFallbackPayload(payload) else null)
                        ?:personal.transientFallbackPayload(payload,e)?:throw e
                    postRaw(path,fallback).put("fallbackUsed",true)
                }
            }
        val scheduled=path==BackendRoutes.CHAT&&!payload.optBoolean("providerStatus")&&!payload.optBoolean("probe")
        val maintenance=payload.optBoolean("maintenancePool")||payload.has("semanticQuery")||payload.optBoolean("memoryProposalPool")||payload.optString("memoryProposalProvider").isNotBlank()
        val direct=publicEngine?.takeIf{scheduled&&adaptiveDraft==null&&!taskScoped&&(payload.optBoolean("maintenancePool")||payload.optBoolean("memoryProposalPool"))}
        return if(direct!=null)NativeInferenceScheduler.runNetworkMaintenance{direct.complete(payload){postRaw(path,payload)}}
        else if(scheduled&&maintenance)NativeInferenceScheduler.runNetworkMaintenance{postRaw(path,payload)}
        else if(scheduled)NativeInferenceScheduler.runNetwork{postRaw(path,payload)}else postRaw(path,payload)
    }
    private suspend fun postRaw(path: String, payload: JSONObject): JSONObject {
        val prepared=request(path,payload)
        return kotlinx.coroutines.suspendCancellableCoroutine { continuation ->
        val call=client.newCall(Dispatch.track(prepared))
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object:Callback {
            override fun onFailure(call:Call,e:IOException){if(continuation.isActive)continuation.resumeWith(Result.failure(BackendNetworkErrors.translate(if(Dispatch.neverSent(call))NeverSentException(e) else e,origin)))}
            override fun onResponse(call:Call,response:Response){
                val result=runCatching {response.use { res ->
                    val data=try{JSONObject(res.body?.boundedText(2_000_000).orEmpty())}catch(e:Exception){if(res.isSuccessful)throw IOException("Backend returned invalid JSON.",e) else JSONObject()}
                    if(!res.isSuccessful)throw ApiFailure(res.code,if(path==BackendRoutes.CHAT && res.code==404) "The Aksara gateway is not deployed. No other backend was used." else data.optString("error","HTTP ${res.code}"),retryAfter(res,data),code=data.optString("code"))
                    verifyNative(data,path,prepared)
                    data
                }}
                if(continuation.isActive)continuation.resumeWith(result)
            }
        })
    }
    }
    fun chat(payload: JSONObject): Flow<ChatEvent> = (personalSession?.let{personal->
        flow<ChatEvent>{NativeInferenceScheduler.runNetwork{
            var visible=false
            try{
                personal.stream(payload).collect{event->if(event is ChatEvent.Done||event is ChatEvent.Delta&&event.text.isNotEmpty())visible=true;emit(event)}
            }catch(e:IOException){
                currentCoroutineContext().ensureActive()
                if(taskScoped)throw e
                val billing=e is ApiFailure&&e.status==402
                val fallback=(if(e is ApiFailure&&e.status==402&&!visible)personal.billingFallbackPayload(payload) else null)
                    ?: if(!visible)personal.transientFallbackPayload(payload,e) else null
                if(fallback==null)throw e
                val reason=if(billing)"HTTP 402" else HybridFallbackPolicy.reason(e)?:throw e
                chatUnscheduled(fallback).collect{event->
                    emit(if(event is ChatEvent.Done)event.copy(nativeAudit=event.nativeAudit+mapOf(
                        "Fallback used" to "true","Access mode" to if(billing)"Adaptive (billing fallback)" else "Adaptive (transient fallback)",
                        "Requested provider" to personal.providerId,"Fallback reason" to reason)) else event)
                }
            }
        }}
    } ?: flow {
        // A task step carries its binding; anything else a task sends is not part of a resumable conversation.
        val direct=publicEngine?.takeIf{adaptiveDraft==null&&(!taskScoped||payload.optBoolean("adaptiveTaskInference"))}
        NativeInferenceScheduler.runNetwork { emitAll(direct?.chat(payload){chatUnscheduled(payload)}?:chatUnscheduled(payload)) }
    }).onEach{event->
        if(event is ChatEvent.Done)runCatching{ProviderTelemetry.observe(event.provider,event.usage,event.quota)}
    }
    /** Continue a closed text response only on its original gateway route. No device failover. */
    internal fun textSuffix(route:TaskInferenceRoute,question:String,thoughtMode:String):Flow<ChatEvent> = flow {
        require(!route.direct&&personalSession==null&&adaptiveDraft==null)
        val request=JSONObject().put("question",question).put("adaptiveTaskInference",true)
            .put("adaptiveTaskRoute",route.encode()).put("nativeSynthesis",true).put("thoughtMode",thoughtMode)
            .put("equalProviderPool",true).put("webSearchEnabled",false).put("textSuffix",true)
        NativeInferenceScheduler.runNetwork { emitAll(chatUnscheduled(request)) }
    }.onEach{if(it is ChatEvent.Done)ProviderTelemetry.observe(it.provider,it.usage,it.quota)}
    private fun chatUnscheduled(payload: JSONObject): Flow<ChatEvent> = callbackFlow {
        // The call exists before the worker starts, so cancellation cannot race
        // with publishing its reference. The worker belongs to this flow's scope.
        val requestId = java.util.UUID.randomUUID().toString()
        val streamRequest = request(BackendRoutes.STREAM, payload).newBuilder()
            .header("X-Aksara-Request-Id", requestId).build()
        val call = client.newCall(Dispatch.track(streamRequest))
        ChatTransportBudget.extendPreviewCall(call, origin)
        val transportStarted=System.nanoTime()
        fun trace(event: String) {
            emitChatTiming("requestId=$requestId $event elapsedMs="+(System.nanoTime()-transportStarted)/1_000_000L)
        }
        val work = launchSafely(
            onError = {
                trace("transportError="+when(it) {
                    is java.io.InterruptedIOException -> "timeout"
                    is ApiFailure -> "http_"+it.status
                    is AnswerInterrupted -> "interrupted"
                    else -> "transport"
                })
                close(BackendNetworkErrors.translate(it,origin))
            },
            block = {
                var firstFrame=false
                val response = try { call.execute() } catch(e: IOException) { throw if(Dispatch.neverSent(call)) NeverSentException(e) else e }
                response.use { res ->
                    trace("gatewayHeaders="+res.code+" correlated="+(res.header("X-Aksara-Request-Id")==requestId))
                    if (res.code in listOf(404, 405, 501)) {
                        // An explicit unsupported route can safely fall back before inference.
                        val result = postRaw(BackendRoutes.CHAT, payload)
                        send(Ndjson.parse(JSONObject(result.toString()).put("type","done").toString())!!)
                        close(); return@launchSafely
                    }
                    if (res.isSuccessful && !res.header("Content-Type").orEmpty().contains("application/x-ndjson",ignoreCase=true)) {
                        // A successful JSON response may ALREADY have run the model. Never replay it.
                        val data=runCatching { JSONObject(res.body?.boundedText(2_000_000).orEmpty()) }
                            .getOrElse { throw IOException("The gateway returned an invalid response.") }
                        if(data.optString("reply").isBlank())throw IOException("The gateway returned a response without an answer.")
                        verifyNative(data,BackendRoutes.STREAM,call.request())
                        send(Ndjson.parse(data.put("type","done").toString())!!)
                        close(); return@launchSafely
                    }
                    if (!res.isSuccessful) {
                        val body = runCatching { JSONObject(res.body?.boundedText(2_000_000).orEmpty()) }.getOrDefault(JSONObject())
                        throw ApiFailure(res.code, body.optString("error", "HTTP ${res.code}"), retryAfter(res,body),
                            accepted = body.optString("code")=="STREAM_INTERRUPTED", code = body.optString("code"))
                    }
                    val source = res.body?.source() ?: throw IOException("The response stream was empty.")
                    var done = false; var chars = 0
                    while (!source.exhausted()) {
                        // readUtf8LineStrict bounds a malformed or unbounded frame.
                        val line = try { source.readUtf8LineStrict(NATIVE_FRAME_MAX_BYTES) } catch(e: java.io.EOFException) {
                            if(source.buffer.size in 1..NATIVE_FRAME_MAX_BYTES) source.buffer.readUtf8() else throw e
                        }
                        if(line.isNotBlank()){
                            val frame=JSONObject(line)
                            if(frame.optString("type")=="done")verifyNative(frame,BackendRoutes.STREAM,call.request())
                            if(frame.optString("type")=="transport"){
                                if(res.header("X-Aksara-Request-Id")==requestId&&frame.optString("requestId")==requestId&&frame.optString("runtime")=="cloudflare"){
                                    val audit=buildMap<String,String>{
                                        put("Gateway attempt endpoint",res.request.url.host)
                                        put("Gateway attempt request ID",requestId)
                                        put("Gateway attempt runtime","cloudflare")
                                        val timeoutMs=TimeUnit.NANOSECONDS.toMillis(call.timeout().timeoutNanos())
                                        if(timeoutMs>0)put("Android HTTP deadline ms",timeoutMs.toString())
                                        frame.optString("versionId").takeIf{runCatching{java.util.UUID.fromString(it).toString()==it}.getOrDefault(false)}?.let{put("Worker attempt revision",it)}
                                        for((key,label) in mapOf("envelopeMs" to "Gateway attempt envelope ms","streamBudgetMs" to "Gateway attempt stream budget ms",
                                            "inferenceBudgetMs" to "Gateway attempt inference deadline ms","providerRemainingMs" to "Provider attempt remaining deadline ms")){
                                            (frame.opt(key) as? Number)?.toLong()?.takeIf{it in 0..400_000L}?.let{put(label,it.toString())}
                                        }
                                        if(frame.optString("attemptProvider")=="ilmu"&&frame.optString("attemptModel") in setOf("ilmu-glm-5.3-flash","ilmu-mini-v3.3","ilmu-nemo-nano")){
                                            put("Gateway attempted provider","ilmu")
                                            put("Gateway attempted model",frame.optString("attemptModel"))
                                        }
                                    }
                                    send(ChatEvent.Stage("",audit=audit))
                                }
                                continue
                            }
                        }
                        val event = Ndjson.parse(line)
                        if (event is ChatEvent.Delta) { chars += event.text.length; if (chars > SESSION_MESSAGE_MAX_CHARS) throw IOException("Reply exceeds the limit.") }
                        if(event is ChatEvent.Delta&&event.text.isNotEmpty()&&!firstFrame){firstFrame=true;emitChatTiming("firstDeltaTransportMs="+(System.nanoTime()-transportStarted)/1_000_000L);trace("firstDelta")}
                        if(event is ChatEvent.Done){
                            val transport=JSONObject(line).optJSONObject("gatewayTransport")
                            val correlated=res.header("X-Aksara-Request-Id")==requestId
                            val audit=buildMap<String,String>{
                                put("Gateway endpoint",res.request.url.host)
                                put("Gateway request ID",requestId)
                                put("Gateway request correlated",correlated.toString())
                                put("Gateway HTTP elapsed ms",((System.nanoTime()-transportStarted)/1_000_000L).toString())
                                val timeoutMs=TimeUnit.NANOSECONDS.toMillis(call.timeout().timeoutNanos())
                                if(timeoutMs>0)put("Android HTTP deadline ms",timeoutMs.toString())
                                if(correlated&&transport!=null&&transport.optString("requestId")==requestId){
                                    transport.optString("runtime").takeIf{it in setOf("cloudflare","netlify")}?.let{put("Gateway runtime",it)}
                                    transport.optString("versionId").takeIf{runCatching{java.util.UUID.fromString(it).toString()==it}.getOrDefault(false)}?.let{put("Worker deployment revision",it)}
                                    for((key,label) in mapOf("envelopeMs" to "Gateway envelope ms","streamBudgetMs" to "Gateway stream budget ms",
                                        "inferenceBudgetMs" to "Gateway inference deadline ms","providerRemainingMs" to "Provider remaining deadline ms","elapsedMs" to "Gateway elapsed ms")){
                                        (transport.opt(key) as? Number)?.toLong()?.takeIf{it in 0..400_000L}?.let{put(label,it.toString())}
                                    }
                                }
                            }
                            send(event.copy(nativeAudit=event.nativeAudit+audit))
                            trace("terminal="+event.partialReason.ifBlank { if(event.partial)"partial" else "complete" }); done = true; break
                        }
                        if (event != null) send(event)
                    }
                    if (!done) {
                        trace("terminal=missing")
                        // Record where the stream ended so a physical test can separate a gateway/function
                        // limit (before first token) from a mid-answer cut.
                        emitChatTiming("streamEnded="+(if(firstFrame)"afterFirstToken" else "beforeFirstToken")+" chars=$chars elapsedMs="+(System.nanoTime()-transportStarted)/1_000_000L)
                        // The gateway closed its response properly without any answer: it is over, and another route may
                        // be asked. A connection that breaks fails in the read above and stays uncertain.
                        throw if(firstFrame) AnswerInterrupted(true) else ApiFailure(502,StreamEnd.message(false),interruption="empty")
                    }
                    close()
                }
            }
        )
        // First cancel the Flow worker, then close the socket to avoid reporting
        // expected teardown as a backend SocketException.
        awaitClose { work.cancel(); call.cancel() }
    }.flowOn(Dispatchers.IO)
}
/**
 * A stream that closes without its committed `done` frame is never sent to the gateway again (it may already have run
 * the model). The message states where it ended, so an upstream gateway/function limit before any text is not reported
 * as the same failure as an answer cut mid-way.
 */
internal object StreamEnd{
    fun message(afterFirstToken:Boolean):String=if(afterFirstToken)
        "The answer was interrupted mid-stream. The partial text is kept; tap Retry for a complete answer."
    else "The gateway connection closed before the provider answered. Nothing was received; tap Retry."
}
private fun kotlinx.coroutines.CoroutineScope.launchSafely(onError: (Throwable) -> Unit, block: suspend () -> Unit) =
    launch(context = coroutineContext) {
        try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled // Stop/close is intentional, not a server error.
        } catch (error: Throwable) {
            // OkHttp can throw SocketException after a cancelled request.
            // Still report genuine IO failures while the collector is active.
            if (isActive) onError(error)
        }
    }
