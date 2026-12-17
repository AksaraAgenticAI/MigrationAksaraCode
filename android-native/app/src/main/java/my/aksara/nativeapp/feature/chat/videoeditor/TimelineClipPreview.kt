package my.aksara.nativeapp.feature.chat.videoeditor

import android.content.Context
import android.graphics.Bitmap
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.design.AksaraSemanticColour
import java.nio.ByteOrder
import kotlin.math.abs

/** Bounded local clip inspection, independent of playback, export and microphone. */
private val previewSlots=Semaphore(2)
private const val WAVE_BINS=64

private suspend fun readThumbnail(context:Context,segment:TimelineSegment,kind:TrackKind):Bitmap?{
    val uri=Uri.parse(segment.assetUri)
    if(kind==TrackKind.IMAGE||kind==TrackKind.OVERLAY||kind==TrackKind.STICKER){
        val source=android.graphics.ImageDecoder.createSource(context.contentResolver,uri)
        return android.graphics.ImageDecoder.decodeBitmap(source){decoder,info,_->
            val factor=minOf(1f,128f/maxOf(info.size.width,info.size.height))
            decoder.setTargetSize((info.size.width*factor).toInt().coerceAtLeast(1),(info.size.height*factor).toInt().coerceAtLeast(1))
            decoder.allocator=android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }
    val retriever=MediaMetadataRetriever()
    return try{
        retriever.setDataSource(context,uri)
        retriever.getScaledFrameAtTime(segment.sourceStartUs,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,96,54)
    }finally{retriever.release()}
}

private data class AudioPeaks(val peaks:FloatArray,val observed:BooleanArray)
private suspend fun readAudioPeaks(context:Context,segment:TimelineSegment):AudioPeaks?{
    val duration=segment.sourceEndUs-segment.sourceStartUs
    if(duration<=0)return null
    // Inspect the full selected interval. Only 64 peak bins are retained; cancellation and stall guard remain.
    val end=segment.sourceEndUs
    val extractor=MediaExtractor()
    var decoder:MediaCodec?=null
    try{
        extractor.setDataSource(context,Uri.parse(segment.assetUri),emptyMap<String,String>())
        val index=(0 until extractor.trackCount).firstOrNull{extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/")==true}?:return null
        extractor.selectTrack(index)
        val format=extractor.getTrackFormat(index)
        val mime=format.getString(MediaFormat.KEY_MIME)?:return null
        val codec=MediaCodec.createDecoderByType(mime)
        decoder=codec
        codec.configure(format,null,null,0);codec.start()
        extractor.seekTo(segment.sourceStartUs,MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        val peaks=FloatArray(WAVE_BINS)
        val observed=BooleanArray(WAVE_BINS)
        val info=MediaCodec.BufferInfo()
        var rate=format.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(1)
        var channels=format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
        var encoding=AudioFormat.ENCODING_PCM_16BIT
        var inputEnded=false
        var outputEnded=false
        var deadline=SystemClock.elapsedRealtime()+3000L
        while(!outputEnded&&SystemClock.elapsedRealtime()<deadline){
            currentCoroutineContext().ensureActive()
            if(!inputEnded){
                val input=codec.dequeueInputBuffer(5_000L)
                if(input>=0){
                    val buffer=codec.getInputBuffer(input)?:break
                    buffer.clear()
                    val pts=extractor.sampleTime
                    val count=if(pts<0L||pts>=end)-1 else extractor.readSampleData(buffer,0)
                    if(count<0){
                        codec.queueInputBuffer(input,0,0,end,MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputEnded=true
                    }else{
                        codec.queueInputBuffer(input,0,count,pts,0)
                        extractor.advance()
                        deadline=SystemClock.elapsedRealtime()+3000L
                    }
                }
            }
            val output=codec.dequeueOutputBuffer(info,5_000L)
            if(output==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){
                val f=codec.outputFormat
                rate=f.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(1)
                channels=f.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                encoding=if(f.containsKey(MediaFormat.KEY_PCM_ENCODING))f.getInteger(MediaFormat.KEY_PCM_ENCODING) else AudioFormat.ENCODING_PCM_16BIT
            }else if(output>=0){
                deadline=SystemClock.elapsedRealtime()+3000L
                try{
                    val buffer=codec.getOutputBuffer(output)
                    val bytes=when(encoding){AudioFormat.ENCODING_PCM_16BIT->2;AudioFormat.ENCODING_PCM_FLOAT->4;else->0}
                    if(buffer!=null&&bytes>0&&info.size>0){
                        buffer.position(info.offset);buffer.limit(info.offset+info.size);buffer.order(ByteOrder.nativeOrder())
                        var frame=0L
                        while(buffer.remaining()>=channels*bytes){
                            val time=info.presentationTimeUs+frame*1_000_000L/rate
                            var peak=0f
                            repeat(channels){
                                val sample=if(bytes==2)abs(buffer.short.toInt())/32768f else abs(buffer.float)
                                if(sample.isFinite())peak=maxOf(peak,sample.coerceIn(0f,1f))
                            }
                            if(time>=segment.sourceStartUs&&time<end){
                                val bin=(((time-segment.sourceStartUs).toDouble()/duration)*WAVE_BINS).toInt().coerceIn(0,WAVE_BINS-1)
                                peaks[bin]=maxOf(peaks[bin],peak);observed[bin]=true
                            }
                            frame++
                        }
                    }
                    outputEnded=info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM!=0
                }finally{codec.releaseOutputBuffer(output,false)}
            }
        }
        return if(observed.any{it})AudioPeaks(peaks,observed)else null
    }finally{
        decoder?.let{runCatching{it.stop()};runCatching{it.release()}}
        extractor.release()
    }
}

@Composable internal fun TimelineClipPreview(segment:TimelineSegment,kind:TrackKind,modifier:Modifier=Modifier){
    val context=LocalContext.current
    if(kind==TrackKind.VIDEO||kind==TrackKind.IMAGE||kind==TrackKind.OVERLAY||kind==TrackKind.STICKER){
        val bitmap by produceState<Bitmap?>(null,segment.assetUri,segment.sourceStartUs,kind){
            value=null
            value=withContext(Dispatchers.IO){previewSlots.withPermit{
                try{readThumbnail(context,segment,kind)}catch(e:CancellationException){throw e}catch(_:Exception){null}
            }}
        }
        bitmap?.let{Image(it.asImageBitmap(),contentDescription=null,modifier=modifier,contentScale=ContentScale.Crop,alpha=.48f)}
    }else if(kind==TrackKind.AUDIO){
        val waveform by produceState<AudioPeaks?>(null,segment.assetUri,segment.sourceStartUs,segment.sourceEndUs){
            value=null
            value=withContext(Dispatchers.IO){previewSlots.withPermit{
                try{readAudioPeaks(context,segment)}catch(e:CancellationException){throw e}catch(_:Exception){null}
            }}
        }
        val ink=AksaraSemanticColour.information
        waveform?.let{data->Canvas(modifier.padding(2.dp)){
            val step=size.width/WAVE_BINS
            for(i in data.peaks.indices)if(data.observed[i]){
                val height=(data.peaks[i]*size.height*.45f).coerceAtLeast(.5f)
                val x=(i+.5f)*step
                drawLine(ink,Offset(x,center.y-height),Offset(x,center.y+height),strokeWidth=(step*.7f).coerceAtLeast(.5f))
            }
        }}
    }
}
