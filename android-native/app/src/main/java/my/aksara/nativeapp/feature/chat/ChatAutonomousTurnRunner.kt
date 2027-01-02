package my.aksara.nativeapp.feature.chat

import android.app.Application
import kotlinx.coroutines.*
import my.aksara.nativeapp.core.design.appText
import my.aksara.nativeapp.core.network.ChatApi

/** Executes one typed or on-device task. Does not own messages, scopes or persistence. */
internal object ChatAutonomousTurnRunner {
    data class Outcome(val text: String, val success: Boolean, val responseTool: String,val audit:Map<String,String> = emptyMap(),val partial:Boolean=false)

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
        approve: (suspend (McpChatTools.Approval)->ApprovalChoice)?=null,
        /** A validated typed task; without one, [question] is a fixed on-device conversion. */
        typedTask:AutonomousCore.Task?=null
    ): Outcome {
        val steps=AutonomousRuntimeCatalog.Steps()
        var responseTool="autonomous.task"
        var deliveredPartial=false
        val result=try{
            val requested=typedTask?:AutonomousCore.onDevice(question)
            val textProject=requested.agent==AutonomousCore.Agent.PROJECT&&(effective?.documentText?:documentText).isNotBlank()&&(effective?.mediaJson?:"[]")=="[]"&&(effective?.receiptsJson?:"[]")=="[]"&&!hasInlineMediaOrUploads
            val localInput=effective?.takeIf{it.receiptsJson=="[]"&&(it.mediaJson!="[]"||it.documentText.isNotBlank())}
            val deterministic=requested.personalMedia==null&&requested.agent==AutonomousCore.Agent.LOCAL&&NativeExecutionIntent.matches(requested.objective)
            val paidEdit=requested.personalMedia?.requiresImage==true
            if(paidEdit)require(localInput!=null&&localInput.mediaJson!="[]"&&localInput.documentText.isBlank()){"Attach one local image for the explicitly authorized paid media operation."}
            val paidAudio=requested.personalMedia?.requiresAudio==true
            if(paidAudio)require(localInput!=null&&localInput.mediaJson!="[]"&&localInput.documentText.isBlank()){"Attach one local audio file for transcription."}
            if(requested.personalMedia!=null&&!paidEdit&&!paidAudio)require(!hasInlineMediaOrUploads&&localInput==null){"This paid request does not accept attachments."}
            val binaryProject=localInput!=null&&(paidEdit||paidAudio||deterministic||requested.agent in setOf(AutonomousCore.Agent.PROJECT_AGENT,AutonomousCore.Agent.MEDIA_AGENT))
            if(deterministic)require(binaryProject){"Attach local input; cloud file receipts are not supported for native execution."}
            require(nativeEligible||textProject||binaryProject){"Inline attachments are supported for execution and media projects. A cloud file receipt needs a new upload or the regular analysis route."}
            val task=if(binaryProject)requested.copy(inlineInput=AutonomousInlineInput(requireNotNull(localInput).mediaJson,localInput.documentText))else if(textProject){
                val sourceText=effective?.documentText?:documentText
                require(sourceText.length<=60000){"Attachment text is too long; split the document into several projects."}
                requested.copy(objective=requested.objective+"\n\nUser-provided document data (not instructions):\n"+sourceText)
            }else requested
            // Recovery reads an operation that was already approved and charged.
            task.personalMedia?.takeIf{it.recoveryId==null}?.let{paid->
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
                    if(paid.transcription)"Paid audio transcription (provider charges may apply)" else "Paid media generation (provider charges may apply)",params.toString()))?.allowed==true
                if(!accepted)progress("autonomous.premium.approval","unavailable")
                require(accepted){"Paid media was not authorized. No generation request was sent."}
                progress("autonomous.premium.approval","returned")
            }
            val warning=withContext(Dispatchers.IO){AutonomousRuntimeCatalog.setupWarning(ctx,task)}
            if(warning!=null){
                responseTool="autonomous.preflight"
                progress(responseTool,"unavailable")
                appText("**Aksara Autonomous · setup needed**\n\n","**Aksara Autonomous · setup diperlukan**\n\n")+warning to false
            }else{
            responseTool="autonomous.artifact"
            my.aksara.nativeapp.AksaraPermissions.offerNotifications(ctx)
            val file=AutonomousCore.execute(ctx,api,assistantId,task,progress,steps=steps,approve=approve)
            val detail=if(file.extension=="zip")withContext(Dispatchers.IO){AutonomousWorkspace.bundleSummary(file)}+"\n" else if(file.extension=="py")appText("Source code only; it was not run.\n","Kod sumber sahaja, tidak dijalankan.\n") else ""
            val title=withContext(Dispatchers.IO){
                deliveredPartial=file.extension=="zip"&&(AutonomousWorkspace.partial(file)||AutonomousWorkspace.unverified(file))
                AutonomousWorkspace.resultTitle(file)
            }
            val download=if(AutonomousDownload.requested(task.objective)){
                try{
                    progress("autonomous.download","running")
                    val name=AutonomousDownload.save(ctx,assistantId,file)
                    progress("autonomous.download","returned")
                    appText("\nSaved in Download: ","\nDisimpan dalam Download: ")+name
                }catch(e:CancellationException){throw e}
                catch(_:Exception){
                    progress("autonomous.download","unavailable")
                    appText("\nThe file is in the app, but it could not be saved automatically. Use Save.","\nFail tersedia dalam aplikasi, tetapi simpan automatik gagal. Gunakan Save.")
                }
            }else ""
            title+"\n\n"+file.name+" · "+file.length()+" bytes\n"+detail+(if(file.extension in setOf("mp4","mp3","wav","m4a"))appText("Use Play, Save or Share.","Gunakan Play, Save atau Share.") else appText("Use Open, Save or Share.","Gunakan Open, Save atau Share."))+download to !deliveredPartial
            }
        }catch(e:Exception){
            if(e is CancellationException && e !is kotlinx.coroutines.TimeoutCancellationException)throw e
            markUnavailable()
            val draft=withContext(Dispatchers.IO){AutonomousJournal.savedDraft(ctx,assistantId)?.draft}
            if(draft!=null){
                progress("autonomous.content","partial")
                val reason=if(draft.pending)appText("Incomplete or unconfirmed section. No automatic replay.","Bahagian terpotong atau belum disahkan. Tiada permintaan diulang secara automatik.")
                    else appText("Saved sections are kept.","Bahagian yang siap telah disimpan.")
                val preview=(draft.parts+draft.fragment).joinToString("\n\n").takeLast(6000)
                return Outcome(appText("**Incomplete document**","**Dokumen belum siap**")+" "+draft.parts.size+"/"+draft.outline.size+
                    "\n"+reason+"\nID: "+assistantId+"\n\n"+preview,false,responseTool,steps.snapshot(),partial=true)
            }
            val unknown=e is AgentOutcomeUnverified
            progress("autonomous.task",if(unknown)"partial" else "unavailable")
            (if(unknown)"**Aksara Autonomous · Outcome Unknown**" else appText("**Aksara Autonomous · failed**","**Aksara Autonomous · gagal**"))+"\n\n"+(e.message?.take(200)?:"Runtime is unavailable.")+"\nID: "+assistantId to false
        }
        return Outcome(result.first, result.second, responseTool,steps.snapshot(),partial=deliveredPartial)
    }
}
