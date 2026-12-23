package my.aksara.nativeapp.feature.chat

import android.util.Base64
import org.json.JSONArray
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

/** Task-scoped input only; never serialize into checkpoints, prompts or diagnostics. */
internal class AutonomousInlineInput(private val json:String,private val documentText:String=""){
    override fun toString()="InlineInput(redacted)"
    companion object {
        private val suffix=mapOf("image/jpeg" to "jpg","image/png" to "png","image/webp" to "webp","image/gif" to "gif",
            "audio/webm" to "webm","audio/ogg" to "ogg","audio/mp4" to "m4a","audio/mpeg" to "mp3","audio/wav" to "wav",
            "video/mp4" to "mp4","video/webm" to "webm","application/pdf" to "pdf")
        fun clean(workspace:File){
            if(Files.isSymbolicLink(workspace.toPath())||!Files.isDirectory(workspace.toPath(),LinkOption.NOFOLLOW_LINKS))return
            val input=File(workspace,"aksara-input").toPath()
            if(!Files.exists(input,LinkOption.NOFOLLOW_LINKS))return
            // Never traverse a replacement symbolic link or escape the task directory.
            runCatching{Files.walk(input).use{paths->paths.sorted(java.util.Comparator.reverseOrder()).forEach{Files.deleteIfExists(it)}}}
        }
    }
    fun personalEditImage():my.aksara.nativeapp.core.network.PersonalImageInput{
        require(documentText.isBlank()&&json.length in 2..4_800_100){"Attach one image only."}
        val rows=JSONArray(json)
        require(rows.length()==1){"Attach exactly one local image."}
        val row=rows.getJSONObject(0)
        val mime=row.getString("mimeType")
        require(mime in setOf("image/png","image/jpeg","image/webp"))
        val encoded=row.getString("data")
        require(encoded.length in 1..4_800_010)
        val bytes=Base64.decode(encoded,Base64.DEFAULT)
        try{return my.aksara.nativeapp.core.network.PersonalImageInput(mime,bytes)}
        catch(e:Exception){bytes.fill(0);throw e}
    }
    fun personalAudioInput():my.aksara.nativeapp.core.network.PersonalAudioInput{
        require(documentText.isBlank()&&json.length in 2..4_800_100){"Attach one audio file only."}
        val rows=JSONArray(json)
        require(rows.length()==1)
        val row=rows.getJSONObject(0)
        val encoded=row.getString("data")
        require(encoded.length in 1..4_800_010)
        val bytes=Base64.decode(encoded,Base64.DEFAULT)
        try{return my.aksara.nativeapp.core.network.PersonalAudioInput(row.getString("mimeType"),bytes)}
        catch(e:Exception){bytes.fill(0);throw e}
    }
    fun extractedDocument():String {
        require(json=="[]"&&documentText.isNotBlank()&&documentText.length<=100_000){"Attach extracted text (up to 100,000 characters), without binary inputs."}
        return documentText
    }
    fun stage(workspace:File){
        require(json.length in 2..20_000_000)
        val list=JSONArray(json)
        require(list.length() in 0..4&&documentText.length<=256*1024&&(list.length()>0||documentText.isNotBlank()))
        val folder=File(workspace,"aksara-input")
        require(!Files.isSymbolicLink(folder.toPath())&&folder.mkdir()&&folder.canonicalFile.parentFile==workspace.canonicalFile)
        try{
            var total=0L
            if(documentText.isNotBlank())File(folder,"document-extracted.txt").writeText(documentText)
            for(i in 0 until list.length()){
                val row=list.getJSONObject(i)
                val ext=requireNotNull(suffix[row.getString("mimeType")]){"Input format is not supported."}
                val encoded=row.getString("data")
                require(encoded.length in 1..4_800_010)
                val bytes=Base64.decode(encoded,Base64.DEFAULT)
                require(bytes.size in 1..3_600_000)
                total+=bytes.size;require(total<=14_400_000)
                val original=row.optString("name","input").substringBeforeLast('.').replace(Regex("[^A-Za-z0-9_-]"),"_").take(72).ifBlank{"input"}
                val target=File(folder,(i+1).toString()+"-"+original+"."+ext)
                require(target.createNewFile());target.writeBytes(bytes)
            }
        }catch(e:Exception){clean(workspace);throw e}
    }
}
