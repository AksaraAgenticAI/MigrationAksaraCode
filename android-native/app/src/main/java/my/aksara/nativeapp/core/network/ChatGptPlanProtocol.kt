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
    fun request(model:String,input:JSONArray):JSONObject=JSONObject().put("model",model).put("input",input).put("store",false).put("stream",true)
    /** Accept only a real completed Responses text stream. EOF, partial output,
     * failure and unsupported completion never produce verified status. */
    fun completedText(lines:Sequence<String>,onDelta:(String)->Unit={}):String {
        val output=StringBuilder()
        var completed=false
        for(line in lines){
            if(!line.startsWith("data:"))continue
            val data=line.removePrefix("data:").trim()
            if(data=="[DONE]")break
            val event=JSONObject(data)
            when(event.optString("type")){
                "response.output_text.delta"->{val delta=event.optString("delta");output.append(delta);require(output.length<=40000);if(delta.isNotEmpty())onDelta(delta)}
                "response.completed"->{completed=true;break}
                "response.failed","error"->{
                    val detail=event.optJSONObject("response")?.optJSONObject("error")?:event.optJSONObject("error")?:event
                    val failure=ChatGptPlanFailure.parse(200,JSONObject().put("error",detail),"")
                    throw failure
                }
                "response.incomplete"->throw ChatGptStreamFailure("Response incomplete")
            }
        }
        if(!completed)throw ChatGptStreamFailure("Stream ended before completion")
        if(output.isBlank())throw ChatGptStreamFailure("Completed response contained no text")
        return output.toString()
    }
}
