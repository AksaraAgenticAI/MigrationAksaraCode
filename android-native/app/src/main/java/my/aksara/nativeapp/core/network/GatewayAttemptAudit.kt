package my.aksara.nativeapp.core.network

import org.json.JSONObject

/** Request-local transport metadata only. A gateway attempt never establishes
 * completed provider/model attribution. No prompt, body, URL path or credential is retained. */
internal class GatewayAttemptAudit(
    private val host:String,private val requestId:String,private val callMs:Long,private val readMs:Long,
    private val expectedRuntime:String="netlify"
){
    var phase="dispatch"
    var headersMs:Long?=null
    var http:Int?=null
    var correlated=false
    var firstDeltaMs:Long?=null
    var lastDeltaMs:Long?=null
    var lastFrameMs:Long?=null
    private val remote=linkedMapOf<String,String>()
    private val attempted=linkedMapOf<String,String>()

    /** An echoed header AND the exact HTTP UUID are necessary to trust gateway timing.
     * Only the caller's exact stream route selects the expected runtime;
     * production cannot accept preview or Function metadata. */
    fun accept(frame:JSONObject?):Boolean{
        if(!correlated||frame==null||frame.optString("requestId")!=requestId||frame.optString("runtime")!=expectedRuntime)return false
        remote["Gateway runtime"]=expectedRuntime
        val revision=frame.optString("versionId")
        // Netlify's deployment ID is normally 24 hexadecimal characters. Admit
        // only bounded identifier characters; never accept URL, path, or free-form text.
        if(revision.length in 8..64&&revision.all{it in 'a'..'z'||it in 'A'..'Z'||it in '0'..'9'||it=='-'||it=='_'})
            remote["Gateway deployment ID"]=revision
        val commit=frame.optString("deploymentRevision")
        if(commit.length==40&&commit.all{it in '0'..'9'||it in 'a'..'f'})
            remote["Gateway deployment revision"]=commit
        val remoteLimitMs=if(expectedRuntime=="netlify-server"||expectedRuntime=="netlify-server-preview")1_800_000.0 else 60_000.0
        // Voice telemetry describes the current observed ILMU attempt. An omitted timing
        // after a provider fallback must clear an earlier attempt's timing, not misattribute it.
        if(frame.has("upstreamDispatchCount")){
            remote.remove("Gateway admission ms")
            remote.remove("Provider first text ms")
            remote.remove("Provider completion ms")
            remote.remove("Provider dispatch count")
        }
        for((key,label) in fields){
            val value=(frame.opt(key) as? Number)?.toDouble()?:continue
            if(value.isFinite()&&value%1==0.0&&value in 0.0..remoteLimitMs)remote[label]=value.toLong().toString()
        }
        // Count is a dimensionless integer, not an elapsed-time field.
        (frame.opt("upstreamDispatchCount") as? Number)?.toDouble()?.takeIf{
            it.isFinite()&&it%1==0.0&&it in 0.0..1024.0
        }?.let{remote["Provider dispatch count"]=it.toLong().toString()}
        if(frame.optString("attemptProvider")=="ilmu"&&frame.optString("attemptModel") in ilmuModels){
            attempted["Gateway attempted provider"]="ilmu"
            attempted["Gateway attempted model"]=frame.optString("attemptModel")
        }
        return true
    }

    fun attempt(elapsedMs:Long):Map<String,String> = buildMap{
        put("Gateway attempt endpoint",host)
        put("Gateway attempt request ID",requestId)
        put("Gateway attempt phase",phase)
        put("Gateway attempt elapsed ms",elapsedMs.toString())
        put("Gateway attempt correlated",correlated.toString())
        if(callMs>0)put("Android HTTP deadline ms",callMs.toString())
        if(readMs>0)put("Android HTTP idle timeout ms",readMs.toString())
        http?.let{put("Gateway attempt HTTP",it.toString())}
        headersMs?.let{put("Gateway attempt headers ms",it.toString())}
        firstDeltaMs?.let{put("Gateway attempt first delta ms",it.toString())}
        lastDeltaMs?.let{put("Gateway attempt last delta ms",it.toString())}
        lastFrameMs?.let{put("Gateway attempt last frame ms",it.toString())}
        remote.forEach{(key,value)->put(key.replace("Gateway ","Gateway attempt ").replace("Provider ","Provider attempt "),value)}
        putAll(attempted)
    }

    fun completed(elapsedMs:Long):Map<String,String> = attempt(elapsedMs)+remote+mapOf(
        "Gateway endpoint" to host,"Gateway request ID" to requestId,
        "Gateway request correlated" to correlated.toString(),"Gateway HTTP elapsed ms" to elapsedMs.toString())

    companion object{
        private val fields=mapOf("envelopeMs" to "Gateway envelope ms","streamBudgetMs" to "Gateway stream budget ms",
            "inferenceBudgetMs" to "Gateway inference deadline ms","providerRemainingMs" to "Provider remaining deadline ms",
            "elapsedMs" to "Gateway elapsed ms",
            "gatewayAdmissionMs" to "Gateway admission ms",
            "upstreamFirstTextMs" to "Provider first text ms",
            "upstreamCompleteMs" to "Provider completion ms")
        private val ilmuModels=setOf("ilmu-glm-5.3-flash","ilmu-mini-v3.3","ilmu-nemo-nano")
    }
}
