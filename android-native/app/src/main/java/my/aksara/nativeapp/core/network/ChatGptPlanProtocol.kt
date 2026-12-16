package my.aksara.nativeapp.core.network

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.RSAPublicKeySpec
import java.math.BigInteger
import java.util.Base64
import org.json.JSONObject
import org.json.JSONArray

/** Official OSS SIWC protocol. No ChatGPT web session or third-party client credentials. */
internal object ChatGptPlanProtocol {
    const val ISSUER="https://auth.openai.com"
    const val RESOURCE="https://api.openai.com/v1"
    const val DYNAMIC="dynamic_agent_client"
    const val PERMISSION="chatgpt.tokens.use.direct"
    const val SCOPES="openid profile email offline_access resource.invoke chatgpt.tokens.use.direct"
    const val CALLBACK="/auth/callback"
    private val random=SecureRandom()
    private fun encoded(bytes:ByteArray)=Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    private fun decoded(value:String)=Base64.getUrlDecoder().decode(value)
    private fun secret()=encoded(ByteArray(32).also(random::nextBytes))
    data class Attempt(val state:String,val nonce:String,val verifier:String,val redirect:String,val clientId:String){
        override fun toString()="[SIWC attempt redacted]"
    }
    data class Grant(val code:String,val clientId:String){
        override fun toString()="[SIWC grant redacted]"
    }
    fun attempt(port:Int,clientId:String=DYNAMIC):Attempt {
        require(port in 1..65535)
        require(clientId==DYNAMIC||validClient(clientId))
        return Attempt(secret(),secret(),secret(),"http://127.0.0.1:$port$CALLBACK",clientId)
    }
    fun challenge(verifier:String)=encoded(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))
    private fun encode(value:String)=URLEncoder.encode(value,StandardCharsets.UTF_8.name())
    private fun decode(value:String)=URLDecoder.decode(value,StandardCharsets.UTF_8.name())
    private fun validClient(value:String)=value.matches(Regex("oaiapp_[A-Za-z0-9_-]{1,200}"))
    fun authorization(a:Attempt,host:String,idHint:String?=null,reconsent:Boolean=false):String {
        require(host.startsWith("urn:uuid:"))
        val args=linkedMapOf("client_id" to a.clientId,"ext_agent_host_id" to host,
            "response_type" to "code","redirect_uri" to a.redirect,"scope" to SCOPES,"resource" to RESOURCE,
            "state" to a.state,"nonce" to a.nonce,"code_challenge_method" to "S256","code_challenge" to challenge(a.verifier))
        if(a.clientId==DYNAMIC)args["agent_name_hint"]="Aksara A.I"
        else if(!idHint.isNullOrBlank())args["id_token_hint"]=idHint
        if(reconsent&&a.clientId!=DYNAMIC)args["prompt"]="consent"
        return ISSUER+"/api/accounts/authorize?"+args.entries.joinToString("&"){encode(it.key)+"="+encode(it.value)}
    }
    /** Invalid or unrelated callbacks are ignored; a matched OAuth denial ends the attempt. */
    fun callback(target:String,a:Attempt):Grant? {
        if(target.length>16384)return null
        val uri=runCatching{URI(target)}.getOrNull()?:return null
        if(uri.isAbsolute||uri.rawAuthority!=null||uri.rawPath!=CALLBACK||uri.rawFragment!=null)return null
        val query=linkedMapOf<String,String>()
        try{
            for(pair in uri.rawQuery.orEmpty().split('&')){
                val i=pair.indexOf('=')
                if(i<1)return null
                val key=decode(pair.substring(0,i))
                if(query.put(key,decode(pair.substring(i+1)))!=null)return null
            }
        }catch(_:IllegalArgumentException){return null}
        if(!MessageDigest.isEqual(query["state"].orEmpty().toByteArray(),a.state.toByteArray()))return null
        if(query.containsKey("error"))throw IllegalStateException("Sign-in denied")
        val code=query["code"]?.takeIf{it.isNotBlank()&&it.length<=8192}?:return null
        val client=query["client_id"]?:a.clientId
        if(!validClient(client)||a.clientId!=DYNAMIC&&client!=a.clientId)return null
        return Grant(code,client)
    }
    fun permission(scopes:String)=scopes.split(Regex("\\s+")).toSet().containsAll(setOf(PERMISSION,"resource.invoke"))
    /** Validate ID-token signature and identity binding before accepting any credential. */
    fun identity(jwt:String,jwks:JSONObject,client:String,nonce:String,now:Long):JSONObject {
        require(validClient(client)&&jwt.length in 1..65536)
        val parts=jwt.split('.');require(parts.size==3)
        val header=JSONObject(String(decoded(parts[0]),Charsets.UTF_8))
        require(header.optString("alg")=="RS256"&&!header.has("crit"))
        val kid=header.getString("kid");require(kid.isNotBlank())
        val keys=jwks.getJSONArray("keys")
        val key=(0 until keys.length()).map{keys.getJSONObject(it)}.single{
            it.optString("kid")==kid&&it.optString("kty")=="RSA"&&
            it.optString("use","sig")=="sig"&&it.optString("alg","RS256")=="RS256"
        }
        val n=BigInteger(1,decoded(key.getString("n")));val e=BigInteger(1,decoded(key.getString("e")))
        require(n.bitLength()>=2048&&e.signum()>0)
        val publicKey=KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(n,e))
        val valid=Signature.getInstance("SHA256withRSA").run{
            initVerify(publicKey);update((parts[0]+"."+parts[1]).toByteArray(Charsets.US_ASCII));verify(decoded(parts[2]))
        }
        require(valid)
        val claims=JSONObject(String(decoded(parts[1]),Charsets.UTF_8))
        val audience=when(val value=claims.get("aud")){
            is String->listOf(value)
            is JSONArray->(0 until value.length()).map{value.getString(it)}
            else->emptyList()
        }
        require(claims.getString("iss")==ISSUER&&client in audience)
        require((audience.size==1&&!claims.has("azp"))||claims.optString("azp")==client)
        require(claims.getLong("exp")>now&&claims.getLong("iat")<=now+60&&claims.optLong("nbf",0)<=now+60)
        require(MessageDigest.isEqual(claims.getString("nonce").toByteArray(),nonce.toByteArray()))
        require(claims.getString("sub").isNotBlank())
        return claims
    }
    fun validateAccessBinding(claims:JSONObject,access:String){
        val expected=claims.optString("at_hash")
        if(expected.isNotBlank()){
            val digest=MessageDigest.getInstance("SHA-256").digest(access.toByteArray(Charsets.US_ASCII))
            require(MessageDigest.isEqual(expected.toByteArray(),encoded(digest.copyOfRange(0,16)).toByteArray()))
        }
    }
    fun request(model:String,input:JSONArray,tools:JSONArray?=null,effort:String?=null):JSONObject=
        JSONObject().put("model",model).put("input",input).put("store",false).put("stream",true).apply{
            if(tools!=null&&tools.length()>0){
                put("tools",tools)
                put("parallel_tool_calls",false)
                if((0 until tools.length()).any{tools.getJSONObject(it).optString("type")=="namespace"})
                    put("include",JSONArray().put("reasoning.encrypted_content"))
            }
            if(effort in setOf("low","medium","high"))put("reasoning",JSONObject().put("effort",effort))
        }

    data class ToolCall(val id:String,val namespace:String,val name:String,val type:String,val input:String){
        fun result(text:String):JSONObject=JSONObject()
            .put("type",if(type=="function_call")"function_call_output" else "custom_tool_call_output")
            .put("call_id",id).put("output",text).apply{if(this@ToolCall.type=="function_call"){put("namespace",namespace);put("name",name)}}
    }
    data class Turn(val text:String,val output:JSONArray,val calls:List<ToolCall>,val sources:List<Pair<String,String>>,val webCompleted:Boolean,
                    val usage:Map<String,Int> = emptyMap(),val localTools:List<String> = emptyList(),
                    val usageCalls:Int?=null,val usageReportedCalls:Int?=null){
        fun providerUsage():ProviderUsage? {
            val calls=usageCalls?:1
            val reported=usageReportedCalls?:if(usage.isEmpty())0 else 1
            if(usage.isEmpty()&&usageCalls==null)return null
            fun count(key:String)=usage[key]?.toLong()
            return ProviderUsage(count("input_tokens"),count("output_tokens"),count("total_tokens"),
                reasoning=count("reasoning_tokens"),cachedInput=count("cached_tokens"),calls=calls,reportedCalls=reported)
        }
    }

    fun completedText(lines:Sequence<String>,onDelta:(String)->Unit={}):String {
        val turn=completedTurn(lines,onDelta)
        if(turn.calls.isNotEmpty()||turn.text.isBlank())throw ChatGptStreamFailure("Completed response contained no final text")
        return turn.text
    }

    /** Completed items, not streaming argument fragments, are execution authority. */
    private fun toolCall(item:JSONObject):ToolCall{
        val type=item.getString("type")
        val id=item.getString("call_id")
        val namespace=item.optString("namespace")
        val name=item.getString("name")
        val value=item.getString(if(type=="function_call")"arguments" else "input")
        require(id.matches(Regex("[A-Za-z0-9_-]{1,64}"))&&namespace.matches(Regex("[A-Za-z0-9_-]{1,128}"))&&
            name.matches(Regex("[A-Za-z0-9_-]{1,128}"))&&value.length<=12000)
        require(item.optString("status","completed")=="completed")
        require(!item.optBoolean("async")&&(item.optJSONObject("caller")?.optString("type")?:"direct")=="direct")
        return ToolCall(id,namespace,name,type,value)
    }

    fun completedTurn(lines:Sequence<String>,onDelta:(String)->Unit={}):Turn =
        completedTurnObserved(lines,onDelta)
    /** Only typed, provider-reported live web events; no prompt-derived progress. */
    fun completedTurnObserved(lines:Sequence<String>,onDelta:(String)->Unit={},onActivity:(String,String)->Unit={_,_->}):Turn {
        val output=StringBuilder()
        var completed=false
        var items=JSONArray()
        var events=0
        var usage:Map<String,Int> = emptyMap()
        for(line in lines){
            if(!line.startsWith("data:"))continue
            val data=line.removePrefix("data:").trim()
            if(data=="[DONE]")break
            require(++events<=100000&&data.length<=262144)
            val event=JSONObject(data)
            when(event.optString("type")){
                "response.web_search_call.searching"->onActivity("web.search","running")
                "response.web_search_call.completed"->{onActivity("web.search","returned");onActivity("web.page.open","returned")}
                "response.output_item.added"->{
                    val item=event.optJSONObject("item")
                    if(item?.optString("type")=="web_search_call"&&item.optString("status")=="in_progress"&&item.optJSONObject("action")?.optString("type")=="open_page")
                        onActivity("web.page.open","running")
                }
                "response.output_text.delta"->{val delta=event.optString("delta");output.append(delta);require(output.length<=my.aksara.nativeapp.core.storage.SESSION_MESSAGE_MAX_CHARS);if(delta.isNotEmpty())onDelta(delta)}
                "response.completed"->{
                    onActivity("web.search","returned");onActivity("web.page.open","returned")
                    val response=event.optJSONObject("response")
                    require(response==null||response.optString("status","completed")=="completed")
                    items=response?.optJSONArray("output")?:JSONArray()
                    usage=response?.optJSONObject("usage")?.let{u->
                        buildMap {
                            fun count(row:JSONObject?,key:String):Int?=(row?.opt(key) as? Number)?.toDouble()?.takeIf{it.isFinite()&&it in 0.0..1_000_000_000.0&&it%1==0.0}?.toInt()
                            for(key in listOf("input_tokens","output_tokens","total_tokens"))
                                count(u,key)?.let{put(key,it)}
                            count(u.optJSONObject("output_tokens_details"),"reasoning_tokens")?.let{put("reasoning_tokens",it)}
                            count(u.optJSONObject("input_tokens_details"),"cached_tokens")?.let{put("cached_tokens",it)}
                        }
                    }.orEmpty()
                    completed=true;break
                }
                "response.failed","error"->{
                    val detail=event.optJSONObject("response")?.optJSONObject("error")?:event.optJSONObject("error")?:event
                    val failure=ChatGptPlanFailure.parse(200,JSONObject().put("error",detail),"")
                    throw failure
                }
                "response.incomplete"->throw ChatGptStreamFailure("Response incomplete")
            }
        }
        if(!completed)throw ChatGptStreamFailure("Stream ended before completion")
        require(items.length()<=64&&items.toString().length<=240000)
        val calls=mutableListOf<ToolCall>()
        val sources=linkedMapOf<String,String>()
        var web=false
        val finalText=StringBuilder()
        for(i in 0 until items.length()){
            val item=items.getJSONObject(i)
            when(item.optString("type")){
                "function_call","custom_tool_call"->calls.add(toolCall(item))
                "web_search_call"->if(item.optString("status")=="completed")web=true
                "message"->{
                    val parts=item.optJSONArray("content")?:JSONArray()
                    for(j in 0 until parts.length()){
                        val part=parts.getJSONObject(j)
                        if(part.optString("type")!="output_text")continue
                        finalText.append(part.optString("text"))
                        val annotations=part.optJSONArray("annotations")?:JSONArray()
                        for(k in 0 until annotations.length()){
                            val ann=annotations.getJSONObject(k)
                            if(ann.optString("type")!="url_citation")continue
                            val url=ann.optString("url")
                            val parsed=runCatching{java.net.URI(url)}.getOrNull()
                            if(parsed?.scheme=="https"&&!parsed?.host.isNullOrBlank()&&parsed?.userInfo==null&&url.length<=2048&&sources.size<20)
                                sources[url]=ann.optString("title").take(300).ifBlank{url}
                        }
                    }
                }
                "reasoning"->Unit
                else->throw ChatGptStreamFailure("Unsupported response output")
            }
        }
        require(calls.size<=4&&calls.map{it.id}.distinct().size==calls.size)
        val text=finalText.toString().ifBlank{output.toString()}
        require(text.length<=my.aksara.nativeapp.core.storage.SESSION_MESSAGE_MAX_CHARS)
        if(text.isBlank()&&calls.isEmpty())throw ChatGptStreamFailure("Completed response contained no text or tool call")
        return Turn(text,items,calls,sources.map{(url,title)->title to url},web,usage)
    }
}
