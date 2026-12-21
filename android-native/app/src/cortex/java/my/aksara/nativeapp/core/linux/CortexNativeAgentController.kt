package my.aksara.nativeapp.core.linux

import my.aksara.nativeapp.core.runCatchingCancellable
import android.app.Application
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.*
import my.aksara.nativeapp.feature.chat.AksaraRuntimeService
import my.aksara.nativeapp.feature.chat.NativeRuntimeBus

/** [directory] is the Terminal's resolved working directory (host path); empty runs in the named workspace. */
internal data class CortexNativeRequest(val operation:String,val prompt:String="",val directory:String="")
/** The Terminal directory became unusable between submission and dispatch; nothing was started. */
internal class CortexDirectoryUnavailable(message:String):IllegalStateException(message)
internal data class CortexNativeTurn(val workspace:String,val prompt:String,val answer:String,val status:String,val session:String,val durationMs:Long?=null,val completedAtMs:Long?=null,val exitCode:Int?=null)
internal data class CortexNativeState(
    val workspace:String="default",val mode:String="build",val model:String="",val provider:String="",val session:String="",val profileId:String="",
    val pending:CortexNativeRequest?=null,val operation:String="",val status:String="Idle",
    val stages:Map<String,String> = emptyMap(),val activity:List<String> = emptyList(),
    val liveOperation:String="",val liveDetail:String="",
    val artifacts:List<CortexPreviewRuntime.StorageEntry> = emptyList(),val artifactNotice:Boolean=false,val artifactPartial:Boolean=false,
    val answer:String="",val prompt:String="",val turns:List<CortexNativeTurn> = emptyList(),val logs:List<String> = emptyList(),val toolEvidence:List<String> = emptyList(),
    val cancelOutcome:String="",val inspection:String="",val results:List<String> = emptyList(),val exit:Int?=null,val diagnostic:String="",
    val startedElapsedMs:Long=0L,val durationMs:Long?=null,val approval:CortexNativeApproval?=null,val approvalSending:Boolean=false,
    /** Directory of the last dispatched run (host path; empty = named workspace). A different one starts a new engine session. */
    val directory:String=""
) {
    fun configured(workspace:String,mode:String,model:String,provider:String,session:String):CortexNativeState {
        val changed=workspace!=this.workspace||mode!=this.mode||model!=this.model||provider!=this.provider||session!=this.session
        return copy(workspace=workspace,mode=mode,model=model,provider=provider,session=if(workspace!=this.workspace||model!=this.model||provider!=this.provider)"" else session,
            status=if(changed)"Idle" else status,operation=if(changed)"" else operation,
            answer=if(changed)"" else answer,prompt=if(changed)"" else prompt,
            artifacts=if(changed)emptyList() else artifacts,artifactNotice=if(changed)false else artifactNotice,artifactPartial=if(changed)false else artifactPartial,
            toolEvidence=if(changed)emptyList() else toolEvidence,exit=if(changed)null else exit,
            diagnostic=if(changed)"" else diagnostic,results=emptyList(),inspection="",startedElapsedMs=if(changed)0L else startedElapsedMs,durationMs=if(changed)null else durationMs)
    }
}

/** Main-thread state owner; does not replay prompts after process death or write credentials. */
internal class CortexNativeAgentController(private val app:Application,private val scope:CoroutineScope,private val changed:()->Unit) {
    private val states=mutableStateMapOf<CortexSlot,CortexNativeState>()
    private val jobs=mutableStateMapOf<CortexSlot,Job>()
    private val checkpoints=app.getSharedPreferences("cortex_native_sessions",android.content.Context.MODE_PRIVATE)
    private val history=CortexAgentHistory(app)
    private val credentials=mutableStateMapOf<CortexSlot,CortexAgentCredential>()
    private val profileActive=mutableStateMapOf<CortexSlot,Boolean>()
    private val inferenceOnline=mutableStateMapOf<CortexSlot,Boolean>()
    private val providerReceipts=mutableStateMapOf<CortexSlot,CortexProviderEvidence>()
    fun providerEvidence(slot:CortexSlot)=providerReceipts[slot]
    fun isOnline(slot:CortexSlot)=inferenceOnline[slot]==true
    private val historyReady=mutableStateMapOf<CortexSlot,Boolean>()
    private val historyReadable=mutableStateMapOf<CortexSlot,Boolean>()
    private val queues=mutableStateMapOf<CortexSlot,CortexNativeQueue>()
    private val queueReadable=mutableStateMapOf<CortexSlot,Boolean>()
    private val queueJobs=mutableStateMapOf<CortexSlot,Job>()
    init {
        for(slot in listOf(CortexSlot.OPENCODE,CortexSlot.HERMES)) {
            checkpoints.getString(slot.name,null)?.let{CortexSessionCheckpoint.decode(it)}?.let{restored->
                states[slot]=restored // Reconcile the route only after reading the encrypted profile selection.
            }
        }
    }
    init {
        val cutoff=System.currentTimeMillis()
        scope.launch(Dispatchers.IO) {
            app.cacheDir.listFiles().orEmpty().filter{it.isFile&&it.name.startsWith("cortex-native-")&&it.lastModified()<cutoff}.forEach{it.delete()}
            for(slot in listOf(CortexSlot.OPENCODE,CortexSlot.HERMES)) {
                val logs=CortexDiagnosticJournal(java.io.File(app.filesDir,"cortex-diagnostics"),id(slot)).tail()
                val saved=runCatchingCancellable{history.load(slot)}
                val savedQueue=runCatchingCancellable{history.loadQueue(slot)}
                val profileLoad=runCatchingCancellable{CortexProfileVault.snapshot(app,slot)}
                withContext(Dispatchers.Main) {
                    historyReadable[slot]=saved.isSuccess
                    queueReadable[slot]=savedQueue.isSuccess
                    savedQueue.getOrNull()?.let{queues[slot]=it}
                    update(slot){s->s.copy(turns=saved.getOrDefault(emptyList()),logs=if(s.logs.isEmpty())logs else s.logs,
                        diagnostic=if(saved.isFailure)"Local history could not be decrypted; existing file retained." else s.diagnostic)}
                    val profile=profileLoad.getOrNull()?.let{snapshot->snapshot.profiles.firstOrNull{it.id==snapshot.active}}
                    profileActive[slot]=profile!=null
                    if(profileLoad.isSuccess)update(slot){old->
                        when{
                            profile!=null && (old.profileId!=profile.id||old.model!=profile.model||old.provider!=profile.provider)->old.copy(profileId=profile.id,model=profile.model,provider=profile.provider,session="")
                            profile==null && (old.profileId.isNotBlank()||slot==CortexSlot.HERMES&&(old.model!="aksara-auto-free"||old.provider.isNotBlank()))->old.copy(profileId="",model=if(slot==CortexSlot.HERMES)"aksara-auto-free" else "",provider="",session="")
                            else->old
                        }
                    }else update(slot){it.copy(diagnostic="Credential Vault unavailable; profile selection not verified.")}
                    historyReady[slot]=true
                }
            }
        }
    }
    fun state(slot:CortexSlot)=states[slot]?:CortexNativeState()
    fun historyReady(slot:CortexSlot)=historyReady[slot]==true
    fun hasSessionCredential(slot:CortexSlot)=credentials.containsKey(slot)
    fun hasNativeProvider(slot:CortexSlot)=slot==CortexSlot.HERMES||hasSessionCredential(slot)||profileActive[slot]==true
    fun setSessionCredential(slot:CortexSlot,provider:String,model:String,key:String):Boolean {
        if(slot!=CortexSlot.OPENCODE||profileActive[slot]==true||isBusy(slot)||queueRunning(slot)||state(slot).pending!=null)return false
        val current=state(slot)
        val variable=CortexAgentProviders.variable(slot,provider)?:return false
        if(!Regex("[A-Za-z0-9._:/@+-]{1,160}").matches(model)||(slot==CortexSlot.OPENCODE&&!model.startsWith(provider+"/")))return false
        val credential=runCatching{CortexAgentCredential(variable,key)}.getOrNull()?:return false
        val sameRoute=if(slot==CortexSlot.OPENCODE)current.model==model else current.model==model&&current.provider==provider
        inferenceOnline.remove(slot);providerReceipts.remove(slot)
        if(!settings(slot,current.workspace,current.mode,model,"",if(sameRoute)current.session else ""))return false
        credentials[slot]=credential
        update(slot){it.copy(status="Idle",diagnostic="",exit=null)}
        return true
    }
    fun clearSessionCredential(slot:CortexSlot){if(!isBusy(slot)&&!queueRunning(slot)&&state(slot).pending==null){credentials.remove(slot);invalidateVerification(slot)}}
    fun profileChanged(slot:CortexSlot,profile:CortexProfileInfo?){
        if(slot==CortexSlot.MAIN)return
        profileActive[slot]=profile!=null
        credentials.remove(slot);inferenceOnline.remove(slot);providerReceipts.remove(slot)
        update(slot){it.copy(profileId=profile?.id.orEmpty(),model=profile?.model?:if(slot==CortexSlot.HERMES)"aksara-auto-free" else "",provider=profile?.provider.orEmpty(),session="",status="Idle",diagnostic="",exit=null)}
    }
    fun isBusy(slot:CortexSlot)=jobs[slot]?.isCompleted==false
    fun activeSlots()=jobs.filterValues{!it.isCompleted}.keys.toSet()
    private fun update(slot:CortexSlot,f:(CortexNativeState)->CortexNativeState){
        val old=state(slot)
        val next=f(old)
        states[slot]=next
        if(slot!=CortexSlot.MAIN&&old.status!=next.status){
            NativeRuntimeBus.publishAgentState(id(slot),next.status,next.durationMs?:0L)
        }
        fun checkpoint(s:CortexNativeState)=CortexSessionCheckpoint.encode(s,CortexSessionCheckpoint.needsRecovery(s.status))
        val encoded=checkpoint(next)
        if(encoded!=checkpoint(old))checkpoints.edit().putString(slot.name,encoded).apply()
    }
    private fun id(slot:CortexSlot)=if(slot==CortexSlot.OPENCODE)"opencode" else "hermes"
    fun request(slot:CortexSlot,operation:String,prompt:String="",fromQueue:Boolean=false,directory:String=""):Boolean {
        if(slot==CortexSlot.MAIN||!historyReady(slot)||historyReadable[slot]!=true||isBusy(slot)||(!fromQueue&&queueRunning(slot))||state(slot).pending!=null||operation !in setOf("install","test","run"))return false
        if(operation=="run"&&(prompt.isBlank()||prompt.length>16000))return false
        if(directory.isNotEmpty()&&(operation!="run"||!directory.startsWith("/")))return false
        update(slot){it.copy(pending=CortexNativeRequest(operation,prompt,directory))}
        return true
    }
    fun dismiss(slot:CortexSlot){update(slot){it.copy(pending=null)}}
    fun dismissArtifactNotice(slot:CortexSlot){update(slot){it.copy(artifactNotice=false)}}
    fun showArtifactNotice(slot:CortexSlot){if(!isBusy(slot)&&state(slot).artifacts.isNotEmpty())update(slot){it.copy(artifactNotice=true)}}
    fun invalidateVerification(slot:CortexSlot){
        inferenceOnline.remove(slot);providerReceipts.remove(slot)
        if(!isBusy(slot)&&state(slot).status=="Verified")update(slot){it.copy(status="Idle",answer="",exit=null,diagnostic="")}
    }
    fun selectWorkspace(slot:CortexSlot,name:String){val s=state(slot);settings(slot,name,s.mode,s.model,s.provider,"")}
    fun resumeSession(slot:CortexSlot,id:String){val s=state(slot);settings(slot,s.workspace,s.mode,s.model,s.provider,id)}
    /** Only display-cache sessions already bound to this engine and workspace are offered here.
     * Selecting a session changes the existing route; it does not dispatch, replay or switch providers. */
    fun workspaceSessions(slot:CortexSlot):List<CortexNativeTurn>{
        val current=state(slot)
        return current.turns.asReversed().filter{it.workspace==current.workspace&&Regex("[A-Za-z0-9_.:-]{1,160}").matches(it.session)}
            .distinctBy{it.session}.take(40)
    }
    fun resumeWorkspaceSession(slot:CortexSlot,session:String):Boolean{
        val current=state(slot)
        if(workspaceSessions(slot).none{it.session==session})return false
        return settings(slot,current.workspace,current.mode,current.model,current.provider,session)
    }
    fun settings(slot:CortexSlot,workspace:String,mode:String,model:String,provider:String,session:String):Boolean {
        if(isBusy(slot)||queueRunning(slot)||state(slot).pending!=null||slot==CortexSlot.MAIN)return false
        if(!Regex("[A-Za-z0-9][A-Za-z0-9_-]{0,47}").matches(workspace))return false
        if(mode !in setOf("plan","build")||model.isNotEmpty()&&!Regex("[A-Za-z0-9._:/@+-]{1,160}").matches(model)||
            provider.isNotEmpty()&&!Regex("[a-zA-Z0-9_-]{1,60}").matches(provider)||session.isNotEmpty()&&!Regex("[A-Za-z0-9_.:-]{1,160}").matches(session))return false
        val old=state(slot)
        if(slot==CortexSlot.OPENCODE&&(old.model!=model||old.provider!=provider)){inferenceOnline.remove(slot);providerReceipts.remove(slot);credentials.remove(slot)}
        update(slot){if(profileActive[slot]==true)it.configured(workspace,mode,old.model,old.provider,session) else if(slot==CortexSlot.HERMES) it.configured(workspace,mode,"aksara-auto-free","",session).copy(session=if(workspace==old.workspace)session else "") else it.configured(workspace,mode,model,provider,session)}
        return true
    }
    private fun resourceWarning():String? {
        val manager=app.getSystemService(android.app.ActivityManager::class.java)?:return null
        val memory=android.app.ActivityManager.MemoryInfo().also{manager.getMemoryInfo(it)}
        val thermal=app.getSystemService(android.os.PowerManager::class.java)?.currentThermalStatus?:0
        return if(memory.lowMemory||thermal>=android.os.PowerManager.THERMAL_STATUS_SEVERE)
            "Android reports memory or thermal pressure; execution remains cancellable. Performance may be reduced." else null
    }
    fun confirm(slot:CortexSlot,finished:()->Unit):Boolean {
        val old=state(slot);val req=old.pending?:return false
        if(isBusy(slot))return false
        // Serialize writes to one shared workspace; distinct workspaces can execute concurrently.
        val other=activeSlots().filter{it!=slot}
        fun place(s:CortexNativeState,r:CortexNativeRequest?)=r?.directory?.takeIf{it.isNotEmpty()}?:s.directory.takeIf{s.operation=="run"&&it.isNotEmpty()}?:"workspace:"+s.workspace
        if(req.operation=="run"&&other.any{state(it).operation=="run"&&place(state(it),null)==place(old,req)}){
            update(slot){it.copy(diagnostic="This workspace is in use by another agent. Wait for it to finish or choose another workspace.")}
            return false
        }
        if(other.isNotEmpty()&&my.aksara.nativeapp.feature.chat.NativeResourceGovernor.parallelism(app)<2){
            update(slot){it.copy(diagnostic="Resource pressure: an agent is already running. Confirm again when it finishes.")}
            return false
        }
        val warning=resourceWarning()
        val started=android.os.SystemClock.elapsedRealtime()
        if(req.operation in setOf("run","test"))providerReceipts.remove(slot)
        update(slot){it.copy(startedElapsedMs=started,durationMs=null,approval=null,approvalSending=false,pending=null,operation=req.operation,status=if(req.operation=="install")"Installing" else "Running",stages=emptyMap(),activity=emptyList(),liveOperation="Waiting for engine event",liveDetail="",artifacts=emptyList(),artifactNotice=false,artifactPartial=false,logs=listOfNotNull(warning),cancelOutcome="",toolEvidence=emptyList(),answer="",prompt=req.prompt,exit=null,diagnostic="",inspection="",results=emptyList())}
        val cancellationOwner=Any()
        val activityLabel=CORTEX_ACTIVITY
        val job=scope.launch(start=CoroutineStart.LAZY) {
            var executionDispatched=false
            val timeline=CortexRequestTimeline(android.os.SystemClock::elapsedRealtime)
            var timedExit:Int?=null
            try {
                // The Terminal's directory is re-validated now; a directory that vanished is reported, never replaced.
                val folder=withContext(Dispatchers.IO){
                    if(req.directory.isEmpty())CortexNativeAgentEngine.workspace(app,old.workspace)
                    else when(val checked=CortexWorkingDirectory.recheck(java.io.File(req.directory),CortexAgentRuntime.root(app),CortexAgentRuntime.rootAliases(app))){
                        is CortexWorkingDirectory.Result.Ready->checked.host
                        is CortexWorkingDirectory.Result.Unavailable->throw CortexDirectoryUnavailable(CortexWorkingDirectory.explain(checked,false))
                    }
                }
                val directoryChanged=req.operation=="run"&&req.directory!=old.directory
                if(req.operation=="run")update(slot){it.copy(directory=req.directory)}
                timeline.mark("directory")
                val before=if(req.operation=="run")try{CortexArtifacts.snapshot(app,folder)}catch(e:CancellationException){throw e}catch(_:Exception){null} else null
                timeline.mark("snapshot")
                val profile=if(req.operation=="install")null else withContext(Dispatchers.IO){CortexProfileVault.selected(app,slot)}
                val resolvedModel=if(profile!=null)profile.info.model else if(slot==CortexSlot.HERMES) "aksara-auto-free" else if(slot==CortexSlot.OPENCODE&&req.operation in setOf("run","test")&&old.model.isBlank()&&old.session.isBlank()){
                    val models=CortexNativeAgentEngine.inspect(app,id(slot),folder,"models")
                    timeline.mark("models_listed")
                    models.firstOrNull{it=="opencode/big-pickle"} ?: ""
                }else old.model
                val resolvedProvider=profile?.info?.provider?:if(slot==CortexSlot.HERMES)"" else old.provider
                // An engine session belongs to one directory (the OpenCode bridge refuses a mismatched one).
                val routeChanged=resolvedModel!=old.model||resolvedProvider!=old.provider||profile?.info?.id.orEmpty()!=old.profileId||directoryChanged
                if(routeChanged&&req.operation!="install")update(slot){it.copy(profileId=profile?.info?.id.orEmpty(),model=resolvedModel,provider=resolvedProvider,session="")}
                // An asynchronous apply() alone is not a durable pre-dispatch receipt.
                // If storage fails, do not launch a task that cannot be recovered safely.
                val dispatchCheckpoint=CortexSessionCheckpoint.encode(state(slot),true)
                check(withContext(Dispatchers.IO){checkpoints.edit().putString(slot.name,dispatchCheckpoint).commit()}) {
                    "Native execution checkpoint could not be saved"
                }
                ensureActive()
                executionDispatched=true
                timeline.mark("dispatch")
                var textEvents=0;var toolEvents=0
                val result=CortexNativeAgentEngine.execute(app,id(slot),folder,req.operation,req.prompt,old.mode,resolvedModel,resolvedProvider,if(routeChanged)"" else old.session,profile?.credential()?:credentials[slot]){event->
                    timeline.event(event.type)
                    if(event.type=="text")textEvents++
                    if(event.type=="tool_result" || event.type=="tool" && event.text=="completed")toolEvents++
                    update(slot){s->
                        val activity=when(event.type){
                            "stage"->s.activity+("${event.label}: ${event.text}")
                            "start","step_finish","tool","tool_result","error","result","waiting","cancel"->s.activity+(event.type.replace('_',' ')+": "+event.label+if(event.type in setOf("tool","tool_result"))" "+event.text else "")
                            else->s.activity
                        }
                        val operation=when(event.type){
                            "stage"->event.label+" · "+event.text
                            "start"->event.label.ifBlank{"Engine started"}
                            "approval"->"Waiting for your approval"
                            "approval_closed"->"Awaiting engine event"
                            "text"->"Receiving agent response"
                            "tool"->event.label.ifBlank{"Tool"}+event.text.takeIf{it.isNotBlank()}?.let{" · "+it}.orEmpty()
                            "tool_result"->event.label.ifBlank{"Tool"}+" · "+event.text.ifBlank{"Returned"}
                            "step_finish"->"Step finished · "+event.label
                            "result"->"Final result received"
                            "waiting"->"Waiting for engine event"
                            "error"->"Engine reported an error"
                            "cancel"->"Cancellation · "+event.label
                            else->s.liveOperation
                        }
                        val detail=when(event.type){
                            "tool","tool_result"->event.detail.lineSequence().firstOrNull{it.startsWith("Command: ")}?.take(180).orEmpty()
                            "log"->s.liveDetail
                            else->""
                        }
                        s.copy(approval=when(event.type){"approval"->event.approval;"approval_closed"->if(s.approval?.nonce==event.text)null else s.approval;else->s.approval},
                            approvalSending=if(event.type=="approval"||event.type=="approval_closed"&&s.approval?.nonce==event.text)false else s.approvalSending,
                            liveOperation=operation,liveDetail=detail,cancelOutcome=if(event.type=="cancel")event.label else s.cancelOutcome,stages=if(event.type=="stage")s.stages+(event.label to event.text)else s.stages,
                            activity=activity.takeLast(100),logs=if(event.type=="log")(s.logs+event.text.lines()).takeLast(1000) else s.logs,
                            toolEvidence=if(event.type in setOf("tool","tool_result")&&event.detail.isNotEmpty())(s.toolEvidence+(event.label+" · "+event.text+"\n"+event.detail)).takeLast(40) else s.toolEvidence,session=if(req.operation=="run"&&event.session.isNotEmpty())event.session else s.session,
                            answer=when(event.type){"text"->(s.answer+event.text).take(100000);"result"->event.text;else->s.answer})
                    }
                }
                timeline.mark("engine_exit")
                timedExit=result.exit
                if(req.operation in setOf("test","run")){
                    inferenceOnline[slot]=result.exit==0&&result.answer.isNotBlank()
                    providerReceipts[slot]=CortexProviderEvidence(req.operation,inferenceOnline[slot]==true,result.exit,(android.os.SystemClock.elapsedRealtime()-started).coerceAtLeast(0L),result.events,textEvents,toolEvents,result.diagnostic.takeIf{it in setOf("Provider Authentication Failed","Provider Quota / Rate Limit","Provider Billing / Credits","Network / TLS Failure","Model / Provider Configuration","Model / Provider Configuration (HTTP 404)")}.orEmpty())
                }
                val engineStatus=when(result.exit){0->if(req.operation=="install")"Installed" else if(req.operation=="test")"Verified" else "Completed";69->"Repair Required";75->"Agent Busy";76->"Resource Restricted";124->"Timeout or Output Limit";70->if(result.diagnostic=="Native Runtime / Dependency Failure")"Runtime / Dependency Failure" else "Unsupported or Incomplete Stream";130,143->"Interrupted";else->"Failed"}
                val after=if(req.operation=="run"&&before!=null)try{CortexArtifacts.snapshot(app,folder)}catch(e:CancellationException){throw e}catch(_:Exception){null} else null
                val artifacts=if(before!=null&&after!=null)CortexArtifacts.changes(before,after) else emptyList()
                timeline.mark("artifacts")
                val partial=req.operation=="run"&&(before==null||after==null||before.partial||after.partial||artifacts.size>30||result.exit!=0)
                val missing=if(req.operation=="run"&&result.exit==0)CortexTaskEvidence.missing(req.prompt,artifacts.filter{it.bytes>0}.map{it.relative})else emptySet()
                val status=if(req.operation=="run"&&!result.terminal&&!(result.events==0&&result.exit in setOf(69,75,126,127)))"Outcome Unknown" else if(missing.isNotEmpty()||(req.operation=="run"&&result.exit==0&&(partial||result.answer.isBlank()&&artifacts.isEmpty())))"Partial / Unverified" else if(req.operation=="test"&&result.exit==0&&result.answer.isBlank())"Partial / Unverified" else engineStatus
                val evidenceDiagnostic=if(status=="Outcome Unknown")listOf(result.diagnostic,"Inspect the recorded session and Storage before retrying.").filter{it.isNotBlank()}.joinToString(" · ") else if(missing.isNotEmpty())"Requested artifact not observed: "+missing.joinToString()+". Inspect Storage; engine exit is not task verification." else if(status=="Partial / Unverified"&&result.diagnostic.isBlank())"Execution evidence incomplete. Inspect session and Storage before continuing." else result.diagnostic
                update(slot){s->s.copy(status=status,artifacts=artifacts.take(30),artifactNotice=artifacts.isNotEmpty(),artifactPartial=partial,liveOperation="",liveDetail="",exit=result.exit,diagnostic=evidenceDiagnostic,answer=if(req.operation=="run"||req.operation=="test")result.answer else s.answer,
                    turns=if(req.operation=="run")(s.turns+CortexNativeTurn(old.workspace,req.prompt,result.answer,status,result.session.ifEmpty{old.session},(android.os.SystemClock.elapsedRealtime()-started).coerceAtLeast(0L),System.currentTimeMillis(),result.exit)).takeLast(12) else s.turns)}
                if(req.operation=="run")persistHistory(slot)
            }catch(e:CancellationException){
                update(slot){s->s.copy(status=when(s.cancelOutcome){"cancelled"->"Cancelled";"completed"->"Completed Before Stop";"failed"->"Failed Before Stop";else->"Outcome Unknown"},
                    diagnostic=if(s.cancelOutcome in setOf("cancelled","completed","failed"))"" else "Local client stopped; task cancellation was not confirmed. Inspect the recorded session before resuming.")}
                if(req.operation=="run"){
                    update(slot){s->s.copy(turns=(s.turns+CortexNativeTurn(old.workspace,req.prompt,s.answer,s.status,s.session.ifEmpty{old.session},(android.os.SystemClock.elapsedRealtime()-started).coerceAtLeast(0L),System.currentTimeMillis(),s.exit)).takeLast(12))}
                    withContext(NonCancellable){persistHistory(slot)}
                }
                throw e
            }
            catch(failure:Exception){
                inferenceOnline.remove(slot)
                val failureStatus=if(executionDispatched)"Outcome Unknown" else "Failed"
                val detail=if(failure is CortexDirectoryUnavailable)failure.message.orEmpty() else if(executionDispatched)"Native execution ended without a confirmed outcome. Inspect the session and Storage before retrying." else "Native execution could not start or save its recovery checkpoint. Inspect View Logs or repair."
                update(slot){s->s.copy(status=failureStatus,diagnostic=detail,activity=(s.activity+detail).takeLast(100),
                    turns=if(req.operation=="run")(s.turns+CortexNativeTurn(old.workspace,req.prompt,s.answer,failureStatus,s.session.ifEmpty{old.session},(android.os.SystemClock.elapsedRealtime()-started).coerceAtLeast(0L),System.currentTimeMillis(),s.exit)).takeLast(12) else s.turns)}
                if(req.operation=="run")persistHistory(slot)
            }
            finally{
                timeline.mark("finished")
                // Measured phases only, kept in the private diagnostic journal and View Logs.
                val timing=timeline.summary(req.operation,timedExit)
                withContext(NonCancellable+Dispatchers.IO){CortexDiagnosticJournal(java.io.File(app.filesDir,"cortex-diagnostics"),id(slot)).append(timing)}
                update(slot){it.copy(approval=null,approvalSending=false,startedElapsedMs=0L,durationMs=(android.os.SystemClock.elapsedRealtime()-started).coerceAtLeast(0L),logs=(it.logs+timing).takeLast(1000))}
                NativeRuntimeBus.cancellations.unregister(activityLabel,cancellationOwner)
                jobs.remove(slot);changed();finished()
            }
        }
        jobs[slot]=job
        NativeRuntimeBus.cancellations.register(activityLabel,cancellationOwner){cancel(slot)}
        AksaraRuntimeService.start(app);changed();job.start()
        return true
    }
    private suspend fun persistHistory(slot:CortexSlot){
        if(historyReadable[slot]!=true)return
        val turns=state(slot).turns
        try{withContext(Dispatchers.IO){history.save(slot,turns)}}catch(e:CancellationException){throw e}catch(_:Exception){
            update(slot){it.copy(diagnostic=(it.diagnostic+" · Local history not saved").trimStart(' ','·'))}
        }
    }
    /** Only the encrypted local display cache is mutable here. Never rewrite
     * an engine's authoritative remote or native session transcript. */
    fun deleteLocalMessage(slot:CortexSlot,index:Int,expected:CortexNativeTurn,fromUser:Boolean){
        if(slot==CortexSlot.MAIN||historyReadable[slot]!=true||!historyReady(slot)||isBusy(slot)||queueRunning(slot)||state(slot).pending!=null)return
        val old=state(slot)
        if(old.turns.getOrNull(index)!=expected)return
        val row=if(fromUser)expected.copy(prompt="")else expected.copy(answer="")
        val turns=old.turns.toMutableList().apply{if(row.prompt.isBlank()&&row.answer.isBlank())removeAt(index)else set(index,row)}
        val current=old.operation=="run"&&old.turns.indexOfLast{it.workspace==old.workspace&&it.session==old.session}==index&&
            old.prompt==expected.prompt&&old.answer==expected.answer
        val job=scope.launch(start=CoroutineStart.LAZY){
            try{
                withContext(NonCancellable){
                    withContext(Dispatchers.IO){history.save(slot,turns)}
                    update(slot){it.copy(turns=turns,prompt=if(current&&fromUser)"" else it.prompt,answer=if(current&&!fromUser)"" else it.answer)}
                }
            }catch(e:CancellationException){throw e}
            catch(_:Exception){update(slot){it.copy(diagnostic="Local message could not be deleted.")}}
            finally{jobs.remove(slot);changed()}
        }
        jobs[slot]=job;changed();job.start()
    }
    fun clearHistory(slot:CortexSlot){
        if(slot==CortexSlot.MAIN||!historyReady(slot)||isBusy(slot)||queueRunning(slot)||state(slot).pending!=null)return
        val job=scope.launch(start=CoroutineStart.LAZY){
            try{withContext(Dispatchers.IO){history.clear(slot)};historyReadable[slot]=true;update(slot){it.copy(turns=emptyList(),answer="",prompt="")}}
            catch(e:CancellationException){throw e}catch(_:Exception){update(slot){it.copy(diagnostic="Local history could not be cleared.")}}
            finally{jobs.remove(slot);changed()}
        }
        jobs[slot]=job;changed();job.start()
    }
    private val projectApprovalTargets=mutableMapOf<CortexSlot,CortexProject>()
    private val projectJobs=mutableMapOf<CortexSlot,Boolean>()

    private fun publishProjectStatus(slot:CortexSlot,shell:Boolean,status:String,elapsed:Long=0L){
        if(shell){
            val state=when(status){
                "Running"->"running"
                "Cancelling"->"cancelling"
                "Completed"->"ok"
                "Failed"->"failed"
                else->"unknown"
            }
            NativeRuntimeBus.publish("cortex.project.ubuntu",state,elapsed,count=state in setOf("ok","failed","unknown"))
        }else NativeRuntimeBus.publishAgentState(id(slot),status,elapsed)
    }

    fun inspect(slot:CortexSlot,kind:String,sourceSnapshot:Pair<String,String>?=null,cursorQuery:Triple<String,Int,Int>?=null,interaction:CortexInspectorSession?=null,writeTarget:CortexSourceWrite?=null,project:CortexProjectRequest?=null,onResult:((List<String>)->Unit)?=null):Boolean {
        if(isBusy(slot)||queueRunning(slot)||state(slot).pending!=null||slot==CortexSlot.MAIN)return false
        if(interaction!=null&&!my.aksara.nativeapp.feature.chat.NativeResourceGovernor.allowExtraWork(app))return false
        if(writeTarget!=null&&activeSlots().isNotEmpty())return false
        val shell=kind=="project-shell"
        val workload=kind=="project-verify"
        val ubuntu=shell||workload
        val task=project!=null&&(kind=="project-turn"||ubuntu)
        if((ubuntu&&projectJobs.containsValue(true))||
            (task&&activeSlots().isNotEmpty()&&my.aksara.nativeapp.feature.chat.NativeResourceGovernor.parallelism(app)<2))return false
        val started=android.os.SystemClock.elapsedRealtime()
        val activityLabel=if(ubuntu)"Ubuntu" else CORTEX_ACTIVITY
        val cancellationOwner=Any()
        val old=state(slot)
        update(slot){it.copy(inspection=kind,results=listOf("Checking…"))}
        val job=scope.launch(start=CoroutineStart.LAZY) {
            var outcome="Outcome Unknown"
            try{
                val folder=withContext(Dispatchers.IO){
                    if(project!=null||kind=="project-list")CortexAgentRuntime.home(app)
                    else CortexNativeAgentEngine.workspace(app,old.workspace)
                }
                val list=if(project==null)CortexNativeAgentEngine.inspect(app,id(slot),folder,kind,sourceSnapshot,cursorQuery,interaction,writeTarget)
                    else CortexNativeAgentEngine.inspect(app,id(slot),folder,kind,sourceSnapshot,cursorQuery,interaction,writeTarget,
                        project.copy(approval={event->
                            if(event.type=="approval"&&event.approval!=null){
                                projectApprovalTargets[slot]=project.target
                                update(slot){it.copy(approval=event.approval,approvalSending=false)}
                            }else if(event.type=="approval_closed"&&state(slot).approval?.let{it.nonce==event.text&&it.session==event.session}==true){
                                projectApprovalTargets.remove(slot)
                                update(slot){it.copy(approval=null,approvalSending=false)}
                            }
                        }))
                if(workload)outcome=if(list.singleOrNull()=="Workload passed · "+project?.path)"Completed" else "Failed"
                else if(task)outcome=CortexNativeAgentEngine.projectStatus(shell,list,
                    if(shell)null else CortexNativeAgentEngine.projectResult(list,project?.session.orEmpty()))
                update(slot){it.copy(results=if(sourceSnapshot==null&&project==null&&kind!="project-list")list else emptyList())}
                interaction?.finish(list)
                onResult?.invoke(list)
            }catch(e:CancellationException){val list=listOf("Cancelled");update(slot){it.copy(results=if(sourceSnapshot==null&&project==null&&kind!="project-list")list else emptyList(),status=old.status)};interaction?.finish(list);onResult?.invoke(list);throw e}
            catch(_:Exception){val list=listOf("Inspector unavailable or outcome unverified. Check runtime before retrying.");update(slot){it.copy(results=if(sourceSnapshot==null&&project==null&&kind!="project-list")list else emptyList(),diagnostic=if(interaction!=null)list.first() else it.diagnostic)};interaction?.finish(list);onResult?.invoke(list)}
            finally{
                if(projectApprovalTargets.remove(slot)!=null)update(slot){it.copy(approval=null,approvalSending=false)}
                if(sourceSnapshot!=null||project!=null||kind=="project-list")update(slot){it.copy(inspection="",results=emptyList())}
                if(task){
                    projectJobs.remove(slot)
                    NativeRuntimeBus.cancellations.unregister(activityLabel,cancellationOwner)
                    publishProjectStatus(slot,ubuntu,outcome,android.os.SystemClock.elapsedRealtime()-started)
                }
                jobs.remove(slot)
                changed()
            }
        }
        jobs[slot]=job
        if(task){
            projectJobs[slot]=ubuntu
            NativeRuntimeBus.cancellations.register(activityLabel,cancellationOwner){cancel(slot)}
            publishProjectStatus(slot,ubuntu,"Running")
        }
        AksaraRuntimeService.start(app);changed();job.start()
        return true
    }
    fun closeInspection(slot:CortexSlot){if(!isBusy(slot))update(slot){it.copy(inspection="",results=emptyList())}}
    fun queue(slot:CortexSlot)=queues[slot]
    fun queueAvailable(slot:CortexSlot)=queueReadable[slot]==true
    fun queueRunning(slot:CortexSlot)=queueJobs[slot]?.isCompleted==false
    private suspend fun persistQueue(slot:CortexSlot,q:CortexNativeQueue?) = withContext(NonCancellable) {
        withContext(Dispatchers.IO){history.saveQueue(slot,q)}
        if(q==null)queues.remove(slot)else queues[slot]=q
    }
    fun discardQueue(slot:CortexSlot) {
        if(queueRunning(slot)||isBusy(slot)||!queueAvailable(slot))return
        val job=scope.launch(start=CoroutineStart.LAZY){
            try{persistQueue(slot,null)}catch(_:Exception){update(slot){it.copy(diagnostic="Queue could not be discarded.")}}
            finally{queueJobs.remove(slot);changed()}
        }
        queueJobs[slot]=job;changed();job.start()
    }
    fun startQueue(slot:CortexSlot,input:String?,canRun:()->Boolean,finished:()->Unit):Boolean {
        if(!queueAvailable(slot)||queueRunning(slot)||isBusy(slot)||state(slot).pending!=null||!canRun())return false
        val saved=queues[slot]
        if(input!=null&&saved!=null)return false
        val initial=if(input==null)saved?:return false else runCatching{CortexNativeQueue.create(state(slot),input)}.getOrNull()?:return false
        if(!initial.matches(state(slot))||initial.next()<0)return false
        val queueOwner=Any()
        val activityLabel=CORTEX_ACTIVITY
        val job=scope.launch(start=CoroutineStart.LAZY){
            var q=initial
            var current=-1
            try{
                persistQueue(slot,q)
                while(q.next()>=0){
                    ensureActive()
                    if(!canRun()||!q.matches(state(slot)))break
                    current=q.next()
                    val task=q.tasks[current]
                    val receipt=CompletableDeferred<Unit>()
                    q=q.mark(current,"Running")
                    persistQueue(slot,q)
                    ensureActive()
                    if(!request(slot,"run",task.prompt,fromQueue=true)||!confirm(slot){receipt.complete(Unit);finished()}){
                        dismiss(slot)
                        q=q.mark(current,"Queued");persistQueue(slot,q);current=-1
                        break
                    }
                    receipt.await()
                    val done=state(slot)
                    val success=done.status=="Completed"&&done.exit==0&&!done.artifactPartial&&done.diagnostic.isBlank()
                    q=q.mark(current,if(success)"Completed" else "Stopped").copy(model=done.model)
                    persistQueue(slot,q);current=-1
                    if(!success)break
                }
            }catch(e:CancellationException){
                if(current>=0&&q.tasks[current].state=="Running"){
                    val saved=runCatchingCancellable{persistQueue(slot,q.mark(current,"Interrupted"))}
                    if(saved.isFailure)queueReadable[slot]=false
                }
                throw e
            }catch(_:Exception){
                queueReadable[slot]=false
                update(slot){it.copy(diagnostic="Queue paused: durable receipt could not be saved. Inspect history before continuing.")}
            }finally{NativeRuntimeBus.cancellations.unregister(activityLabel,queueOwner);NativeRuntimeBus.publish("cortex.queue."+id(slot),"idle");queueJobs.remove(slot);changed()}
        }
        queueJobs[slot]=job
        NativeRuntimeBus.cancellations.register(activityLabel,queueOwner){cancel(slot)}
        NativeRuntimeBus.publish("cortex.queue."+id(slot),"queued")
        changed();job.start();return true
    }
    fun projectApprovalLabel(slot:CortexSlot)=projectApprovalTargets[slot]?.label
    fun respondApproval(slot:CortexSlot,nonce:String,choice:String){
        val current=state(slot)
        val approval=current.approval?:return
        val owner=jobs[slot]?:return
        if(slot==CortexSlot.MAIN||approval.agent!=id(slot)||!owner.isActive||current.approvalSending||approval.nonce!=nonce||(choice !in setOf("once","deny")&&!(choice=="always"&&approval.alwaysAllowed)))return
        val target=projectApprovalTargets[slot]
        update(slot){it.copy(approvalSending=true)}
        scope.launch(owner){
            val sent=try{
                if(target==null)CortexNativeAgentEngine.respondApproval(app,approval,choice)
                else CortexNativeAgentEngine.projectDecision(app,target,approval,choice)
            }catch(e:CancellationException){throw e}catch(_:Exception){false}
            if(!sent&&state(slot).approval?.nonce==nonce)update(slot){it.copy(approvalSending=false,diagnostic="Approval response not delivered. Try again or stop the task.")}
        }
    }
    fun cancel(slot:CortexSlot){
        queueJobs[slot]?.cancel()
        jobs[slot]?.let{
            val shell=projectJobs[slot]
            if(shell!=null)publishProjectStatus(slot,shell,"Cancelling")
            else update(slot){s->s.copy(status="Cancelling")}
            it.cancel()
        }
    }
    fun cancelAll(){queueJobs.values.toList().forEach{it.cancel()};jobs.values.toList().forEach{it.cancel()};states.keys.toList().forEach{dismiss(it)}}
}

/** One user-facing identity for engineering work; the engine in use stays in diagnostics and Settings. */
internal const val CORTEX_ACTIVITY="Cortex"
