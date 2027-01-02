package my.aksara.engine.voice

import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collect
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.io.IOException
import java.util.Base64
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** Aksara's speech gateway protocol. The model credential never leaves Netlify. */
sealed interface IlmuAsrEvent {
    data object Ready : IlmuAsrEvent
    data class SpeechStarted(val itemId:String) : IlmuAsrEvent
    data class SpeechStopped(val itemId:String) : IlmuAsrEvent
    data class Committed(val itemId:String,val previousItemId:String?=null) : IlmuAsrEvent
    data class Transcript(val itemId:String,val text:String,val seconds:Double?) : IlmuAsrEvent
    data class Failure(val code:String,val retryable:Boolean,val itemId:String?=null) : IlmuAsrEvent
    data class Closed(val code:Int) : IlmuAsrEvent
}

/** No automatic replay. One socket owns its own PCM and delivery callbacks. */
class IlmuAsrSession internal constructor(private val listener:(IlmuAsrEvent)->Unit) : AutoCloseable {
    init { live.incrementAndGet() }
    private val closed = AtomicBoolean(false)
    @Volatile private var socket:WebSocket? = null
    @Volatile private var ready = false
    internal fun bind(ws:WebSocket) {
        socket=ws
        if(closed.get())ws.cancel()
    }
    internal fun emit(event:IlmuAsrEvent) {
        if(closed.get())return
        if(event is IlmuAsrEvent.Ready)ready=true
        if(event is IlmuAsrEvent.Failure&&event.code!="asr_transcription_failed"||event is IlmuAsrEvent.Closed)ready=false
        listener(event)
    }
    fun sendPcm(bytes:ByteArray,offset:Int=0,count:Int=bytes.size-offset):Boolean {
        if(!ready||closed.get()||offset<0||count<2||count>3200||count%2!=0||offset>bytes.size-count)return false
        val ws=socket?:return false
        // Bound pending outbound PCM (~2 s). Backpressure fails the current capture rather than losing old audio.
        if(ws.queueSize()>64_000)return false
        return ws.send(bytes.toByteString(offset,count))
    }
    fun commit():Boolean = ready&&!closed.get()&&socket?.send("{\"type\":\"commit\"}")==true
    fun clear():Boolean = ready&&!closed.get()&&socket?.send("{\"type\":\"clear\"}")==true
    override fun close(){if(closed.compareAndSet(false,true)){live.decrementAndGet();ready=false;socket?.cancel();socket=null}}
    internal companion object { /** Connections of this process that nobody has closed. */ val live=AtomicInteger(0) }
}

data class VoiceAsrMetrics(val setupMs:Long?,val admissionMs:Long?,val finalizationMs:Long?,val commitCount:Long?,val finalCount:Long?,val pcmFrameCount:Long?)
data class VoiceTtsMetrics(val admissionMs:Long?,val upstreamFirstPcmMs:Long?,val upstreamHeaderMs:Long?,
    val completionMs:Long?=null,val requestedCharacters:Long?=null)

class IlmuVoiceTransport(
    origin:String,
    sharedHttp:OkHttpClient?=null,
    private val installationToken:()->String?={null},
    private val onAuthRejected:(String)->Unit={}
) {
    private val endpoint=origin.trimEnd('/').toHttpUrl().also {
        require(it.username.isEmpty()&&it.password.isEmpty()&&it.encodedPath=="/"&&it.query==null&&it.fragment==null)
        // Local fixtures use loopback; every deployed request is TLS protected.
        val configuredSite=it.host=="aksara-native-gateway.netlify.app"||
            it.host.startsWith("deploy-preview-")&&it.host.endsWith("--aksara-native-gateway.netlify.app")&&
                it.host.removePrefix("deploy-preview-").removeSuffix("--aksara-native-gateway.netlify.app").let{pr->
                    pr.length in 1..10&&pr.first() in '1'..'9'&&pr.all{c->c in '0'..'9'}
                }
        require(it.isHttps&&it.port==443&&configuredSite||it.host=="localhost"||it.host=="127.0.0.1")
    }
    private val http=(sharedHttp?:OkHttpClient()).newBuilder()
        .connectTimeout(20,TimeUnit.SECONDS).readTimeout(0,TimeUnit.SECONDS)
        .callTimeout(0,TimeUnit.SECONDS).pingInterval(20,TimeUnit.SECONDS)
        .retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false).build()
    // Same pool and dispatcher, with the production Server's explicit transport envelope.
    // TTS has an audio-only NDJSON protocol and a 1790s Server session envelope.
    // Unlike chat's idle ping, an idle PCM response has no heartbeat frame.
    // Keep its inactivity bound within the existing absolute call deadline; Stop cancels the owned call.
    private val speechHttp=http.newBuilder().readTimeout(1820,TimeUnit.SECONDS)
        .callTimeout(1820,TimeUnit.SECONDS).build()
    private fun request(url:HttpUrl):Request.Builder= Request.Builder().url(url)
        .header("Origin",endpoint.toString().trimEnd('/'))
        .apply{if(endpoint.isHttps&&endpoint.host.endsWith(".netlify.app"))installationToken()?.let{header("X-Aksara-Installation",it)}}
    fun openAsr(language:String="auto",manual:Boolean=false,onMetrics:(VoiceAsrMetrics)->Unit={},onEvent:(IlmuAsrEvent)->Unit):IlmuAsrSession{
        val url=endpoint.newBuilder().encodedPath("/api/aksara-voice-asr")
            .addQueryParameter("language",language.takeIf{it=="auto"||it.length==2&&it.all{c->c in 'a'..'z'}}?: "auto")
            .addQueryParameter("mode",if(manual)"manual" else "vad").build()
        val session=IlmuAsrSession(onEvent)
        val req=request(url).build()
        val ws=http.newWebSocket(req,object:WebSocketListener(){
            override fun onMessage(webSocket:WebSocket,text:String) {
                if(text.length>65_536){session.emit(IlmuAsrEvent.Failure("asr_frame_limit",false));webSocket.cancel();return}
                try{
                    val row=JSONObject(text)
                    parseAsr(row)?.let{event->
                        val metrics=VoiceAsrMetrics(row.duration("setupMs"),row.duration("admissionMs"),row.duration("finalizationMs"),
                            row.metric("commitCount"),row.metric("finalCount"),row.metric("pcmFrameCount"))
                        if(listOf(metrics.setupMs,metrics.admissionMs,metrics.finalizationMs,metrics.commitCount,metrics.finalCount,metrics.pcmFrameCount).any{it!=null})onMetrics(metrics)
                        session.emit(event)
                    }
                }catch(_:Exception){
                    session.emit(IlmuAsrEvent.Failure("asr_protocol",false));webSocket.cancel()
                }
            }
            override fun onMessage(webSocket:WebSocket,bytes:okio.ByteString){
                session.emit(IlmuAsrEvent.Failure("asr_protocol",false));webSocket.cancel()
            }
            override fun onClosing(webSocket:WebSocket,code:Int,reason:String){
                webSocket.close(1000,null)
            }
            override fun onClosed(webSocket:WebSocket,code:Int,reason:String){
                session.emit(IlmuAsrEvent.Closed(code))
            }
            override fun onFailure(webSocket:WebSocket,t:Throwable,response:Response?){
                val status=response?.code
                if(status==401)req.header("X-Aksara-Installation")?.let(onAuthRejected)
                session.emit(IlmuAsrEvent.Failure(if(status!=null)"asr_http_$status" else "asr_connection",
                    status==null||status>=500))
                response?.close()
            }
        })
        session.bind(ws)
        return session
    }

    /** Backpressured NDJSON consumption. A cancel closes both the HTTP call and its body. */
    suspend fun speak(text:String,voice:String="voice_1",language:String="auto",speed:Double=1.0,
        onMetrics:(VoiceTtsMetrics)->Unit={},onAudio:suspend (ByteArray)->Unit) {
        require(text.isNotBlank()&&text.length<=10_000)
        require(voice in VOICES&&language in setOf("auto","ms","en","id","zh","yue"))
        require(speed.isFinite()&&speed in SPEEDS)
        val data=JSONObject().put("text",text).put("voice",voice).put("language",language).put("speed",speed)
        val req=request(endpoint.newBuilder().encodedPath("/api/aksara-voice-tts").build())
            .header("Accept","application/x-ndjson")
            .post(data.toString().toRequestBody("application/json".toMediaType())).build()
        callbackFlow<ByteArray>{
            val call=speechHttp.newCall(req)
            call.enqueue(object:Callback{
                override fun onFailure(call:Call,e:IOException){close(IOException("TTS connection failed."))}
                override fun onResponse(call:Call,response:Response){
                    response.use{res->
                        try{
                            if(res.code==401)req.header("X-Aksara-Installation")?.let(onAuthRejected)
                            if(!res.isSuccessful)throw IOException("TTS HTTP ${res.code}")
                            val source=res.body?.source()?:throw IOException("No TTS response.")
                            var initialized=false
                            var receivedAudio=false
                            var terminal=false
                            while(!source.exhausted()){
                                val line=source.readUtf8LineStrict(512L*1024)
                                if(line.isBlank())continue
                                val row=JSONObject(line)
                                when(row.optString("type")){
                                    "start"->{
                                        if(initialized||row.optInt("sampleRate")!=OUTPUT_HZ||row.optInt("channels")!=1)
                                            throw IOException("Unsupported TTS format.")
                                        initialized=true
                                        val admission=row.duration("admissionMs")
                                        val characters=row.metric("requestedCharacters")
                                        if(admission!=null||characters!=null)onMetrics(VoiceTtsMetrics(admission,null,null,requestedCharacters=characters))
                                    }
                                    "audio"->{
                                        if(!initialized||terminal)throw IOException("Invalid TTS audio ordering.")
                                        val pcm=Base64.getDecoder().decode(row.getString("audio"))
                                        if(pcm.isEmpty()||pcm.size%2!=0)throw IOException("Malformed TTS audio.")
                                        if(!receivedAudio){
                                            val timing=VoiceTtsMetrics(null,row.duration("upstreamFirstPcmMs"),row.duration("upstreamHeaderMs"))
                                            if(timing.upstreamFirstPcmMs!=null||timing.upstreamHeaderMs!=null)onMetrics(timing)
                                        }
                                        receivedAudio=true
                                        if(!trySendBlocking(pcm).isSuccess)return
                                    }
                                    "done"-> {if(!initialized||!receivedAudio)throw IOException("TTS was incomplete.")
                                        row.duration("completionMs")?.let{onMetrics(VoiceTtsMetrics(null,null,null,completionMs=it))}
                                        terminal=true;break}
                                    "error"->throw IOException("TTS was interrupted.")
                                    else->throw IOException("Unsupported TTS frame.")
                                }
                            }
                            if(!terminal)throw IOException("TTS ended without a terminal receipt.")
                            close()
                        }catch(e:Exception){close(IOException("TTS failed: "+(if(e is IOException)e.message else "invalid protocol")))}
                    }
                }
            })
            awaitClose{call.cancel()}
        }.buffer(8).collect{onAudio(it)}
    }
    companion object{
        const val OUTPUT_HZ=48_000
        val VOICES=listOf("voice_1","voice_2","voice_3","voice_4","voice_5")
        /** What ILMU offers; the gateway refuses anything else. */
        val SPEEDS=0.8..1.2
        internal fun parseAsr(text:String):IlmuAsrEvent? = parseAsr(JSONObject(text))
        private fun JSONObject.metric(key:String):Long?=(opt(key) as? Number)?.toDouble()?.takeIf{it.isFinite()&&it>=0&&it<=10_000_000&&it%1==0.0}?.toLong()
        private fun JSONObject.duration(key:String):Long?=metric(key)?.takeIf{it<=1_840_000}
        private fun parseAsr(row:JSONObject):IlmuAsrEvent? {
            val itemId=row.optString("item_id")
            return when(row.optString("type")){
                "ready"->{
                    require(row.optInt("sampleRate")==16_000)
                    IlmuAsrEvent.Ready
                }
                "input_audio_buffer.speech_started"->IlmuAsrEvent.SpeechStarted(itemId.also{require(it.isNotBlank()&&it.length<=200)})
                "input_audio_buffer.speech_stopped"->IlmuAsrEvent.SpeechStopped(itemId.also{require(it.isNotBlank()&&it.length<=200)})
                "input_audio_buffer.committed"->IlmuAsrEvent.Committed(itemId.also{require(it.isNotBlank()&&it.length<=200)},
                    row.optString("previous_item_id").takeIf{it.isNotBlank()&&it!="null"&&it.length<=200})
                "conversation.item.input_audio_transcription.completed"->{
                    require(itemId.isNotBlank()&&itemId.length<=200)
                    val seconds=row.optJSONObject("usage")?.optDouble("seconds")?.takeIf{it.isFinite()&&it>=0.0}
                    IlmuAsrEvent.Transcript(itemId,row.optString("transcript"),seconds)
                }
                "conversation.item.input_audio_transcription.failed"->IlmuAsrEvent.Failure("asr_transcription_failed",false,itemId.takeIf{it.isNotBlank()&&it.length<=200})
                "error"->{
                    val code=row.optString("code","asr_error").take(80)
                    IlmuAsrEvent.Failure(code,code in setOf("voice_upstream_error","voice_upstream_closed","voice_upstream_timeout","voice_upstream_unavailable","voice_session_expired"))
                }
                else->null
            }
        }
    }
}
