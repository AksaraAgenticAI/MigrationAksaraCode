package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.design.appText
import my.aksara.nativeapp.core.network.BackendRoutes
import my.aksara.nativeapp.core.network.ChatApi
import my.aksara.nativeapp.core.network.ChatEvent
import my.aksara.nativeapp.core.network.NativeActionDirective
import my.aksara.nativeapp.core.network.Ndjson
import org.json.JSONObject

/**
 * Deterministic public live fact (weather or JAKIM prayer times) for a named place, answered by the gateway's
 * `liveFact` endpoint without inference. Shared by chat typed actions and live voice so both enforce the same
 * Web Search preference at the execution boundary.
 */
internal object LiveFactAction {
    private val zoneCode=Regex("[A-Z]{3}0[1-9]")
    /** [zone] is a JAKIM zone detected on the device; coordinates are never sent from here. */
    fun request(d:NativeActionDirective,zone:String?):JSONObject? {
        if(d.action !in setOf("live.weather","live.prayer"))return null
        val fact=JSONObject().put("kind",if(d.action=="live.weather")"weather" else "prayer").put("when",d.args.optString("when"))
            .put("prayer",d.args.optString("prayer")).put("place",d.prompt)
        if(d.prompt.isBlank()){
            if(d.action!="live.prayer"||zone==null||!zoneCode.matches(zone))return null
            fact.put("zone",zone)
        }
        return JSONObject().put("question",d.action).put("liveFact",fact).put("webSearchEnabled",true)
    }
    suspend fun fetch(api:ChatApi,d:NativeActionDirective,webSearchEnabled:Boolean,zone:String?=null):ChatEvent.Done {
        fun local(text:String)=ChatEvent.Done(text,"aksara_local",emptyList(),model="native-action-v1",researchStatus="native_unavailable")
        if(!webSearchEnabled)return local("Web Search is off in Settings. No live fact was fetched.")
        val request=request(d,zone)?:return local("Name a place for this live fact.")
        val data=api.post(BackendRoutes.CHAT,request)
        // Same validated wire parser as streamed answers (HTTPS-only sources, bounded fields).
        return (runCatching{Ndjson.parse(data.put("type","done").toString())}.getOrNull() as? ChatEvent.Done)
            ?.copy(provider="aksara_local",toolsUsed=listOf(d.action))?:local(appText("The live fact is unavailable. No answer was guessed.","Fakta langsung tidak tersedia. Tiada jawapan diteka."))
    }
}
