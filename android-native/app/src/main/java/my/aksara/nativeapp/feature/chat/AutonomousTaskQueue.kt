package my.aksara.nativeapp.feature.chat

import android.content.Context
import android.util.AtomicFile
import kotlinx.coroutines.*
import my.aksara.nativeapp.core.network.ChatApi
import my.aksara.nativeapp.core.network.TaskInferenceRoute
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.nio.file.Files

/** User-authorized, durable queue. Never automatically repeat started external actions. */
internal object AutonomousTaskQueue {
    data class Entry(val id:String,val command:String,val priority:Int,val state:String="queued",val elapsed:Long=0,val error:String="",val inferenceRoute:TaskInferenceRoute?=null){
        fun json()=JSONObject().put("id",id).put("command",command).put("priority",priority).put("state",state).put("elapsed",elapsed).put("error",error)
            .apply{inferenceRoute?.let{put("inferenceRoute",it.encode())}}
    }
    data class Queue(val id:String,val entries:List<Entry>,val state:String="queued",val routeBinding:String=""){
        fun json()=JSONObject().put("id",id).put("state",state).put("routeBinding",routeBinding).put("entries",JSONArray(entries.map{it.json()}))
    }
    private fun valid(id:String)=runCatching{UUID.fromString(id).toString()==id}.getOrDefault(false)
    private fun folder(c:Context)=File(c.filesDir,"autonomous-queues").also{require(!Files.isSymbolicLink(it.toPath())&&(it.isDirectory||it.mkdir()))}
    private fun file(c:Context,id:String):File{require(valid(id));return File(folder(c),"$id.json").also{require(!Files.isSymbolicLink(it.toPath()))}}
    fun parse(input:String):List<Pair<Int,String>> {
        val lines=input.lineSequence().map{it.trim()}.filter{it.isNotEmpty()}.toList()
        require(lines.size in 1..64){"The queue accepts 1–64 instructions, one per line."}
        return lines.map{raw->
            val priority=when{raw.startsWith("! ")->2;raw.startsWith("~ ")->0;else->1}
            val text=if(priority!=1)raw.drop(2).trim()else raw
            val command=if(AutonomousCore.isRequest(text))text else "/agent "+text
            require(!command.substringAfter(' ',"").trimStart().startsWith("queue",true)){"Nested queues are not supported."}
            require(!AutonomousCore.isStatus(command))
            val task=AutonomousCore.parse(command)
            require(task.personalMedia==null){"Premium media must be explicitly run as an individual task; automatic queue recovery is not allowed."}
            require(task.agent !in setOf(AutonomousCore.Agent.QUEUE,AutonomousCore.Agent.QUEUE_RESUME)){"Nested queues are not supported."}
            priority to command
        }
    }
    fun ordered(entries:List<Entry>)=entries.filter{it.state=="queued"}.sortedByDescending{it.priority}
    private fun externalAgent(entry:Entry)=runCatching{AutonomousCore.parse(entry.command).agent in setOf(AutonomousCore.Agent.HERMES,AutonomousCore.Agent.OPENCODE,AutonomousCore.Agent.AGENTIC_AUTO,AutonomousCore.Agent.PYTHON,AutonomousCore.Agent.MEDIA_AGENT,AutonomousCore.Agent.PROJECT_AGENT,AutonomousCore.Agent.PROJECT_TEAM,AutonomousCore.Agent.SETUP)}.getOrDefault(false)
    fun recoveryState(entry:Entry,artifactExists:Boolean,checkpointExists:Boolean,artifactPartial:Boolean=false,owned:Boolean=false,exportCheckpoint:Boolean=false):String=when{
        entry.state in setOf("queued","failed","unknown")->entry.state
        entry.state in setOf("complete","partial")&&!artifactExists->"interrupted"
        entry.state=="partial"||artifactPartial->"partial"
        entry.state=="complete"->"complete"
        artifactExists->"complete"
        entry.state !in setOf("running","interrupted","recoverable")->entry.state
        // Already staged output is local evidence; never invoke its original agent again.
        exportCheckpoint->"recoverable"
        externalAgent(entry)->"unknown"
        checkpointExists->"recoverable"
        owned->"unknown"
        else->"interrupted"
    }
    @Synchronized fun save(c:Context,q:Queue){
        val atomic=AtomicFile(file(c,q.id));val stream=atomic.startWrite()
        try{stream.write(q.json().toString().toByteArray());atomic.finishWrite(stream)}catch(e:Exception){atomic.failWrite(stream);throw e}
    }
    @Synchronized fun load(c:Context,id:String):Queue{
        val f=file(c,id)
        // AtomicFile may recover its backup even if the base file was interrupted.
        for(suffix in listOf(".bak",".new"))require(!Files.isSymbolicLink(File(f.path+suffix).toPath()))
        val bytes=AtomicFile(f).openRead().use{input->
            val output=java.io.ByteArrayOutputStream();val buffer=ByteArray(8192)
            while(true){val n=input.read(buffer);if(n<0)break;require(output.size()+n<=2_000_000);output.write(buffer,0,n)}
            output.toByteArray()
        }
        require(bytes.isNotEmpty())
        val j=JSONObject(String(bytes,Charsets.UTF_8));require(j.getString("id")==id)
        val a=j.getJSONArray("entries");require(a.length() in 1..64)
        val entries=List(a.length()){i->val e=a.getJSONObject(i);Entry(e.getString("id"),e.getString("command"),e.getInt("priority"),e.getString("state"),e.optLong("elapsed"),e.optString("error"),e.optJSONObject("inferenceRoute")?.let{TaskInferenceRoute.decode(it)})}
        require(entries.map{it.id}.distinct().size==entries.size&&entries.all{
            valid(it.id)&&it.priority in 0..2&&it.state in setOf("queued","running","recoverable","interrupted","complete","partial","failed","unknown")&&it.elapsed>=0
        })
        val state=j.getString("state")
        require(state in setOf("queued","running","paused","complete","partial","failed"))
        return Queue(id,entries,state,j.optString("routeBinding"))
    }
    fun canRecover(c:Context,id:String)=runCatching{
        val q=load(c,id)
        q.state in setOf("queued","running")&&!paused(c,id)&&AutonomousWorkspace.automaticRoute(q.routeBinding)&&AdaptiveContextSharing.allowed(c)
    }.getOrDefault(false)
    fun canResume(c:Context,id:String)=runCatching{
        val q=load(c,id)
        q.routeBinding.isNotBlank()&&q.state in setOf("queued","running","paused","partial","failed")&&q.entries.any{entry->
            entry.state=="queued"||entry.state in setOf("running","interrupted","recoverable")&&
                (AutonomousJournal.automaticExport(c,entry.id)!=null||!externalAgent(entry)&&AutonomousWorkspace.canResume(c,entry.id))
        }
    }.getOrDefault(false)
    fun exists(c:Context,id:String)=runCatching{load(c,id);true}.getOrDefault(false)
    fun isPartial(c:Context,id:String)=runCatching{load(c,id).state=="partial"}.getOrDefault(false)
    private fun pausePrefs(c:Context)=c.getSharedPreferences("autonomous_queue_pause",Context.MODE_PRIVATE)
    fun pause(c:Context,id:String,paused:Boolean){require(valid(id));check(pausePrefs(c).edit().putBoolean(id,paused).commit()){"Queue pause state could not be saved."}}
    fun paused(c:Context,id:String)=pausePrefs(c).getBoolean(id,false)
    fun isControl(text:String):Boolean=text.trim().let{it.startsWith("/agent queue add:",true)||it.equals("/agent pause",true)||it.equals("/agent continue",true)||it.equals("/agent stop",true)||it.equals("/agent queue status",true)}
    @Synchronized fun append(c:Context,id:String,raw:String):Int{
        val q=load(c,id);require(q.state in setOf("queued","running")){"The queue has ended."}
        val additions=parse(raw).map{(priority,command)->Entry(UUID.randomUUID().toString(),command,priority)}
        require(q.entries.size+additions.size<=64){"Kapasiti queue 64 tugasan."}
        save(c,q.copy(entries=q.entries+additions));return additions.size
    }
    @Synchronized private fun merge(c:Context,q:Queue):Queue{
        val latest=load(c,q.id);val known=q.entries.map{it.id}.toSet()
        val merged=q.entries.map{entry->
            val saved=latest.entries.firstOrNull{it.id==entry.id}?.inferenceRoute
            require(saved==null||entry.inferenceRoute==null||saved==entry.inferenceRoute){"Queue inference model changed."}
            entry.copy(inferenceRoute=entry.inferenceRoute?:saved)
        }
        return q.copy(entries=merged+latest.entries.filter{it.id !in known}).also{save(c,it)}
    }
    @Synchronized private fun finishIfIdle(c:Context,id:String):Queue{
        val latest=load(c,id)
        if(latest.entries.any{it.state in setOf("queued","recoverable")})return latest
        return latest.copy(state=if(latest.entries.all{it.state=="complete"})"complete" else "partial").also{save(c,it)}
    }
    fun status(c:Context):String{
        val files=folder(c).listFiles().orEmpty().filter{it.name.endsWith(".json")}.sortedByDescending{it.lastModified()}.take(20)
        return files.mapNotNull{f->runCatching{
            val q=load(c,f.name.removeSuffix(".json"))
            q.id+" · "+q.state+"\n"+q.entries.joinToString("\n"){e->e.id+" · "+e.state+" · P"+e.priority+" · "+e.elapsed+" ms"}
        }.getOrNull()}.joinToString("\n\n").ifBlank{"Tiada queue tersimpan."}
    }
    private suspend fun online(c:Context,emit:(String,String)->Unit){
        val cm=c.getSystemService(android.net.ConnectivityManager::class.java)
        fun connected()=cm?.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)==true
        if(connected())return
        emit("autonomous.queue.network","running")
        if(cm!=null&&cm.activeNetwork==null)emit("autonomous.queue.offline","running")
        try {
            withTimeout(300_000){while(!connected()){currentCoroutineContext().ensureActive();delay(2000)}}
            emit("autonomous.queue.network","returned")
        } finally {
            emit("autonomous.queue.offline","idle")
        }
    }
    suspend fun run(c:Context,api:ChatApi,outputId:String,task:AutonomousCore.Task,emit:(String,String)->Unit):File{
        val resume=task.agent==AutonomousCore.Agent.QUEUE_RESUME
        val id=if(resume)task.objective.trim()else outputId
        val route=withContext(Dispatchers.IO){api.autonomousRouteBinding()}
        var q=withContext(Dispatchers.IO){
            if(resume)load(c,id).also{require(AutonomousWorkspace.routeMatches(it.routeBinding,route)){"Queue provider or authorization changed. Restore the original route before resuming."}}
            else Queue(id,parse(task.objective).map{(priority,command)->Entry(UUID.randomUUID().toString(),command,priority)},routeBinding=route).also{save(c,it)}
        }
        suspend fun update(state:String=q.state,entries:List<Entry> = q.entries){
            q=withContext(NonCancellable+Dispatchers.IO){merge(c,q.copy(state=state,entries=entries))}
        }
        suspend fun change(e:Entry){update(entries=q.entries.map{if(it.id==e.id)e else it})}
        val owned=!AutonomousWorkspace.automaticRoute(route)
        suspend fun uncertain(entry:Entry):Boolean=withContext(NonCancellable+Dispatchers.IO){
            AutonomousJournal.automaticExport(c,entry.id)==null&&
                (externalAgent(entry)||owned&&!AutonomousWorkspace.canResume(c,entry.id))
        }
        try{
            if(resume)withContext(Dispatchers.IO){pause(c,id,false)}
            val normalized=withContext(Dispatchers.IO){q.entries.map{e->
                val artifact=AutonomousArtifacts.lookup(c,e.id)
                val partial=artifact?.file?.let{it.extension=="zip"&&AutonomousWorkspace.bundleSummary(it).startsWith("Projek separa siap")}==true
                val checkpoint=if(resume)AutonomousWorkspace.canResume(c,e.id) else AutonomousWorkspace.canRecover(c,e.id)
                val export=AutonomousJournal.automaticExport(c,e.id)!=null
                e.copy(state=recoveryState(e,artifact!=null,checkpoint,partial,owned,export))
            }}
            update("running",normalized)
            q.entries.forEach{emit("autonomous.project.step."+it.id.take(8),when(it.state){"complete"->"returned";"queued","recoverable"->"queued";else->"unavailable"})}
            while(true){
                currentCoroutineContext().ensureActive()
                q=withContext(Dispatchers.IO){load(c,id)}
                q.entries.filter{it.state in setOf("queued","recoverable")}.forEach{emit("autonomous.project.step."+it.id.take(8),"queued")}
                while(paused(c,id)){emit("autonomous.queue.pause","running");delay(500)}
                // Appends during pause are part of the same durable queue.
                q=withContext(Dispatchers.IO){load(c,id)}
                emit("autonomous.queue.pause","returned")
                val e=q.entries.filter{it.state in setOf("queued","recoverable")}.maxByOrNull{it.priority}
                if(e==null){q=withContext(Dispatchers.IO){finishIfIdle(c,id)};if(q.state in setOf("complete","partial"))break else continue}
                val key="autonomous.project.step."+e.id.take(8)
                val started=android.os.SystemClock.elapsedRealtime()
                check(withContext(Dispatchers.IO){AutonomousWorkspace.routeMatches(q.routeBinding,api.autonomousRouteBinding())}){"Queue inference route changed."}
                var attempt=AutonomousCore.parse(e.command)
                require(attempt.personalMedia==null){"Premium media cannot be restored from a queue."}
                try{
                    val export=if(e.state=="recoverable")withContext(Dispatchers.IO){AutonomousJournal.automaticExport(c,e.id)}else null
                    if(export==null){
                        if(attempt.agent !in setOf(AutonomousCore.Agent.PYTHON,AutonomousCore.Agent.LOCAL))online(c,emit)
                        if(e.state=="recoverable"){
                            withContext(Dispatchers.IO){AutonomousArtifactIndex.cleanInterrupted(c,e.id,"output.zip")}
                            attempt=AutonomousCore.Task(AutonomousCore.Kind.ZIP,AutonomousCore.Agent.PROJECT_RESUME,e.id)
                        }
                    }
                    change(e.copy(state="running"));emit(key,"running")
                    val entryApi=api.withTaskInference(e.inferenceRoute){selected->
                        withContext(NonCancellable){
                            val current=q.entries.first{it.id==e.id}
                            change(current.copy(inferenceRoute=selected))
                        }
                    }
                    val result=withTimeout(7_200_000L){
                        if(export!=null)AutonomousJournal.finishExport(c,e.id,export,emit)
                        else AutonomousCore.dispatch(c,entryApi,e.id,attempt){step,state->if(!step.startsWith("autonomous.project.step."))emit(step,state)}
                    }
                    require(AutonomousArtifacts.lookup(c,e.id)!=null)
                    val partial=result.extension=="zip"&&AutonomousWorkspace.bundleSummary(result).startsWith("Projek separa siap")
                    change(e.copy(state=if(partial)"partial" else "complete",elapsed=android.os.SystemClock.elapsedRealtime()-started))
                    emit(key,if(partial)"partial" else "returned")
                }catch(e2:TimeoutCancellationException){
                    // A timed-out parent must stop the entire queue, not consume another entry.
                    currentCoroutineContext().ensureActive()
                    val startedEntry=q.entries.firstOrNull{it.id==e.id}?.state=="running"
                    if(startedEntry&&uncertain(e)){
                        val unknown=e.copy(state="unknown",elapsed=android.os.SystemClock.elapsedRealtime()-started,error="Outcome Unknown (timeout)")
                        update("paused",q.entries.map{if(it.id==e.id)unknown else it})
                        withContext(NonCancellable+Dispatchers.IO){pause(c,id,true)}
                        throw AgentOutcomeUnverified("Agent outcome unknown after timeout. Inspect the workspace before retrying.")
                    }
                    change(e.copy(state=if(startedEntry)"interrupted" else "failed",elapsed=android.os.SystemClock.elapsedRealtime()-started,error="timeout"));emit(key,"unavailable")
                }catch(e2:CancellationException){throw e2}
                catch(e2:AgentOutcomeUnverified){
                    val unknown=e.copy(state="unknown",elapsed=android.os.SystemClock.elapsedRealtime()-started,error="Outcome Unknown")
                    update("paused",q.entries.map{if(it.id==e.id)unknown else it})
                    emit(key,"partial")
                    withContext(NonCancellable+Dispatchers.IO){pause(c,id,true)}
                    throw e2
                }
                catch(e2:Exception){
                    val running=q.entries.firstOrNull{it.id==e.id}?.state=="running"
                    if(running&&uncertain(e)){
                        change(e.copy(state="unknown",elapsed=android.os.SystemClock.elapsedRealtime()-started,error="Outcome Unknown"))
                        update("paused")
                        withContext(NonCancellable+Dispatchers.IO){pause(c,id,true)}
                        emit(key,"partial")
                        throw AgentOutcomeUnverified("Task outcome unknown. Inspect the provider or workspace before retrying.")
                    }
                    change(e.copy(state=if(running&&owned)"interrupted" else "failed",elapsed=android.os.SystemClock.elapsedRealtime()-started,error=e2.javaClass.simpleName));emit(key,"unavailable")
                }
            }
            val report="Queue "+q.id+" · "+q.state+"\n\n"+q.entries.joinToString("\n"){e->e.id+" · "+e.state+" · "+e.elapsed+" ms"+if(e.error.isBlank())"" else " · "+e.error}+"\n\nGunakan /agent queue status dan /agent artifact: ID untuk hasil individu."
            return withContext(Dispatchers.IO){AutonomousArtifactIndex.cleanInterrupted(c,outputId,"output.txt");AutonomousArtifacts.create(c,outputId,AutonomousCore.Kind.TEXT,report)}
        }catch(e:CancellationException){
            val interrupted=q.entries.map{if(it.state=="running")it.copy(state=if(uncertain(it))"unknown" else "interrupted")else it}
            update("paused",interrupted)
            withContext(NonCancellable+Dispatchers.IO){pause(c,id,true)}
            throw e
        }
        catch(e:AgentOutcomeUnverified){throw e}
        catch(e:Exception){update("failed");throw e}
        finally{if(q.state in setOf("complete","partial"))pause(c,id,false)}
    }
}
