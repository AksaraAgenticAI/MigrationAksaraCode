package my.aksara.nativeapp.feature.chat

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.file.Files
import java.util.UUID

/** Lossless single-track remux with Android's existing media stack. No cloud, codec
 * generation, shell command, external write or silent fallback. */
internal object NativeMediaRemux {
    private const val LIMIT=3_600_000L
    private const val DURATION=600_000_000L
    private const val MAX_SAMPLES=1_000_000
    suspend fun execute(context:Context,id:String,input:AutonomousInlineInput,kind:AutonomousCore.Kind,emit:(String,String)->Unit,window:NativeExecutionIntent.AudioWindow?=null):File=withContext(Dispatchers.IO){
        require(kind in setOf(AutonomousCore.Kind.VIDEO,AutonomousCore.Kind.AUDIO)&&(window==null||kind==AutonomousCore.Kind.AUDIO))
        require(UUID.fromString(id).toString()==id&&NativeResourceGovernor.allowExtraWork(context))
        val base=File(context.filesDir,"autonomous-artifacts").apply{mkdirs()}
        require(base.isDirectory&&!Files.isSymbolicLink(base.toPath()))
        val dir=File(base,id);require(dir.mkdir()&&dir.canonicalFile.parentFile==base.canonicalFile)
        val output=File(dir,kind.nameOnDisk)
        val video=kind==AutonomousCore.Kind.VIDEO
        val mime=if(video)MediaFormat.MIMETYPE_VIDEO_AVC else MediaFormat.MIMETYPE_AUDIO_AAC
        val extractor=MediaExtractor()
        var muxer:MediaMuxer?=null
        var complete=false
        try{
            emit("autonomous.native.media","running")
            if(!video)emit("autonomous.native.audio","running")
            input.stage(dir)
            val files=File(dir,"aksara-input").listFiles().orEmpty()
            require(files.size==1&&files[0].extension.lowercase(java.util.Locale.ROOT) in setOf("mp4","m4a")){"Attach one local MP4 or M4A; other containers are not supported."}
            val source=files[0]
            require(source.length() in 1..LIMIT)
            extractor.setDataSource(source.absolutePath)
            val index=(0 until extractor.trackCount).firstOrNull{extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)==mime}
                ?:error(if(video)"AVC/H.264 video track unavailable" else "AAC audio track unavailable")
            val format=extractor.getTrackFormat(index)
            if(format.containsKey(MediaFormat.KEY_DURATION))require(format.getLong(MediaFormat.KEY_DURATION) in 1..DURATION)
            if(window!=null)require(format.containsKey(MediaFormat.KEY_DURATION)&&window.endUs<=format.getLong(MediaFormat.KEY_DURATION)){"Trim range exceeds known audio duration."}
            extractor.selectTrack(index)
            if(window!=null)extractor.seekTo(window.startUs,MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val writer=MediaMuxer(output.absolutePath,MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer=writer
            if(video&&format.containsKey(MediaFormat.KEY_ROTATION)){
                val rotation=format.getInteger(MediaFormat.KEY_ROTATION)
                if(rotation in setOf(0,90,180,270))writer.setOrientationHint(rotation)
            }
            val track=writer.addTrack(format)
            writer.start()
            val buffer=ByteBuffer.allocateDirect(LIMIT.toInt())
            val info=MediaCodec.BufferInfo()
            var samples=0
            var scanned=0
            var firstTime=-1L
            var lastTime=-1L
            while(extractor.sampleTime>=0){
                ensureActive()
                val time=extractor.sampleTime
                require(time<=DURATION&&scanned++<MAX_SAMPLES)
                if(window!=null&&time>=window.endUs)break
                if(window!=null&&time<window.startUs){if(!extractor.advance())break;continue}
                if(window!=null){require(time>=lastTime){"Non-monotonic AAC timestamps unsupported."};if(firstTime<0)firstTime=time;lastTime=time}
                val flags=extractor.sampleFlags
                require(flags and (MediaExtractor.SAMPLE_FLAG_ENCRYPTED or MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME)==0){"Encrypted or partial samples unsupported"}
                require(extractor.sampleSize in 1..LIMIT)
                buffer.clear()
                val size=extractor.readSampleData(buffer,0)
                require(size>0&&size<=buffer.capacity())
                buffer.position(0);buffer.limit(size)
                info.set(0,size,if(window==null)time else time-firstTime,if(flags and MediaExtractor.SAMPLE_FLAG_SYNC!=0)MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                writer.writeSampleData(track,buffer,info)
                samples++
                if(!extractor.advance())break
            }
            require(samples>0)
            writer.stop();writer.release();muxer=null
            ensureActive()
            val verify=MediaExtractor()
            try{
                verify.setDataSource(output.absolutePath)
                require(verify.trackCount==1&&verify.getTrackFormat(0).getString(MediaFormat.KEY_MIME)==mime)
                verify.selectTrack(0)
                require(verify.sampleSize>0)
                if(window!=null)require(verify.sampleTime==0L){"Trim output must start at zero."}
            }finally{verify.release()}
            ensureActive()
            AutonomousInlineInput.clean(dir)
            AutonomousArtifacts.mark(context,id,kind,output)
            complete=true
            emit("autonomous.native.media","returned")
            output
        }finally{
            if(!video)emit("autonomous.native.audio",if(complete)"returned" else "unavailable")
            runCatching{extractor.release()}
            muxer?.let{runCatching{it.release()}}
            AutonomousInlineInput.clean(dir)
            if(!complete){output.delete();File(dir,"ready.json").delete();dir.delete()}
        }
    }
}
