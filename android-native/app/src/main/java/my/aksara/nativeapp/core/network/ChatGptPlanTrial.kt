package my.aksara.nativeapp.core.network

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

/** Device-local, user-initiated trial of the official OSS flow. Trial tokens are
 * never persisted, sent to the gateway, logged or used for Main Chat routing. */
internal object ChatGptPlanTrial {
    private val http=OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).connectTimeout(15,TimeUnit.SECONDS).readTimeout(90,TimeUnit.SECONDS)
        .callTimeout(100,TimeUnit.SECONDS).build()
    private val hostLock=Any()
    data class Model(val slug:String,val name:String)
    class Session internal constructor(val clientId:String,val email:String,val permitted:Boolean,
        private val access:String,private val refresh:String,val expiresAt:Long,val models:List<Model>){
        internal fun bearer():String{check(permitted&&System.currentTimeMillis()<expiresAt);return access}
        internal fun renewable()=refresh
        override fun toString()="[SIWC trial session redacted]"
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
        repeat(limit){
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
        val call=http.newCall(request)
        cont.invokeOnCancellation{call.cancel()}
        call.enqueue(object:Callback{
            override fun onFailure(call:Call,e:java.io.IOException){if(cont.isActive)cont.resumeWithException(IllegalStateException("OpenAI connection failed"))}
            override fun onResponse(call:Call,response:Response){
                try{
                    val value=response.use{r->check(r.isSuccessful){"OpenAI HTTP "+r.code};read(r)}
                    if(cont.isActive)cont.resume(value)
                }catch(_:Exception){if(cont.isActive)cont.resumeWithException(IllegalStateException("OpenAI request failed"))}
            }
        })
    }
    private fun json(r:Response):JSONObject {
        val source=requireNotNull(r.body).source()
        require(!source.request(1_048_577L)){"Response too large"}
        return JSONObject(source.readUtf8())
    }
    suspend fun signIn(context:Context,openBrowser:(String)->Unit,phase:(String)->Unit):Session {
        val host=withContext(Dispatchers.IO){host(context.applicationContext)}
        val server=withContext(Dispatchers.IO){ServerSocket(0,4,InetAddress.getByName("127.0.0.1")).apply{soTimeout=750}}
        val attempt=ChatGptPlanProtocol.attempt(server.localPort)
        val grant=try{
            phase("signing-in")
            openBrowser(ChatGptPlanProtocol.authorization(attempt,host))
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
            val permission=ChatGptPlanProtocol.permission(token.getString("scope"))
            require(token.getString("token_type").equals("Bearer",true))
            val access=token.getString("access_token")
            require(access.isNotBlank())
            val expiry=System.currentTimeMillis()+token.getLong("expires_in").coerceIn(1,3600)*1000
            phase("models")
            val models=if(permission)call(Request.Builder().url(ChatGptPlanProtocol.RESOURCE+"/models").header("Authorization","Bearer $access").build(),::json)
                .getJSONArray("models").let{rows->(0 until rows.length()).mapNotNull{i->
                    val item=rows.getJSONObject(i)
                    if(item.optString("visibility")!="list")null else Model(item.getString("slug"),item.getString("display_name"))
                }.filter{it.slug.isNotBlank()&&it.name.isNotBlank()}.distinctBy{it.slug}.take(100)} else emptyList()
            return Session(grant.clientId,claims.optString("email"),permission,access,refresh,expiry,models)
        }catch(e:Exception){
            withContext(NonCancellable){runCatching{revoke(grant.clientId,refresh)}}
            throw e
        }
    }
    private suspend fun revoke(client:String,refresh:String){
        if(refresh.isBlank())return
        call(Request.Builder().url(ChatGptPlanProtocol.ISSUER+"/api/accounts/oauth/revoke")
            .post(FormBody.Builder().add("client_id",client).add("token",refresh).add("token_type_hint","refresh_token").build()).build()){Unit}
    }
    suspend fun disconnect(session:Session){revoke(session.clientId,session.renewable())}
    suspend fun test(session:Session,model:String):String {
        require(session.models.any{it.slug==model})
        val payload=ChatGptPlanProtocol.request(model,JSONArray().put(JSONObject().put("role","user").put("content","Reply with exactly: Aksara connection verified.")))
        return call(Request.Builder().url(ChatGptPlanProtocol.RESOURCE+"/responses")
            .header("Authorization","Bearer "+session.bearer()).post(payload.toString().toRequestBody("application/json".toMediaType())).build()){response->
            val source=requireNotNull(response.body).source()
            val output=StringBuilder();var completed=false
            while(!source.exhausted()){
                val line=source.readUtf8LineStrict(262144L)
                if(!line.startsWith("data:"))continue
                val data=line.removePrefix("data:").trim()
                if(data=="[DONE]")break
                val event=JSONObject(data)
                when(event.optString("type")){
                    "response.output_text.delta"->{output.append(event.optString("delta"));require(output.length<=16384)}
                    "response.completed"->{completed=true;break}
                    "response.failed","response.incomplete","error"->error("Response did not complete")
                }
            }
            check(completed&&output.isNotBlank()){"Response did not complete"}
            output.toString()
        }
    }
}
