package my.aksara.nativeapp.feature.chat

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.*
import android.media.MediaMetadataRetriever
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import my.aksara.nativeapp.MainActivity
import my.aksara.nativeapp.core.design.appText
import my.aksara.nativeapp.core.linux.CortexAgentRuntime
import my.aksara.nativeapp.BuildConfig
import java.io.File
import java.nio.file.Files
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

internal class AutonomousRenderException(message:String,cause:Throwable?=null):Exception(message,cause)

/** Explicit, local-only video job. Never turn model/user text into executable shell. */
internal object AutonomousVideo {
    data class Spec(val seconds:Int,val width:Int,val height:Int,
        val scene:AutonomousScene.Plan=AutonomousScene.Plan(AutonomousScene.Style.PROMO,"Aksara"),val fps:Int=24,val backgroundArtifactId:String?=null)
    private val request=Regex("""^(?:(?:aksara|tolong|please|aku\s+nak|aku\s+mahu|boleh\s+kau|boleh\s+tak|cuba)\s*[,:\s]+\s*)*(?:buat(?:kan)?|jana(?:kan)?|hasilkan|cipta(?:kan)?|bina|create|generate|render|animasikan)\s+(?:aku\s+)?(?:satu\s+|sebuah\s+)?(?:video|animasi|animation)\s+.+$""",RegexOption.IGNORE_CASE)
    private val portraitWords=Regex("""\b(?:portrait|potret|vertical|9:16)\b""",RegexOption.IGNORE_CASE)
    private val frameRateWords=Regex("""(\d+(?:\.\d+)?)\s*fps\b""",RegexOption.IGNORE_CASE)
    private val durationWords=Regex("""(\d{1,4})\s*(?:saat|seconds?|sec)\b""",RegexOption.IGNORE_CASE)
    fun matches(text:String):Boolean=text.length<=4000&&!text.contains('\n')&&request.matches(text.trim())
    /** Sound, photorealism, general 3D and people are outside the local silent scene set; the media agent takes those. */
    fun needsMediaAgent(goal:String):Boolean{
        val s=goal.lowercase().replace(Regex("""\b(?:tanpa|without|no)\s+(?:audio|muzik|music|suara|voice|narasi|narration)\b"""),"")
        fun has(words:String)=Regex("\\b(?:"+words+")\\b").containsMatchIn(s)
        return has("audio|muzik|music|suara|voice|narasi|narration|voice-over|fotorealistik|photorealistic|sinematik|cinematic")||
            has("3d")&&!has("kubus|cube")||
            has("wanita|perempuan|lelaki|manusia|woman|women|man|person|people|human|portrait|potret")&&
                !has("diagram|carta|graf|chart|geometri|geometric|siluet|silhouette|stickman|stick figure")
    }
    val frameRates=listOf(24,30)
    fun validDimensions(width:Int,height:Int)=(width to height) in setOf(1280 to 720,1920 to 1080,720 to 1280,1080 to 1920)
    fun valid(s:Spec)=s.seconds in 1..300&&s.fps in frameRates&&validDimensions(s.width,s.height)
    fun requireSupportedProfile(text:String){
        val unsupportedResolution=Regex("""\b(?:2k|4k|8k|qhd|uhd|1440p|2160p|4320p)\b""",RegexOption.IGNORE_CASE)
        require(!unsupportedResolution.containsMatchIn(text)){"Video resolution: choose 720p or 1080p."}
        val explicitRes=Regex("""\b(\d{3,4})p\b""",RegexOption.IGNORE_CASE).findAll(text)
        require(explicitRes.all{it.groupValues[1] in setOf("720","1080")}){"Video resolution: choose 720p or 1080p."}
        val explicitFps=frameRateWords.findAll(text)
        require(explicitFps.all{it.groupValues[1].toDoubleOrNull() in setOf(24.0,30.0)}){"Choose 24 or 30 FPS."}
        require(!Regex("""\b(?:square|1:1|4:3|3:4|21:9|9:21)\b""",RegexOption.IGNORE_CASE).containsMatchIn(text)){appText("Video ratio: choose 16:9 or 9:16.","Nisbah video: pilih 16:9 atau 9:16.")}
        require(!(portraitWords.containsMatchIn(text)&&Regex("""\b(?:landscape|horizontal|16:9)\b""",RegexOption.IGNORE_CASE).containsMatchIn(text))){appText("Choose one video ratio.","Pilih satu nisbah video.")}
    }
    data class MediaProfile(val seconds:Int?,val width:Int,val height:Int,val fps:Int)
    fun mediaProfile(text:String):MediaProfile {
        requireSupportedProfile(text)
        val durations=durationWords.findAll(text).map{it.groupValues[1].toInt()}.distinct().toList()
        val heights=Regex("""\b(720|1080)p\b""",RegexOption.IGNORE_CASE).findAll(text).map{it.groupValues[1].toInt()}.distinct().toList()
        val rates=frameRateWords.findAll(text).map{it.groupValues[1].toDouble().toInt()}.distinct().toList()
        require(durations.size<=1&&heights.size<=1&&rates.size<=1){appText("The request gives conflicting video settings.","Parameter video bercanggah.")}
        val seconds=durations.firstOrNull()
        require(seconds==null||seconds in 1..300){"Choose a duration from 1 to 300 seconds."}
        val short=heights.firstOrNull()?:720
        val long=if(short==1080)1920 else 1280
        val portrait=portraitWords.containsMatchIn(text)
        return MediaProfile(seconds,if(portrait)short else long,if(portrait)long else short,rates.firstOrNull()?:24)
    }
    fun spec(text:String):Spec {
        require(matches(text)){"Describe the subject of the video or animation."}
        requireSupportedProfile(text)
        val duration=durationWords.find(text)?.groupValues?.get(1)?.toInt()?:20
        require(duration in 1..300){appText("The local renderer makes 1 to 300 seconds.","Renderer tempatan menyokong 1 hingga 300 saat.")}
        val audibleRequest=text.replace(Regex("""\b(?:tanpa|without|no)\s+(?:audio|muzik|music|suara|voice)\b""",RegexOption.IGNORE_CASE),"")
        require(!Regex("""\b(?:audio|muzik|music|suara|voice|photorealistic|fotorealistik)\b""",RegexOption.IGNORE_CASE).containsMatchIn(audibleRequest)){appText("The local renderer makes silent animation. Ask for one video on its own to include sound or realistic footage.","Renderer tempatan menjana animasi senyap. Minta satu video sahaja untuk suara atau rakaman realistik.")}
        val scene=AutonomousScene.known(text)
        val hd=text.contains("1080p",true)||(scene?.style==AutonomousScene.Style.PROMO&&!text.contains("720p",true))
        val portrait=portraitWords.containsMatchIn(text)
        val (short,long)=if(hd)1080 to 1920 else 720 to 1280
        val fps=frameRateWords.find(text)?.groupValues?.get(1)?.toDouble()?.toInt()?:24
        return Spec(duration,if(portrait)short else long,if(portrait)long else short,
            scene?:AutonomousScene.Plan(AutonomousScene.Style.PARTICLES,"Abstract motion"),fps)
    }
    fun file(context:Context,id:String):File? {
        if(runCatching{UUID.fromString(id).toString()==id}.getOrDefault(false).not())return null
        val base=File(context.filesDir,"autonomous-artifacts")
        val folder=File(base,id)
        val file=File(folder,"output.mp4")
        return file.takeIf{!Files.isSymbolicLink(base.toPath())&&!Files.isSymbolicLink(folder.toPath())&&!Files.isSymbolicLink(it.toPath())&&it.isFile&&it.length() in 1..MAX_BYTES}
    }
    internal const val MAX_BYTES=2L*1024*1024*1024
    suspend fun render(context:Context,id:String,spec:Spec,progress:(String,String)->Unit):File=withContext(Dispatchers.IO){
        require(UUID.fromString(id).toString()==id)
        require(valid(spec)){"Video specification is invalid."}
        require(NativeResourceGovernor.allowExtraWork(context)){"Device resources are low, or battery or temperature is unsuitable."}
        require(CortexAgentRuntime.installed(context)){"Linux runtime is not installed yet."}
        val root=CortexAgentRuntime.root(context)
        require(File(root,"usr/bin/ffmpeg").exists()){"FFmpeg is not installed yet."}
        val base=File(context.filesDir,"autonomous-artifacts")
        require(!Files.isSymbolicLink(base.toPath())&&(base.isDirectory||base.mkdir()))
        val estimated=(spec.width.toLong()*spec.height*spec.fps*spec.seconds/24).coerceIn(64L*1024*1024,MAX_BYTES)
        require(base.usableSpace>=estimated+128L*1024*1024){"Not enough storage for this render profile."}
        val folder=File(base,id);require(folder.mkdir()){"Task ID is already in use."}
        val output=File(folder,"output.mp4");val log=File(folder,"render.log")
        var process:Process?=null;var success=false
        var background:Bitmap?=null
        try{
            progress("autonomous.prepare","running")
            val fps=spec.fps
            background=spec.backgroundArtifactId?.let{imageId->
                val a=requireNotNull(AutonomousArtifacts.lookup(context,imageId)){"Dependency image is unavailable."}
                require(a.kind==AutonomousCore.Kind.IMAGE)
                val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true};BitmapFactory.decodeFile(a.file.absolutePath,bounds)
                require(bounds.outWidth>0&&bounds.outHeight>0)
                var sample=1;while(bounds.outWidth.toLong()/sample*(bounds.outHeight/sample)>4_000_000L)sample*=2
                requireNotNull(BitmapFactory.decodeFile(a.file.absolutePath,BitmapFactory.Options().apply{inSampleSize=sample}))
            }
            val renderer=AutonomousScene.Renderer(spec.scene,spec.width,spec.height,spec.seconds,background)
            val frames=spec.seconds*fps
            progress("autonomous.prepare","returned")
            val command=listOf("/usr/bin/ffmpeg","-nostdin","-hide_banner","-loglevel","error","-protocol_whitelist","file,pipe",
                "-f","rawvideo","-pixel_format","rgba","-video_size","${spec.width}x${spec.height}","-framerate",fps.toString(),"-i","pipe:0",
                "-vf","format=yuv420p","-an","-c:v","libx264","-preset","ultrafast","-crf","23","-threads","2",
                "-movflags","+faststart","-frames:v",frames.toString(),"-fs",MAX_BYTES.toString(),"output.mp4")
            progress("autonomous.render","running")
            val builder=CortexAgentRuntime.builder(context,folder,command).redirectErrorStream(true).redirectOutput(log)
            val running=try{AutonomousProcessSupervisor.track(builder.start(),"FFmpeg")}catch(e:java.io.IOException){throw AutonomousRenderException("FFmpeg could not be started.",e)};process=running
            coroutineScope {
                val writer=async(Dispatchers.IO) {
                    val bitmap=Bitmap.createBitmap(spec.width,spec.height,Bitmap.Config.ARGB_8888)
                    try {
                        val canvas=Canvas(bitmap)
                        require(bitmap.rowBytes==spec.width*4){"Video buffer format does not match."}
                        val bytes=ByteArray(bitmap.byteCount)
                        val buffer=java.nio.ByteBuffer.wrap(bytes)
                        running.outputStream.buffered(64*1024).use { stream ->
                            repeat(frames){frame->
                                ensureActive()
                                renderer.draw(canvas,frame,fps)
                                buffer.clear()
                                bitmap.copyPixelsToBuffer(buffer)
                                stream.write(bytes,0,buffer.position())
                            }
                        }
                    } catch(e:java.io.IOException){
                        throw AutonomousRenderException("Frame connection to FFmpeg was lost.",e)
                    } finally { bitmap.recycle() }
                }
                try {
                    val start=SystemClock.elapsedRealtime()
                    var checked=start
                    while(running.isAlive||!writer.isCompleted){
                        ensureActive()
                        val now=SystemClock.elapsedRealtime()
                        require(now-start<1_800_000&&log.length()<65536&&output.length()<=MAX_BYTES){"Render exceeded the time or size limit."}
                        if(now-checked>=5000){checked=now;require(NativeResourceGovernor.allowExtraWork(context)){"Render stopped: battery, memory or temperature is unsuitable."}}
                        delay(200)
                    }
                    writer.await()
                } catch(e:java.io.IOException){
                    throw AutonomousRenderException("Frame connection to FFmpeg was lost.",e)
                } finally {
                    // Destroy the consumer before waiting for a writer blocked on a full pipe.
                    if(running.isAlive)running.destroyForcibly()
                    writer.cancel()
                }
            }
            if(running.exitValue()!=0||output.length() !in 1..MAX_BYTES)throw AutonomousRenderException("FFmpeg failed to produce the video.")
            progress("autonomous.render","returned");progress("autonomous.verify","running")
            val retriever=MediaMetadataRetriever()
            try{
                retriever.setDataSource(output.absolutePath)
                val ms=retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?:0
                require(kotlin.math.abs(ms-spec.seconds*1000L)<=500){"Video duration could not be verified."}
                require(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()==spec.width)
                require(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()==spec.height)
                for(time in listOf(0L,spec.seconds*500_000L)){val frame=retriever.getFrameAtTime(time,MediaMetadataRetriever.OPTION_CLOSEST)?:error("Video could not be decoded.");frame.recycle()}
            }finally{retriever.release()}
            ensureActive();progress("autonomous.verify","returned")
            success=true;output
        }finally{
            AutonomousProcessSupervisor.release(process)
            background?.recycle()
            log.delete()
            if(!success){output.delete();folder.delete()}
        }
    }
}

/** Service owns execution; Activity/ViewModel only observes. Never replay agents after process death. */
class AutonomousMediaService:Service(){
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var job:Job?=null
    private var current:Work?=null
    private var wake:android.os.PowerManager.WakeLock?=null
    private var lastNotify=0L
    private data class Work(val id:String,val media:Boolean,val timeoutMs:Long,
        val result:CompletableDeferred<File>,val execute:suspend ((String,String)->Unit)->File,val resumeProjectId:String?=null)
    internal data class Snapshot(val id:String,val state:String,val steps:Map<String,String> = emptyMap(),val startedAtElapsedMs:Long?=null)
    companion object{
        private const val CHANNEL="aksara_autonomous_media"
        private const val RESULTS="aksara_autonomous_results"
        private const val NOTIFICATION=6107
        private const val CANCEL="my.aksara.nativeapp.CANCEL_AUTONOMOUS"
        private const val EXTRA_ID="autonomous_id"
        private val pending=AtomicReference<Work?>(null)
        private val mutable=kotlinx.coroutines.flow.MutableStateFlow<Snapshot?>(null)
        internal val updates:kotlinx.coroutines.flow.StateFlow<Snapshot?> = mutable
        private val openTarget=kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
        internal val openRequests:kotlinx.coroutines.flow.StateFlow<String?> = openTarget
        internal fun openFromIntent(intent:Intent?){
            val id=intent?.getStringExtra("autonomous_open_id")?:return
            if(runCatching{UUID.fromString(id).toString()==id}.getOrDefault(false))openTarget.value=id
        }
        internal fun consumeOpen(id:String){openTarget.compareAndSet(id,null)}
        internal fun activeId():String?=pending.get()?.id
        @Synchronized internal fun stop(context:Context,id:String?=activeId()):Boolean {
            if(id==null||pending.get()?.id!=id)return false
            // Persist the stop intent before sending it: Android must not redeliver
            // this work as a new execution if the process dies during cancellation.
            if(!requestStop(context,id))return false
            context.startService(Intent(context,AutonomousMediaService::class.java).setAction(CANCEL).putExtra(EXTRA_ID,id))
            return true
        }
        private fun prefs(context:Context)=context.getSharedPreferences("autonomous_runtime_receipts",Context.MODE_PRIVATE)
        @Synchronized private fun requestStop(context:Context,id:String):Boolean{
            val p=prefs(context)
            if(p.getString(id,null) in setOf("complete","partial","failed","cancelled","interrupted"))return false
            return p.edit().putString(id,"stop_requested").commit()
        }
        internal fun nextReceiptState(prior:String?,requested:String):String? = when{
            prior=="stop_requested"&&requested in setOf("queued","running")->null
            prior=="stop_requested"&&requested in setOf("failed","interrupted")->"cancelled"
            else->requested
        }
        internal fun terminalReceipt(state:String,artifactExists:Boolean):String =
            if(state in setOf("complete","partial")&&!artifactExists)"interrupted" else state
        internal fun receipt(context:Context,id:String):String? {
            val state=prefs(context).getString(id,null)?:return null
            return if(activeId()!=id&&state in setOf("queued","running","interrupted","failed","stop_requested","cancelled")&&AutonomousArtifacts.lookup(context,id)!=null)
                if(partialBundle(AutonomousArtifacts.lookup(context,id)))"partial" else "complete"
            else if(activeId()!=id&&AutonomousJournal.publishedRecoveryId(context,id)!=null)"recovered"
            else if(activeId()!=id&&AutonomousJournal.hasUncertainDispatch(context,id))"unknown"
            else if(state=="stop_requested"&&activeId()!=id)"cancelled"
            else if(state in setOf("queued","running")&&activeId()!=id){
                val project=prefs(context).getString("resume:"+id,null)
                if(project!=null&&AutonomousWorkspace.canRecover(context,project)||project==null&&AutonomousJournal.automaticExport(context,id)!=null)"recoverable" else "interrupted"
            }else if(state in setOf("complete","partial"))terminalReceipt(state,AutonomousArtifacts.lookup(context,id)!=null)else state
        }
        private fun partialBundle(artifact:AutonomousArtifacts.Artifact?)=artifact?.kind==AutonomousCore.Kind.ZIP&&AutonomousWorkspace.partial(artifact.file)
        /** [personal]: the task belongs to the owner's own provider account and can only continue there. */
        internal data class Continuation(val task:AutonomousCore.Task,val personal:Boolean)
        /** What "Continue" does for an unfinished task, or null when nothing can continue safely. Reads files. */
        internal fun continuation(context:Context,id:String):Continuation?{
            if(activeId()==id)return null
            val artifact=AutonomousArtifacts.lookup(context,id)
            if(artifact!=null&&!partialBundle(artifact))return null
            prefs(context).getString("resume:"+id,null)?.takeIf{AutonomousWorkspace.canResume(context,it)}?.let{project->
                return Continuation(AutonomousCore.Task(AutonomousCore.Kind.ZIP,AutonomousCore.Agent.PROJECT_RESUME,project),AutonomousWorkspace.personal(context,project))
            }
            return if(artifact!=null)null else AutonomousJournal.continuation(context,id)?.let{Continuation(it,it.personalMedia!=null)}
        }
        @Synchronized private fun record(context:Context,id:String,state:String):Boolean{
            val p=prefs(context)
            val next=nextReceiptState(p.getString(id,null),state)?:return false
            return p.edit().putString(id,next).commit()
        }
        internal suspend fun runWork(context:Context,id:String,media:Boolean,progress:(String,String)->Unit,timeoutMs:Long=2_100_000L,resumeProjectId:String?=null,execute:suspend ((String,String)->Unit)->File):File=coroutineScope{
            require(UUID.fromString(id).toString()==id)
            val app=context.applicationContext
            val work=Work(id,media,timeoutMs,CompletableDeferred(),execute,resumeProjectId)
            require(pending.compareAndSet(null,work)){"Another task is still running. Wait for it, or stop it first."}
            try {
                check(prefs(app).edit().putString("resume:"+id,resumeProjectId).commit()){"Task checkpoint unavailable"}
                check(record(app,id,"queued")){"Task was stopped or its checkpoint could not be persisted."}
                runCatching{AutonomousRecoveryWorker.schedule(app,id)}
                mutable.value=Snapshot(id,"queued")
                app.startForegroundService(Intent(app,AutonomousMediaService::class.java).putExtra(EXTRA_ID,id))
            }catch(e:Exception){
                pending.compareAndSet(work,null);runCatching{AutonomousRecoveryWorker.cancel(app,id)};record(app,id,"failed");mutable.value=Snapshot(id,"failed");throw e
            }
            val observer=launch{
                mutable.collect{snapshot->if(snapshot?.id==id)snapshot.steps.forEach{(step,state)->progress(step,state)}}
            }
            try{work.result.await()}
            catch(e:CancellationException){
                // Parent Stop owns this exact task, never another pending work item.
                if(!work.result.isCompleted&&pending.get()===work)runCatching{stop(app,id)}
                throw e
            }finally{observer.cancel()}
        }
    }
    override fun onBind(intent:Intent?):IBinder?=null
    private fun channels(){
        UnifiedNotificationEngine.ensureChannel(this,CHANNEL,"Aksara Autonomous · Running",NotificationManager.IMPORTANCE_LOW)
        UnifiedNotificationEngine.ensureChannel(this,RESULTS,"Aksara Autonomous · Results",NotificationManager.IMPORTANCE_DEFAULT)
    }
    private fun notification(work:Work,text:String,terminal:Boolean=false):Notification{
        val open=PendingIntent.getActivity(this,work.id.hashCode(),Intent(this,MainActivity::class.java).putExtra("autonomous_open_id",work.id).addFlags(my.aksara.look.AksaraHome.KEEP),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val actions=mutableListOf<UnifiedNotificationEngine.Action>()
        var indeterminate=false
        if(!terminal){
            val cancel=PendingIntent.getService(this,work.id.hashCode(),Intent(this,AutonomousMediaService::class.java).setAction(CANCEL).putExtra(EXTRA_ID,work.id),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val steps=mutable.value?.takeIf{it.id==work.id}?.steps.orEmpty().filterKeys{it.startsWith("autonomous.project.step.")}
            // The project plan can add steps while executing; no stable total is available here.
            // Keep honest indeterminate progress while refreshing the current verified-step count.
            indeterminate=true
            actions+=UnifiedNotificationEngine.Action(my.aksara.nativeapp.R.drawable.aksara_vector_stop,"Stop",cancel)
        }
        val steps=mutable.value?.takeIf{it.id==work.id}?.steps.orEmpty().filterKeys{it.startsWith("autonomous.project.step.")}
        val done=steps.values.count{it=="returned"}
        val subText=if(!terminal&&steps.isNotEmpty())done.toString()+appText(" steps confirmed"," langkah disahkan") else null
        val startedAtWall=mutable.value?.takeIf{it.id==work.id}?.startedAtElapsedMs?.let{started->
            System.currentTimeMillis()-(AksaraMonotonicClock.nowMillis()-started).coerceAtLeast(0L)
        }
        return UnifiedNotificationEngine.build(this,if(terminal)RESULTS else CHANNEL,my.aksara.nativeapp.R.drawable.aksara_runtime_status,
            "Aksara Autonomous",text,identity=UnifiedNotificationEngine.Identity.CORTEX,
            kind=if(terminal)UnifiedNotificationEngine.Kind.RESULT else UnifiedNotificationEngine.Kind.PROGRESS,
            indeterminate=indeterminate,ongoing=!terminal,autoCancel=terminal,open=open,actions=actions,subText=subText,
            immediate=!terminal,startedAtWallTimeMillis=startedAtWall)
    }
    private fun running()=appText("Working on the task","Menjalankan tugasan")
    private fun label(step:String)=when(step){
        "autonomous.project.plan"->appText("Planning the project","Merancang projek")
        "autonomous.project.bundle"->appText("Verifying and exporting the project","Mengesahkan dan mengeksport projek")
        "autonomous.research"->"Deep Research"
        "autonomous.scene"->appText("Planning the scene","Merancang babak")
        "autonomous.render"->"Linux · FFmpeg"
        "autonomous.verify"->appText("Checking the result","Mengesahkan artifak")
        "autonomous.opencode"->"Cortex"
        "autonomous.input"->appText("Preparing attachments","Menyediakan lampiran")
        "autonomous.agent.response"->appText("Cortex · response","Cortex · respons")
        "autonomous.agent.shell"->"Cortex · command"
        "autonomous.agent.files"->"Cortex · files"
        "autonomous.agent.tool"->"Cortex · tool"
        "autonomous.export"->appText("Creating files","Menghasilkan fail")
        "studio.generate"->appText("Studio Antara · generating image","Studio Antara · menjana imej")
        else->if(step.startsWith("autonomous.project.step."))appText("Project · ","Projek · ")+step.substringAfterLast('.') else running()
    }
    /** Android may redeliver a started service intent after killing its process. Only resume a typed native checkpoint. */
    private fun recover(id:String):Work?{
        if(!runCatching{UUID.fromString(id).toString()==id}.getOrDefault(false))return null
        val p=prefs(this)
        if(p.getString(id,null) !in setOf("queued","running"))return null
        val projectId=p.getString("resume:"+id,null)
        val app=applicationContext
        val existing=AutonomousArtifacts.lookup(app,id)?.file
        if(projectId==null){
            val checkpoint=if(existing==null)AutonomousJournal.automaticExport(app,id)else null
            if(existing==null&&checkpoint==null)return null
            val work=Work(id,false,2_100_000L,CompletableDeferred(),{emit->
                existing?:AutonomousJournal.finishExport(app,id,requireNotNull(checkpoint),emit)
            })
            if(!pending.compareAndSet(null,work))return null
            mutable.value=Snapshot(id,"queued")
            return work
        }
        if(existing==null&&!AutonomousWorkspace.canRecover(app,projectId))return null
        val task=AutonomousCore.Task(AutonomousCore.Kind.ZIP,AutonomousCore.Agent.PROJECT_RESUME,projectId)
        val work=Work(id,true,7_200_000L,CompletableDeferred(),{emit->
            val api=my.aksara.nativeapp.core.network.ChatApi(my.aksara.nativeapp.BuildConfig.API_ORIGIN).withAdaptiveVault(app).withPublicInference(AdaptiveContextSharing.engine(app))
            existing?:run{withContext(Dispatchers.IO){AutonomousArtifactIndex.cleanInterrupted(app,id,"output.zip")};AutonomousWorkspace.run(app,api,id,task,emit)}
        },projectId)
        if(!pending.compareAndSet(null,work))return null
        mutable.value=Snapshot(id,"queued")
        return work
    }
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        if(intent?.action==CANCEL){
            val id=intent.getStringExtra(EXTRA_ID)
            if(current?.id==id&&current!=null){
                if(id!=null)requestStop(this,id)
                job?.cancel()
            }
            else if(current==null){
                val queued=pending.get()
                if(queued!=null&&queued.id==id&&pending.compareAndSet(queued,null)){
                    record(this,queued.id,"cancelled")
                    runCatching{AutonomousRecoveryWorker.cancel(this,queued.id)}
                    mutable.value=Snapshot(queued.id,"cancelled")
                    queued.result.cancel()
                }
                // A stale notification must not stop a different queued task.
                if(pending.get()==null)stopSelfResult(startId)
            }
            return START_NOT_STICKY
        }
        if(job?.isActive==true)return START_REDELIVER_INTENT
        val requestedId=intent?.getStringExtra(EXTRA_ID)
        val work=pending.get()?.takeIf{it.id==requestedId}
            ?:requestedId?.let{recover(it)}
            ?:run{
                if(requestedId!=null&&prefs(this).getString(requestedId,null) in setOf("queued","running")){
                    record(this,requestedId,"interrupted")
                    channels()
                    val open=PendingIntent.getActivity(this,requestedId.hashCode(),Intent(this,MainActivity::class.java).putExtra("autonomous_open_id",requestedId).addFlags(my.aksara.look.AksaraHome.KEEP),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                    runCatching{UnifiedNotificationEngine.notify(this,requestedId.hashCode(),UnifiedNotificationEngine.build(this,RESULTS,my.aksara.nativeapp.R.drawable.aksara_runtime_status,
                        "Aksara Autonomous","Task interrupted. Open Aksara to continue from the checkpoint.",identity=UnifiedNotificationEngine.Identity.CORTEX,
                        kind=UnifiedNotificationEngine.Kind.RECOVERY,open=open))}
                }
                stopSelf();return START_NOT_STICKY
            }
        current=work
        try{
            channels()
            val type=if(work.media&&Build.VERSION.SDK_INT>=35)ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING else ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            startForeground(NOTIFICATION,notification(work,running()),type)
            wake=(getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK,"Aksara:Autonomous").apply{
                setReferenceCounted(false);acquire(work.timeoutMs+30_000)
            }
        }catch(e:Exception){
            finish(work,"failed");work.result.completeExceptionally(e);return START_NOT_STICKY
        }
        job=scope.launch{
            var outcome="failed"
            try{
                if(prefs(this@AutonomousMediaService).getString(work.id,null)=="stop_requested")throw CancellationException("Stop requested")
                if(!record(this@AutonomousMediaService,work.id,"running")){
                    if(prefs(this@AutonomousMediaService).getString(work.id,null)=="stop_requested")throw CancellationException("Stop requested")
                    error("Running task checkpoint could not be persisted.")
                }
                mutable.value=Snapshot(work.id,"running",startedAtElapsedMs=AksaraMonotonicClock.nowMillis())
                val file=withTimeout(work.timeoutMs){work.execute{step,state->
                    val snapshot=mutable.value
                    if(snapshot?.id==work.id){
                        mutable.update{old->if(old?.id==work.id)old.copy(steps=old.steps+(step to state))else old}
                        val now=SystemClock.elapsedRealtime()
                        if(now-lastNotify>=350||state=="running"){
                            lastNotify=now
                            val active=mutable.value?.steps?.entries?.lastOrNull{it.value=="running"}?.key?:step
                            runCatching{UnifiedNotificationEngine.notify(this@AutonomousMediaService,NOTIFICATION,notification(work,label(active)))}
                        }
                    }
                }}
                outcome=if(file.extension=="zip"&&AutonomousWorkspace.partial(file))"partial" else "complete";work.result.complete(file)
            }catch(e:TimeoutCancellationException){outcome="failed";work.result.completeExceptionally(IllegalStateException(appText("The task reached its time limit. Check its checkpoint.","Had masa runtime dicapai; semak checkpoint."),e))}
            catch(e:CancellationException){outcome="cancelled";work.result.cancel(e);throw e}
            catch(e:Exception){work.result.completeExceptionally(e)}
            finally{finish(work,outcome)}
        }
        return START_REDELIVER_INTENT
    }
    private fun finish(work:Work,state:String){
        if(current?.id!=work.id)return
        record(this,work.id,state)
        runCatching{AutonomousRecoveryWorker.cancel(this,work.id)}
        AutonomousProcessSupervisor.stopAll()
        val prior=mutable.value
        mutable.value=Snapshot(work.id,state,prior?.takeIf{it.id==work.id}?.steps.orEmpty(),prior?.takeIf{it.id==work.id}?.startedAtElapsedMs)
        pending.compareAndSet(work,null)
        if(wake?.isHeld==true)wake?.release()
        wake=null
        stopForeground(STOP_FOREGROUND_REMOVE)
        val message=when(state){"complete"->"Result ready. Open Aksara to view the files.";"partial"->"Partial result ready. Continue the project from its checkpoint.";"cancelled"->"Task stopped. Check the checkpoint." ;else->"Task failed or was interrupted. Check the project status."}
        runCatching{UnifiedNotificationEngine.notify(this,work.id.hashCode(),notification(work,message,true))}
        current=null
        stopSelf()
    }
    override fun onTimeout(startId:Int,fgsType:Int){job?.cancel();stopForeground(STOP_FOREGROUND_REMOVE);stopSelf()}
    override fun onDestroy(){scope.cancel();AutonomousProcessSupervisor.stopAll();current?.let{work->
        if(pending.compareAndSet(work,null)){
            val state=if(prefs(this).getString(work.id,null)=="stop_requested")"cancelled" else "interrupted"
            record(this,work.id,state);mutable.value=Snapshot(work.id,state);work.result.cancel()
        }
    };if(wake?.isHeld==true)wake?.release();wake=null;super.onDestroy()}
}
