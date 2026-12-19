package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Process-local measurements of actual chat execution only; no extra inference or polling. */
internal data class LocalChatMeasurement(
    val status:String="Not tested",val availableRamMiB:Long?=null,val thermal:Int?=null,
    val loadingMs:Long?=null,val prefillMs:Long?=null,val firstTokenMs:Long?=null,val contextTokens:Int?=null,
    val promptTokens:Int?=null,val outputTokens:Int?=null,val generationMs:Long?=null,
    val peakSampledPssMiB:Long?=null,val modelLoadPssDeltaMiB:Long?=null,
    val baselinePssMiB:Long?=null,val modelName:String?=null
)
internal object LocalChatTelemetry {
    private val mutable=MutableStateFlow(LocalChatMeasurement())
    val state=mutable.asStateFlow()
    private fun pss()=android.os.Debug.getPss().takeIf{it>0}?.div(1024L)
    private fun peak(a:Long?,b:Long?)=listOfNotNull(a,b).maxOrNull()
    fun start(){val sample=pss();mutable.value=LocalChatMeasurement(status="Preparing",peakSampledPssMiB=sample,baselinePssMiB=sample)}
    fun loading(available:Long,thermal:Int?){
        val sample=pss()
        mutable.update{it.copy(status="Loading model",availableRamMiB=available/1048576L,thermal=thermal,
            baselinePssMiB=sample,peakSampledPssMiB=peak(it.peakSampledPssMiB,sample))}
    }
    fun loaded(ms:Long,context:Int?,modelName:String){
        val sample=pss()
        mutable.update{it.copy(status="Preparing prompt",loadingMs=ms,contextTokens=context,modelName=modelName,
            modelLoadPssDeltaMiB=sample?.let{s->it.baselinePssMiB?.let{b->s-b}},peakSampledPssMiB=peak(it.peakSampledPssMiB,sample))}
    }
    fun progress(stage:Int,input:Int,processed:Int){
        mutable.update{old->when(stage){
            0->old.copy(status="Tokenizing")
            1->old.copy(status="Initializing context",promptTokens=input)
            2->old.copy(status="Prefilling $processed/$input",promptTokens=input)
            3->old.copy(status="Decoding",promptTokens=input,outputTokens=processed)
            else->old
        }}
    }
    fun prefilled(ms:Long){mutable.update{it.copy(prefillMs=ms)}}
    fun firstToken(ms:Long){mutable.update{it.copy(firstTokenMs=ms)}}
    fun generated(prompt:Int?,output:Int?,ms:Long){
        val sample=pss()
        mutable.update{it.copy(promptTokens=prompt,outputTokens=output,generationMs=ms,
            peakSampledPssMiB=peak(it.peakSampledPssMiB,sample))}
    }
    fun finish(status:String){val sample=pss();mutable.update{it.copy(status=status,peakSampledPssMiB=peak(it.peakSampledPssMiB,sample))}}
}
