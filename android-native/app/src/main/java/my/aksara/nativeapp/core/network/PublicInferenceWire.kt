package my.aksara.nativeapp.core.network

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import my.aksara.nativeapp.core.storage.SESSION_MESSAGE_MAX_CHARS
import okhttp3.Call
import okhttp3.Callback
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
internal open class RouteRefused(val status:Int?,val reason:String,val retryAfterSeconds:Long?=null,
    /** The wait was stated twice, or belongs to a named window that is used up; otherwise it may be a malformed header. */
    val confirmedWait:Boolean=false,
    /** The endpoint relayed a refusal that concerns the requested model only. */
    val modelOnly:Boolean=false):IOException(
    if(status==null)"The route could not be reached." else "The route refused the request (HTTP $status).")

/** How long an endpoint asks a caller to wait, read from the header forms in use. */
internal object QuotaReset{
    class Wait(val seconds:Long,val confirmed:Boolean)
    /** Waits longer than this need confirmation. */
    const val DAY_SECONDS=86_400L
    /** A calendar-year window is the longest one seen; anything beyond it is not a wait. */
    const val LONGEST_SECONDS=367L*DAY_SECONDS
    private const val AGREEMENT_SECONDS=120L
    private val windows=mapOf("Minute" to 60L,"Hour" to 3_600L,"Day" to DAY_SECONDS,"Month" to 31L*DAY_SECONDS,"Year" to 366L*DAY_SECONDS)

    /** Seconds to wait, epoch seconds, epoch milliseconds, an ISO instant or an HTTP date. Null when it is none of them. */
    fun seconds(raw:String?,nowMs:Long=System.currentTimeMillis()):Long?{
        val value=raw?.trim()?.takeIf{it.isNotEmpty()&&it.length<=64}?:return null
        val number=value.toDoubleOrNull()?.takeIf{it.isFinite()}
        val until=if(number!=null)when{
            number>100_000_000_000.0->number.toLong()
            number>1_000_000_000.0->number.toLong()*1000
            else->return kotlin.math.ceil(number).toLong().takeIf{it in 1..LONGEST_SECONDS}
        }else runCatching{java.time.OffsetDateTime.parse(value).toInstant().toEpochMilli()}.getOrNull()
            ?:runCatching{java.time.ZonedDateTime.parse(value,java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()}.getOrNull()
            ?:return null
        return ((until-nowMs+999)/1000).takeIf{it in 1..LONGEST_SECONDS}
    }
    /** The wait a used-up allowance or a 429 states. [refused] also believes a reset without a remaining count. */
    fun read(header:(String)->String?,refused:Boolean,nowMs:Long=System.currentTimeMillis()):Wait?{
        val after=if(refused)seconds(header("Retry-After"),nowMs) else null
        // `RateLimit: "policy";r=0;t=30` and `RateLimit: limit=1, remaining=0, reset=30` are drafts of one field.
        val combined=header("RateLimit")?.take(200)?.split(',',';')?.map{it.trim()}?.mapNotNull{part->part.split('=').takeIf{it.size==2}?.let{it[0].trim() to it[1].trim()}}?.toMap().orEmpty()
        val reset=listOf("RateLimit","X-RateLimit").firstNotNullOfOrNull{name->
            seconds(header("$name-Reset"),nowMs)?.takeIf{header("$name-Remaining")?.trim().let{it=="0"||it==null&&refused}}}
            ?:combined.takeIf{(it["r"]?:it["remaining"])=="0"}?.let{seconds(it["t"]?:it["reset"],nowMs)}
        val wait=after?:reset?:return null
        val named=windows.any{(name,length)->length>=wait&&listOf("RateLimit","X-RateLimit").any{header("$it-Remaining-$name")?.trim()=="0"}}
        val confirmed=named||after!=null&&reset!=null&&kotlin.math.abs(after-reset)<=AGREEMENT_SECONDS
        return Wait(if(confirmed)wait else wait.coerceAtMost(DAY_SECONDS),confirmed)
    }
}

/** Android-to-public-endpoint HTTP for the OpenAI-compatible chat protocol. */
internal class PublicInferenceWire(base:OkHttpClient=SharedHttp.base){
    /** The call in flight; Stop reaches whichever address is being used, including one opened after Stop. */
    private class Active{
        private var call:Call?=null
        private var closed=false
        @Synchronized fun set(next:Call){call=next;if(closed)next.cancel()}
        @Synchronized fun close(){closed=true;call?.cancel()}
        /** The question itself, a picture for example, is still on its way out. */
        @get:Synchronized val sending get()=call?.let(Dispatch::neverSent)==true
    }
    /** How long an answer may show no sign of itself. [refuses]: that ends the attempt as a refusal, so another route may be asked. */
    class Patience(val firstSignMs:Long,val refuses:Boolean)
    /**
     * When the endpoint last produced part of an answer: text, reasoning or a tool call. Keep-alive comments, empty frames and a
     * lone role are none. Once it has run out nothing that still arrives is delivered.
     */
    private class Signs(private val firstMs:Long){
        private var at=System.nanoTime()
        private var begun=false
        private var delivering=false
        private var over=false
        @Synchronized fun sign(deliver:Boolean=false){
            if(over)throw CancellationException("The answer came too late.")
            at=System.nanoTime();begun=true;delivering=deliver
        }
        /** Waiting starts once the endpoint has the whole question. */
        @Synchronized fun sending(){if(!begun)at=System.nanoTime()}
        /** Milliseconds left. Zero ends it, and no later sign is accepted. */
        @Synchronized fun left():Long{
            val limit=if(begun)IDLE_MS else firstMs
            val rest=if(delivering)limit else limit-(System.nanoTime()-at)/1_000_000
            if(rest<=0)over=true
            return rest.coerceAtLeast(0)
        }
        @get:Synchronized val started get()=begun
    }
    private val jsonType="application/json".toMediaType()
    private val client=base.newBuilder()
        .eventListenerFactory{Dispatch.Listener()}
        .connectTimeout(10,TimeUnit.SECONDS).readTimeout(120,TimeUnit.SECONDS).writeTimeout(30,TimeUnit.SECONDS)
        // A healthy stream has no total deadline; inactivity and Stop bound it.
        .callTimeout(0,TimeUnit.SECONDS)
        .retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false).build()
    private val metadataClient=client.newBuilder().readTimeout(15,TimeUnit.SECONDS).callTimeout(20,TimeUnit.SECONDS).build()

    /** One completed turn. [text] is what the user may see. */
    class Turn(val text:String,val model:String,val truncated:Boolean,val usage:ProviderUsage?,val tools:ProviderToolCalls,
        /** Set when the endpoint said this request used up its allowance: seconds until the next one. */
        val spentFor:QuotaReset.Wait?=null)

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
        // Endpoint defaults are tuned for English. At those, small models misspell Malay and slip into other languages.
        if(model.temperature!=false)body.put("temperature",TEMPERATURE)
        listOfNotNull(outputTokens,provider.maxOutputTokens?.let{cap->minOf(cap,model.outputTokens?:cap)}).minOrNull()?.let{body.put("max_tokens",it)}
        if(actions.isNotEmpty())PersonalToolSelection.applyActions(body,PublicProviderCatalog.WIRE,actions,assets,connectors)
        return build(provider,body)
    }
    private fun build(provider:PublicProviderCatalog.Provider,body:JSONObject):Request=
        Request.Builder().url(provider.base+"/chat/completions").header("Accept","text/event-stream, application/json")
            .post(body.toString().toRequestBody(jsonType)).build()
    /** The same conversation plus the proposal and Android's results. */
    fun continued(previous:Request,replay:JSONObject,observations:List<NativeActionTurn.Observation>,last:Boolean)=
        PersonalInferenceWire.continuation(previous,PublicProviderCatalog.WIRE,replay,observations,last)
    fun continuedText(previous:Request,assistant:String,user:String)=
        PersonalInferenceWire.textContinuation(previous,PublicProviderCatalog.WIRE,assistant,user)

    fun stream(provider:PublicProviderCatalog.Provider,request:Request,patience:Patience?=null,done:(Turn)->ChatEvent.Done):Flow<ChatEvent> = callbackFlow{
        val active=Active()
        // Without patience only the socket's own limit applies: a follow-up and a task stay with the model they began on.
        val signs=patience?.let{Signs(it.firstSignMs)}
        /** The reader taking its time is not the endpoint's silence. */
        suspend fun deliver(event:ChatEvent){signs?.sign(deliver=true);send(event);signs?.sign()}
        val worker=launch(Dispatchers.IO){
            try{
                open(provider,request,active).use{response->
                    ProviderTelemetry.http(provider.id,response)
                    if(!response.isSuccessful)throw refusal(response)
                    val turn=if(response.header("Content-Type").orEmpty().contains("text/event-stream",true))
                        readEvents(response,{signs?.sign()}){deliver(ChatEvent.Delta(it))}
                    else readBuffered(response).also{if(it.text.isNotEmpty())deliver(ChatEvent.Delta(it.text))}
                    deliver(done(turn))
                }
                close()
            }catch(e:CancellationException){throw e}
            catch(e:Exception){ensureActive();close(if(e is IOException)e else IOException("The provider returned an unreadable answer.",e))}
        }
        val watch=signs?.let{launch{
            while(true){
                if(active.sending){signs.sending();delay(minOf(SENDING_POLL_MS,patience.firstSignMs));continue}
                val left=signs.left()
                if(left<=0)break
                delay(left)
            }
            val refused=patience.refuses&&!signs.started
            // The old exchange is over before anyone else is asked.
            worker.cancel();active.close();withTimeoutOrNull(1_000){worker.join()}
            close(if(refused)RouteRefused(null,SILENT) else java.net.SocketTimeoutException("No sign of an answer"))
        }}
        // Stop first, then the socket: the read that this breaks is not a failure of the provider.
        awaitClose{watch?.cancel();worker.cancel();active.close()}
    }.flowOn(Dispatchers.IO)

    /** Open the exchange. The alternate address is tried only when nothing was ever sent to the first one. */
    private fun open(provider:PublicProviderCatalog.Provider,request:Request,active:Active):Response{
        fun attempt(target:Request):Response{
            val call=client.newCall(Dispatch.track(target))
            active.set(call)
            return try{call.execute()}catch(e:IOException){if(Dispatch.neverSent(call))throw RouteRefused(null,"unreachable") else throw e}
        }
        return try{attempt(request)}catch(e:RouteRefused){
            val alternate=provider.alternateBase?:throw e
            attempt(request.newBuilder().url(request.url.toString().replaceFirst(provider.base,alternate)).build())
        }
    }
    private suspend fun readEvents(response:Response,sign:()->Unit,emit:suspend (String)->Unit):Turn{
        val source=response.body?.source()?:throw IOException("Empty provider response")
        val decoder=PersonalSseDecoder(PublicProviderCatalog.WIRE)
        val visible=ReasoningFilter()
        val text=StringBuilder()
        suspend fun show(raw:String){val value=if(text.isEmpty())raw.trimStart() else raw;if(value.isNotEmpty()){text.append(value);emit(value)}}
        // Several compatible servers close with the terminal marker alone, without a finish reason.
        var closed=false
        SseEvents.read(source,{decoder.terminal||closed}){event->
            if(event.trim()=="[DONE]"&&!decoder.finishSeen){closed=true;return@read}
            if(shows(event))sign()
            val unseen=text.isEmpty()&&decoder.tools.calls.isEmpty()
            show(visible.accept(try{
                // An explicit failure report before any text is a refusal, not an interrupted answer.
                if(unseen&&event.startsWith("{"))JSONObject(event).let{row->if(row.has("error")&&!row.isNull("error"))throw errorRefusal(row)}
                decoder.accept(event)
            }catch(e:Exception){
                // A frame that cannot be read, before anything was shown, is a finished and useless answer.
                if(unseen&&e !is RouteRefused&&(e is org.json.JSONException||e is IOException))throw RouteRefused(502,"malformed")
                throw e
            }))
        }
        show(visible.finish())
        // The response ended properly, so an endpoint that sent nothing is finished with the request. A connection that
        // breaks fails while reading and never reaches this point.
        if(text.isBlank()&&decoder.tools.calls.isEmpty())throw RouteRefused(502,"empty_answer")
        if(!decoder.terminal&&!decoder.finishSeen&&!closed)throw AnswerInterrupted(true)
        return Turn(text.toString(),decoder.model,decoder.truncated,decoder.usage,decoder.tools,spent(response))
    }
    /** Whether this frame carries part of an answer or of the reasoning before it. */
    private fun shows(event:String):Boolean{
        val delta=runCatching{JSONObject(event)}.getOrNull()?.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("delta")?:return false
        fun filled(key:String)=when(val value=delta.opt(key)){is String->value.isNotBlank();is JSONArray->value.length()>0;else->false}
        return listOf("content","reasoning_content","reasoning","reasoning_details","tool_calls").any(::filled)
    }
    /** Some endpoints ignore `stream` and answer with one JSON document. */
    private fun readBuffered(response:Response):Turn{
        val data=try{JSONObject(response.body?.boundedText(4_000_000).orEmpty())}
            catch(_:org.json.JSONException){throw RouteRefused(502,"malformed")}
        if(data.has("error")&&!data.isNull("error"))throw errorRefusal(data)
        val choice=data.optJSONArray("choices")?.optJSONObject(0)?:throw RouteRefused(502,"empty_answer")
        val tools=ProviderToolCalls.fromResponse(PublicProviderCatalog.WIRE,data)
        val filter=ReasoningFilter()
        val text=(filter.accept(visibleContent(choice.optJSONObject("message")?.opt("content")))+filter.finish()).trim()
        if(text.isEmpty()&&tools.calls.isEmpty())throw RouteRefused(502,"empty_answer")
        if(text.length>SESSION_MESSAGE_MAX_CHARS)throw IOException("Local archive output limit reached")
        return Turn(text,data.optString("model").takeIf{PersonalProviderCatalog.validModel(it)}.orEmpty(),
            choice.optString("finish_reason") in setOf("length","max_tokens"),ProviderUsage.fromProvider(PublicProviderCatalog.WIRE,data),tools,spent(response))
    }
    private fun errorRefusal(row:JSONObject):RouteRefused{
        val code=row.optJSONObject("error")?.let{it.opt("status")?:it.opt("code")}?.toString()?.toIntOrNull()?.takeIf{it in 400..599}
        return RouteRefused(code?:502,"provider_error",QuotaReset.seconds(row.optJSONObject("error")?.opt("retry_after")?.toString())?.coerceAtMost(QuotaReset.DAY_SECONDS),
            modelOnly=modelOnly(row))
    }
    private fun refusal(response:Response):RouteRefused{
        val wait=QuotaReset.read({response.header(it)},refused=true)
        // Only the classification is read from the body, which may echo the request and is not kept.
        val body=runCatching{JSONObject(response.body?.boundedText(MAX_REFUSAL_CHARS).orEmpty())}.getOrNull()
        if(response.code==400)promptLimit(body)?.let{most->
            // Some models take only a few words from callers without an account. Those can never hold an Aksara question.
            return if(most<SMALLEST_PROMPT_CHARS)RouteRefused(400,PROMPT_LIMIT,modelOnly=true) else RouteRefused(413,"too_large")
        }
        val relayed=body?.let(::modelOnly)==true
        return RouteRefused(response.code,if(response.code==429)"rate_limit" else "http_"+response.code,wait?.seconds,wait?.confirmed==true,relayed)
    }
    /** An endpoint in front of many upstreams names the one that refused, or says that this free model is full. */
    private fun modelOnly(row:JSONObject):Boolean{
        val error=row.optJSONObject("error")?:return false
        return error.optJSONObject("metadata")?.optString("provider_name").orEmpty().isNotBlank()||error.optString("code").startsWith("FREE_MODEL")
    }
    /** The longest prompt the endpoint accepts for this model, when it says that this one was longer. */
    private fun promptLimit(row:JSONObject?):Long?=row?.optJSONObject("info")?.let{info->
        val most=(info.opt("max") as? Number)?.toLong()?.takeIf{it>0};val given=(info.opt("given") as? Number)?.toLong()
        most?.takeIf{given!=null&&given>it}}
    private fun spent(response:Response)=QuotaReset.read({response.header(it)},refused=false)
    companion object{
        /** The request was accepted and nothing of an answer followed. */
        const val SILENT="timeout"
        /** Longest pause inside an answer, whatever keeps the connection open meanwhile. */
        private const val IDLE_MS=120_000L
        private const val SENDING_POLL_MS=500L
        /** The model never accepts a prompt as long as the shortest one Aksara sends. */
        const val PROMPT_LIMIT="prompt_limit"
        private const val SMALLEST_PROMPT_CHARS=10_000
        private const val MAX_REFUSAL_CHARS=16_000
        /** The value the Native Gateway sends, so the route does not decide how carefully a model writes. */
        private const val TEMPERATURE=0.35
    }

    suspend fun models(provider:PublicProviderCatalog.Provider):List<PublicProviderCatalog.Model>{
        suspend fun fetch(base:String):List<PublicProviderCatalog.Model> = suspendCancellableCoroutine{continuation->
            val call=metadataClient.newCall(Request.Builder().url("$base/models").header("Accept","application/json")
                .get().build().let(Dispatch::track))
            continuation.invokeOnCancellation{call.cancel()}
            call.enqueue(object:Callback{
                override fun onFailure(call:Call,e:IOException){if(continuation.isActive)continuation.resumeWith(Result.failure(
                    if(Dispatch.neverSent(call))RouteRefused(null,"unreachable") else e))}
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
