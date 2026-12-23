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
import android.system.Os
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import my.aksara.nativeapp.MainActivity
import my.aksara.nativeapp.core.linux.AksaraLinuxRuntime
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
    fun matches(text:String):Boolean=text.length<=4000&&!text.contains('\n')&&request.matches(text.trim())
    val resolutions=listOf("720p","1080p")
    val frameRates=listOf(24,30)
    val ratios=listOf("16:9","9:16")
    fun validDimensions(width:Int,height:Int)=(width to height) in setOf(1280 to 720,1920 to 1080,720 to 1280,1080 to 1920)
    fun valid(s:Spec)=s.seconds in 1..300&&s.fps in frameRates&&validDimensions(s.width,s.height)
    fun requireSupportedProfile(text:String){
        val unsupportedResolution=Regex("""\b(?:2k|4k|8k|qhd|uhd|1440p|2160p|4320p)\b""",RegexOption.IGNORE_CASE)
        require(!unsupportedResolution.containsMatchIn(text)){"Resolusi video: pilih 720p atau 1080p."}
        val explicitRes=Regex("""\b(\d{3,4})p\b""",RegexOption.IGNORE_CASE).findAll(text)
        require(explicitRes.all{it.groupValues[1] in setOf("720","1080")}){"Resolusi video: pilih 720p atau 1080p."}
        val explicitFps=Regex("""(\d+(?:\.\d+)?)\s*fps\b""",RegexOption.IGNORE_CASE).findAll(text)
        require(explicitFps.all{it.groupValues[1].toDoubleOrNull() in setOf(24.0,30.0)}){"Pilih 24 atau 30 FPS."}
        require(!Regex("""\b(?:square|1:1|4:3|3:4|21:9|9:21)\b""",RegexOption.IGNORE_CASE).containsMatchIn(text)){"Nisbah video: pilih 16:9 atau 9:16."}
        require(!(Regex("""\b(?:portrait|potret|vertical|9:16)\b""",RegexOption.IGNORE_CASE).containsMatchIn(text)&&Regex("""\b(?:landscape|horizontal|16:9)\b""",RegexOption.IGNORE_CASE).containsMatchIn(text))){"Pilih satu nisbah video."}
    }
    data class MediaProfile(val seconds:Int?,val width:Int,val height:Int,val fps:Int)
    fun mediaProfile(text:String):MediaProfile {
        requireSupportedProfile(text)
        val durations=Regex("""(\d{1,4})\s*(?:saat|seconds?|sec)\b""",RegexOption.IGNORE_CASE).findAll(text).map{it.groupValues[1].toInt()}.distinct().toList()
        val heights=Regex("""\b(720|1080)p\b""",RegexOption.IGNORE_CASE).findAll(text).map{it.groupValues[1].toInt()}.distinct().toList()
        val rates=Regex("""(\d+(?:\.\d+)?)\s*fps\b""",RegexOption.IGNORE_CASE).findAll(text).map{it.groupValues[1].toDouble().toInt()}.distinct().toList()
        require(durations.size<=1&&heights.size<=1&&rates.size<=1){"Parameter video bercanggah."}
        val seconds=durations.firstOrNull()
        require(seconds==null||seconds in 1..300){"Pilih durasi 1 hingga 300 saat."}
        val short=heights.firstOrNull()?:720
        val long=if(short==1080)1920 else 1280
        val portrait=Regex("""\b(?:portrait|potret|vertical|9:16)\b""",RegexOption.IGNORE_CASE).containsMatchIn(text)
        return MediaProfile(seconds,if(portrait)short else long,if(portrait)long else short,rates.firstOrNull()?:24)
    }
    fun spec(text:String):Spec {
        require(matches(text)){"Nyatakan subjek video atau animasi."}
        requireSupportedProfile(text)
        val duration=Regex("""(\d{1,4})\s*(?:saat|seconds?|sec)\b""",RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)?.toInt()?:20
        require(duration in 1..300){"Developer renderer menyokong 1 hingga 300 saat."}
        val audibleRequest=text.replace(Regex("""\b(?:tanpa|without|no)\s+(?:audio|muzik|music|suara|voice)\b""",RegexOption.IGNORE_CASE),"")
        require(!Regex("""\b(?:audio|muzik|music|suara|voice|photorealistic|fotorealistik)\b""",RegexOption.IGNORE_CASE).containsMatchIn(audibleRequest)){"Renderer ini menjana animasi senyap; untuk projek media bebas gunakan agent pelaksana."}
        val scene=AutonomousScene.known(text)
        val hd=text.contains("1080p",true)||(scene?.style==AutonomousScene.Style.PROMO&&!text.contains("720p",true))
        val portrait=Regex("""\b(?:portrait|potret|vertical|9:16)\b""",RegexOption.IGNORE_CASE).containsMatchIn(text)
        val (short,long)=if(hd)1080 to 1920 else 720 to 1280
        val fps=Regex("""(\d+(?:\.\d+)?)\s*fps\b""",RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)?.toDouble()?.toInt()?:24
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
        require(valid(spec)){"Spesifikasi video tidak sah."}
        require(NativeResourceGovernor.allowExtraWork(context)){"Sumber peranti tidak mencukupi atau bateri/thermal tidak sesuai."}
        require((if(BuildConfig.CORTEX_PREVIEW) CortexAgentRuntime.installed(context) else AksaraLinuxRuntime.installed(context))){"Linux runtime belum dipasang."}
        val root=if(BuildConfig.CORTEX_PREVIEW) CortexAgentRuntime.root(context) else AksaraLinuxRuntime.rootfs(context)
        require(File(root,"usr/bin/ffmpeg").exists()){"FFmpeg belum dipasang."}
        val base=File(context.filesDir,"autonomous-artifacts")
        require(!Files.isSymbolicLink(base.toPath())&&(base.isDirectory||base.mkdir()))
        val estimated=(spec.width.toLong()*spec.height*spec.fps*spec.seconds/24).coerceIn(64L*1024*1024,MAX_BYTES)
        require(base.usableSpace>=estimated+128L*1024*1024){"Storan tidak mencukupi untuk profil render."}
        val folder=File(base,id);require(folder.mkdir()){"ID tugasan sudah digunakan."}
        val output=File(folder,"output.mp4");val log=File(folder,"render.log")
        var process:Process?=null;var success=false
        var background:Bitmap?=null
        try{
            progress("autonomous.prepare","running")
            val fps=spec.fps
            background=spec.backgroundArtifactId?.let{imageId->
                val a=requireNotNull(AutonomousArtifacts.lookup(context,imageId)){"Imej dependency tidak tersedia."}
                require(a.kind==AutonomousCore.Kind.IMAGE)
                val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true};BitmapFactory.decodeFile(a.file.absolutePath,bounds)
                require(bounds.outWidth>0&&bounds.outHeight>0)
                var sample=1;while(bounds.outWidth.toLong()/sample*(bounds.outHeight/sample)>4_000_000L)sample*=2
                requireNotNull(BitmapFactory.decodeFile(a.file.absolutePath,BitmapFactory.Options().apply{inSampleSize=sample}))
            }
            val renderer=AutonomousScene.Renderer(spec.scene,spec.width,spec.height,spec.seconds,background)
            val frames=spec.seconds*fps
            progress("autonomous.prepare","returned")
            val l2s=File(root,".l2s")
            if(!BuildConfig.CORTEX_PREVIEW){require(!Files.isSymbolicLink(l2s.toPath())&&(l2s.isDirectory||l2s.mkdirs()));Os.chmod(l2s.absolutePath,0x1c0)}
            val prefix=if(BuildConfig.CORTEX_PREVIEW) emptyList() else listOf(AksaraLinuxRuntime.proot(context).absolutePath,"-0","--kill-on-exit","--link2symlink","-r",root.absolutePath,
                "-b","/dev","-b","/proc","-b","/sys","-b",folder.absolutePath+":/workspace","-w","/workspace")
            val command=listOf("/usr/bin/ffmpeg","-nostdin","-hide_banner","-loglevel","error","-protocol_whitelist","file,pipe",
                "-f","rawvideo","-pixel_format","rgba","-video_size","${spec.width}x${spec.height}","-framerate",fps.toString(),"-i","pipe:0",
                "-vf","format=yuv420p","-an","-c:v","libx264","-preset","ultrafast","-crf","23","-threads","2",
                "-movflags","+faststart","-frames:v",frames.toString(),"-fs",MAX_BYTES.toString(),"output.mp4")
            progress("autonomous.render","running")
            val builder=(if(BuildConfig.CORTEX_PREVIEW) CortexAgentRuntime.builder(context,folder,command) else ProcessBuilder(prefix+command).directory(folder)).redirectErrorStream(true).redirectOutput(log)
            if(!BuildConfig.CORTEX_PREVIEW) builder.environment().apply{
                clear();put("HOME","/root");put("PATH","/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin");put("LANG","C.UTF-8")
                put("PROOT_LOADER",AksaraLinuxRuntime.loader(context).absolutePath);put("PROOT_NO_SECCOMP","1");put("PROOT_TMP_DIR",context.cacheDir.absolutePath)
                put("PROOT_L2S_DIR",l2s.absolutePath);put("TMPDIR","/tmp")
            }
            val running=try{AutonomousProcessSupervisor.track(builder.start(),"FFmpeg")}catch(e:java.io.IOException){throw AutonomousRenderException("FFmpeg tidak dapat dimulakan.",e)};process=running
            coroutineScope {
                val writer=async(Dispatchers.IO) {
                    val bitmap=Bitmap.createBitmap(spec.width,spec.height,Bitmap.Config.ARGB_8888)
                    try {
                        val canvas=Canvas(bitmap)
                        require(bitmap.rowBytes==spec.width*4){"Format buffer video tidak sepadan."}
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
                        throw AutonomousRenderException("Sambungan frame ke FFmpeg terputus.",e)
                    } finally { bitmap.recycle() }
                }
                try {
                    val start=SystemClock.elapsedRealtime()
                    var checked=start
                    while(running.isAlive||!writer.isCompleted){
                        ensureActive()
                        val now=SystemClock.elapsedRealtime()
                        require(now-start<1_800_000&&log.length()<65536&&output.length()<=MAX_BYTES){"Render melebihi had masa atau saiz."}
                        if(now-checked>=5000){checked=now;require(NativeResourceGovernor.allowExtraWork(context)){"Render dihentikan: bateri, memori atau thermal tidak sesuai."}}
                        delay(200)
                    }
                    writer.await()
                } catch(e:java.io.IOException){
                    throw AutonomousRenderException("Sambungan frame ke FFmpeg terputus.",e)
                } finally {
                    // Destroy the consumer before waiting for a writer blocked on a full pipe.
                    if(running.isAlive)running.destroyForcibly()
                    writer.cancel()
                }
            }
            if(running.exitValue()!=0||output.length() !in 1..MAX_BYTES)throw AutonomousRenderException("FFmpeg gagal menghasilkan video.")
            progress("autonomous.render","returned");progress("autonomous.verify","running")
            val retriever=MediaMetadataRetriever()
            try{
                retriever.setDataSource(output.absolutePath)
                val ms=retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?:0
                require(kotlin.math.abs(ms-spec.seconds*1000L)<=500){"Durasi video gagal disahkan."}
                require(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()==spec.width)
                require(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()==spec.height)
                for(time in listOf(0L,spec.seconds*500_000L)){val frame=retriever.getFrameAtTime(time,MediaMetadataRetriever.OPTION_CLOSEST)?:error("Video tidak boleh didekod.");frame.recycle()}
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
        private const val PAUSE="my.aksara.nativeapp.PAUSE_AUTONOMOUS"
        private const val CONTINUE="my.aksara.nativeapp.CONTINUE_AUTONOMOUS"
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
        internal fun pauseQueue(paused:Boolean):Boolean{
            val work=pending.get()?:return false
            val id=work.resumeProjectId?:return false
            val context=workContext?:return false
            if(!AutonomousTaskQueue.exists(context,id))return false
            AutonomousTaskQueue.pause(context,id,paused);return true
        }
        internal fun appendQueue(context:Context,raw:String):Int{
            val id=pending.get()?.resumeProjectId?:error("Tiada queue aktif.")
            return AutonomousTaskQueue.append(context,id,raw)
        }
        @Volatile private var workContext:Context?=null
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
                if(AutonomousArtifacts.lookup(context,id)?.let{it.kind==AutonomousCore.Kind.ZIP&&AutonomousWorkspace.bundleSummary(it.file).startsWith("Projek separa siap")}==true||
                    prefs(context).getString("resume:"+id,null)?.let{AutonomousTaskQueue.isPartial(context,it)}==true)"partial" else "complete"
            else if(activeId()!=id&&AutonomousJournal.publishedRecoveryId(context,id)!=null)"recovered"
            else if(activeId()!=id&&AutonomousJournal.hasUncertainDispatch(context,id))"unknown"
            else if(state=="stop_requested"&&activeId()!=id)"cancelled"
            else if(state in setOf("queued","running")&&activeId()!=id){
                val project=prefs(context).getString("resume:"+id,null)
                val recoverable=project!=null&&(if(AutonomousTaskQueue.exists(context,project))
                    AutonomousTaskQueue.canRecover(context,project) else AutonomousWorkspace.canRecover(context,project))
                if(recoverable||project==null&&AutonomousJournal.automaticExport(context,id)!=null)"recoverable" else "interrupted"
            }else if(state in setOf("complete","partial"))terminalReceipt(state,AutonomousArtifacts.lookup(context,id)!=null)else state
        }
        internal fun resumeHint(context:Context,id:String):String?{
            if(activeId()==id)return null
            if(AutonomousArtifacts.lookup(context,id)!=null)return null
            val project=prefs(context).getString("resume:"+id,null)
            if(project!=null){
                if(AutonomousTaskQueue.canResume(context,project))return "/agent queue resume: "+project
                if(AutonomousWorkspace.canResume(context,project))return "/agent projectresume: "+project
            }
            return AutonomousJournal.resumeHint(context,id)
        }
        @Synchronized private fun record(context:Context,id:String,state:String):Boolean{
            val p=prefs(context)
            val next=nextReceiptState(p.getString(id,null),state)?:return false
            val edit=p.edit().putString(id,next)
            if(next=="running")edit.putLong("started:"+id,System.currentTimeMillis())
            if(next !in setOf("queued","running"))edit.putLong("finished:"+id,System.currentTimeMillis())
            return edit.commit()
        }
        internal fun history(context:Context):String{
            val p=prefs(context)
            return p.all.entries.filter{(k,v)->v is String&&runCatching{UUID.fromString(k).toString()==k}.getOrDefault(false)}
                .sortedByDescending{p.getLong("finished:"+it.key,p.getLong("started:"+it.key,0L))}.take(30).joinToString("\n"){(id,_)->
                    val start=p.getLong("started:"+id,0L);val end=p.getLong("finished:"+id,System.currentTimeMillis())
                    id+" · "+receipt(context,id)+" · "+if(start>0)(end-start).coerceAtLeast(0).toString()+" ms" else "not started"
                }.ifBlank{"Tiada rekod runtime."}
        }
        internal suspend fun runWork(context:Context,id:String,media:Boolean,progress:(String,String)->Unit,timeoutMs:Long=2_100_000L,resumeProjectId:String?=null,execute:suspend ((String,String)->Unit)->File):File=coroutineScope{
            require(UUID.fromString(id).toString()==id)
            val app=context.applicationContext
            workContext=app
            val work=Work(id,media,timeoutMs,CompletableDeferred(),execute,resumeProjectId)
            require(pending.compareAndSet(null,work)){"Tugasan Autonomous lain masih berjalan. Semak /agent status atau Stop."}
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
        val open=PendingIntent.getActivity(this,work.id.hashCode(),Intent(this,MainActivity::class.java).putExtra("autonomous_open_id",work.id).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val actions=mutableListOf<UnifiedNotificationEngine.Action>()
        var indeterminate=false
        if(!terminal){
            val cancel=PendingIntent.getService(this,work.id.hashCode(),Intent(this,AutonomousMediaService::class.java).setAction(CANCEL).putExtra(EXTRA_ID,work.id),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val steps=mutable.value?.takeIf{it.id==work.id}?.steps.orEmpty().filterKeys{it.startsWith("autonomous.project.step.")}
            // The project plan can add steps while executing; no stable total is available here.
            // Keep honest indeterminate progress while refreshing the current verified-step count.
            indeterminate=true
            if(work.resumeProjectId?.let{AutonomousTaskQueue.exists(this,it)}==true){
                val paused=work.resumeProjectId?.let{AutonomousTaskQueue.paused(this,it)}==true
                val toggle=PendingIntent.getService(this,work.id.hashCode() xor 23,Intent(this,AutonomousMediaService::class.java).setAction(if(paused)CONTINUE else PAUSE).putExtra(EXTRA_ID,work.id),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                actions+=UnifiedNotificationEngine.Action(if(paused)my.aksara.nativeapp.R.drawable.aksara_vector_play else my.aksara.nativeapp.R.drawable.aksara_vector_pause,if(paused)"Continue" else "Pause selepas tugas",toggle)
            }
            actions+=UnifiedNotificationEngine.Action(my.aksara.nativeapp.R.drawable.aksara_vector_stop,"Stop",cancel)
        }
        val steps=mutable.value?.takeIf{it.id==work.id}?.steps.orEmpty().filterKeys{it.startsWith("autonomous.project.step.")}
        val done=steps.values.count{it=="returned"}
        val subText=if(!terminal&&steps.isNotEmpty())done.toString()+" langkah disahkan" else null
        val startedAtWall=mutable.value?.takeIf{it.id==work.id}?.startedAtElapsedMs?.let{started->
            System.currentTimeMillis()-(AksaraMonotonicClock.nowMillis()-started).coerceAtLeast(0L)
        }
        return UnifiedNotificationEngine.build(this,if(terminal)RESULTS else CHANNEL,my.aksara.nativeapp.R.drawable.aksara_runtime_status,
            "Aksara Autonomous",text,identity=if(BuildConfig.CORTEX_PREVIEW)UnifiedNotificationEngine.Identity.CORTEX else UnifiedNotificationEngine.Identity.AKSARA,
            kind=if(terminal)UnifiedNotificationEngine.Kind.RESULT else UnifiedNotificationEngine.Kind.PROGRESS,
            indeterminate=indeterminate,ongoing=!terminal,autoCancel=terminal,open=open,actions=actions,subText=subText,
            immediate=!terminal,startedAtWallTimeMillis=startedAtWall)
    }
    private fun label(step:String)=when(step){
        "autonomous.queue.network"->"Menunggu Internet"
        "autonomous.queue.pause"->"Queue dijeda"
        "autonomous.project.plan"->"Merancang projek"
        "autonomous.project.bundle"->"Mengesahkan dan mengeksport projek"
        "autonomous.team.plan"->"Cortex · perancangan"
        "autonomous.team.review"->"Cortex · semakan"
        "autonomous.team.repair"->"Cortex · pembaikan"
        "autonomous.research"->"Deep Research"
        "autonomous.scene"->"Merancang scene"
        "autonomous.render"->"Linux · FFmpeg"
        "autonomous.verify"->"Mengesahkan artifak"
        "autonomous.hermes"->"Cortex"
        "autonomous.opencode"->"Cortex"
        "autonomous.input"->"Menyediakan lampiran"
        "autonomous.agent.response"->"Cortex · respons"
        "autonomous.agent.shell"->"Cortex · command"
        "autonomous.agent.files"->"Cortex · fail"
        "autonomous.agent.tool"->"Cortex · tool"
        "autonomous.python"->"Python Runtime"
        "autonomous.export"->"Menjana fail"
        "autonomous.setup"->"Linux · pemasangan dependency"
        "autonomous.provider.probe"->"Adaptive AI · semakan provider"
        "studio.generate"->"Studio Antara · penjanaan imej"
        else->if(step.startsWith("autonomous.project.step."))"Projek · "+step.substringAfterLast('.') else "Menjalankan tugasan"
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
        val queueExists=AutonomousTaskQueue.exists(app,projectId)
        val queue=queueExists&&AutonomousTaskQueue.canRecover(app,projectId)
        // A paused/cancelled queue cannot fall through to a different recovery kind.
        if(existing==null&&(if(queueExists)!queue else !AutonomousWorkspace.canRecover(app,projectId)))return null
        val task=if(queue)AutonomousCore.Task(AutonomousCore.Kind.TEXT,AutonomousCore.Agent.QUEUE_RESUME,projectId) else AutonomousCore.Task(AutonomousCore.Kind.ZIP,AutonomousCore.Agent.PROJECT_RESUME,projectId)
        val work=Work(id,true,7_200_000L,CompletableDeferred(),{emit->
            val api=my.aksara.nativeapp.core.network.ChatApi(my.aksara.nativeapp.BuildConfig.API_ORIGIN).withAdaptiveVault(app).withPublicInference(AdaptiveContextSharing.engine(app))
            existing?:if(queue)AutonomousTaskQueue.run(app,api,id,task,emit)else {withContext(Dispatchers.IO){AutonomousArtifactIndex.cleanInterrupted(app,id,"output.zip")};AutonomousWorkspace.run(app,api,id,task,emit)}
        },projectId)
        if(!pending.compareAndSet(null,work))return null
        mutable.value=Snapshot(id,"queued")
        return work
    }
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        if(intent?.action in setOf(PAUSE,CONTINUE)){
            val work=current
            if(work!=null&&work.id==intent?.getStringExtra(EXTRA_ID)&&pauseQueue(intent?.action==PAUSE)){
                UnifiedNotificationEngine.notify(this,NOTIFICATION,notification(work,if(intent?.action==PAUSE)"Pause selepas tugasan aktif" else "Meneruskan queue"))
            }
            return START_NOT_STICKY
        }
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
                    val open=PendingIntent.getActivity(this,requestedId.hashCode(),Intent(this,MainActivity::class.java).putExtra("autonomous_open_id",requestedId),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                    runCatching{UnifiedNotificationEngine.notify(this,requestedId.hashCode(),UnifiedNotificationEngine.build(this,RESULTS,my.aksara.nativeapp.R.drawable.aksara_runtime_status,
                        "Aksara Autonomous","Tugasan terganggu. Buka Aksara untuk sambung checkpoint.",identity=if(BuildConfig.CORTEX_PREVIEW)UnifiedNotificationEngine.Identity.CORTEX else UnifiedNotificationEngine.Identity.AKSARA,
                        kind=UnifiedNotificationEngine.Kind.RECOVERY,open=open))}
                }
                stopSelf();return START_NOT_STICKY
            }
        current=work
        workContext=applicationContext
        try{
            channels()
            val type=if(work.media&&Build.VERSION.SDK_INT>=35)ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING else ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            startForeground(NOTIFICATION,notification(work,"Menjalankan tugasan"),type)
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
                outcome=if((file.extension=="zip"&&AutonomousWorkspace.bundleSummary(file).startsWith("Projek separa siap"))||work.resumeProjectId?.let{AutonomousTaskQueue.isPartial(this@AutonomousMediaService,it)}==true)"partial" else "complete";work.result.complete(file)
            }catch(e:TimeoutCancellationException){outcome="failed";work.result.completeExceptionally(IllegalStateException("Had masa runtime dicapai; semak checkpoint.",e))}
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
        val message=when(state){"complete"->"Hasil tersedia. Buka Aksara untuk semak fail.";"partial"->"Hasil separa tersedia. Sambung projek melalui checkpoint.";"cancelled"->"Tugasan dihentikan. Semak checkpoint." ;else->"Tugasan gagal atau terganggu. Semak status projek."}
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
