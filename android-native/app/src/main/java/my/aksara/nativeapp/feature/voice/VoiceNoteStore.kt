package my.aksara.nativeapp.feature.voice

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.util.UUID

internal data class SavedVoiceNote(val id:String,val createdAt:Long,val transcript:String,val hasAudio:Boolean)
internal class VoiceNoteStore(context:Context){
    companion object {
        private val lease=java.util.concurrent.Semaphore(1,true)
        suspend fun <T> withRestore(block:suspend ()->T):T=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){
            lease.acquire()
            try{block()}finally{lease.release()}
        }
        private fun <T> access(block:()->T):T {
            lease.acquire()
            try{my.aksara.nativeapp.feature.backup.RestoreRecovery.requireReady();return block()}finally{lease.release()}
        }
    }
    private val root=File(context.filesDir,"voice-notes")
    fun list():List<SavedVoiceNote> = access{root.listFiles().orEmpty().filter{it.extension=="json"}.mapNotNull{file->
        runCatching{
            val obj=JSONObject(file.readText())
            val id=file.nameWithoutExtension
            require(runCatching{UUID.fromString(id).toString()==id}.getOrDefault(false))
            SavedVoiceNote(id,obj.getLong("createdAt"),obj.optString("transcript"),File(root,"$id.m4a").isFile)
        }.getOrNull()
    }.sortedByDescending{it.createdAt}}
    fun save(transcript:String,audio:File?):SavedVoiceNote=access{
        require(transcript.isNotBlank()||audio?.isFile==true)
        check(root.isDirectory||root.mkdirs())
        val id=UUID.randomUUID().toString()
        val created=System.currentTimeMillis()
        val metadata=JSONObject().put("createdAt",created).put("transcript",transcript).toString().toByteArray(Charsets.UTF_8)
        require(root.listFiles().orEmpty().sumOf{it.length()}+(audio?.length()?:0L)+metadata.size<=128L*1024*1024){"Voice Notes storage limit reached"}
        val target=File(root,"$id.m4a")
        val meta=File(root,"$id.json")
        val temp=File(root,"$id.tmp")
        try{
            if(audio!=null)audio.copyTo(target,overwrite=false)
            temp.writeBytes(metadata)
            check(temp.renameTo(meta))
            SavedVoiceNote(id,created,transcript,target.isFile)
        }catch(e:Exception){target.delete();temp.delete();meta.delete();throw e}
    }
    fun audio(note:SavedVoiceNote):File?=File(root,"${note.id}.m4a").takeIf{it.isFile}
    fun delete(note:SavedVoiceNote):Unit=access{
        File(root,"${note.id}.m4a").delete()
        File(root,"${note.id}.json").delete()
        Unit
    }
}
