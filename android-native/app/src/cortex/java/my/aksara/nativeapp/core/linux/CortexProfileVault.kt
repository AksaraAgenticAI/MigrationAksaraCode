package my.aksara.nativeapp.core.linux

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal data class CortexProfileInfo(val id:String,val name:String,val provider:String,val model:String)
internal class CortexSavedProfile(val info:CortexProfileInfo,private val key:String) {
    init { require(key.matches(Regex("[A-Za-z0-9._~+/=:-]{8,2048}"))) }
    fun credential():CortexAgentCredential = CortexAgentCredential(CortexProfileRoutes.variable(info.provider),key)
    fun probe(slot:CortexSlot):CortexModelProbe = CortexProviderCatalog.check(slot,info,key)
    fun encode()=JSONObject().put("id",info.id).put("name",info.name).put("provider",info.provider).put("model",info.model).put("secret",key)
    override fun toString()="[Encrypted provider profile]"
}
internal data class CortexProfileSnapshot(val active:String?,val profiles:List<CortexProfileInfo>)
internal object CortexProfileRoutes {
    fun providers(slot:CortexSlot)=if(slot==CortexSlot.OPENCODE)listOf("openrouter","anthropic") else listOf("openrouter","openai")
    fun variable(provider:String)=when(provider){"openrouter"->"OPENROUTER_API_KEY";"anthropic"->"ANTHROPIC_API_KEY";"openai"->"OPENAI_API_KEY";else->error("Unsupported provider")}
    fun validate(slot:CortexSlot,provider:String,model:String):Boolean =
        provider in providers(slot) && Regex("[A-Za-z0-9._:/@+-]{1,160}").matches(model) &&
        (slot!=CortexSlot.OPENCODE||model.startsWith(provider+"/"))
    fun endpoint(provider:String)=when(provider){"openrouter"->"https://openrouter.ai/api/v1";"openai"->"https://api.openai.com/v1";else->error("Unsupported endpoint")}
}
internal object CortexProfileVault {
    private const val alias="aksara.cortex.provider.vault.v1"
    private data class Stored(val active:String?,val profiles:List<CortexSavedProfile>)
    private fun prefs(context:Context)=context.applicationContext.getSharedPreferences("cortex_encrypted_profiles_v1",Context.MODE_PRIVATE)
    private fun key(create:Boolean):SecretKey {
        val store=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        (store.getKey(alias,null) as? SecretKey)?.let{return it}
        check(create){"Vault key unavailable"}
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").run{
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).setRandomizedEncryptionRequired(true).build())
            generateKey()
        }
    }
    private fun read(context:Context,slot:CortexSlot):Stored {
        val raw=prefs(context).getString(slot.name,null)?:return Stored(null,emptyList())
        val blob=Base64.decode(raw,Base64.NO_WRAP)
        require(blob.size in 29..100000)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,key(false),GCMParameterSpec(128,blob.copyOfRange(0,12)))
        cipher.updateAAD(slot.name.toByteArray(Charsets.UTF_8))
        val plain=cipher.doFinal(blob.copyOfRange(12,blob.size))
        val json=try{JSONObject(String(plain,Charsets.UTF_8))}finally{plain.fill(0)}
        val array=json.getJSONArray("profiles")
        require(array.length()<=12)
        val profiles=(0 until array.length()).map{index->
            val row=array.getJSONObject(index)
            val info=CortexProfileInfo(row.getString("id"),row.getString("name"),row.getString("provider"),row.getString("model"))
            require(CortexProfileRoutes.validate(slot,info.provider,info.model))
            CortexSavedProfile(info,row.getString("secret"))
        }
        val active=json.optString("active").ifBlank{null}
        require(active==null||profiles.any{it.info.id==active})
        return Stored(active,profiles)
    }
    private fun write(context:Context,slot:CortexSlot,stored:Stored){
        val all=prefs(context)
        val existing=CortexSlot.entries.any{all.contains(it.name)}
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,key(!existing))
        cipher.updateAAD(slot.name.toByteArray(Charsets.UTF_8))
        val json=JSONObject().put("active",stored.active.orEmpty()).put("profiles",JSONArray().apply{stored.profiles.forEach{put(it.encode())}})
        val plain=json.toString().toByteArray(Charsets.UTF_8)
        val encrypted=try{cipher.doFinal(plain)}finally{plain.fill(0)}
        check(cipher.iv.size==12)
        check(all.edit().putString(slot.name,Base64.encodeToString(cipher.iv+encrypted,Base64.NO_WRAP)).commit())
    }
    @Synchronized fun snapshot(context:Context,slot:CortexSlot):CortexProfileSnapshot {
        val stored=read(context,slot)
        return CortexProfileSnapshot(stored.active,stored.profiles.map{it.info})
    }
    fun probe(context:Context,slot:CortexSlot,expectedId:String):CortexModelProbe {
        val profile=selected(context,slot)?:error("No active profile")
        check(profile.info.id==expectedId)
        return profile.probe(slot)
    }
    @Synchronized fun selected(context:Context,slot:CortexSlot):CortexSavedProfile? {
        val stored=read(context,slot)
        return stored.profiles.firstOrNull{it.info.id==stored.active}
    }
    @Synchronized fun add(context:Context,slot:CortexSlot,name:String,provider:String,model:String,secret:String) {
        val stored=read(context,slot)
        require(stored.profiles.size<12)
        val clean=name.trim()
        require(clean.length in 1..48&&!clean.equals("Free Tier",true)&&stored.profiles.none{it.info.name.equals(clean,true)})
        require(CortexProfileRoutes.validate(slot,provider,model))
        val next=CortexSavedProfile(CortexProfileInfo(UUID.randomUUID().toString(),clean,provider,model),secret)
        write(context,slot,stored.copy(profiles=stored.profiles+next))
    }
    @Synchronized fun activate(context:Context,slot:CortexSlot,id:String?) {
        val stored=read(context,slot)
        require(id==null||stored.profiles.any{it.info.id==id})
        write(context,slot,stored.copy(active=id))
    }
    @Synchronized fun remove(context:Context,slot:CortexSlot,id:String) {
        val stored=read(context,slot)
        require(id!=stored.active)
        write(context,slot,stored.copy(profiles=stored.profiles.filterNot{it.info.id==id}))
    }
}
