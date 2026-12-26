package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.*
import my.aksara.nativeapp.core.design.appText
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import my.aksara.nativeapp.BuildConfig
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow

/** Session-only credential. Never persisted, included in chat history, or sent to inference. */
internal object DeviceLinkForeground {
    val active=MutableStateFlow(false)
}
/** Device Link exists only on the gateway deployment that carries its function. */
internal object DeviceLinkOrigin {
    private const val HOST="native-gateway--shaifulridhwan-penulispuisigayabebas.netlify.app"
    fun supported(origin:String):Boolean=origin.startsWith("https://")&&runCatching{java.net.URI(origin).host}.getOrNull()==HOST
}
internal class DeviceLinkSession {
    private val client=my.aksara.nativeapp.core.network.SharedHttp.builder().connectTimeout(8,TimeUnit.SECONDS)
        .callTimeout(12,TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build()
    private var token=""
    var remote=false; private set
    var shared=false; private set
    var pending:JSONObject?=null; private set
    fun linked()=token.isNotBlank()
    private fun observe(){
        NativeRuntimeBus.publish("device.link",if(linked())"credential_present" else "unlinked")
        NativeRuntimeBus.publish("device.remote",if(remote)"enabled" else "disabled")
        NativeRuntimeBus.publish("device.shared",if(shared)"enabled" else "disabled")
    }
    suspend fun request(op:String,arg:String="",id:String="",approved:Boolean=false,result:String="",status:String=""):JSONObject =
        withContext(Dispatchers.IO){
            val payload=JSONObject().put("op",op)
            if(op=="pair")payload.put("code",arg) else payload.put("token",token)
            if(op in setOf("remember","forget"))payload.put("arg",arg)
            if(id.isNotBlank())payload.put("id",id)
            if(approved)payload.put("approved",true)
            if(op=="result")payload.put("result",result.take(3000)).put("resultStatus",status)
            val origin=BuildConfig.API_ORIGIN.trimEnd('/')
            require(DeviceLinkOrigin.supported(origin))
            val call=client.newCall(Request.Builder().url(origin+"/.netlify/functions/aksara-device-link")
                .post(payload.toString().toRequestBody("application/json".toMediaType())).build())
            suspendCancellableCoroutine { cont ->
                cont.invokeOnCancellation { call.cancel() }
                call.enqueue(object:Callback{
                    override fun onFailure(call:Call,e:IOException){if(cont.isActive)cont.resumeWith(Result.failure(IOException("Device Link could not be reached.")))}
                    override fun onResponse(call:Call,response:Response){
                        val parsed=runCatching{response.use{r->
                            val data=JSONObject(r.body?.string().orEmpty())
                            if(!r.isSuccessful)throw IOException("Device Link HTTP "+r.code)
                            data
                        }}
                        if(cont.isActive)cont.resumeWith(parsed)
                    }
                })
            }
        }
    suspend fun pair(code:String){
        require(code.matches(Regex("[a-f0-9]{64}")))
        val next=request("pair",code).optString("token")
        require(next.matches(Regex("[a-f0-9]{64}")))
        token=next;remote=false;shared=false;pending=null;observe()
    }
    suspend fun enableRemote(){check(linked()&&DeviceLinkForeground.active.value);request("remote_on");remote=true;observe()}
    fun pause(){remote=false;pending=null;observe()}
    suspend fun disableRemote(){pause();if(linked())request("remote_off")}
    fun clearLocal(){pause();shared=false;token="";observe()}
    suspend fun unlink(){if(linked())request("unlink");clearLocal()}
    suspend fun enableShared(){check(linked());request("shared_on");shared=true;observe()}
    suspend fun disableShared(){shared=false;observe();if(linked())request("shared_off")}
    fun stopShared(){shared=false;observe()}
    suspend fun notes():String{
        if(!shared||!linked())return ""
        val r=request("shared")
        if(!r.optBoolean("enabled")){shared=false;observe();return ""}
        return r.optString("notes").take(8000)
    }
    suspend fun poll():JSONObject?{
        if(!remote||!DeviceLinkForeground.active.value)return null
        pending=request("poll").optJSONObject("job")
        return pending
    }
    suspend fun execute(job:JSONObject,approved:Boolean,bridge:AksaraNativeSystemBridge):String{
        check(remote&&DeviceLinkForeground.active.value)
        val id=job.optString("id");val name=job.optString("tool");val arg=job.optString("arg")
        val tool=when(name){
            "monitor"->NativeToolRouter.Tool.MONITOR;"linux"->NativeToolRouter.Tool.LINUX
            "registry"->NativeToolRouter.Tool.REGISTRY;"commit"->NativeToolRouter.Tool.COMMIT
            "crypto"->NativeToolRouter.Tool.CRYPTO;"studio"->NativeToolRouter.Tool.STUDIO
            "weather"->NativeToolRouter.Tool.WEATHER;"forecast"->NativeToolRouter.Tool.FORECAST
            "prayer"->NativeToolRouter.Tool.PRAYER;"explorer"->NativeToolRouter.Tool.EXPLORER
            "research"->NativeToolRouter.Tool.RESEARCH;"generate"->NativeToolRouter.Tool.STUDIO_GENERATE
            "probe"->NativeToolRouter.Tool.LINUX_PROBE;else->error("Tool is not recognised")
        }
        val requires=name in setOf("weather","forecast","prayer","explorer","research","generate","probe")
        check(!requires||approved)
        check(arg.length<=240)
        check(when(name){
            "monitor","registry","commit","studio","weather","prayer"->arg.isBlank()
            "linux"->arg.isBlank()||arg.matches(Regex("(?:all:[1-9][0-9]?|[a-z0-9+,-]{1,80})"))
            "crypto"->arg.isBlank()||arg.matches(Regex("(BTC|ETH|SOL)(,(BTC|ETH|SOL)){0,2}"))
            "forecast"->arg in setOf("","hari","esok","petang","malam","minggu")
            "explorer"->arg in setOf("","py","csv")
            "research","generate"->arg.isNotBlank()
            "probe"->NativeLinuxProbe.supported(arg)
            else->false
        })
        if(name=="probe")check(NativeLinuxProbe.supported(arg))
        check(request("claim",id=id,approved=approved).optBoolean("claimed"))
        pending=null
        check(remote&&DeviceLinkForeground.active.value)
        val actual=if(name=="crypto"&&arg.isBlank())"BTC,ETH,SOL" else arg
        val outcome=bridge.execute(NativeToolRouter.Request(tool,actual,true))
        check(remote&&DeviceLinkForeground.active.value)
        val status=when(outcome.researchStatus){"native_observation","research_findings"->"ok";"native_unavailable"->"unavailable";else->"partial"}
        request("result",id=id,result=outcome.reply.take(2600)+outcome.sources.take(3).joinToString(""){"\n"+it.second},status=status)
        return "Remote "+name+" · "+status+appText(" · the result is in Telegram."," · hasil tersedia melalui Telegram.")
    }
}
