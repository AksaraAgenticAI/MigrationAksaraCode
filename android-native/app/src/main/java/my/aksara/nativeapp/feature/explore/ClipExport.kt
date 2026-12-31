package my.aksara.nativeapp.feature.explore

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.nio.ByteBuffer

/** Lossless MP4 cut. Start on the preceding sync sample so the file is independently decodable. */
internal object ClipExport {
    data class Cut(val source:Uri,val start:Long,val end:Long){
        init{require(source.scheme=="content"&&start>=0&&end>start&&end<=Long.MAX_VALUE/1000)}
    }
    data class Result(val count:Int,val durationUs:Long,val bytes:Long,val origins:List<Long>){
        fun report()="MP4 · $count · ${durationUs/1000} ms · $bytes bytes\nKeyframes (ms) · "+origins.joinToString()
    }
    private fun MediaExtractor.track(prefix:String)=(0 until trackCount).firstOrNull{
        getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith(prefix)==true
    }
    private fun MediaFormat.rotation()=if(containsKey(MediaFormat.KEY_ROTATION))getInteger(MediaFormat.KEY_ROTATION) else 0
    private fun compatible(first:MediaFormat,next:MediaFormat,video:Boolean){
        require(first.getString(MediaFormat.KEY_MIME)==next.getString(MediaFormat.KEY_MIME))
        val keys=if(video)listOf(MediaFormat.KEY_WIDTH,MediaFormat.KEY_HEIGHT) else listOf(MediaFormat.KEY_CHANNEL_COUNT,MediaFormat.KEY_SAMPLE_RATE)
        for(k in keys)require(first.getInteger(k)==next.getInteger(k))
        if(video)require(first.rotation()==next.rotation())
        for(k in listOf("csd-0","csd-1","csd-2"))require(first.getByteBuffer(k)==next.getByteBuffer(k))
    }
    suspend fun write(context:Context,cuts:List<Cut>,music:Uri?,mute:Boolean,file:File,onProgress:(Int)->Unit={}):Result {
        require(cuts.isNotEmpty())
        val mux=MediaMuxer(file.path,MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val origins=mutableListOf<Long>()
        var elapsed=0L
        var videoFormat:MediaFormat?=null
        var audioFormat:MediaFormat?=null
        var videoOut=-1
        var audioOut=-1
        val info=MediaCodec.BufferInfo()
        var buffer=ByteBuffer.allocateDirect(1024*1024)
        fun copy(input:MediaExtractor,track:Int,pts:Long){
            val size=input.sampleSize
            require(size in 1L..32_000_000L)
            require(input.sampleFlags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED==0)
            if(buffer.capacity()<size)buffer=ByteBuffer.allocateDirect(size.toInt())
            buffer.clear()
            val n=input.readSampleData(buffer,0)
            require(n.toLong()==size)
            val sync=(input.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC)!=0
            info.set(0,n,pts,if(sync)MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
            mux.writeSampleData(track,buffer,info)
        }
        var sound:MediaExtractor?=null
        try{
            if(music!=null){
                val external=MediaExtractor()
                sound=external
                external.setDataSource(context,music,null)
                val audio=requireNotNull(external.track("audio/"))
                external.selectTrack(audio)
                require(external.sampleTime>=0)
                audioFormat=external.getTrackFormat(audio)
            }
            val musicStart=sound?.sampleTime?:0L
            for((index,cut) in cuts.withIndex()){
                currentCoroutineContext().ensureActive()
                val input=MediaExtractor()
                try{
                    input.setDataSource(context,cut.source,null)
                    val video=requireNotNull(input.track("video/"))
                    val audio=if(mute||music!=null)null else input.track("audio/")
                    val vf=input.getTrackFormat(video)
                    val af=audio?.let{input.getTrackFormat(it)}
                    if(index==0){
                        videoFormat=vf
                        if(music==null)audioFormat=af
                        mux.setOrientationHint(vf.rotation())
                        videoOut=mux.addTrack(vf)
                        audioOut=audioFormat?.let{mux.addTrack(it)}?:-1
                        mux.start()
                    }else{
                        compatible(requireNotNull(videoFormat),vf,true)
                        if(music==null){
                            require((audioFormat==null)==(af==null))
                            if(af!=null)compatible(requireNotNull(audioFormat),af,false)
                        }
                    }
                    input.selectTrack(video)
                    input.seekTo(cut.start*1000L,MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                    val origin=input.sampleTime
                    val end=cut.end*1000L
                    require(origin>=0&&origin<end)
                    origins.add(origin/1000L)
                    if(audio!=null){
                        input.selectTrack(audio)
                        input.seekTo(origin,MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                    }
                    var frames=0
                    val until=Math.addExact(elapsed,end-origin)
                    while(input.sampleTrackIndex>=0&&input.sampleTime<end){
                        currentCoroutineContext().ensureActive()
                        val pts=input.sampleTime-origin
                        if(pts>=0){
                            val picture=input.sampleTrackIndex==video
                            if(picture&&frames++==0)require(input.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC!=0)
                            copy(input,if(picture)videoOut else audioOut,elapsed+pts)
                        }
                        if(!input.advance())break
                    }
                    require(frames>0)
                    if(sound!=null)while(sound.sampleTrackIndex>=0&&sound.sampleTime-musicStart<until){
                        currentCoroutineContext().ensureActive()
                        copy(sound,audioOut,sound.sampleTime-musicStart)
                        if(!sound.advance())break
                    }
                    elapsed=until
                    onProgress((index+1)*100/cuts.size)
                }finally{input.release()}
            }
            mux.stop()
        }finally{try{sound?.release()}finally{mux.release()}}
        require(file.length()>0)
        return Result(cuts.size,elapsed,file.length(),origins)
    }
}
