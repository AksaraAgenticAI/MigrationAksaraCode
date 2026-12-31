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
    data class Result(val startMs:Long,val endMs:Long,val bytes:Long){
        fun report()="MP4 · $startMs – $endMs ms · $bytes bytes"
    }
    suspend fun write(context:Context,source:Uri,start:Long,end:Long,file:File):Result {
        require(start>=0&&end>start)
        val input=MediaExtractor()
        try{
            input.setDataSource(context,source,null)
            fun track(prefix:String)=(0 until input.trackCount).firstOrNull{
                input.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith(prefix)==true
            }
            val video=requireNotNull(track("video/"))
            val audio=track("audio/")
            input.selectTrack(video)
            input.seekTo(start*1000L,MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val origin=input.sampleTime
            require(origin>=0&&origin<end*1000L)
            if(audio!=null){
                input.selectTrack(audio)
                input.seekTo(origin,MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            }
            val mux=MediaMuxer(file.path,MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            try{
                val format=input.getTrackFormat(video)
                if(format.containsKey(MediaFormat.KEY_ROTATION))mux.setOrientationHint(format.getInteger(MediaFormat.KEY_ROTATION))
                val tracks=listOfNotNull(video,audio).associateWith{mux.addTrack(input.getTrackFormat(it))}
                mux.start()
                val info=MediaCodec.BufferInfo()
                var buffer=ByteBuffer.allocateDirect(1024*1024)
                var frames=0
                while(input.sampleTrackIndex>=0&&input.sampleTime<end*1000L){
                    currentCoroutineContext().ensureActive()
                    val pts=input.sampleTime-origin
                    if(pts>=0){
                        val size=input.sampleSize
                        require(size in 1L..32_000_000L)
                        if(buffer.capacity()<size)buffer=ByteBuffer.allocateDirect(size.toInt())
                        buffer.clear()
                        val n=input.readSampleData(buffer,0)
                        require(n.toLong()==size)
                        val sync=(input.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC)!=0
                        if(input.sampleTrackIndex==video){
                            if(frames==0)require(sync)
                            frames++
                        }
                        info.set(0,n,pts,if(sync)MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                        mux.writeSampleData(tracks.getValue(input.sampleTrackIndex),buffer,info)
                    }
                    if(!input.advance())break
                }
                require(frames>0)
                mux.stop()
            }finally{mux.release()}
            require(file.length()>0)
            return Result(origin/1000,end,file.length())
        }finally{input.release()}
    }
}
