package my.aksara.nativeapp.feature.chat

import android.app.Application
import android.os.Build
import my.aksara.engine.localinference.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Default-enabled local runtime; explicit diagnostic opt-out has a separate
 * fail-closed adapter. Approved installed models only; no implicit downloads. */
internal object LocalChatRuntime {
    private val owner = Mutex()
    private var cleanupPending=false
    private fun releasePreferences(app:Application)=app.getSharedPreferences("aksara_local_release_policy",android.content.Context.MODE_PRIVATE)
    private fun excludedMemoryModels(app:Application)=releasePreferences(app).getStringSet("deactivated_models",emptySet()).orEmpty().toSet()
    private suspend fun rememberExcludedModels(app:Application,hashes:Set<String>):Boolean = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){
        releasePreferences(app).edit().putStringSet("deactivated_models",hashes).commit()
    }
    private fun modelManager(app:Application,candidates:List<LocalModelCandidate>):LocalModelManager =
        LocalModelManager(AndroidLocalInference.privateModelRoot(app),LocalModelCatalog(candidates.map {
            LocalModelManifest(it.id,it.revision,it.url,it.license,it.sha256,it.bytes,it.contextTokens)
        }))
    private suspend fun manager(app:Application)=modelManager(app,LocalModelUiCatalog.read(app).candidates)
    // Existing on-disk memory compatibility only. Not downloadable or selectable
    // here, and experimental Askesis weights are never used by Dreaming Memory.
    private suspend fun legacyMemoryManager(app:Application)=
        modelManager(app,listOfNotNull(LocalModelUiCatalog.read(app).legacyMemory))
    private fun outcome(result:LocalInferenceResult<*>):String?=when(result){
        is LocalInferenceResult.Success -> null
        is LocalInferenceResult.Failure -> result.message ?: result.code.name
    }

    suspend fun legacyMemorySelected(app:Application):Boolean=owner.withLock {
        legacyMemoryManager(app).selectedDescriptor()!=null
    }

    suspend fun models(app:Application):List<LocalModelUiRow> = owner.withLock {
        val snapshot=LocalModelUiCatalog.read(app)
        val rows=modelManager(app,snapshot.candidates).states().associateBy{it.manifest.modelId}
        snapshot.candidates.map{
            val state=rows[it.id]
            LocalModelUiRow(it,state?.installed==true,state?.selected==true,available=true,status="Evaluating")
        }
    }

    suspend fun download(app:Application,modelId:String,onProgress:(Long,Long)->Unit):String?=owner.withLock {
        outcome(manager(app).download(modelId,onProgress))
    }
    suspend fun activate(app:Application,modelId:String):String?=owner.withLock {
        outcome(manager(app).select(modelId))
    }
    suspend fun deactivate(app:Application):String?=owner.withLock {
        val models=manager(app)
        val legacyHash=legacyMemoryManager(app).selectedDescriptor()?.expectedSha256
        if(legacyHash!=null&&!rememberExcludedModels(app,excludedMemoryModels(app)+legacyHash))
            return@withLock "Memory model policy could not be saved"
        val cleared=outcome(models.clearSelection())
        if(cleared!=null)cleared else releaseModel("deactivate")
    }
    suspend fun remove(app:Application,modelId:String):String?=owner.withLock {
        outcome(manager(app).remove(modelId))
    }

    /** Local memory inference is independent of the user's chat-provider choice.
     * The caller checks Memory ON, source eligibility and resource admission.
     * No selection marker is written and no model is downloaded. */
    suspend fun memoryProposal(app:Application,prompt:String):String? =
        my.aksara.nativeapp.core.network.NativeInferenceScheduler.run {
            GlobalModelExecution.run { owner.withLock {
                if(!NativeResourceGovernor.allowExtraWork(app))return@withLock null
                val model=legacyMemoryManager(app).installedDescriptorForMemory(excludedMemoryModels(app))?:return@withLock null
                infer(app,model,{prompt},(model.contextTokens/4).coerceIn(128,1024),0f){}.answer
            } }
        }

    /** Batch fitting uses the installed model's actual context window. The
     * conservative byte estimate reserves completion and template space. */
    suspend fun memoryBatchProposal(app:Application,rows:List<Pair<String,String>>):Pair<List<String>,String>? =
        my.aksara.nativeapp.core.network.NativeInferenceScheduler.run {
            GlobalModelExecution.run { owner.withLock {
                if(!NativeResourceGovernor.allowExtraWork(app))return@withLock null
                val model=legacyMemoryManager(app).installedDescriptorForMemory(excludedMemoryModels(app))?:return@withLock null
                val output=(model.contextTokens/4).coerceAtMost(1024)
                if(output<128)return@withLock null
                val budget=model.contextTokens-output-256
                val selected=mutableListOf<Pair<String,String>>()
                for(row in rows){
                    val trial=selected+row
                    if(AksaraMemoryProfile.deferredPrompt(trial).toByteArray(Charsets.UTF_8).size<=budget)selected.add(row)
                }
                if(selected.isEmpty())return@withLock null
                val result=infer(app,model,{AksaraMemoryProfile.deferredPrompt(selected)},output,0f){}.answer
                result?.takeIf{it.isNotBlank()}?.let{selected.map{row->row.first} to it}
            } }
        }

    suspend fun generate(app: Application, promptForContext: (Int)->String,onPhase:(String)->Unit={}, onDelta: (String) -> Unit): LocalChatRoute.Result =
        GlobalModelExecution.run { owner.withLock {
            LocalChatTelemetry.start()
            try{
                val model = manager(app).selectedDescriptor()
                val result=if(model==null)LocalChatRoute.Result(error="Activate the downloaded On-Device LLM first.")
                    else infer(app,model,promptForContext,128,0.7f,chatTrial=true,onPhase=onPhase,onDelta=onDelta)
                        .let{if(it.answer!=null)it.copy(modelId=LocalModelUiCatalog.ASKESIS_ID) else it}
                LocalChatTelemetry.finish(if(result.answer!=null)"Completed" else "Failed")
                result
            }catch(e:CancellationException){
                LocalChatTelemetry.finish("Cancelled");throw e
            }catch(e:Exception){
                LocalChatTelemetry.finish("Failed");LocalChatRoute.Result(error="Local runtime failed.")
            }
        } }

    /** Serialize release with every local inference; never report cleanup success on failure. */
    private suspend fun releaseModel(reason:String):String? {
        val before=android.os.Debug.getPss()
        val result=CpuLocalInferenceEngine.unloadModel()
        val after=android.os.Debug.getPss()
        val error=outcome(result)
        cleanupPending=error!=null
        android.util.Log.i("AksaraLocalMemory","release=$reason pssBeforeKiB=$before pssAfterKiB=$after result="+(if(error==null)"released" else "failed"))
        if(error!=null)android.util.Log.w("AksaraLocalMemory","Native unload failed")
        return error
    }

    /** The existing native lifecycle is shared by both purposes, not duplicated. */
    private suspend fun infer(app:Application,model:LocalModelDescriptor,promptForContext:(Int)->String,
                              maxOutputTokens:Int,temperature:Float,chatTrial:Boolean=false,onPhase:(String)->Unit={},onDelta:(String)->Unit):LocalChatRoute.Result {
        if (Build.SUPPORTED_ABIS.none { it == "arm64-v8a" })
            return LocalChatRoute.Result(error = "Local Generative memerlukan ARM64.")
        if (!LlamaCppNative.isAvailable())
            return LocalChatRoute.Result(error = "Runtime setempat tidak tersedia.")
        return try {
            if(cleanupPending){val failed=releaseModel("retry-before-load");if(failed!=null)return LocalChatRoute.Result(error="Local model cleanup incomplete; try again.")}
            AndroidLocalInference.configure(app,chatTrial)
            val snapshot=AndroidLocalInference.resources(app)
            android.util.Log.i("AksaraLocalMemory","load context="+model.contextTokens+" availableBytes="+snapshot.availableBytes+" lowMemory="+snapshot.lowMemory+" thermal="+snapshot.thermalStatus+" pssKiB="+android.os.Debug.getPss())
            val loadStarted=android.os.SystemClock.elapsedRealtime()
            if(chatTrial){
                onPhase("local_loading")
                LocalChatTelemetry.loading(snapshot.availableBytes,snapshot.thermalStatus)
            }
            val loaded = CpuLocalInferenceEngine.loadModel(model)
            if (loaded is LocalInferenceResult.Failure)
                return LocalChatRoute.Result(error = "Model setempat gagal dimuat: " + loaded.code.name + (loaded.message?.let{" · "+it}?:""))
            android.util.Log.i("AksaraLocalMemory","loaded pssKiB="+android.os.Debug.getPss())
            val admittedContext=CpuLocalInferenceEngine.currentContextTokens()?:model.contextTokens
            val prompt=promptForContext(admittedContext)
            val generationStarted=android.os.SystemClock.elapsedRealtime()
            if(chatTrial){
                // The chat-only manager admits only the installed, verified Askesis artifact.
                LocalChatTelemetry.loaded(generationStarted-loadStarted,admittedContext,LocalModelUiCatalog.ASKESIS_DISPLAY_NAME)
                onPhase("local_prefill")
            }
            val first=java.util.concurrent.atomic.AtomicBoolean(false)
            var prefillStarted:Long?=null
            val output = CpuLocalInferenceEngine.generateStreaming(
                LocalInferenceRequest(prompt,maxOutputTokens,temperature,applyChatTemplate = true),
                onProgress={stage,input,processed->if(chatTrial){
                    LocalChatTelemetry.progress(stage,input,processed)
                    if(stage==2&&processed==0)prefillStarted=android.os.SystemClock.elapsedRealtime()
                    if(stage==3&&processed==0){
                        prefillStarted?.let{LocalChatTelemetry.prefilled(android.os.SystemClock.elapsedRealtime()-it)}
                        onPhase("local_generating")
                    }
                }}){delta->
                    if(chatTrial&&delta.isNotEmpty()&&first.compareAndSet(false,true))
                        LocalChatTelemetry.firstToken(android.os.SystemClock.elapsedRealtime()-generationStarted)
                    onDelta(delta)
                }
            if(chatTrial&&output is LocalInferenceResult.Success)
                LocalChatTelemetry.generated(output.value.promptTokens,output.value.generatedTokens,android.os.SystemClock.elapsedRealtime()-generationStarted)
            when (output) {
                is LocalInferenceResult.Success -> LocalChatRoute.Result(answer = output.value.text)
                is LocalInferenceResult.Failure -> LocalChatRoute.Result(error = "Inferens setempat gagal: " + output.code.name)
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { LocalChatRoute.Result(error = "Runtime setempat gagal.") }
        finally {
            // Joining/cleanup is independent of the cancelled request.
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                releaseModel("inference-finally")
            }
        }
    }
}
