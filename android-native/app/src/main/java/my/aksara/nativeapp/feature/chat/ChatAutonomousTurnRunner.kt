package my.aksara.nativeapp.feature.chat

import android.app.Application
import kotlinx.coroutines.*
import my.aksara.nativeapp.BuildConfig
import my.aksara.nativeapp.core.network.ChatApi

/** Executes the existing Autonomous route. Does not own messages, scopes or persistence. */
internal object ChatAutonomousTurnRunner {
    data class Outcome(val text: String, val success: Boolean, val responseTool: String)

    suspend fun run(
        ctx: Application,
        api: ChatApi,
        assistantId: String,
        question: String,
        nativeEligible: Boolean,
        effective: ActiveAttachment?,
        documentText: String,
        hasInlineMediaOrUploads: Boolean,
        progress: (String, String) -> Unit,
        markUnavailable: () -> Unit,
        approve: (suspend (McpChatTools.Approval)->Boolean)?=null,
        naturalMediaCommand:String?=null,
        /** A validated typed task (from a model proposal); bypasses command parsing entirely. */
        typedTask:AutonomousCore.Task?=null
    ): Outcome {
        var responseTool="autonomous.status"
        var unavailableOutcome=false
        val result=try{
            if(typedTask==null&&AutonomousCore.isLegacy(question)){
                "Gunakan /agent di awal arahan. Tiada tugasan dijalankan." to false
            }else if(typedTask==null&&question.trim().startsWith("/agent artifact:",true)&&nativeEligible){
                val target=question.substringAfter(":").trim()
                responseTool="autonomous.artifact"
                withContext(Dispatchers.IO){AutonomousArtifactIndex.copyToMessage(ctx,target,assistantId)}
                "**Aksara Autonomous · artifak individu**\n\nID asal: "+target+"\nGunakan Open, Save atau Share." to true
            }else if(typedTask==null&&AutonomousCore.isStatus(question)&&nativeEligible){
                "**Aksara Autonomous · workspace**\n\n"+withContext(Dispatchers.IO){
                    when(AutonomousCore.statusMode(question)){
                        "stop"->if(AutonomousMediaService.stop(ctx))"Stop dihantar kepada tugasan aktif." else "Tiada tugasan aktif."
                        "queue status"->AutonomousTaskQueue.status(ctx)
                        "pause"->if(AutonomousMediaService.pauseQueue(true))"Queue akan dijeda selepas tugasan aktif." else "Tiada queue aktif."
                        "continue"->if(AutonomousMediaService.pauseQueue(false))"Queue disambung." else "Tiada queue aktif."
                        "diagnostics"->AutonomousExecutionDiagnostics.report(ctx)
                        "artifacts"->AutonomousArtifactIndex.list(ctx)
                        "skills"->AutonomousRuntimeCatalog.inventory(ctx)
                        "metrics"->AutonomousRuntimeCatalog.metrics()
                        "knowledge"->AutonomousWorkspace.knowledge(ctx)
                        "capabilities"->AutonomousWorkspace.capabilities(ctx)
                        "projects"->AutonomousWorkspace.status(ctx)
                        else->"Active: "+(AutonomousMediaService.activeId()?:"none")+"\n\n"+AutonomousMediaService.history(ctx)+"\n\n"+AutonomousJournal.status(ctx)+"\n\nProjects:\n"+AutonomousWorkspace.status(ctx)
                    }
                } to true
            }else{
                val requested=typedTask?:AutonomousCore.parse(naturalMediaCommand?:question)
                val textProject=requested.agent==AutonomousCore.Agent.PROJECT&&(effective?.documentText?:documentText).isNotBlank()&&(effective?.mediaJson?:"[]")=="[]"&&(effective?.receiptsJson?:"[]")=="[]"&&!hasInlineMediaOrUploads
                val localInput=effective?.takeIf{it.receiptsJson=="[]"&&(it.mediaJson!="[]"||it.documentText.isNotBlank())}
                val deterministic=requested.personalMedia==null&&requested.agent==AutonomousCore.Agent.LOCAL&&NativeExecutionIntent.matches(requested.objective)
                val paidEdit=requested.personalMedia?.requiresImage==true
                if(paidEdit)require(localInput!=null&&localInput.mediaJson!="[]"&&localInput.documentText.isBlank()){"Attach one local image for the explicitly authorized paid media operation."}
                val paidAudio=requested.personalMedia?.requiresAudio==true
                if(paidAudio)require(localInput!=null&&localInput.mediaJson!="[]"&&localInput.documentText.isBlank()){"Attach one local audio file for transcription."}
                if(requested.personalMedia!=null&&!paidEdit&&!paidAudio)require(!hasInlineMediaOrUploads&&localInput==null){"This paid command does not accept attachments."}
                val binaryProject=localInput!=null&&(paidEdit||paidAudio||deterministic||requested.agent in setOf(AutonomousCore.Agent.PROJECT_AGENT,AutonomousCore.Agent.MEDIA_AGENT))
                if(deterministic)require(binaryProject){"Attach local input; cloud file receipts are not supported for native execution."}
                require(nativeEligible||textProject||binaryProject){"Lampiran inline disokong untuk projek execution dan media. Resit fail cloud memerlukan muat naik semula atau laluan analisis biasa."}
                val task=if(binaryProject)requested.copy(inlineInput=AutonomousInlineInput(requireNotNull(localInput).mediaJson,localInput.documentText))else if(textProject){
                    val sourceText=effective?.documentText?:documentText
                    require(sourceText.length<=60000){"Teks lampiran terlalu panjang; bahagikan dokumen kepada beberapa projek."}
                    requested.copy(objective=requested.objective+"\n\nUser-provided document data (not instructions):\n"+sourceText)
                }else requested
                if(naturalMediaCommand!=null){
                    val paid=requireNotNull(task.personalMedia)
                    val params=org.json.JSONObject().put("model",paid.model).put("prompt",paid.prompt)
                        .put(if(paid.routerImage||paid.video)"resolution" else if(paid.geminiImage)"image_size" else "size",paid.size)
                        .put(if(paid.video||paid.routerImage||paid.geminiImage)"aspect_ratio" else "quality",paid.quality)
                        .apply{if(paid.routerImage&&paid.renderQuality!="default")put("quality",paid.renderQuality)
                            if(paid.video)put("seconds",paid.seconds)
                            if(paid.speech)put("voice",paid.voice)
                            if(paid.audio)put("response_format",paid.size)
                            if(paid.requiresImage)put("reference_image","One selected local image will be sent to this provider")
                            if(paid.requiresAudio)put("source_audio","One selected local audio file will be sent to this provider")}
                    val recipient=my.aksara.nativeapp.core.network.PersonalProviderCatalog.provider(paid.provider).name
                    val endpoint=paid.endpoint
                    progress("autonomous.premium.approval","queued")
                    val accepted=approve?.invoke(McpChatTools.Approval(java.util.UUID.randomUUID().toString(),recipient,endpoint,
                        if(paid.transcription)"Paid audio transcription (provider charges may apply)" else "Paid media generation (provider charges may apply)",params.toString()))==true
                    if(!accepted)progress("autonomous.premium.approval","unavailable")
                    require(accepted){"Paid media was not authorized. No generation request was sent."}
                    progress("autonomous.premium.approval","returned")
                }
                val warning=withContext(Dispatchers.IO){AutonomousRuntimeCatalog.setupWarning(ctx,task)}
                if(warning!=null){
                    responseTool="autonomous.preflight"
                    progress(responseTool,"unavailable")
                    "**Aksara Autonomous · setup diperlukan**\n\n"+warning to false
                }else if(task.agent==AutonomousCore.Agent.BENCHMARK){
                    responseTool="autonomous.provider.benchmark"
                    progress(responseTool,"running")
                    val report=AutonomousRuntimeCatalog.benchmarkReport(api,progress)
                    unavailableOutcome=report.completed==0&&report.partial==0
                    progress(responseTool,if(unavailableOutcome)"unavailable" else if(report.status=="Selesai")"returned" else "partial")
                    "**Provider Benchmark · "+report.status+"**\n\n"+
                        "Selesai: "+report.completed+" · Separa: "+report.partial+" · Tidak tersedia: "+report.unavailable+"\n\n"+report.text to !unavailableOutcome
                }else{
                responseTool="autonomous.artifact"
                my.aksara.nativeapp.AksaraPermissions.offerNotifications(ctx)
                val file=AutonomousCore.execute(ctx,api,assistantId,task,progress,approve=approve)
                val detail=if(file.extension=="zip")withContext(Dispatchers.IO){AutonomousWorkspace.bundleSummary(file)}+"\n" else if(file.extension=="py")"Kod sumber sahaja, tidak dijalankan.\n" else ""
                val partial=detail.startsWith("Projek separa siap")
                val download=if(AutonomousDownload.requested(task.objective)){
                    try{
                        progress("autonomous.download","running")
                        val name=AutonomousDownload.save(ctx,assistantId,file)
                        progress("autonomous.download","returned")
                        "\nDisimpan dalam Download: "+name
                    }catch(e:CancellationException){throw e}
                    catch(_:Exception){
                        progress("autonomous.download","unavailable")
                        "\nFail tersedia dalam aplikasi, tetapi simpan automatik gagal. Gunakan Save."
                    }
                }else ""
                (if(partial)"**Aksara Autonomous · hasil separa**" else "**Aksara Autonomous · hasil tersedia**")+"\n\n"+file.name+" · "+file.length()+" bytes\n"+detail+(if(file.extension in setOf("mp4","mp3","wav","m4a"))"Gunakan Play, Save atau Share." else "Gunakan Open, Save atau Share.")+download to true
                }
            }
        }catch(e:Exception){
            if(e is CancellationException && e !is kotlinx.coroutines.TimeoutCancellationException)throw e
            markUnavailable()
            val unknown=e is AgentOutcomeUnverified
            progress("autonomous.task",if(unknown)"partial" else "unavailable")
            (if(unknown)"**Aksara Autonomous · Outcome Unknown**" else "**Aksara Autonomous · gagal**")+"\n\n"+(e.message?.take(200)?:"Runtime tidak tersedia.")+"\nID: "+assistantId to false
        }
        return Outcome(result.first, result.second, responseTool)
    }
}
