package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.design.appText
import my.aksara.nativeapp.core.network.BackendRoutes
import my.aksara.nativeapp.core.network.ChatApi
import org.json.JSONObject

/** What the gateway says about ILMU AI: whether it is connected or rests. What it costs is only in the ILMU console. */
internal data class IlmuConnection(val state:String){
    /** ILMU accepts the gateway's key. */
    val connected get()=state=="ready"
    fun label(text:(String,String)->String=::appText):String=when(state){
        "ready"->text("Connected","Bersambung")
        "resting"->text("Resting, Free Fallback answers","Berehat, Free Fallback menjawab")
        "server_not_configured"->text("The gateway has no ILMU key yet","Gateway belum ada kunci ILMU")
        "provider_unavailable"->text("ILMU did not accept the check","ILMU tidak menerima semakan")
        else->text("The gateway could not be reached","Gateway tidak dapat dihubungi")
    }
    companion object{
        const val PROVIDER="ilmu"
        val UNREACHABLE=IlmuConnection("unreachable")
        /** Lists the provider's models through the gateway. No inference, so no charge. */
        suspend fun check(api:ChatApi)=parse(api.post(BackendRoutes.CHAT,
            JSONObject().put("providerStatus",true).put("probe",true).put("probeProvider",PROVIDER)))
        fun parse(response:JSONObject):IlmuConnection{
            val own=response.optJSONObject("ilmu")?:return IlmuConnection("server_not_configured")
            val rows=response.optJSONArray("providers")
            val row=(0 until (rows?.length()?:0)).mapNotNull{rows?.optJSONObject(it)}.firstOrNull{it.optString("id")==PROVIDER}
            val state=own.optString("state")
            return IlmuConnection(when{
                state!="ready"&&state!="resting"->state
                // A rejected key does not pass by itself.
                row?.optInt("http") in setOf(401,403)->"provider_unavailable"
                state=="resting"||row?.optString("reason") in setOf("cooldown","rate_limit")->"resting"
                row?.optString("status") in setOf("ready","online")->"ready"
                else->"provider_unavailable"
            })
        }
    }
}
