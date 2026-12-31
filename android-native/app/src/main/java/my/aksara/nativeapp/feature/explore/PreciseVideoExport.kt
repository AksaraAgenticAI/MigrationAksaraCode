package my.aksara.nativeapp.feature.explore

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.effect.Presentation
import androidx.media3.effect.RgbFilter
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ProgressHolder
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

/** Uses the Media3 version already shipped by Mochy, not a second FFmpeg engine.
 * Every selected source range is decoded/resampled by the platform as needed. */
@OptIn(UnstableApi::class)
internal object PreciseVideoExport {
    data class Receipt(val count:Int,val requestedMs:Long,val actualMs:Long,val bytes:Long){
        fun report()="Rendered MP4 · $count clips · $actualMs ms · $bytes bytes\nTimeline · $requestedMs ms"
    }
    private data class Source(val duration:Long,val video:Boolean,val audio:Boolean)
    private fun inspect(context:Context,uri:Uri):Source {
        require(uri.scheme=="content")
        val input=MediaExtractor()
        val meta=MediaMetadataRetriever()
        try {
            input.setDataSource(context,uri,null)
            val types=(0 until input.trackCount).mapNotNull{input.getTrackFormat(it).getString(MediaFormat.KEY_MIME)}
            meta.setDataSource(context,uri)
            val duration=requireNotNull(meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)).toLong()
            require(duration>0)
            return Source(duration,types.any{it.startsWith("video/")},types.any{it.startsWith("audio/")})
        } finally { try { input.release() } finally { meta.release() } }
    }
    private fun item(uri:Uri,start:Long,end:Long)=MediaItem.Builder().setUri(uri)
        .setClippingConfiguration(MediaItem.ClippingConfiguration.Builder()
            .setStartPositionMs(start).setEndPositionMs(end).setStartsAtKeyFrame(false).build()).build()

    fun effects(effect:VideoEffect):List<Effect> = when(effect){
        VideoEffect.NONE->emptyList()
        VideoEffect.MONOCHROME->listOf(RgbFilter.createGrayscaleFilter())
        VideoEffect.ROTATE_RIGHT->listOf(ScaleAndRotateTransformation.Builder().setRotationDegrees(-90f).build())
    }

    suspend fun write(context:Context,cuts:List<ClipExport.Cut>,music:Uri?,mute:Boolean,file:File,
        height:Int=0,effect:VideoEffect=VideoEffect.NONE,onProgress:(Int?)->Unit={}):Receipt {
        require(cuts.isNotEmpty() && !(music!=null&&mute))
        val duration=cuts.fold(0L){sum,cut->Math.addExact(sum,cut.end-cut.start)}
        val sources=withContext(Dispatchers.IO){
            cuts.map{it.source}.distinct().associateWith{ensureActive();inspect(context,it)}.also{map->
                cuts.forEach{cut->val info=map.getValue(cut.source);require(info.video&&cut.end<=info.duration)}
            }
        }
        val musicLength=music?.let{withContext(Dispatchers.IO){inspect(context,it).also{require(it.audio)}.duration}}
        val useOriginal=!mute && music==null && sources.values.any{it.audio}
        require(height in setOf(0,480,720,1080))
        val videoEffects=effects(effect)+(if(height==0)emptyList() else listOf(Presentation.createForShortSide(height)))
        val clips=cuts.map{cut->EditedMediaItem.Builder(item(cut.source,cut.start,cut.end))
            .setRemoveAudio(!useOriginal).setEffects(Effects(emptyList(),videoEffects)).build()}
        val video=if(useOriginal)EditedMediaItemSequence.withAudioAndVideoFrom(clips) else EditedMediaItemSequence.withVideoFrom(clips)
        val sequences=mutableListOf(video)
        if(music!=null){
            val sound=EditedMediaItem.Builder(item(music,0,minOf(duration,requireNotNull(musicLength)))).setRemoveVideo(true).build()
            sequences.add(EditedMediaItemSequence.withAudioFrom(listOf(sound)))
        }
        val composition=Composition.Builder(sequences).build()
        // Transformer owns its codec/GPU pipeline on the main looper. It is never retained beyond the export.
        withContext(Dispatchers.Main.immediate){
            val completed=CompletableDeferred<ExportResult>()
            val transformer=Transformer.Builder(context.applicationContext)
                .setVideoMimeType(MimeTypes.VIDEO_H264).setAudioMimeType(MimeTypes.AUDIO_AAC)
                .addListener(object:Transformer.Listener{
                    override fun onCompleted(composition:Composition,exportResult:ExportResult){completed.complete(exportResult)}
                    override fun onError(composition:Composition,exportResult:ExportResult,exportException:ExportException){completed.completeExceptionally(exportException)}
                }).build()
            var success=false
            try {
                // Media3 writes a new file; don't retain a preceding failed export.
                require(!file.exists()||file.delete())
                transformer.start(composition,file.path)
                val progress=ProgressHolder()
                while(!completed.isCompleted){
                    onProgress(if(transformer.getProgress(progress)==Transformer.PROGRESS_STATE_AVAILABLE)progress.progress.coerceIn(0,100) else null)
                    delay(180)
                }
                completed.await()
                onProgress(100)
                success=true
            } finally {
                if(!success){transformer.cancel();file.delete()}
            }
        }
        return withContext(Dispatchers.IO){
            ensureActive()
            val meta=MediaMetadataRetriever()
            try{
                meta.setDataSource(file.path)
                val actual=requireNotNull(meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)).toLong()
                require(actual>0&&file.length()>0&&meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)=="yes")
                Receipt(cuts.size,duration,actual,file.length())
            }finally{meta.release()}
        }
    }
}
