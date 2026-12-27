package my.aksara.nativeapp.feature.chat

import java.util.Locale
import my.aksara.nativeapp.core.design.appText
import my.aksara.nativeapp.core.network.BackendRoutes
import my.aksara.nativeapp.core.network.ChatApi
import org.json.JSONObject

/** What the gateway says about ILMU AI for this owner token: whether it may be used and what this month has cost. */
internal data class IlmuConnection(val state:String,val spentMyr:Double?=null,val limitMyr:Double?=null){
    /** The gateway accepts the token and ILMU accepts the gateway's key. */
    val connected get()=state=="ready"
    fun label():String=when(state){
        "ready"->appText("Connected","Bersambung")+
            if(spentMyr!=null&&limitMyr!=null)String.format(Locale.ROOT," · RM%.2f / RM%.2f",spentMyr,limitMyr) else ""
        "owner_token_rejected"->appText("The gateway does not accept this token","Gateway tidak menerima token ini")
        "server_not_configured"->appText("The gateway has no ILMU key yet","Gateway belum ada kunci ILMU")
        "provider_unavailable"->appText("ILMU did not accept the check","ILMU tidak menerima semakan")
        "vault_unavailable"->appText("Encrypted vault unavailable","Vault terenkripsi tidak tersedia")
        else->appText("The gateway could not be reached","Gateway tidak dapat dihubungi")
    }
    companion object{
        const val PROVIDER="ilmu"
        val UNREACHABLE=IlmuConnection("unreachable")
        val VAULT=IlmuConnection("vault_unavailable")
        /** Lists the provider's models through the gateway. No inference, so no charge. */
        suspend fun check(api:ChatApi)=parse(api.post(BackendRoutes.CHAT,
            JSONObject().put("providerStatus",true).put("probe",true).put("probeProvider",PROVIDER)))
        fun parse(response:JSONObject):IlmuConnection{
            val own=response.optJSONObject("ilmu")?:return IlmuConnection("server_not_configured")
            val rows=response.optJSONArray("providers")
            val row=(0 until (rows?.length()?:0)).mapNotNull{rows?.optJSONObject(it)}.firstOrNull{it.optString("id")==PROVIDER}
            fun amount(name:String)=own.optDouble(name).takeIf{it.isFinite()&&it>=0}
            val state=own.optString("state")
            return IlmuConnection(if(state=="ready"&&row?.optString("status") !in setOf("ready","online"))"provider_unavailable" else state,
                amount("spentMyr"),amount("limitMyr"))
        }
    }
}
