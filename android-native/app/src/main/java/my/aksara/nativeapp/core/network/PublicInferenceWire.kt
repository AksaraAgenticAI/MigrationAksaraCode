package my.aksara.nativeapp.core.network

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import my.aksara.nativeapp.core.storage.SESSION_MESSAGE_MAX_CHARS
import okhttp3.Call
import okhttp3.Callback
import okhttp3.EventListener
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/**
 * A route definitely produced nothing: it was unreachable, refused the request, or reported failure before any
 * text. Only this failure may be answered by another route. Everything else is uncertain and is never replayed.
 */
internal class RouteRefused(val status:Int?,val reason:String,val retryAfterSeconds:Long?=null):IOException(
    if(status==null)"The route could not be reached." else "The route refused the request (HTTP $status).")

/** Android-to-public-endpoint HTTP for the OpenAI-compatible chat protocol. */
internal class PublicInferenceWire(base:OkHttpClient=SharedHttp.base){
    private class Dispatch{@Volatile var sent=false}
    /** The call in flight; Stop reaches whichever address is being used, including one opened after Stop. */
    private class Active{
        private var call:Call?=null
        private var closed=false
        @Synchronized fun set(next:Call){call=next;if(closed)next.cancel()}
        @Synchronized fun close(){closed=true;call?.cancel()}
    }
    private val jsonType="application/json".toMediaType()
    private val client=base.newBuilder()
        .eventListenerFactory{call->object:EventListener(){
            override fun requestHeadersStart(call:Call){call.request().tag(Dispatch::class.java)?.sent=true}
        }}
        .connectTimeout(10,TimeUnit.SECONDS).readTimeout(120,TimeUnit.SECONDS).writeTimeout(30,TimeUnit.SECONDS)
        // A healthy stream has no total deadline; inactivity and Stop bound it.
        .callTimeout(0,TimeUnit.SECONDS)
        .retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false).build()
    private val metadataClient=client.newBuilder().readTimeout(15,TimeUnit.SECONDS).callTimeout(20,TimeUnit.SECONDS).build()

    /** One completed turn. [text] is what the user may see. */
    class Turn(val text:String,val model:String,val truncated:Boolean,val usage:ProviderUsage?,val tools:ProviderToolCalls,
        /** Set when the endpoint said this request used up its allowance: seconds until the next one. */
        val spentForSeconds:Long?=null)

    fun request(provider:PublicProviderCatalog.Provider,model:PublicProviderCatalog.Model,system:String,turns:JSONArray,
                images:List<PersonalInferenceWire.ImageInput> = emptyList(),actions:List<String> = emptyList(),
                assets:List<Pair<String,String>> = emptyList(),connectors:List<Pair<String,String>> = emptyList(),outputTokens:Int?=null):Request{
        require(PersonalProviderCatalog.validModel(model.id)&&(images.isEmpty()||model.vision))
        val messages=JSONArray().put(JSONObject().put("role","system").put("content",system))
        for(i in 0 until turns.length()){
            val row=turns.getJSONObject(i)
            if(i==turns.length()-1&&images.isNotEmpty()){
                val parts=JSONArray().put(JSONObject().put("type","text").put("text",row.getString("content")))
                images.forEach{parts.put(JSONObject().put("type","image_url").put("image_url",JSONObject().put("url","data:"+it.mime+";base64,"+it.data)))}
                messages.put(JSONObject().put("role","user").put("content",parts))
            }else messages.put(row)
        }
        val body=JSONObject().put("model",model.id).put("messages",messages).put("stream",true)
        listOfNotNull(outputTokens,provider.maxOutputTokens?.let{cap->minOf(cap,model.outputTokens?:cap)}).minOrNull()?.let{body.put("max_tokens",it)}
        if(actions.isNotEmpty())PersonalToolSelection.applyActions(body,PublicProviderCatalog.WIRE,actions,assets,connectors)
        return build(provider,body)
    }
    private fun headers(builder:Request.Builder,provider:PublicProviderCatalog.Provider)=builder.apply{
        provider.publicBearer?.let{header("Authorization","Bearer $it")}
        provider.headers.forEach{(name,value)->header(name,value)}
    }
    private fun build(provider:PublicProviderCatalog.Provider,body:JSONObject):Request=
        headers(Request.Builder().url(provider.base+"/chat/completions").header("Accept","text/event-stream, application/json"),provider)
            .post(body.toString().toRequestBody(jsonType)).build()
    /** The same conversation plus the proposal and Android's results. */
    fun continued(previous:Request,replay:JSONObject,observations:List<NativeActionTurn.Observation>,last:Boolean)=
        PersonalInferenceWire.continuation(previous,PublicProviderCatalog.WIRE,replay,observations,last)
    fun continuedText(previous:Request,assistant:String,user:String)=
        PersonalInferenceWire.textContinuation(previous,PublicProviderCatalog.WIRE,assistant,user)

    fun stream(provider:PublicProviderCatalog.Provider,request:Request,done:(Turn)->ChatEvent.Done):Flow<ChatEvent> = callbackFlow{
        val active=Active()
        val worker=launch(Dispatchers.IO){
            try{
                open(provider,request,active).use{response->
                    ProviderTelemetry.http(provider.id,response)
                    if(!response.isSuccessful)throw refusal(response)
                    val turn=if(response.header("Content-Type").orEmpty().contains("text/event-stream",true))
                        readEvents(response){send(ChatEvent.Delta(it))}
                    else readBuffered(response).also{if(it.text.isNotEmpty())send(ChatEvent.Delta(it.text))}
                    send(done(turn))
                }
                close()
            }catch(e:CancellationException){throw e}
            catch(e:Exception){close(if(e is IOException)e else IOException("The provider returned an unreadable answer.",e))}
        }
        awaitClose{active.close();worker.cancel()}
    }.flowOn(Dispatchers.IO)

    /** Open the exchange. The alternate address is tried only when nothing was ever sent to the first one. */
    private fun open(provider:PublicProviderCatalog.Provider,request:Request,active:Active):Response{
        fun attempt(target:Request):Response{
            val dispatch=Dispatch()
            val call=client.newCall(target.newBuilder().tag(Dispatch::class.java,dispatch).build())
            active.set(call)
            return try{call.execute()}catch(e:IOException){if(!dispatch.sent&&!call.isCanceled())throw RouteRefused(null,"unreachable") else throw e}
        }
        return try{attempt(request)}catch(e:RouteRefused){
            val alternate=provider.alternateBase?:throw e
            attempt(request.newBuilder().url(request.url.toString().replaceFirst(provider.base,alternate)).build())
        }
    }
    private suspend fun readEvents(response:Response,emit:suspend (String)->Unit):Turn{
        val source=response.body?.source()?:throw IOException("Empty provider response")
        val decoder=PersonalSseDecoder(PublicProviderCatalog.WIRE)
        val visible=ReasoningFilter()
        val text=StringBuilder()
        suspend fun show(raw:String){val value=if(text.isEmpty())raw.trimStart() else raw;if(value.isNotEmpty()){text.append(value);emit(value)}}
        // Several compatible servers close with the terminal marker alone, without a finish reason.
        var closed=false
        SseEvents.read(source,{decoder.terminal||closed}){event->
            if(event.trim()=="[DONE]"&&!decoder.finishSeen){closed=true;return@read}
            // An explicit failure report before any text is a refusal, not an interrupted answer.
            if(text.isEmpty()&&decoder.tools.calls.isEmpty()&&event.startsWith("{"))
                JSONObject(event).let{row->if(row.has("error")&&!row.isNull("error"))throw errorRefusal(row)}
            show(visible.accept(decoder.accept(event)))
        }
        show(visible.finish())
        if(!decoder.terminal&&!decoder.finishSeen&&!closed)throw IOException(StreamEnd.message(text.isNotEmpty()))
        if(text.isBlank()&&decoder.tools.calls.isEmpty())throw RouteRefused(502,"empty_answer")
        return Turn(text.toString(),decoder.model,decoder.truncated,decoder.usage,decoder.tools,spent(response))
    }
    /** Some endpoints ignore `stream` and answer with one JSON document. */
    private fun readBuffered(response:Response):Turn{
        val data=try{JSONObject(response.body?.boundedText(4_000_000).orEmpty())}
            catch(e:org.json.JSONException){throw IOException("The provider returned an unreadable answer.",e)}
        if(data.has("error")&&!data.isNull("error"))throw errorRefusal(data)
        val choice=data.optJSONArray("choices")?.optJSONObject(0)?:throw RouteRefused(502,"empty_answer")
        val tools=ProviderToolCalls.fromResponse(PublicProviderCatalog.WIRE,data)
        val filter=ReasoningFilter()
        val text=(filter.accept((choice.optJSONObject("message")?.opt("content") as? String).orEmpty())+filter.finish()).trim()
        if(text.isEmpty()&&tools.calls.isEmpty())throw RouteRefused(502,"empty_answer")
        if(text.length>SESSION_MESSAGE_MAX_CHARS)throw IOException("Local archive output limit reached")
        return Turn(text,data.optString("model").takeIf{PersonalProviderCatalog.validModel(it)}.orEmpty(),
            choice.optString("finish_reason") in setOf("length","max_tokens"),ProviderUsage.fromProvider(PublicProviderCatalog.WIRE,data),tools,spent(response))
    }
    private fun errorRefusal(row:JSONObject):RouteRefused{
        val code=row.optJSONObject("error")?.let{it.opt("status")?:it.opt("code")}?.toString()?.toIntOrNull()?.takeIf{it in 400..599}
        return RouteRefused(code?:502,"provider_error",ChatFailurePolicy.retrySeconds(row.optJSONObject("error")?.opt("retry_after")?.toString()))
    }
    private fun refusal(response:Response):RouteRefused{
        // Only the status and timing headers are used; the body may echo the request and is not kept.
        val retry=retryAfter(response)?:if(response.code==429)spent(response) else null
        return RouteRefused(response.code,if(response.code==429)"rate_limit" else "http_"+response.code,retry)
    }
    private fun retryAfter(response:Response)=response.header("Retry-After")?.trim()?.toLongOrNull()?.takeIf{it>0}?.coerceAtMost(MAX_WAIT_SECONDS)
        ?:ChatFailurePolicy.retrySeconds(response.header("Retry-After"))
    /** Both the common and the standard-draft header names are in use. */
    private fun spent(response:Response):Long?=listOf("RateLimit","X-RateLimit").firstNotNullOfOrNull{name->
        response.header("$name-Reset")?.takeIf{response.header("$name-Remaining")?.trim()=="0"}?.trim()?.let{value->
            value.toLongOrNull()?:runCatching{java.time.Instant.parse(value).toEpochMilli()}.getOrNull()}?.let(::resetSeconds)}
    /** Reset headers are written as seconds to wait, epoch seconds or epoch milliseconds. */
    internal fun resetSeconds(value:Long,nowMs:Long=System.currentTimeMillis()):Long?{
        val seconds=when{
            value>100_000_000_000L->(value-nowMs+999)/1000
            value>1_000_000_000L->value-nowMs/1000
            else->value
        }
        return seconds.takeIf{it>0}?.coerceAtMost(MAX_WAIT_SECONDS)
    }
    private companion object{const val MAX_WAIT_SECONDS=86_400L}

    suspend fun models(provider:PublicProviderCatalog.Provider):List<PublicProviderCatalog.Model>{
        suspend fun fetch(base:String):List<PublicProviderCatalog.Model> = suspendCancellableCoroutine{continuation->
            val call=metadataClient.newCall(headers(Request.Builder().url("$base/models").header("Accept","application/json"),provider)
                .tag(Dispatch::class.java,Dispatch()).get().build())
            continuation.invokeOnCancellation{call.cancel()}
            call.enqueue(object:Callback{
                override fun onFailure(call:Call,e:IOException){if(continuation.isActive)continuation.resumeWith(Result.failure(
                    if(call.request().tag(Dispatch::class.java)?.sent==false)RouteRefused(null,"unreachable") else e))}
                override fun onResponse(call:Call,response:Response){
                    val result=runCatching{response.use{r->
                        if(!r.isSuccessful)throw refusal(r)
                        val parsed=JSONTokener(r.body?.boundedText(6_000_000).orEmpty()).nextValue()
                        PublicProviderCatalog.parse(provider,parsed)
                    }}.recoverCatching{e->throw if(e is IOException)e else IOException("Unreadable model catalogue",e)}
                    if(continuation.isActive)continuation.resumeWith(result)
                }
            })
        }
        return try{fetch(provider.base)}catch(e:RouteRefused){
            if(e.status==null&&provider.alternateBase!=null)fetch(provider.alternateBase) else throw e
        }
    }
}

/**
 * Open models served without a reasoning parser put their private working in a leading `<think>` block of the
 * ordinary text. It is not part of the answer. Only a block that opens the reply is removed, so a reply that
 * merely discusses the tag is untouched.
 */
internal class ReasoningFilter{
    private enum class Mode{UNDECIDED,INSIDE,ANSWER}
    private var mode=Mode.UNDECIDED
    private var trim=false
    private val held=StringBuilder()
    fun accept(text:String):String{
        if(text.isEmpty())return ""
        if(mode==Mode.ANSWER&&!trim)return text
        held.append(text)
        if(mode==Mode.UNDECIDED){
            val start=held.trimStart()
            if(start.length<OPEN.length&&OPEN.startsWith(start))return ""
            mode=if(start.startsWith(OPEN))Mode.INSIDE else Mode.ANSWER
        }
        if(mode==Mode.INSIDE){
            val end=held.indexOf(CLOSE)
            if(end<0){if(held.length>CLOSE.length)held.delete(0,held.length-CLOSE.length);return ""}
            held.delete(0,end+CLOSE.length);mode=Mode.ANSWER;trim=true
        }
        val out=held.toString().let{if(trim)it.trimStart() else it}
        held.setLength(0)
        if(out.isNotEmpty())trim=false
        return out
    }
    /** Text that only looked like the start of a block. An unfinished block is discarded. */
    fun finish():String=if(mode==Mode.UNDECIDED)held.toString().also{held.setLength(0)} else ""
    private companion object{const val OPEN="<think>";const val CLOSE="</think>"}
}
