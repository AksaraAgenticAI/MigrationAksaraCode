package my.aksara.nativeapp.feature.chat

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import my.aksara.nativeapp.NativeEntry
import my.aksara.nativeapp.R
import my.aksara.nativeapp.core.network.ChatEvent
import my.aksara.nativeapp.core.network.Ndjson
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** One opt-in, app-private encrypted research checkpoint. Never uploaded as history. */
internal class ResearchCheckpoint(context:Context,scope:String?=null){
    init{require(scope==null||scope.matches(Regex("[a-f0-9-]{36}-[a-z][a-z0-9_-]{0,31}")))}
    private val file=AtomicFile(File(context.noBackupFilesDir,if(scope==null)"research-checkpoint-v1.enc" else "research-project-"+scope+".enc"))
    private val topicLimit=if(scope==null)1800 else 12000
    data class Snapshot(val topic:String,val findings:List<DeepResearchEngine.Finding>,
        val synthesis:ChatEvent.Done?,val failures:List<String>)
    private fun key():SecretKey {
        val alias="aksara.research.checkpoint.v1"
        val store=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        return (store.getKey(alias,null) as? SecretKey)?:KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply{
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    private fun encode(done:ChatEvent.Done)=JSONObject().put("type","done").put("reply",done.reply)
        .put("provider",done.provider).put("model",done.model).put("researchStatus",done.researchStatus)
        .put("toolsUsed",JSONArray(done.toolsUsed)).put("evidenceProfile",JSONObject().put("level",done.evidenceLevel))
        .put("sources",JSONArray().apply{done.sources.take(40).forEach{(title,url)->put(JSONObject().put("title",title).put("url",url))}})
        .put("evidenceGraph",graph(done))
    private fun graph(done:ChatEvent.Done):JSONObject{
        val refs=done.evidenceLinks.map{it.sourceUrl to it.sourceTitle}.distinctBy{it.first}.take(6)
        val ids=refs.mapIndexed{i,ref->ref.first to "s"+(i+1)}.toMap()
        return JSONObject().apply{
            mapOf("Claims linked" to "linkedClaims","Claims unlinked" to "unlinkedClaims","Evidence quotes matched" to "quotesMatched","Evidence quotes unmatched" to "quotesUnmatched","Evidence conflict candidates" to "conflictCandidates").forEach{(label,key)->done.nativeAudit[label]?.toIntOrNull()?.let{put(key,it)}}
        }.put("sources",JSONArray().apply{refs.forEach{(url,title)->put(JSONObject().put("id",ids[url]).put("url",url).put("title",title))}})
            .put("claims",JSONArray().apply{done.evidenceLinks.groupBy{it.claimId}.entries.take(12).forEach{(id,links)->put(JSONObject().put("id",id).put("text",links.first().claim).put("edges",JSONArray().apply{links.filter{it.sourceUrl in ids}.take(6).forEach{link->put(JSONObject().put("source",ids[link.sourceUrl]).put("relation",link.relation))}}))}})
    }
    private fun decode(value:JSONObject)=Ndjson.parse(value.toString()) as ChatEvent.Done
    @Synchronized fun save(snapshot:Snapshot){
        val json=JSONObject().put("topic",snapshot.topic.also{require(it.length<=topicLimit)})
            .put("findings",JSONArray().apply{snapshot.findings.take(3).forEach{put(JSONObject().put("angle",it.angle).put("answer",encode(it.answer)))}})
            .put("synthesis",snapshot.synthesis?.let(::encode)?:JSONObject.NULL)
            .put("failures",JSONArray(snapshot.failures.take(8)))
        val data=json.toString().toByteArray(Charsets.UTF_8)
        require(data.size<=1_500_000)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding").apply{init(Cipher.ENCRYPT_MODE,key())}
        val bytes=byteArrayOf(1)+cipher.iv+cipher.doFinal(data)
        val stream=file.startWrite()
        try{stream.write(bytes);file.finishWrite(stream)}catch(e:Exception){file.failWrite(stream);throw e}
    }
    @Synchronized fun load():Snapshot?{
        if(!file.baseFile.exists()&&!File(file.baseFile.path+".bak").exists())return null
        require(file.baseFile.length()<=1_500_100)
        val bytes=file.readFully()
        require(bytes.size<=1_500_100)
        require(bytes.size>29&&bytes[0].toInt()==1)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,bytes.copyOfRange(1,13)))
        val json=JSONObject(String(cipher.doFinal(bytes.copyOfRange(13,bytes.size)),Charsets.UTF_8))
        val rows=json.getJSONArray("findings")
        val findings=(0 until minOf(rows.length(),3)).mapNotNull{i->
            val row=rows.getJSONObject(i)
            val angle=row.getString("angle")
            if(angle in DeepResearchEngine.angles)DeepResearchEngine.Finding(angle,decode(row.getJSONObject("answer")))else null
        }.distinctBy{it.angle}
        val failures=json.optJSONArray("failures")?:JSONArray()
        return Snapshot(json.getString("topic").also{require(it.length<=topicLimit)},findings,json.optJSONObject("synthesis")?.let(::decode),
            (0 until minOf(failures.length(),8)).map{failures.optString(it).take(180)})
    }
    @Synchronized fun clear(){file.delete()}
}

internal object ResearchNotifications {
    private const val CHANNEL="aksara_research_status"
    private const val ID=336
    fun allowed(context:Context):Boolean{
        val manager=context.getSystemService(NotificationManager::class.java)?:return false
        return manager.areNotificationsEnabled()&&(Build.VERSION.SDK_INT<33||context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED)
    }
    fun status(context:Context,text:String,ongoing:Boolean,progress:UnifiedNotificationEngine.Progress?=null){
        if(!allowed(context))return
        UnifiedNotificationEngine.ensureChannel(context,CHANNEL,"Aksara Deep Research",NotificationManager.IMPORTANCE_LOW)
        val pending=PendingIntent.getActivity(context,336,NativeEntry.intent(context,"settings"),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification=UnifiedNotificationEngine.build(context,CHANNEL,R.drawable.aksara_icon_transparent,
            "Aksara Deep Research",text,identity=if(my.aksara.nativeapp.BuildConfig.CORTEX_PREVIEW)UnifiedNotificationEngine.Identity.CORTEX else UnifiedNotificationEngine.Identity.AKSARA,
            kind=if(ongoing)UnifiedNotificationEngine.Kind.PROGRESS else UnifiedNotificationEngine.Kind.RESULT,
            progress=progress,indeterminate=ongoing&&progress==null,ongoing=ongoing,autoCancel=!ongoing,open=pending)
        UnifiedNotificationEngine.notify(context,ID,notification)
    }
    fun clear(context:Context){UnifiedNotificationEngine.cancel(context,ID)}
}
