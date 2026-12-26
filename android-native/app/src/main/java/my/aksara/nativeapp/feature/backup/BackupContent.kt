package my.aksara.nativeapp.feature.backup

import android.content.SharedPreferences
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.core.storage.MessageCodec
import my.aksara.nativeapp.core.storage.OfflineDraftPolicy
import my.aksara.nativeapp.core.storage.PendingDraft
import my.aksara.nativeapp.core.storage.SavedConversationContext
import my.aksara.nativeapp.core.storage.SessionMarks
import my.aksara.nativeapp.feature.writing.WritingCodec
import my.aksara.nativeapp.feature.writing.WritingDocument
import org.json.JSONArray
import org.json.JSONObject

internal enum class BackupPart { CHAT,MEMORY,WRITING,SETTINGS,VOICE_NOTES }

/**
 * What a backup holds. Text is in memory; recordings and pictures are [files], by the name they have in the archive,
 * and stay on disk. API keys, sign-ins, consent choices, Cortex and the data of Mochy, Browser, Warden and Studio are
 * never part of it.
 */
internal data class BackupContent(
    val created:Long,val parts:Set<BackupPart>,
    val sessions:List<List<Message>> = emptyList(),val marks:SessionMarks=SessionMarks(),val pending:List<PendingDraft> = emptyList(),
    val memory:SavedConversationContext?=null,val drafts:List<WritingDocument> = emptyList(),
    val settings:Map<String,Map<String,Any>> = emptyMap(),val files:Set<String> = emptySet()
) {
    val notes get()=memory?.memoryNotes?.lineSequence()?.count{it.isNotBlank()}?:0
    val voiceNotes get()=files.count{it.startsWith("voice/")&&it.endsWith(".json")}
}

/** The settings that travel, by name and type. Anything else, consent included, is chosen again on the new phone. */
internal object BackupSettings {
    private const val B='b';private const val I='i';private const val S='s'
    val stores:Map<String,Map<String,Char>> = mapOf(
        "aksara_appearance_v1" to mapOf("theme" to S,"language" to S,"icon" to S,"custom_icon_ink" to B,"accent" to S,"wallpaper" to S,"color_tokens_v2" to B,
            "icon_default_white_v1" to B,"sound_effects" to B,"haptic_feedback" to B,"liquid_touch" to B,"gravity_chat" to B,"video_width" to I,"video_height" to I),
        "aksara_local_account_v1" to mapOf("display_name" to S),
        "aksara_prayer_alarms" to mapOf("enabled" to B,"modes" to S,"early" to B),
        "aksara_voice" to mapOf("captions_visible" to B,"push_to_talk" to B,"personality" to S,"spoken_language" to S),
        "aksara_writing" to mapOf("sound" to B,"haptics" to B,"no-backspace" to B),
        "aksara_native_thinking" to mapOf("mode" to S),
        "aksara_today_prayer_zone" to mapOf("manual_zone" to S)
    )
    fun read(store:(String)->SharedPreferences):Map<String,Map<String,Any>> = stores.mapValues{(name,keys)->
        val all=store(name).all
        keys.mapNotNull{(key,type)->all[key]?.takeIf{matches(it,type)}?.let{key to it}}.toMap()
    }.filterValues{it.isNotEmpty()}
    fun write(values:Map<String,Map<String,Any>>,store:(String)->SharedPreferences) {
        for((name,entries) in values){
            val editor=store(name).edit()
            entries.forEach{(key,value)->when(value){is Boolean->editor.putBoolean(key,value);is Int->editor.putInt(key,value);is String->editor.putString(key,value)}}
            if(!editor.commit())throw IOException("Settings unavailable")
        }
    }
    fun decode(json:JSONObject):Map<String,Map<String,Any>> = stores.mapNotNull{(name,keys)->
        val saved=json.optJSONObject(name)?:return@mapNotNull null
        name to keys.mapNotNull{(key,type)->saved.opt(key)?.takeIf{matches(it,type)}?.let{key to it}}.toMap()
    }.toMap().filterValues{it.isNotEmpty()}
    private fun matches(value:Any,type:Char)=when(type){B->value is Boolean;I->value is Int;else->value is String&&value.length<=200}
}

internal object BackupArchive {
    private const val SCHEMA=1
    private const val END="end.json"
    private const val MAX_TEXT=64*1024*1024
    private const val MAX_TOTAL=4L*1024*1024*1024
    /** Names in the archive of the pictures that belong to Settings, and where they live in the app. */
    val pictures=mapOf("files/avatar.jpg" to "aksara_local_avatar.jpg","files/wallpaper.jpg" to "aksara_wallpaper.jpg",
        "files/wallpaper-video.mp4" to "aksara_wallpaper_video.mp4","files/wallpaper-video.jpg" to "aksara_wallpaper_video.jpg")
    private val voice=Regex("voice/([0-9a-f-]{36})\\.(json|m4a)")
    fun isFile(name:String)=name in pictures||voice.matchEntire(name)?.let{runCatching{UUID.fromString(it.groupValues[1]).toString()==it.groupValues[1]}.getOrDefault(false)}==true

    /** Closes [target]. [file] gives the bytes of each of the content's files. */
    fun write(content:BackupContent,target:OutputStream,file:(String)->File,alive:()->Unit={}) {
        ZipOutputStream(target).use{zip->
            fun text(name:String,value:String){alive();zip.putNextEntry(ZipEntry(name));zip.write(value.toByteArray(Charsets.UTF_8));zip.closeEntry()}
            text("backup.json",JSONObject().put("schema",SCHEMA).put("created",content.created).put("parts",JSONArray(content.parts.map{it.name})).toString())
            if(BackupPart.CHAT in content.parts){
                content.sessions.forEachIndexed{index,session->text("chat/%06d.json".format(java.util.Locale.ROOT,index),JSONArray().apply{session.forEach{put(MessageCodec.encode(it))}}.toString())}
                text("chat-marks.json",content.marks.encode())
                text("chat-drafts.json",JSONArray().apply{content.pending.forEach{put(JSONObject().put("id",it.id).put("text",it.text).put("savedAt",it.savedAt))}}.toString())
            }
            if(BackupPart.MEMORY in content.parts)content.memory?.let{text("memory.json",it.encode().toString())}
            if(BackupPart.WRITING in content.parts)content.drafts.forEach{text("writing/"+it.id+".json",WritingCodec.encode(it))}
            if(BackupPart.SETTINGS in content.parts)text("settings.json",JSONObject().apply{content.settings.forEach{(name,values)->put(name,JSONObject(values))}}.toString())
            for(name in content.files.sorted()){
                require(isFile(name))
                zip.putNextEntry(ZipEntry(name))
                file(name).inputStream().use{input->val buffer=ByteArray(64*1024);while(true){alive();val count=input.read(buffer);if(count<0)break;zip.write(buffer,0,count)}}
                zip.closeEntry()
            }
            // Written last: a file that stopped half-way is closed properly by the stream, so its absence is what shows it.
            text(END,"{}")
        }
    }

    /** Reads to the very end of [source], so everything in it has been proved genuine when this returns. Closes [source]. */
    fun read(source:InputStream,file:((String,InputStream)->Unit)?=null,alive:()->Unit={}):BackupContent = source.use{ try{readAll(it,file,alive)}
        catch(e:BackupException){throw e}catch(e:java.util.zip.ZipException){throw BackupException(BackupProblem.DAMAGED)}
        catch(e:org.json.JSONException){throw BackupException(BackupProblem.DAMAGED)}catch(e:IllegalArgumentException){throw BackupException(BackupProblem.DAMAGED)} }

    private fun readAll(source:InputStream,file:((String,InputStream)->Unit)?,alive:()->Unit):BackupContent {
        // Closing the archive must not close the stream: its end still has to be read.
        val zip=ZipInputStream(object:FilterInputStream(source){override fun close(){}})
        var about:JSONObject?=null;var marks=SessionMarks();var memory:SavedConversationContext?=null
        val sessions=java.util.TreeMap<String,List<Message>>();val pending=mutableListOf<PendingDraft>();val drafts=mutableListOf<WritingDocument>()
        var settings=emptyMap<String,Map<String,Any>>();val files=linkedSetOf<String>();var total=0L;var complete=false
        val counted=object:FilterInputStream(zip){
            override fun read():Int {val one=ByteArray(1);return if(read(one,0,1)<0)-1 else one[0].toInt() and 255}
            override fun read(bytes:ByteArray,from:Int,count:Int):Int {alive();return super.read(bytes,from,count).also{if(it>0){total+=it;if(total>MAX_TOTAL)throw BackupException(BackupProblem.DAMAGED)}}}
            override fun close(){}
        }
        fun text():String {
            val out=java.io.ByteArrayOutputStream();val buffer=ByteArray(64*1024)
            while(true){val count=counted.read(buffer,0,buffer.size);if(count<0)break;if(out.size()+count>MAX_TEXT)throw BackupException(BackupProblem.DAMAGED);out.write(buffer,0,count)}
            return out.toString("UTF-8")
        }
        while(true){
            val name=(zip.nextEntry?:break).name
            if(about==null){
                if(name!="backup.json")throw BackupException(BackupProblem.DAMAGED)
                about=JSONObject(text()).also{if(it.getInt("schema")>SCHEMA)throw BackupException(BackupProblem.NEWER_VERSION)}
                continue
            }
            when{
                name.startsWith("chat/")->{val rows=JSONArray(text());if(rows.length()>0)sessions[name]=(0 until rows.length()).map{MessageCodec.decode(rows.getJSONObject(it))}}
                name=="chat-marks.json"->marks=SessionMarks.decode(text())
                name=="chat-drafts.json"->{val rows=JSONArray(text());for(i in 0 until minOf(rows.length(),OfflineDraftPolicy.MAX_COUNT))rows.getJSONObject(i).let{pending+=PendingDraft(it.getString("id").take(100),it.getString("text").take(OfflineDraftPolicy.MAX_TEXT),it.optLong("savedAt"))}}
                name=="memory.json"->memory=SavedConversationContext.decode(JSONObject(text()))
                name.startsWith("writing/")->{val id=name.removePrefix("writing/").removeSuffix(".json");require(UUID.fromString(id).toString()==id);drafts+=WritingCodec.decode(text(),id)}
                name=="settings.json"->settings=BackupSettings.decode(JSONObject(text()))
                name==END->{text();complete=true}
                isFile(name)->{files+=name;if(file!=null)file(name,counted);val rest=ByteArray(64*1024);while(counted.read(rest,0,rest.size)>=0)Unit}
                // An entry of a later version that this one does not know is left out, never written anywhere.
                else->{val rest=ByteArray(64*1024);while(counted.read(rest,0,rest.size)>=0)Unit}
            }
        }
        val rest=ByteArray(64*1024);while(source.read(rest)>=0)alive()
        if(!complete)throw BackupException(BackupProblem.DAMAGED)
        val head=about?:throw BackupException(BackupProblem.DAMAGED)
        val named=head.getJSONArray("parts").let{rows->(0 until rows.length()).map{rows.getString(it)}}.toSet()
        return BackupContent(head.getLong("created"),BackupPart.entries.filter{it.name in named}.toSet(),sessions.values.toList(),marks,pending,memory,drafts,settings,files)
    }
}
