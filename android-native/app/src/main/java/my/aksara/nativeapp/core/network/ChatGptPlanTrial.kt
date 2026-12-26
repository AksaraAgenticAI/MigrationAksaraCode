package my.aksara.nativeapp.core.network

import my.aksara.nativeapp.core.concurrency.runCatchingCancellable
import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.json.JSONArray
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Device-local official OSS transport. Credentials never leave OpenAI's endpoints. */
internal object ChatGptPlanTrial {
    private val http=my.aksara.nativeapp.core.network.SharedHttp.builder().followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).connectTimeout(15,TimeUnit.SECONDS).readTimeout(120,TimeUnit.SECONDS)
        .callTimeout(150,TimeUnit.SECONDS).build()
    // The Responses route requests SSE. Keep connection/read inactivity
    // bounds; do not expire an actively transferring inference by total age.
    private val streamHttp=http.newBuilder().callTimeout(0,TimeUnit.SECONDS).build()
    private val hostLock=Any()
    private const val MAX_EVENT=262_144
    data class Model(val slug:String,val name:String,val inputModalities:Set<String>?=null,val capabilities:Map<String,Boolean> = emptyMap())
    // Optional catalogue fields are evidence, not inferred entitlement. Keep
    // missing fields distinct from explicit false; never derive from the slug.
    internal fun modelCapabilities(row:JSONObject):Map<String,Boolean> = buildMap {
        val nested=row.optJSONObject("capabilities")
        for((feature,keys) in mapOf(
            "reasoning" to listOf("reasoning","supports_reasoning"),
            "function_calling" to listOf("function_calling","tool_calling","supports_function_calling"),
            "web_search" to listOf("web_search","supports_web_search"),
            "custom_tools" to listOf("custom_tools","supports_custom_tools")
        )){
            val values=keys.flatMap{key->listOf(row.opt(key),nested?.opt(key))}.filterIsInstance<Boolean>()
            if(values.isNotEmpty())put(feature,values.all{it})
        }
    }
    private fun inputModalities(row:JSONObject):Set<String>? {
        val inputs=row.optJSONObject("architecture")?.optJSONArray("input_modalities")
            ?:row.optJSONArray("input_modalities")?:row.optJSONArray("inputModalities")?:return null
        return (0 until minOf(inputs.length(),32)).map{inputs.optString(it)}.filter{it in setOf("text","image","audio","video","file")}.toSet()
    }
    class Session internal constructor(val clientId:String,val email:String,val permitted:Boolean,
        private val access:String,private val refresh:String,val expiresAt:Long,val models:List<Model>,
        val subject:String,val scopes:String,private val identityToken:String){
        internal fun bearer():String{check(permitted&&System.currentTimeMillis()<expiresAt&&access.isNotBlank());return access}
        internal fun renewable()=refresh
        internal fun hasCredentials()=access.isNotBlank()&&refresh.isNotBlank()
        internal fun hint()=identityToken
        internal fun signedOut()=Session(clientId,email,false,"","",0,emptyList(),subject,"","")
        internal fun registrationLabel():String="Account "+java.security.MessageDigest.getInstance("SHA-256").digest(clientId.toByteArray(Charsets.UTF_8)).take(4).joinToString(""){(it.toInt() and 255).toString(16).padStart(2,'0')}
        internal fun encode()=JSONObject().put("clientId",clientId).put("email",email).put("subject",subject)
            .put("scope",scopes).put("access",access).put("refresh",refresh).put("idToken",identityToken)
            .put("expiresAt",expiresAt).put("models",JSONArray().apply{models.forEach{put(JSONObject().put("slug",it.slug).put("name",it.name).apply{it.inputModalities?.let{modalities->put("input_modalities",JSONArray(modalities.sorted()))};put("capabilities",JSONObject(it.capabilities))})}})
        override fun toString()="[SIWC session redacted]"
        companion object{
            fun decode(row:JSONObject):Session{
                val client=row.getString("clientId");require(client.matches(Regex("oaiapp_[A-Za-z0-9_-]{1,200}")))
                val subject=row.getString("subject");require(subject.isNotBlank())
                val scope=row.getString("scope")
                val rows=row.getJSONArray("models");require(rows.length()<=100)
                return Session(client,row.getString("email"),ChatGptPlanProtocol.permission(scope),
                    row.getString("access"),row.getString("refresh"),row.getLong("expiresAt"),
                    (0 until rows.length()).map{val m=rows.getJSONObject(it);Model(m.getString("slug"),m.getString("name"),inputModalities(m),modelCapabilities(m))},
                    subject,scope,row.getString("idToken"))
            }
        }
    }
    private fun host(context:Context):String=synchronized(hostLock){
        val file=AtomicFile(File(context.noBackupFilesDir,"siwc-host-id-v1"))
        if(file.baseFile.exists()){
            val value=String(file.readFully(),Charsets.UTF_8)
            require(value.startsWith("urn:uuid:"));UUID.fromString(value.removePrefix("urn:uuid:"));value
        }else{
            val value="urn:uuid:"+UUID.randomUUID()
            val out=file.startWrite()
            try{out.write(value.toByteArray(Charsets.UTF_8));file.finishWrite(out)}catch(e:Exception){file.failWrite(out);throw e}
            value
        }
    }
    /** Bound HTTP line length; never include the callback in an error or response. */
    private fun line(input:InputStream,limit:Int):String {
        val result=StringBuilder()
        val deadline=android.os.SystemClock.elapsedRealtime()+3000L
        repeat(limit){
            check(android.os.SystemClock.elapsedRealtime()<deadline){"Callback timeout"}
            val byte=input.read()
            if(byte<0||byte==10)return result.toString().trimEnd('\r')
            result.append(byte.toChar())
        }
        throw IllegalStateException("Invalid callback")
    }
    private suspend fun listen(server:ServerSocket,a:ChatGptPlanProtocol.Attempt):ChatGptPlanProtocol.Grant=
        withTimeout(180_000){
            withContext(Dispatchers.IO){
                var grant:ChatGptPlanProtocol.Grant?=null
                while(grant==null){
                    ensureActive()
                    val socket=try{server.accept()}catch(_:SocketTimeoutException){continue}
                    socket.use{
                        it.soTimeout=1000
                        try{
                            val first=line(it.getInputStream(),16384).split(' ')
                            if(first.size==3&&first[0]=="GET"&&first[2].startsWith("HTTP/"))
                                grant=ChatGptPlanProtocol.callback(first[1],a)
                            val body=if(grant!=null)"Return to Aksara to finish sign-in." else "Invalid or unrelated callback."
                            val bytes=body.toByteArray(Charsets.UTF_8)
                            it.getOutputStream().apply{
                                write(("HTTP/1.1 "+(if(grant!=null)"200 OK\r\n" else "400 Bad Request\r\n")).toByteArray())
                                write(("Content-Type: text/plain; charset=utf-8\r\nCache-Control: no-store\r\nConnection: close\r\nContent-Length: "+bytes.size+"\r\n\r\n").toByteArray())
                                write(bytes);flush()
                            }
                        }catch(_:SocketTimeoutException){}
                    }
                }
                requireNotNull(grant)
            }
        }
    private suspend fun <T> call(request:Request,read:(Response)->T):T=suspendCancellableCoroutine{cont->
        val inference=request.url.encodedPath=="/v1/responses"
        val call=(if(inference)streamHttp else http).newCall(request)
        if(!inference)call.timeout().timeout(30,TimeUnit.SECONDS)
        cont.invokeOnCancellation{call.cancel()}
        call.enqueue(object:Callback{
            override fun onFailure(call:Call,e:java.io.IOException){if(cont.isActive)cont.resumeWithException(ChatGptStreamFailure(if(e is java.io.InterruptedIOException)"OpenAI connection timed out" else "OpenAI connection failed"))}
            override fun onResponse(call:Call,response:Response){
                try{
                    val value=response.use{r->
                        if(!r.isSuccessful)throw ChatGptPlanFailure.parse(r.code,runCatching{json(r)}.getOrNull(),r.header("x-request-id").orEmpty())
                        read(r)
                    }
                    if(cont.isActive)cont.resume(value)
                }catch(e:ChatGptPlanFailure){if(cont.isActive)cont.resumeWithException(e)}
                catch(e:ChatGptStreamFailure){if(cont.isActive)cont.resumeWithException(e)}
                catch(e:java.io.InterruptedIOException){if(cont.isActive)cont.resumeWithException(ChatGptStreamFailure("OpenAI response timed out"))}
                catch(_:Exception){if(cont.isActive)cont.resumeWithException(IllegalStateException("OpenAI request failed"))}
            }
        })
    }
    private fun json(r:Response):JSONObject {
        val source=requireNotNull(r.body).source()
        require(!source.request(1_048_577L)){"Response too large"}
        return JSONObject(source.readUtf8())
    }
    suspend fun signIn(context:Context,openBrowser:(String)->Unit,phase:(String)->Unit,prior:Session?=null):Session {
        val host=withContext(Dispatchers.IO){host(context.applicationContext)}
        val server=withContext(Dispatchers.IO){ServerSocket(0,4,InetAddress.getByName("127.0.0.1")).apply{soTimeout=750}}
        val attempt=ChatGptPlanProtocol.attempt(server.localPort,prior?.clientId?:ChatGptPlanProtocol.DYNAMIC)
        val grant=try{
            phase("signing-in")
            openBrowser(ChatGptPlanProtocol.authorization(attempt,host,prior?.hint(),reconsent=prior!=null&&!prior.permitted))
            listen(server,attempt)
        }finally{server.close()}
        phase("verifying")
        val token=call(Request.Builder().url(ChatGptPlanProtocol.ISSUER+"/api/accounts/oauth/token")
            .post(FormBody.Builder().add("grant_type","authorization_code").add("client_id",grant.clientId)
                .add("code",grant.code).add("code_verifier",attempt.verifier).add("redirect_uri",attempt.redirect)
                .add("resource",ChatGptPlanProtocol.RESOURCE).build()).build(),::json)
        val refresh=token.optString("refresh_token")
        try{
            val jwks=call(Request.Builder().url(ChatGptPlanProtocol.ISSUER+"/.well-known/jwks.json").build(),::json)
            val claims=ChatGptPlanProtocol.identity(token.getString("id_token"),jwks,grant.clientId,attempt.nonce,System.currentTimeMillis()/1000)
            val subject=claims.getString("sub")
            require(prior==null||prior.subject==subject){"Account identity changed"}
            val scopes=token.getString("scope")
            val permission=ChatGptPlanProtocol.permission(scopes)
            require(token.getString("token_type").equals("Bearer",true))
            val access=token.getString("access_token")
            require(access.isNotBlank())
            ChatGptPlanProtocol.validateAccessBinding(claims,access)
            val expiry=System.currentTimeMillis()+token.getLong("expires_in").coerceIn(1,3600)*1000
            require(!permission||refresh.isNotBlank()){"Renewable grant missing"}
            // Save the validated grant before catalog discovery. A temporary model-list failure must not revoke an otherwise valid registration.
            return Session(grant.clientId,claims.optString("email"),permission,access,refresh,expiry,emptyList(),subject,scopes,token.getString("id_token"))
        }catch(e:Exception){
            withContext(NonCancellable){runCatchingCancellable{revoke(grant.clientId,refresh)}}
            throw e
        }
    }
    private suspend fun models(access:String):List<Model> =
        call(Request.Builder().url(ChatGptPlanProtocol.RESOURCE+"/models").header("Authorization","Bearer $access").build(),::json)
            .getJSONArray("models").let{rows->(0 until minOf(rows.length(),1000)).mapNotNull{i->
                val item=rows.getJSONObject(i)
                if(item.optString("visibility")!="list")null else Model(item.getString("slug"),item.getString("display_name"),inputModalities(item),modelCapabilities(item))
            }.filter{it.slug.isNotBlank()&&it.name.isNotBlank()}.distinctBy{it.slug}.take(100)}
    /** Caller serializes refresh and atomically persists the replacement before use. */
    suspend fun renew(session:Session):Session {
        check(session.hasCredentials()&&session.permitted)
        if(session.expiresAt-System.currentTimeMillis()>60_000)return session
        val token=call(Request.Builder().url(ChatGptPlanProtocol.ISSUER+"/api/accounts/oauth/token")
            .post(FormBody.Builder().add("grant_type","refresh_token").add("client_id",session.clientId)
                .add("refresh_token",session.renewable()).add("resource",ChatGptPlanProtocol.RESOURCE).build()).build(),::json)
        require(token.getString("token_type").equals("Bearer",true))
        val access=token.getString("access_token");val refresh=token.getString("refresh_token")
        require(access.isNotBlank()&&refresh.isNotBlank())
        val scopes=token.optString("scope",session.scopes)
        return Session(session.clientId,session.email,ChatGptPlanProtocol.permission(scopes),access,refresh,
            System.currentTimeMillis()+token.getLong("expires_in").coerceIn(1,3600)*1000,session.models,
            session.subject,scopes,session.hint())
    }
    suspend fun refreshModels(session:Session):Session=Session(session.clientId,session.email,session.permitted,
        session.bearer(),session.renewable(),session.expiresAt,models(session.bearer()),session.subject,session.scopes,session.hint())
    private suspend fun revoke(client:String,refresh:String){
        if(refresh.isBlank())return
        call(Request.Builder().url(ChatGptPlanProtocol.ISSUER+"/api/accounts/oauth/revoke")
            .post(FormBody.Builder().add("client_id",client).add("token",refresh).add("token_type_hint","refresh_token").build()).build()){Unit}
    }
    suspend fun disconnect(session:Session){revoke(session.clientId,session.renewable())}
    suspend fun test(session:Session,model:String):String {
        require(session.models.any{it.slug==model})
        return respond(session,model,JSONArray().put(JSONObject().put("role","user").put("content","Reply with exactly: Aksara connection verified.")))
    }
    suspend fun respond(session:Session,model:String,input:JSONArray,onDelta:(String)->Unit={}):String {
        require(session.models.any{it.slug==model})
        val turn=respondTurn(session,model,input,onDelta=onDelta)
        if(turn.calls.isNotEmpty()||turn.text.isBlank())throw ChatGptStreamFailure("Unexpected tool call")
        return turn.text
    }
    suspend fun respondTurn(session:Session,model:String,input:JSONArray,tools:JSONArray?=null,effort:String?=null,
                            onDelta:(String)->Unit={}):ChatGptPlanProtocol.Turn =
        respondTurnObserved(session,model,input,tools,effort,onDelta)
    suspend fun respondTurnObserved(session:Session,model:String,input:JSONArray,tools:JSONArray?=null,effort:String?=null,
                            onDelta:(String)->Unit={},onActivity:(String,String)->Unit={_,_->}):ChatGptPlanProtocol.Turn {
        require(session.models.any{it.slug==model})
        val payload=ChatGptPlanProtocol.request(model,input,tools,effort)
        return call(Request.Builder().url(ChatGptPlanProtocol.RESOURCE+"/responses")
            .header("Authorization","Bearer "+session.bearer()).post(payload.toString().toRequestBody("application/json".toMediaType())).build()){response->
            val source=requireNotNull(response.body).source()
            ChatGptPlanProtocol.completedTurnObserved(SseEvents.events(SseEvents.lines(source,MAX_EVENT),MAX_EVENT),onDelta,onActivity)
        }
    }
}
