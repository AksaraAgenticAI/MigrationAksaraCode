package my.aksara.nativeapp.feature.voice

import android.app.Application
import android.os.Build
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import my.aksara.engine.runtime.PinnedModelStore
import my.aksara.engine.speechlocal.WhisperNative
import my.aksara.nativeapp.feature.chat.GlobalModelExecution
import my.aksara.nativeapp.feature.chat.NativeResourceGovernor
import org.json.JSONObject
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/** Evaluation-only catalog cannot install or select models. Approval requires a
 * reviewed manifest change AND a packaged, supported native runtime. */
internal object OfflineSpeechModels {
    private val mutex=Mutex()
    data class Candidate(val id:String,val name:String,val tier:String,val bytes:Long,val artifact:PinnedModelStore.Artifact?,val approved:Boolean=false)
    data class Catalog(val approved:Boolean,val candidates:List<Candidate>)
    data class Row(val candidate:Candidate,val installed:Boolean,val selected:Boolean,val available:Boolean,val status:String)
    private fun root(app:Application)=File(app.noBackupFilesDir,"speech-models-v1")
    private fun prefs(app:Application)=app.getSharedPreferences("aksara_voice_models",0)
    internal fun parse(raw:String):Catalog{
        val json=JSONObject(raw);require(json.getInt("schema")==1)
        val status=json.getString("status");require(status in setOf("evaluation-only","approved"))
        val array=json.getJSONArray("models")
        val rows=(0 until array.length()).map{i->
            val row=array.getJSONObject(i)
            val id=row.getString("id")
            val bytes=row.optLong("bytes",row.optLong("estimatedBytes"))
            val artifact=if(row.getString("runtime")=="whisper.cpp"){
                require(row.getString("repo")=="ggerganov/whisper.cpp"&&row.getString("file")=="ggml-base-q5_1.bin")
                val revision=row.getString("revision")
                PinnedModelStore.Artifact("https://huggingface.co/${row.getString("repo")}/resolve/$revision/${row.getString("file")}",revision,".bin",row.getString("sha256"),bytes).also{require(it.valid())}
            }else null
            Candidate(id,row.getString("name"),row.getString("tier"),bytes,artifact,row.optString("status","evaluation-only")=="approved")
        }
        require(rows.map{it.id}==listOf("whisper-base-q5"))
        return Catalog(status=="approved",rows)
    }
    private suspend fun catalog(app:Application)=withContext(Dispatchers.IO){app.assets.open("voice-model-candidates.json").bufferedReader().use{parse(it.readText())}}
    private fun available(catalog:Catalog,c:Candidate)=catalog.approved&&c.approved&&c.artifact!=null&&Build.SUPPORTED_ABIS.contains("arm64-v8a")&&WhisperNative.available()
    private fun unavailableStatus(catalog:Catalog,c:Candidate)=if(!catalog.approved||!c.approved)"Evaluating" else "Unavailable"
    suspend fun rows(app:Application):List<Row> = mutex.withLock{
        val catalog=catalog(app)
        val selected=prefs(app).getString("selected_speech","")
        withContext(Dispatchers.IO){catalog.candidates.map{c->
            val canRun=available(catalog,c)
            val file=c.artifact?.let{PinnedModelStore.file(root(app),it)}
            val installed=file?.let{f->f.canonicalFile==f.absoluteFile&&f.isFile&&f.length()==c.bytes&&c.artifact?.let{PinnedModelStore.verify(f,it)}==true}==true
            Row(c,installed,canRun&&installed&&selected==c.id,canRun,if(!canRun)unavailableStatus(catalog,c) else if(installed)if(selected==c.id)"Enabled" else "Disabled" else "Not installed")
        }}
    }
    suspend fun download(app:Application,id:String,progress:(Long,Long)->Unit):String?=mutex.withLock{
        val catalog=catalog(app);val c=catalog.candidates.firstOrNull{it.id==id}?:return@withLock "Unknown model"
        if(!available(catalog,c))return@withLock unavailableStatus(catalog,c)
        val artifact=c.artifact?:return@withLock "Unavailable"
        val result=PinnedModelStore.install(root(app),artifact,progress)
        if(result==PinnedModelStore.Status.INSTALLED)null else result.name
    }
    suspend fun select(app:Application,id:String):String?=mutex.withLock{
        if(id==""){return@withLock if(prefs(app).edit().remove("selected_speech").commit())null else "Selection failed"}
        val catalog=catalog(app);val c=catalog.candidates.firstOrNull{it.id==id}?:return@withLock "Unknown model"
        if(!available(catalog,c))return@withLock unavailableStatus(catalog,c)
        val artifact=c.artifact?:return@withLock "Unavailable"
        if(!PinnedModelStore.verify(PinnedModelStore.file(root(app),artifact),artifact))return@withLock "Model verification failed"
        if(prefs(app).edit().putString("selected_speech",id).commit())null else "Selection failed"
    }
    suspend fun remove(app:Application,id:String):String?=mutex.withLock{
        if(prefs(app).getString("selected_speech","")==id)return@withLock "Deselect model first"
        val artifact=catalog(app).candidates.firstOrNull{it.id==id}?.artifact?:return@withLock "Unavailable"
        if(PinnedModelStore.remove(root(app),artifact))null else "Removal failed"
    }
    fun selectionRequested(app:Application):Boolean=prefs(app).getString("selected_speech","")=="whisper-base-q5"
    suspend fun hasSelected(app:Application):Boolean=rows(app).any{it.selected}
    suspend fun fallbackReady(app:Application):Boolean=rows(app).any{it.candidate.id=="whisper-base-q5"&&it.available&&it.installed&&it.selected}
    suspend fun transcribe(app:Application,file:File,language:String="ms",fallbackModel:Boolean=false,onPreparing:(Boolean)->Unit={},onProgress:(Int,Int)->Unit={_,_->}):String=mutex.withLock{
        val catalog=catalog(app)
        val id=prefs(app).getString("selected_speech","")
        if(fallbackModel)check(id=="whisper-base-q5"){"Fallback engine disabled"}
        val candidate=catalog.candidates.firstOrNull{it.id==id}?:error("Select an offline speech model")
        check(available(catalog,candidate))
        val artifact=candidate.artifact?:error("Model unavailable")
        require(language.length in 2..3 && language.all { it in 'a'..'z' }) { "Invalid speech language code" }
        val model=PinnedModelStore.file(root(app),artifact)
        GlobalModelExecution.run{
            check(NativeResourceGovernor.allowModelWork(app,artifact.bytes*4+512L*1024*1024)){"Device resources restricted"}
            check(PinnedModelStore.verify(model,artifact)){"Model verification failed"}
            onPreparing(true)
            val output=StringBuilder()
            var preparing=true
            try{
                VoicePcmDecoder.decodeEach(file){chunk,index,total->
                    if(preparing){onPreparing(false);preparing=false}
                    currentCoroutineContext().ensureActive()
                    check(NativeResourceGovernor.allowModelWork(app,artifact.bytes*4+512L*1024*1024)){"Device resources restricted"}
                    val pcm=if(chunk.size<1600)chunk.copyOf(1600)else chunk
                    val flag=AtomicBoolean(false)
                    val text=coroutineScope{
                        suspendCancellableCoroutine<String?>{continuation->
                            continuation.invokeOnCancellation{flag.set(true)}
                            launch(Dispatchers.Default){
                                val result=WhisperNative.transcribe(model.absolutePath,pcm,language,2,flag)
                                if(continuation.isActive)continuation.resume(result)
                            }
                        }
                    }?:error("Offline transcription failed at segment "+index)
                    if(text.isNotBlank()){
                        if(output.isNotEmpty())output.append('\n')
                        output.append(text)
                    }
                    onProgress(index,total)
                }
            }finally{if(preparing)onPreparing(false)}
            output.toString().trim().also{check(it.isNotBlank()){"No speech recognized"}}

        }
    }
}
