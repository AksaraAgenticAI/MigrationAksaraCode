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

/** One device-local vault for personal Main Chat profiles and explicit access consent. */
internal class PersonalProviderVault(context:Context) {
    data class Profile(val provider:String,val model:String,val contextTokens:Int?=null,val outputTokens:Int?=null,val reasoning:Set<String> = emptySet(),val toolCalling:Boolean=false,val outputModalities:Set<String> = emptySet(),
        val discoveredMediaAdapter:String?=null,val discoveredMediaReference:Boolean=false,val mediaMethods:Set<String> = emptySet()){
        val mediaAdapter:String? get()=PersonalProviderCatalog.mediaAdapter(provider,model)
            ?:discoveredMediaAdapter?.takeIf{provider=="openrouter"&&
                (it=="openrouter_image"&&"image" in outputModalities||it=="openrouter_video"&&"video" in outputModalities||
                    it=="openrouter_speech"&&"audio" in outputModalities||
                    it=="openrouter_transcription"&&"text" in outputModalities)}
        val mediaReference:Boolean get()=mediaAdapter in setOf("openai_image","gemini_image","gemini_video")||
            mediaAdapter in setOf("openrouter_image","openrouter_video")&&discoveredMediaReference
    }
    data class Access(val mode:String="Adaptive",val provider:String="",val outputBudget:Int=8192,val maxCalls:Int=1,val publicResearch:Boolean=false,val billingFallback:Boolean=false,val transientFallback:Boolean=false){
        init{
            require(mode in setOf("Adaptive","BYOK","Hybrid"))
            require(outputBudget in 1..131072&&maxCalls in 1..20)
            require((mode=="Adaptive")==provider.isBlank())
            require(!transientFallback||(mode=="Hybrid"&&billingFallback))
        }
    }
    internal class Credential(val profile:Profile,private val secret:String,val accountId:String="",val revision:String=""){
        init{require(PersonalProviderCatalog.validKey(secret))}
        suspend fun <T> useKey(block:suspend (String)->T):T=block(secret)
        internal fun encoded()=JSONObject().put("provider",profile.provider).put("model",profile.model)
            .put("contextTokens",profile.contextTokens?:JSONObject.NULL).put("outputTokens",profile.outputTokens?:JSONObject.NULL)
            .put("reasoning",JSONArray(profile.reasoning.sorted())).put("toolCalling",profile.toolCalling).put("outputModalities",JSONArray(profile.outputModalities.sorted())).put("mediaAdapter",profile.discoveredMediaAdapter?:JSONObject.NULL)
            .put("mediaReference",profile.discoveredMediaReference).put("mediaMethods",JSONArray(profile.mediaMethods.sorted())).put("secret",secret).put("accountId",accountId).put("revision",revision)
        override fun toString()="[Personal credential redacted]"
    }
    private data class Stored(val profiles:List<Credential> = emptyList(),val access:Access=Access(),val adaptive:List<Credential> = emptyList())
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
    private fun load():Stored{
        if(!exists())return Stored()
        val plain=McpRegistryCipher{key(false)}.decrypt(file.readFully())
        try{
            val source=String(plain,Charsets.UTF_8)
            val legacy=source.trimStart().startsWith("[")
            val container=if(legacy)JSONObject().put("profiles",JSONArray(source)) else JSONObject(source)
            val rows=container.getJSONArray("profiles")
            require(rows.length()<=PersonalProviderCatalog.providers.size)
            var revisionMigrated=false
            val profiles=(0 until rows.length()).map{i->
                val item=rows.getJSONObject(i)
                val provider=item.getString("provider")
                PersonalProviderCatalog.provider(provider)
                val model=item.getString("model")
                require(PersonalProviderCatalog.validModel(model))
                val revision=item.optString("revision").ifBlank{
                    revisionMigrated=true
                    java.util.UUID.randomUUID().toString()
                }
                require(revision.matches(Regex("[a-f0-9-]{36}")))
                Credential(Profile(provider,model,item.optInt("contextTokens").takeIf{it>0},item.optInt("outputTokens").takeIf{it>0},item.optJSONArray("reasoning")?.let{a->(0 until minOf(a.length(),16)).map{a.optString(it)}.toSet()}.orEmpty(),item.optBoolean("toolCalling",false),
                    item.optJSONArray("outputModalities")?.let{a->(0 until minOf(a.length(),32)).map{a.optString(it)}.filter{it in setOf("text","image","video","audio","embedding")}.toSet()}.orEmpty(),
                    item.optString("mediaAdapter").takeIf{it in setOf("openrouter_image","openrouter_video","openrouter_speech","openrouter_transcription","openrouter_music")},item.optBoolean("mediaReference",false),
                    item.optJSONArray("mediaMethods")?.let{rows->(0 until minOf(rows.length(),256)).map{rows.optString(it)}.toSet()}.orEmpty()),item.getString("secret"),revision=revision)
            }.also{rows->require(rows.map{it.profile.provider}.distinct().size==rows.size)}
            val a=container.optJSONObject("access")
            val access=if(a==null)Access()else Access(a.getString("mode"),a.getString("provider"),a.getInt("outputBudget"),a.getInt("maxCalls"),a.optBoolean("publicResearch",false),a.optBoolean("billingFallback",false),a.optBoolean("transientFallback",false))
            require(access.mode=="Adaptive"||profiles.any{it.profile.provider==access.provider})
            val adaptiveRows=container.optJSONArray("adaptive")?:JSONArray()
            require(adaptiveRows.length()<=AdaptiveCredentialProviders.ids.size)
            val adaptive=(0 until adaptiveRows.length()).map { i ->
                val row=adaptiveRows.getJSONObject(i)
                val id=row.getString("provider")
                val account=row.optString("accountId","")
                require(AdaptiveCredentialProviders.valid(id,row.getString("secret"),account))
                Credential(Profile(id,"adaptive"),row.getString("secret"),account,row.getString("revision").also{require(it.matches(Regex("[a-f0-9-]{36}")))})
            }
            require(adaptive.map{it.profile.provider}.distinct().size==adaptive.size)
            return Stored(profiles,access,adaptive).also{if(revisionMigrated)persist(it)}
        }finally{plain.fill(0)}
    }
    private fun persist(stored:Stored){
        val a=stored.access
        val plain=JSONObject().put("adaptive",JSONArray().apply{stored.adaptive.forEach{put(it.encoded())}}).put("profiles",JSONArray().apply{stored.profiles.forEach{put(it.encoded())}})
            .put("access",JSONObject().put("mode",a.mode).put("provider",a.provider).put("outputBudget",a.outputBudget).put("maxCalls",a.maxCalls).put("publicResearch",a.publicResearch).put("billingFallback",a.billingFallback).put("transientFallback",a.transientFallback))
            .toString().toByteArray(Charsets.UTF_8)
        val encrypted=try{McpRegistryCipher{key(!exists())}.encrypt(plain)}finally{plain.fill(0)}
        val out=file.startWrite()
        try{out.write(encrypted);file.finishWrite(out)}catch(e:Exception){file.failWrite(out);throw e}
    }
    fun profiles():List<Profile> = synchronized(lock){load().profiles.map{it.profile}}
    fun access():Access = synchronized(lock){load().access}
    fun credential(provider:String):Credential? = synchronized(lock){load().profiles.firstOrNull{it.profile.provider==provider}}
    fun save(provider:String,model:PersonalProviderCatalog.Model,secret:String)=synchronized(lock){
        PersonalProviderCatalog.provider(provider)
        require(PersonalProviderCatalog.validModel(model.id)&&PersonalProviderCatalog.validKey(secret))
        val stored=load()
        // Changing the key or selected model revokes previously granted use.
        ProviderTelemetry.clear("byok_"+provider)
        persist(Stored(stored.profiles.filterNot{it.profile.provider==provider}+Credential(Profile(provider,model.id,model.contextTokens,model.outputTokens,model.reasoning,model.toolCalling,model.outputModalities,model.mediaAdapter,model.mediaReference,model.methods),secret,revision=java.util.UUID.randomUUID().toString()),
            if(stored.access.provider==provider)Access()else stored.access,stored.adaptive))
    }
    fun adaptiveRevisions():Map<String,String> = synchronized(lock){load().adaptive.associate{it.profile.provider to it.revision}}
    fun adaptiveCredentials():List<Credential> = synchronized(lock){load().adaptive}
    fun saveAdaptive(provider:String,secret:String,accountId:String="")=synchronized(lock){
        require(AdaptiveCredentialProviders.valid(provider,secret,accountId))
        val stored=load()
        persist(stored.copy(adaptive=stored.adaptive.filterNot{it.profile.provider==provider}+
            Credential(Profile(provider,"adaptive"),secret,accountId,java.util.UUID.randomUUID().toString())))
        ProviderTelemetry.clear(provider)
    }
    fun removeAdaptive(provider:String)=synchronized(lock){
        require(provider in AdaptiveCredentialProviders.ids)
        val stored=load()
        persist(stored.copy(adaptive=stored.adaptive.filterNot{it.profile.provider==provider}))
        ProviderTelemetry.clear(provider)
    }
    fun activate(access:Access)=synchronized(lock){
        val stored=load()
        require(access.mode=="Adaptive"||stored.profiles.any{it.profile.provider==access.provider})
        persist(stored.copy(access=access))
    }
    fun route(question:String,referenceImage:Boolean=false,referenceAudio:Boolean=false):Pair<Access,Credential>?=synchronized(lock){
        val stored=load();val a=stored.access
        if(a.mode=="Adaptive")return@synchronized null
        val plan=NativeRequestPolicy.prepare(JSONObject().put("question",question)).getJSONObject("nativePlan")
        // Hybrid spends only for explicitly opted-in deep or high-effort turns.
        // No paid-on-error fallback. Explicitly permitted billing fallback uses only the Adaptive route.
        val credential=requireNotNull(stored.profiles.firstOrNull{it.profile.provider==a.provider})
        // Only explicit command grammar pins a turn to the personal route; natural media requests are typed
        // proposals executed through mediaRoute() after inference, whichever route reasoned.
        val explicitMedia=PersonalMediaRequest.explicitCommand(question)
        if(a.mode=="Hybrid"&&!explicitMedia&&plan.optString("effort")!="high"&&plan.optString("depth")!="deep")return@synchronized null
        a to credential
    }
    /** Discover alternate media models for the active account only.
     * Keep the selected text profile and access grant unchanged on disk.
     * No generation is performed here; the existing approval and journal own it. */
    suspend fun routeWithMediaDiscovery(question:String,referenceImage:Boolean=false,referenceAudio:Boolean=false):Pair<Access,Credential>?{
        val ordinary=route(question,referenceImage,referenceAudio)
        val explicit=PersonalMediaRequest.explicitRequest(question)?:return ordinary
        if(explicit.recoveryId!=null)return ordinary
        return discover(ordinary,{PersonalMediaRequest.supportsRequest(it,explicit)}){provider,models,preferred->
            PersonalMediaRequest.selectDiscoveredProfile(provider,models,explicit,preferred)}
    }
    /** Media route for a typed proposal: the active personal provider's own catalogue only. Discovery is an
     * account-local read, never authorization; the paid-media approval still precedes any generation. */
    suspend fun mediaRoute(proposal:PersonalMediaProposal):Pair<Access,Credential>? =
        discover(null,{PersonalMediaRequest.commandFor(it,proposal)!=null}){provider,models,preferred->
            PersonalMediaRequest.selectDiscoveredProfile(provider,models,proposal,preferred)}
    /** True when an owner-authorized personal provider is active (offer media proposals). */
    fun personalMediaAvailable():Boolean=synchronized(lock){
        val stored=load()
        stored.access.mode!="Adaptive"&&stored.profiles.any{it.profile.provider==stored.access.provider}
    }
    private suspend fun discover(ordinary:Pair<Access,Credential>?,compatible:(Profile)->Boolean,
        select:(String,List<PersonalProviderCatalog.Model>,String)->Profile?):Pair<Access,Credential>?{
        val active=synchronized(lock){
            val stored=load()
            if(stored.access.mode=="Adaptive")null else
            stored.profiles.firstOrNull{it.profile.provider==stored.access.provider}
                ?.let{stored.access to it}
        }?:return ordinary
        val (access,credential)=active
        if(compatible(credential.profile))return ordinary?:active
        if(PersonalProviderCatalog.providers.none{it.id==credential.profile.provider})return ordinary
        return credential.useKey{key->
            val models=try{PersonalProviderDiscovery.models(credential.profile.provider,key,preserveMediaVariants=true)}
            catch(e:kotlinx.coroutines.CancellationException){throw e}catch(_:Exception){emptyList()}
            val selected=select(credential.profile.provider,models,credential.profile.model)
            // Discovery can outlive a settings change. Recheck account and
            // access identity before granting this ephemeral route.
            val current=synchronized(lock){
                val stored=load()
                stored.profiles.firstOrNull{it.profile.provider==stored.access.provider}
                    ?.takeIf{stored.access==access&&it.profile==credential.profile&&it.revision==credential.revision&&it.accountId==credential.accountId}
            }?:return@useKey null
            val same=current.useKey{now->java.security.MessageDigest.isEqual(now.toByteArray(Charsets.UTF_8),key.toByteArray(Charsets.UTF_8))}
            if(!same)return@useKey null
            if(selected==null)return@useKey ordinary
            access to Credential(selected,key,credential.accountId,credential.revision)
        }
    }
    fun remove(provider:String)=synchronized(lock){
        PersonalProviderCatalog.provider(provider)
        val stored=load()
        ProviderTelemetry.clear("byok_"+provider)
        persist(Stored(stored.profiles.filterNot{it.profile.provider==provider},if(stored.access.provider==provider)Access()else stored.access,stored.adaptive))
    }
    fun clear()=synchronized(lock){
        ProviderTelemetry.clearAll()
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
