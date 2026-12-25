package my.aksara.nativeapp.feature.voice

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.SystemClock
import kotlinx.coroutines.*
import java.io.File
import java.nio.ByteOrder

/** Private AAC/PCM decoding with bounded in-memory chunks. No upload. */
internal object VoicePcmDecoder {
    const val CHUNK_SECONDS=30
    /** A working decoder answers within milliseconds; the time spent recognising a chunk is not counted. */
    private const val STALL_MS=10_000L
    internal fun estimatedChunks(durationUs:Long):Int =
        if(durationUs<=0L)0 else ((durationUs-1L)/(CHUNK_SECONDS*1_000_000L)+1L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    suspend fun decodeEach(file:File,onChunk:suspend (FloatArray,Int,Int)->Unit):Int = withContext(Dispatchers.IO){
        require(file.isFile&&file.length()>0L)
        val extractor=MediaExtractor()
        var codec:MediaCodec?=null
        try{
            extractor.setDataSource(file.absolutePath)
            val track=(0 until extractor.trackCount).firstOrNull{i->
                extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("audio/")==true
            }?:error("Audio track unavailable")
            val format=extractor.getTrackFormat(track)
            val expected=if(format.containsKey(MediaFormat.KEY_DURATION))estimatedChunks(format.getLong(MediaFormat.KEY_DURATION)) else 0
            extractor.selectTrack(track)
            val mime=format.getString(MediaFormat.KEY_MIME)?:error("Audio format unavailable")
            val decoder=MediaCodec.createDecoderByType(mime);codec=decoder
            decoder.configure(format,null,null,0);decoder.start()
            var rate=format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels=format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var encoding=AudioFormat.ENCODING_PCM_16BIT
            require(rate in 8000..96000&&channels in 1..2)
            var mono=FloatArray(rate*CHUNK_SECONDS)
            var chunks=0
            var totalFrames=0L
            var count=0;var ended=false;var inputEnded=false
            var lastProgress=SystemClock.elapsedRealtime()
            suspend fun flush(){
                if(count==0)return
                val samples=resample(mono,count,rate)
                if(samples.isNotEmpty())onChunk(samples,++chunks,maxOf(chunks,expected))
                lastProgress=SystemClock.elapsedRealtime()
                count=0
            }
            val info=MediaCodec.BufferInfo()
            while(!ended){
                ensureActive();check(SystemClock.elapsedRealtime()-lastProgress<STALL_MS){"Audio decoder stalled"}
                if(!inputEnded){
                    val index=decoder.dequeueInputBuffer(10_000)
                    if(index>=0){
                        val input=decoder.getInputBuffer(index)?:error("Input buffer unavailable")
                        input.clear()
                        val size=extractor.readSampleData(input,0)
                        if(size<0){decoder.queueInputBuffer(index,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM);inputEnded=true}
                        else{decoder.queueInputBuffer(index,0,size,extractor.sampleTime.coerceAtLeast(0L),0);extractor.advance();lastProgress=SystemClock.elapsedRealtime()}
                    }
                }
                val index=decoder.dequeueOutputBuffer(info,10_000)
                if(index==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){
                    val out=decoder.outputFormat
                    val nextRate=out.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    val nextChannels=out.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    require(nextRate in 8000..96000&&nextChannels in 1..2)
                    if(totalFrames!=0L)require(rate==nextRate&&channels==nextChannels)
                    if(totalFrames==0L&&rate!=nextRate)mono=FloatArray(nextRate*CHUNK_SECONDS)
                    rate=nextRate;channels=nextChannels
                    encoding=if(out.containsKey(MediaFormat.KEY_PCM_ENCODING))out.getInteger(MediaFormat.KEY_PCM_ENCODING)else AudioFormat.ENCODING_PCM_16BIT
                    require(encoding==AudioFormat.ENCODING_PCM_16BIT||encoding==AudioFormat.ENCODING_PCM_FLOAT)
                }else if(index>=0){
                    lastProgress=SystemClock.elapsedRealtime()
                    try{
                        val buffer=decoder.getOutputBuffer(index)
                        if(buffer!=null&&info.size>0){
                            buffer.position(info.offset);buffer.limit(info.offset+info.size);buffer.order(ByteOrder.LITTLE_ENDIAN)
                            val sampleBytes=if(encoding==AudioFormat.ENCODING_PCM_FLOAT)4 else 2
                            val frameBytes=sampleBytes*channels
                            while(buffer.remaining()>=frameBytes){
                                var sample=0f
                                repeat(channels){sample+=if(sampleBytes==4)buffer.float else buffer.short/32768f}
                                mono[count++]=(sample/channels).takeIf{it.isFinite()}?.coerceIn(-1f,1f)?:0f
                                totalFrames++
                                if(count==mono.size){ensureActive();flush()}
                            }
                        }
                    }finally{decoder.releaseOutputBuffer(index,false)}
                    ended=info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM!=0
                }
            }
            flush()
            require(chunks>0&&totalFrames>=1600L){"No usable audio"}
            chunks
        }finally{codec?.let{runCatching{it.stop()};runCatching{it.release()}};runCatching{extractor.release()}}
    }
    /** At most one 30-second source buffer and one resampled chunk in memory. */
    internal fun resample(mono:FloatArray,count:Int,rate:Int):FloatArray{
        require(rate in 8000..96000&&count in 0..mono.size&&count<=rate*CHUNK_SECONDS)
        val outputCount=(count.toLong()*16000/rate).toInt()
        if(outputCount==0)return FloatArray(0)
        return FloatArray(outputCount){i->
            val position=i.toDouble()*rate/16000
            val base=position.toInt().coerceAtMost(count-1)
            val frac=(position-base).toFloat()
            mono[base]*(1-frac)+mono[(base+1).coerceAtMost(count-1)]*frac
        }
    }
}
