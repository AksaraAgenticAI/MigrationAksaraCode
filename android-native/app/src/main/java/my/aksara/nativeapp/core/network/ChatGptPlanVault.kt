package my.aksara.nativeapp.core.network

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import my.aksara.nativeapp.core.mcp.McpRegistryCipher
import org.json.JSONArray
import org.json.JSONObject

/** Separate OAuth namespace, same encrypted AtomicFile/Keystore primitives as BYOK.
 * An issued client ID is the registration key, never the email address. */
internal class ChatGptPlanVault(context:Context){
    class Snapshot(val accounts:List<ChatGptPlanTrial.Session> = emptyList(),val selected:String="",val model:String="",val enabled:Boolean=false,val blocked:String=""){
        val active get()=accounts.firstOrNull{it.clientId==selected}
        private fun upsert(session:ChatGptPlanTrial.Session):List<ChatGptPlanTrial.Session> =
            if(accounts.any{it.clientId==session.clientId})accounts.map{if(it.clientId==session.clientId)session else it}
            else accounts+session
        fun replace(session:ChatGptPlanTrial.Session,model:String=this.model,enabled:Boolean=this.enabled,blocked:String=this.blocked):Snapshot =
            Snapshot(upsert(session),session.clientId,model,enabled,blocked)
        /** Stage another registration without changing the selected account or its activation. */
        fun stage(session:ChatGptPlanTrial.Session):Snapshot {
            require(session.clientId!=selected)
            return Snapshot(upsert(session),selected,model,enabled,blocked)
        }
        override fun toString()="[SIWC registry redacted]"
    }
    private val file=AtomicFile(File(context.applicationContext.noBackupFilesDir,"chatgpt-plan-v1.enc"))
    private fun exists()=file.baseFile.exists()||File(file.baseFile.path+".bak").exists()
    private fun key(create:Boolean):SecretKey{
        val ks=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        (ks.getKey(ALIAS,null) as? SecretKey)?.let{return it}
        check(create)
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").run{
            init(KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).setRandomizedEncryptionRequired(true).build())
            generateKey()
        }
    }
    fun load():Snapshot=synchronized(lock){
        if(!exists())return@synchronized Snapshot()
        val plain=McpRegistryCipher{key(false)}.decrypt(file.readFully())
        try{
            val root=JSONObject(String(plain,Charsets.UTF_8));require(root.getInt("version")==1)
            val rows=root.getJSONArray("accounts");require(rows.length()<=8)
            val accounts=(0 until rows.length()).map{ChatGptPlanTrial.Session.decode(rows.getJSONObject(it))}
            require(accounts.map{it.clientId}.distinct().size==accounts.size)
            val result=Snapshot(accounts,root.getString("selected"),root.getString("model"),root.getBoolean("enabled"),root.optString("blocked"))
            require(result.selected.isEmpty()||result.active!=null)
            require(!result.enabled||result.active?.let{it.permitted&&it.hasCredentials()&&it.models.any{m->m.slug==result.model}}==true)
            result
        }finally{plain.fill(0)}
    }
    fun save(snapshot:Snapshot)=synchronized(lock){
        require(snapshot.accounts.size<=8)
        val plain=JSONObject().put("version",1).put("selected",snapshot.selected).put("model",snapshot.model)
            .put("enabled",snapshot.enabled).put("blocked",snapshot.blocked).put("accounts",JSONArray().apply{snapshot.accounts.forEach{put(it.encode())}})
            .toString().toByteArray(Charsets.UTF_8)
        val bytes=try{McpRegistryCipher{key(!exists())}.encrypt(plain)}finally{plain.fill(0)}
        val out=file.startWrite()
        try{out.write(bytes);file.finishWrite(out)}catch(e:Exception){file.failWrite(out);throw e}
    }
    fun clear()=synchronized(lock){
        val ks=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        if(ks.containsAlias(ALIAS))ks.deleteEntry(ALIAS)
        file.delete();check(!exists())
    }
    companion object{private val lock=Any();private const val ALIAS="aksara.chatgpt.plan.v1"}
}
