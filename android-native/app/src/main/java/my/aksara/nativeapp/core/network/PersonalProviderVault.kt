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

/** Personal credentials never enter chat payloads, agent environments or backup. */
internal class PersonalProviderVault(context:Context) {
    data class Profile(val provider:String,val model:String)
    internal class Credential(val profile:Profile,private val secret:String){
        suspend fun <T> useKey(block:suspend (String)->T):T=block(secret)
        internal fun encoded()=JSONObject().put("provider",profile.provider).put("model",profile.model).put("secret",secret)
        override fun toString()="[Personal credential redacted]"
    }
    private val file=AtomicFile(File(context.applicationContext.noBackupFilesDir,"personal-providers-v1.enc"))
    private fun exists()=file.baseFile.exists()||File(file.baseFile.path+".bak").exists()
    private fun key(create:Boolean):SecretKey{
        val store=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        (store.getKey(ALIAS,null) as? SecretKey)?.let{return it}
        check(create){"Personal provider vault unavailable"}
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").run{
            init(KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).setRandomizedEncryptionRequired(true).build())
            generateKey()
        }
    }
    private fun load():List<Credential>{
        if(!exists())return emptyList()
        val plain=McpRegistryCipher{key(false)}.decrypt(file.readFully())
        try{
            val rows=JSONArray(String(plain,Charsets.UTF_8))
            require(rows.length()<=PersonalProviderCatalog.providers.size)
            return (0 until rows.length()).map{i->
                val item=rows.getJSONObject(i)
                val provider=item.getString("provider")
                PersonalProviderCatalog.provider(provider)
                val model=item.getString("model")
                val secret=item.getString("secret")
                require(PersonalProviderCatalog.validModel(model)&&PersonalProviderCatalog.validKey(secret))
                Credential(Profile(provider,model),secret)
            }.also{rows->require(rows.map{it.profile.provider}.distinct().size==rows.size)}
        }finally{plain.fill(0)}
    }
    private fun persist(rows:List<Credential>){
        val plain=JSONArray().apply{rows.forEach{put(it.encoded())}}.toString().toByteArray(Charsets.UTF_8)
        val encrypted=try{McpRegistryCipher{key(!exists())}.encrypt(plain)}finally{plain.fill(0)}
        val out=file.startWrite()
        try{out.write(encrypted);file.finishWrite(out)}catch(e:Exception){file.failWrite(out);throw e}
    }
    fun profiles():List<Profile> = synchronized(lock){load().map{it.profile}}
    fun credential(provider:String):Credential? = synchronized(lock){load().firstOrNull{it.profile.provider==provider}}
    fun save(provider:String,model:String,secret:String)=synchronized(lock){
        PersonalProviderCatalog.provider(provider)
        require(PersonalProviderCatalog.validModel(model)&&PersonalProviderCatalog.validKey(secret))
        persist(load().filterNot{it.profile.provider==provider}+Credential(Profile(provider,model),secret))
    }
    fun remove(provider:String)=synchronized(lock){
        PersonalProviderCatalog.provider(provider)
        val rows=load();persist(rows.filterNot{it.profile.provider==provider})
    }
    fun clear()=synchronized(lock){
        // Erasure works even if a previous key is missing or invalidated.
        val store=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        if(store.containsAlias(ALIAS))store.deleteEntry(ALIAS)
        file.delete()
        check(!exists())
    }
    companion object {
        private val lock=Any()
        private const val ALIAS="aksara.personal-provider.v1"
    }
}
