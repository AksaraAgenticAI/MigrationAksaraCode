package my.aksara.engine.voice

/** Only monotonic durations and counts. No user text, PCM, credentials or external logging. */
data class VoiceLatency(
    val asrFinalMs:Long?=null,
    val firstModelTextMs:Long?=null,
    val modelCompleteMs:Long?=null,
    val firstTtsRequestMs:Long?=null,
    val firstPcmMs:Long?=null,
    val firstNativeWriteMs:Long?=null,
    val firstPlaybackMs:Long?=null,
    val endToPlaybackMs:Long?=null,
    val ttsRequests:Int=0,
    val gatewayAdmissionMs:Long?=null,
    val gatewayFirstPcmMs:Long?=null,
    val gatewayAsrFinalMs:Long?=null,
    val gatewayTtsHeaderMs:Long?=null,
    val gatewayGlmAdmissionMs:Long?=null,
    val gatewayGlmFirstTextMs:Long?=null,
    val gatewayGlmCompletionMs:Long?=null,
    val glmDispatchCount:Int?=null,
    val ttsRequestedCharacters:Long=0,
    val lastTtsUpstreamCompleteMs:Long?=null,
    val playbackUnderruns:Int?=null
)

internal class VoiceTurnTiming(private val transcriptMs:Long,private val speechEndMs:Long?,
    private val clock:()->Long={System.nanoTime()/1_000_000L},gatewayAsrFinalMs:Long?=null) {
    private var value=VoiceLatency(asrFinalMs=speechEndMs?.let{(transcriptMs-it).coerceAtLeast(0)},gatewayAsrFinalMs=gatewayAsrFinalMs)
    private fun sinceStart()=(clock()-transcriptMs).coerceAtLeast(0)
    @Synchronized fun modelText():VoiceLatency { if(value.firstModelTextMs==null)value=value.copy(firstModelTextMs=sinceStart());return value }
    @Synchronized fun modelComplete():VoiceLatency { if(value.modelCompleteMs==null)value=value.copy(modelCompleteMs=sinceStart());return value }
    @Synchronized fun ttsRequest(characters:Int):VoiceLatency {
        value=value.copy(firstTtsRequestMs=value.firstTtsRequestMs?:sinceStart(),ttsRequests=value.ttsRequests+1,ttsRequestedCharacters=value.ttsRequestedCharacters+characters);return value
    }
    @Synchronized fun pcm():VoiceLatency {
        if(value.firstPcmMs==null)value=value.copy(firstPcmMs=sinceStart()-requireNotNull(value.firstTtsRequestMs));return value
    }
    @Synchronized fun nativeWrite():VoiceLatency { if(value.firstNativeWriteMs==null)value=value.copy(firstNativeWriteMs=sinceStart());return value }
    @Synchronized fun playback():VoiceLatency {
        if(value.firstPlaybackMs==null)value=value.copy(firstPlaybackMs=sinceStart(),endToPlaybackMs=speechEndMs?.let{(clock()-it).coerceAtLeast(0)});return value
    }
    @Synchronized fun gateway(admission:Long?,firstPcm:Long?,header:Long?,complete:Long?):VoiceLatency {
        if(value.ttsRequests==1)value=value.copy(gatewayAdmissionMs=value.gatewayAdmissionMs?:admission,gatewayFirstPcmMs=value.gatewayFirstPcmMs?:firstPcm,gatewayTtsHeaderMs=value.gatewayTtsHeaderMs?:header)
        if(complete!=null)value=value.copy(lastTtsUpstreamCompleteMs=complete)
        return value
    }
    @Synchronized fun underruns(count:Int):VoiceLatency {value=value.copy(playbackUnderruns=count.coerceAtLeast(0));return value}
    @Synchronized fun modelGateway(answer:VoiceTurnAnswer):VoiceLatency {
        value=value.copy(gatewayGlmAdmissionMs=answer.gatewayAdmissionMs,gatewayGlmFirstTextMs=answer.providerFirstTextMs,
            gatewayGlmCompletionMs=answer.providerCompletionMs,glmDispatchCount=answer.providerDispatchCount);return value
    }
    @Synchronized fun snapshot()=value
}
