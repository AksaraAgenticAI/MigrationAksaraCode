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
    /** A longer text and a set of names: how far a game is. */
    private const val T='t';private const val N='n'
    const val PUZZLES="aksara_puzzles"
    val stores:Map<String,Map<String,Char>> = mapOf(
        "aksara_appearance_v1" to mapOf("theme" to S,"language" to S,"wallpaper" to S,
            "sound_effects" to B,"haptic_feedback" to B),
        "aksara_local_account_v1" to mapOf("display_name" to S),
        "aksara_voice" to mapOf("captions_visible" to B,"push_to_talk" to B,"end_after_silence" to B,"voice_speed" to I,"spoken_language" to S),
        "aksara_persona" to mapOf("markdown" to S),
        "aksara_writing" to mapOf("sound" to B,"haptics" to B,"no-backspace" to B),
        "aksara_native_thinking" to mapOf("mode" to S),
        "aksara_today_prayer_zone" to mapOf("manual_zone" to S),
        PUZZLES to mapOf("solved" to N)+my.aksara.nativeapp.feature.puzzles.PuzzleLibrary.sizes.flatMap{listOf("$it.id" to S,"$it.moves" to T)}
    )
    fun read(store:(String)->SharedPreferences):Map<String,Map<String,Any>> = stores.mapValues{(name,keys)->
        val all=store(name).all
        keys.mapNotNull{(key,type)->all[key]?.takeIf{matches(it,type)}?.let{key to it}}.toMap()
    }.filterValues{it.isNotEmpty()}
    fun write(values:Map<String,Map<String,Any>>,store:(String)->SharedPreferences) {
        for((name,entries) in values){
            val editor=store(name).edit()
            entries.forEach{(key,value)->when(value){is Boolean->editor.putBoolean(key,value);is Int->editor.putInt(key,value);is String->editor.putString(key,value);is Set<*>->editor.putStringSet(key,value.filterIsInstance<String>().toSet())}}
            if(!editor.commit())throw IOException("Settings unavailable")
        }
    }
    /** "Merge" keeps this phone's settings. Only solved puzzles are added up, and a game left open where this phone has none. */
    fun merge(values:Map<String,Map<String,Any>>,store:(String)->SharedPreferences) {
        val saved=values[PUZZLES]?:return
        val here=read(store)[PUZZLES].orEmpty()
        val open=my.aksara.nativeapp.feature.puzzles.PuzzleLibrary.sizes.filter{"$it.id" !in here}.flatMap{listOf("$it.id","$it.moves")}
        val solved=(here["solved"] as? Set<*>).orEmpty()+(saved["solved"] as? Set<*>).orEmpty()
        write(mapOf(PUZZLES to saved.filterKeys{it in open}+(if(solved.isEmpty())emptyMap() else mapOf("solved" to solved))),store)
    }
    /** Exact undo values for allowlisted keys only, in [names]. Preserve absent keys and
     * legacy preference types without copying credentials or consent settings. */
    fun undoSnapshot(names:Set<String> = stores.keys,store:(String)->SharedPreferences):ByteArray = JSONObject().apply {
        stores.filterKeys{it in names}.forEach{(name,keys)->
            val all=store(name).all
            put(name,JSONObject().apply{keys.keys.forEach{key->
                if(all.containsKey(key))all[key]?.let{value->
                    val type=when(value){is String->"s";is Boolean->"b";is Int->"i";is Long->"l";is Float->"f";is Set<*>->"set";else->error("Unsupported preference")}
                    put(key,JSONObject().put("type",type).put("value",if(value is Set<*>)JSONArray(value.toList()) else value))
                }
            }})
        }
    }.toString().toByteArray(Charsets.UTF_8)
    fun undo(values:ByteArray,store:(String)->SharedPreferences) {
        val json=JSONObject(String(values,Charsets.UTF_8))
        for((name,keys) in stores) {
            val saved=json.optJSONObject(name)?:continue
            val editor=store(name).edit()
            keys.keys.forEach{key->
                editor.remove(key)
                saved.optJSONObject(key)?.let{row->when(row.getString("type")){
                    "s"->editor.putString(key,row.getString("value"))
                    "b"->editor.putBoolean(key,row.getBoolean("value"))
                    "i"->editor.putInt(key,row.getInt("value"))
                    "l"->editor.putLong(key,row.getLong("value"))
                    "f"->editor.putFloat(key,row.getDouble("value").toFloat())
                    "set"->editor.putStringSet(key,row.getJSONArray("value").let{a->(0 until a.length()).map{a.getString(it)}.toSet()})
                    else->throw IOException("Unsupported restore preference")
                }}
            }
            if(!editor.commit())throw IOException("Settings recovery unavailable")
        }
    }
    fun decode(json:JSONObject):Map<String,Map<String,Any>> = stores.mapNotNull{(name,keys)->
        val saved=json.optJSONObject(name)?:return@mapNotNull null
        name to keys.mapNotNull{(key,type)->saved.opt(key)?.let{if(type==N)names(it) else it}?.takeIf{matches(it,type)}?.let{key to it}}.toMap()
    }.toMap().filterValues{it.isNotEmpty()}
    private fun matches(value:Any,type:Char)=when(type){B->value is Boolean;I->value is Int;T->value is String&&value.length<=64*1024
        N->value is Set<*>&&value.size<=10_000&&value.all{it is String&&it.length<=100}
        else->value is String&&value.length<=200}
    private fun names(value:Any):Any?=(value as? JSONArray)?.let{rows->(0 until rows.length()).map(rows::opt).toSet()}
}

internal data class BackupPreview(
    val created:Long,val parts:Set<BackupPart>,val sessionSizes:List<Int>,
    val notes:Int,val draftIds:List<String>,val files:Set<String>,val fingerprint:String=""
) {
    val voiceNotes get()=files.count{it.startsWith("voice/")&&it.endsWith(".json")}
}
internal fun BackupContent.preview()=BackupPreview(created,parts,sessions.map{it.size},notes,drafts.map{it.id},files)

/** A streaming readback fingerprint covers every uncompressed entry (including media).
 * Hash boundaries are explicit: entry name, then SHA-256 of the exact bytes, in archive order.
 * The parser separately validates every known structured record before accepting the fingerprint. */
private class BackupFingerprint {
    private val all=java.security.MessageDigest.getInstance("SHA-256")
    private val entry=java.security.MessageDigest.getInstance("SHA-256")
    fun start(name:String){
        val bytes=name.toByteArray(Charsets.UTF_8)
        all.update(java.nio.ByteBuffer.allocate(4).putInt(bytes.size).array());all.update(bytes);entry.reset()
    }
    fun update(bytes:ByteArray,offset:Int,count:Int){entry.update(bytes,offset,count)}
    fun finish(){all.update(entry.digest())}
    fun value()=all.digest().joinToString(""){"%02x".format(it)}
}

internal object BackupArchive {
    private const val SCHEMA=1
    private const val END="end.json"
    private const val MAX_TEXT=64*1024*1024
    private const val MAX_TOTAL=4L*1024*1024*1024
    internal const val MAX_SEALED=MAX_TOTAL+64L*1024*1024
    /** Settings media archive paths. Legacy wallpaper-video entries preserve user files and old backups only; they cannot activate an in-app video renderer. */
    val pictures=mapOf("files/avatar.jpg" to "aksara_local_avatar.jpg","files/wallpaper.jpg" to "aksara_wallpaper.jpg",
        "files/wallpaper-video.mp4" to "aksara_wallpaper_video.mp4","files/wallpaper-video.jpg" to "aksara_wallpaper_video.jpg")
    private val voice=Regex("voice/([0-9a-f-]{36})\\.(json|m4a)")
    fun isFile(name:String)=name in pictures||voice.matchEntire(name)?.let{runCatching{UUID.fromString(it.groupValues[1]).toString()==it.groupValues[1]}.getOrDefault(false)}==true

    /** Closes [target]. [file] gives the bytes of each of the content's files. */
    fun write(content:BackupContent,target:OutputStream,file:(String)->File,alive:()->Unit={}):String {
        val fingerprint=BackupFingerprint()
        ZipOutputStream(target).use{zip->
            var entryBytes=0L;var total=0L;var limited=false
            fun start(name:String){alive();zip.putNextEntry(ZipEntry(name));fingerprint.start(name);entryBytes=0;limited=!isFile(name)}
            fun bytes(value:ByteArray,count:Int=value.size){
                total+=count;entryBytes+=count
                if(total>MAX_TOTAL||(limited&&entryBytes>MAX_TEXT))throw BackupException(BackupProblem.DAMAGED)
                fingerprint.update(value,0,count);zip.write(value,0,count)
            }
            fun end(){zip.closeEntry();fingerprint.finish()}
            fun text(name:String,value:String){start(name);bytes(value.toByteArray(Charsets.UTF_8));end()}
            text("backup.json",JSONObject().put("schema",SCHEMA).put("created",content.created).put("parts",JSONArray(content.parts.map{it.name})).toString())
            if(BackupPart.CHAT in content.parts){
                content.sessions.forEachIndexed{index,session->
                    start("chat/%06d.json".format(java.util.Locale.ROOT,index))
                    bytes(byteArrayOf('['.code.toByte()))
                    session.forEachIndexed{i,message->alive();if(i>0)bytes(byteArrayOf(','.code.toByte()));bytes(MessageCodec.encode(message).toString().toByteArray(Charsets.UTF_8))}
                    bytes(byteArrayOf(']'.code.toByte()));end()
                }
                text("chat-marks.json",content.marks.encode())
                text("chat-drafts.json",JSONArray().apply{content.pending.forEach{put(JSONObject().put("id",it.id).put("text",it.text).put("savedAt",it.savedAt))}}.toString())
            }
            if(BackupPart.MEMORY in content.parts)content.memory?.let{text("memory.json",it.encode().toString())}
            if(BackupPart.WRITING in content.parts)content.drafts.forEach{text("writing/"+it.id+".json",WritingCodec.encode(it))}
            if(BackupPart.SETTINGS in content.parts)text("settings.json",JSONObject().apply{content.settings.forEach{(name,values)->put(name,JSONObject(values))}}.toString())
            for(name in content.files.sorted()){
                require(isFile(name))
                start(name)
                file(name).inputStream().use{input->val buffer=ByteArray(64*1024);while(true){alive();val count=input.read(buffer);if(count<0)break;bytes(buffer,count)}}
                end()
            }
            // Written last: a file that stopped half-way is closed properly by the stream, so its absence is what shows it.
            text(END,"{}")
        }
        return fingerprint.value()
    }

    /** Reads and authenticates to EOF, with only one message row materialized at a time. */
    fun read(source:InputStream,file:((String,InputStream)->Unit)?=null,alive:()->Unit={}):BackupContent =
        readChecked(source,file,alive).first
    fun readChecked(source:InputStream,file:((String,InputStream)->Unit)?=null,alive:()->Unit={}):Pair<BackupContent,BackupPreview> =
        parse(source,true,file,alive)
    fun preview(source:InputStream,alive:()->Unit={}):BackupPreview =
        parse(source,false,null,alive).second

    private fun parse(source:InputStream,materialize:Boolean,file:((String,InputStream)->Unit)?,alive:()->Unit):Pair<BackupContent,BackupPreview> =
        source.use{try{readAll(it,materialize,file,alive)}
            catch(e:BackupException){throw e}catch(e:java.util.zip.ZipException){throw BackupException(BackupProblem.DAMAGED)}
            catch(e:org.json.JSONException){throw BackupException(BackupProblem.DAMAGED)}catch(e:IllegalArgumentException){throw BackupException(BackupProblem.DAMAGED)}}

    private fun readAll(source:InputStream,materialize:Boolean,file:((String,InputStream)->Unit)?,alive:()->Unit):Pair<BackupContent,BackupPreview> {
        // Closing the archive must not close the stream before authentication reaches EOF.
        val zip=ZipInputStream(object:FilterInputStream(source){override fun close(){}})
        val fingerprint=BackupFingerprint()
        return zip.use {
            var about:JSONObject?=null;var marks=SessionMarks();var memory:SavedConversationContext?=null
            val sessions=java.util.TreeMap<String,List<Message>>();val sizes=java.util.TreeMap<String,Int>()
            val pending=mutableListOf<PendingDraft>();val drafts=mutableListOf<WritingDocument>();val draftIds=mutableListOf<String>()
            var notes=0;var settings=emptyMap<String,Map<String,Any>>()
            // The current canonical SessionStore/ChatState commit still materializes the restored archive.
            // Admission uses actual available Java heap, not a fixed conversation/token cap. Large archives
            // fail before mutation instead of being silently shortened. Native/graphics residency is separate.
            val runtime=Runtime.getRuntime()
            fun admit(extra:Long){
                if(runtime.maxMemory()-(runtime.totalMemory()-runtime.freeMemory())<extra+16L*1024*1024)
                    throw IOException("Not enough memory to restore this backup")
            }
            val files=linkedSetOf<String>();val seen=hashSetOf<String>();var total=0L;var entryBytes=0L;var limited=false;var complete=false
            val counted=object:FilterInputStream(zip){
                override fun read():Int {val one=ByteArray(1);return if(read(one,0,1)<0)-1 else one[0].toInt() and 255}
                override fun read(bytes:ByteArray,from:Int,count:Int):Int {alive();return super.read(bytes,from,count).also{if(it>0){
                    total+=it;entryBytes+=it;fingerprint.update(bytes,from,it)
                    if(total>MAX_TOTAL||(limited&&entryBytes>MAX_TEXT))throw BackupException(BackupProblem.DAMAGED)
                }}}
                override fun close(){}
            }
            val buffer=ByteArray(64*1024)
            fun drain(){while(counted.read(buffer)>=0)Unit}
            fun text():String {
                val out=java.io.ByteArrayOutputStream()
                while(true){val count=counted.read(buffer);if(count<0)break;admit((out.size().toLong()+count)*4L);out.write(buffer,0,count)}
                return out.toString("UTF-8")
            }
            while(true){
                alive()
                val name=(zip.nextEntry?:break).name
                if(complete||!seen.add(name))throw BackupException(BackupProblem.DAMAGED)
                entryBytes=0;limited=!isFile(name);fingerprint.start(name)
                if(about==null){
                    if(name!="backup.json")throw BackupException(BackupProblem.DAMAGED)
                    about=JSONObject(text()).also{if(it.getInt("schema")>SCHEMA)throw BackupException(BackupProblem.NEWER_VERSION)}
                    fingerprint.finish();continue
                }
                when{
                    name.startsWith("chat/")->{
                        val rows=if(materialize)mutableListOf<Message>() else null
                        var count=0
                        messageRows(counted,::admit){row->alive();val message=MessageCodec.decode(row);admit(message.text.length*4L+1024);rows?.add(message);count++}
                        if(count>0){sizes[name]=count;if(rows!=null)sessions[name]=rows}
                    }
                    name=="chat-marks.json"->{val decoded=SessionMarks.decode(text());if(materialize)marks=decoded}
                    name=="chat-drafts.json"->{val rows=JSONArray(text());for(i in 0 until minOf(rows.length(),OfflineDraftPolicy.MAX_COUNT))rows.getJSONObject(i).let{
                        val draft=PendingDraft(it.getString("id").take(100),it.getString("text").take(OfflineDraftPolicy.MAX_TEXT),it.optLong("savedAt"))
                        if(materialize)pending+=draft
                    }}
                    name=="memory.json"->{val decoded=SavedConversationContext.decode(JSONObject(text()));notes=decoded.memoryNotes.lineSequence().count{it.isNotBlank()};if(materialize)memory=decoded}
                    name.startsWith("writing/")->{val id=name.removePrefix("writing/").removeSuffix(".json");require(UUID.fromString(id).toString()==id);val draft=WritingCodec.decode(text(),id);draftIds+=draft.id;if(materialize)drafts+=draft}
                    name=="settings.json"->{val decoded=BackupSettings.decode(JSONObject(text()));if(materialize)settings=decoded}
                    name==END->{text();complete=true}
                    isFile(name)->{files+=name;if(file!=null)file(name,counted);drain()}
                    else->{limited=false;drain()}
                }
                fingerprint.finish()
            }
            while(source.read(buffer)>=0)alive()
            if(!complete)throw BackupException(BackupProblem.DAMAGED)
            val head=about?:throw BackupException(BackupProblem.DAMAGED)
            val named=head.getJSONArray("parts").let{rows->(0 until rows.length()).map{rows.getString(it)}}.toSet()
            val parts=BackupPart.entries.filter{it.name in named}.toSet()
            val created=head.getLong("created")
            BackupContent(created,parts,sessions.values.toList(),marks,pending,memory,drafts,settings,files) to BackupPreview(created,parts,sizes.values.toList(),notes,draftIds,files,fingerprint.value())
        }
    }

    /** The archive schema remains a JSON array. Read individual objects instead of a whole session's array. */
    private fun messageRows(source:InputStream,admit:(Long)->Unit,row:(JSONObject)->Unit) {
        val reader=source.reader(Charsets.UTF_8)
        val chars=CharArray(8192);var offset=0;var available=0
        fun nextChar():Int {
            if(available<0)return -1
            if(offset>=available){available=reader.read(chars);offset=0;if(available<0)return -1}
            return chars[offset++].code
        }
        fun nonspace():Int {var c=nextChar();while(c==32||c==9||c==10||c==13)c=nextChar();return c}
        fun requireChar(ok:Boolean){if(!ok)throw BackupException(BackupProblem.DAMAGED)}
        requireChar(nonspace()=='['.code)
        var c=nonspace()
        if(c!=']'.code)while(true){
            requireChar(c=='{'.code)
            val value=StringBuilder().append('{');var depth=1;var quoted=false;var escaped=false
            while(depth>0){
                val next=nextChar();requireChar(next>=0);val ch=next.toChar()
                if((value.length and 0xffff)==0)admit((value.length.toLong()+65536)*6L)
                value.append(ch)
                if(quoted){
                    if(escaped)escaped=false else if(ch==92.toChar())escaped=true else if(ch=='"')quoted=false
                }else when(ch){
                    '"'->quoted=true
                    '{'->depth++
                    '}'->depth--
                }
            }
            row(JSONObject(value.toString()))
            c=nonspace()
            if(c==']'.code)break
            requireChar(c==','.code);c=nonspace()
        }
        requireChar(nonspace()==-1)
    }
}
