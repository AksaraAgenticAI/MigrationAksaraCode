package my.aksara.nativeapp.feature.chat

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.network.ChatApi
import my.aksara.nativeapp.core.network.PersonalMediaRequest
import my.aksara.nativeapp.core.network.PersonalVideoReceipt
import my.aksara.nativeapp.feature.studio.StudioHistoryStore
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.UUID

/** Only the existing Autonomous executor can publish a completed media artifact. */
internal object PersonalMediaArtifact {
    suspend fun create(context:Context,api:ChatApi,id:String,task:PersonalMediaRequest,emit:(String,String)->Unit,beforePost:()->Unit={},onReceipt:(PersonalVideoReceipt)->Unit={},recovery:PersonalVideoReceipt?=null,inlineInput:AutonomousInlineInput?=null):File=withContext(Dispatchers.IO){
        require(UUID.fromString(id).toString()==id)
        require(NativeResourceGovernor.allowExtraWork(context)){"Device resources do not permit media generation."}
        val tool=if(task.transcription)"autonomous.premium.transcription" else if(task.music)"autonomous.premium.music" else if(task.speech)"autonomous.premium.speech" else if(task.video)"autonomous.premium.video" else if(task.edit)"autonomous.premium.image_edit" else "autonomous.premium.image"
        emit(tool,"running")
        val started=android.os.SystemClock.elapsedRealtime()
        val image=if(task.requiresImage)requireNotNull(inlineInput){"Attach one image."}.personalEditImage() else null
        val audioInput=if(task.requiresAudio)requireNotNull(inlineInput){"Attach one audio file."}.personalAudioInput() else null
        val bytes=try{
            if(recovery!=null)api.recoverPersonalMedia(task,recovery)
            else if(audioInput!=null)api.generatePersonalMedia(task,beforePost,onReceipt,audioInput=audioInput)
            else api.generatePersonalMedia(task,beforePost,onReceipt,image)
        }finally{image?.bytes?.fill(0);audioInput?.bytes?.fill(0)}
        try{
            currentCoroutineContext().ensureActive()
            val file=if(task.transcription)AutonomousArtifacts.create(context,id,AutonomousCore.Kind.TEXT,bytes.toString(Charsets.UTF_8)) else if(task.audio)saveAudio(context,id,bytes,task.size) else if(task.video)saveVideo(context,id,bytes) else {
                val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
                BitmapFactory.decodeByteArray(bytes,0,bytes.size,bounds)
                require(bounds.outWidth in 1..4096&&bounds.outHeight in 1..4096&&bounds.outWidth.toLong()*bounds.outHeight<=8_000_000L){"Invalid or oversized image dimensions."}
                val bitmap=BitmapFactory.decodeByteArray(bytes,0,bytes.size)?:error("Generated image cannot be decoded.")
                var w=bounds.outWidth
                var h=bounds.outHeight
                while(h!=0){val remainder=w%h;w=h;h=remainder}
                val ratio=(bounds.outWidth/w).toString()+":"+(bounds.outHeight/w)
                val record=try{StudioHistoryStore(context).save(bitmap,"BYOK",task.model,task.prompt,
                    android.os.SystemClock.elapsedRealtime()-started,null,ratio,task.quality,"none")}
                    finally{bitmap.recycle()}
                AutonomousStudioArtifact.importRecord(context,id,record.id)
            }
            emit(tool,"returned")
            file
        }finally{bytes.fill(0)}
    }
    private suspend fun saveAudio(context:Context,id:String,bytes:ByteArray,format:String):File{
        val kind=when(format){"wav"->AutonomousCore.Kind.WAV_AUDIO;"mp3"->AutonomousCore.Kind.SPEECH;else->error("Unsupported audio container")}
        val base=File(context.filesDir,"autonomous-artifacts")
        require(!Files.isSymbolicLink(base.toPath())&&(base.isDirectory||base.mkdir()))
        val folder=File(base,id);require(folder.mkdir())
        val out=File(folder,kind.nameOnDisk)
        var ok=false
        try{
            FileOutputStream(out).use{stream->stream.write(bytes);stream.fd.sync()}
            val extractor=android.media.MediaExtractor()
            try{
                extractor.setDataSource(out.absolutePath)
                require((0 until extractor.trackCount).any{i->
                    val format=extractor.getTrackFormat(i)
                    val mime=format.getString(android.media.MediaFormat.KEY_MIME).orEmpty()
                    if(kind==AutonomousCore.Kind.SPEECH)mime=="audio/mpeg" else mime in setOf("audio/raw","audio/wav","audio/x-wav")
                }){"Generated audio has no readable track."}
            }finally{extractor.release()}
            currentCoroutineContext().ensureActive()
            AutonomousArtifacts.mark(context,id,kind,out)
            ok=true
            return out
        }finally{if(!ok){out.delete();File(folder,"ready.json").delete();folder.delete()}}
    }
    private suspend fun saveVideo(context:Context,id:String,bytes:ByteArray):File{
        val base=File(context.filesDir,"autonomous-artifacts")
        require(!Files.isSymbolicLink(base.toPath())&&(base.isDirectory||base.mkdir()))
        val folder=File(base,id);require(folder.mkdir())
        val out=File(folder,"output.mp4")
        var ok=false
        try{
            FileOutputStream(out).use{stream->stream.write(bytes);stream.fd.sync()}
            val metadata=MediaMetadataRetriever()
            try{
                metadata.setDataSource(out.absolutePath)
                val duration=metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?:0
                val width=metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()?:0
                val height=metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()?:0
                require(duration>0&&width>0&&height>0){"Generated video has no readable video track."}
            }finally{metadata.release()}
            currentCoroutineContext().ensureActive()
            AutonomousArtifacts.mark(context,id,AutonomousCore.Kind.VIDEO,out)
            ok=true
            return out
        }finally{if(!ok){out.delete();File(folder,"ready.json").delete();folder.delete()}}
    }
}
