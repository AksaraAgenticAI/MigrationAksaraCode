package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.design.appText
import my.aksara.nativeapp.core.network.BackendRoutes
import my.aksara.nativeapp.core.network.ChatApi
import my.aksara.nativeapp.core.network.ApiFailure
import my.aksara.nativeapp.core.network.ChatTransportBudget
import org.json.JSONObject

/** What is left of the limits of ILMU in whole percent, as the gateway counted it for this network. Amounts stay in the ILMU console. */
internal data class IlmuUsage(val today:Share,val month:Share,val plan:Int?,val paid:Boolean,val week:Share?=null){
    data class Share(val left:Int,val resetSeconds:Long){
        fun resets(text:(String,String)->String=::appText):String{
            fun up(unit:Long)=((resetSeconds+unit-1)/unit).coerceAtLeast(1)
            return when{
                resetSeconds<HOUR->text("Resets in ${up(60)} min","Set semula dalam ${up(60)} minit")
                resetSeconds<2*DAY->text("Resets in ${up(HOUR)} hr","Set semula dalam ${up(HOUR)} jam")
                else->text("Resets in ${up(DAY)} days","Set semula dalam ${up(DAY)} hari")
            }
        }
    }
    companion object{
        /** From here on the bar warns. */
        const val LOW=10
        private const val HOUR=3600L
        private const val DAY=86400L
        fun leftLabel(left:Int,text:(String,String)->String=::appText)=if(left<=0)text("Used up","Habis") else text("$left% left","Berbaki $left%")
        /** Null when the gateway does not report it, or reports something that is not a share. */
        fun parse(value:JSONObject?):IlmuUsage?{
            fun left(row:JSONObject?)=row?.optInt("left",-1)?.takeIf{it in 0..100}
            fun share(name:String):Share?{
                val row=value?.optJSONObject(name);val seconds=row?.optLong("resetSeconds",-1)?:-1
                return left(row)?.takeIf{seconds>=0}?.let{Share(it,seconds)}
            }
            return IlmuUsage(share("today")?:return null,share("month")?:return null,left(value?.optJSONObject("plan")),value?.optBoolean("paid",true)!=false,share("week"))
        }
    }
}

/** What the gateway says about ILMU: whether it is connected or rests, and what is left. */
internal data class IlmuConnection(val state:String,val usage:IlmuUsage?=null,val httpStatus:Int?=null){
    /** ILMU accepts the gateway's key. */
    val connected get()=state=="ready"
    fun label(text:(String,String)->String=::appText):String=when(state){
        "ready"->text("Connected","Bersambung")
        "resting"->text("Resting, Free Fallback answers","Berehat, Free Fallback menjawab")
        "server_not_configured"->text("The gateway has no ILMU key yet","Gateway belum ada kunci ILMU")
        "provider_unavailable"->text("ILMU did not accept the check","ILMU tidak menerima semakan")
        "preview_access_denied"->text("Preview access denied (HTTP 403). Check the allowed IP.","Akses preview ditolak (HTTP 403). Semak IP yang dibenarkan.")
        "gateway_http"->text("Gateway returned HTTP $httpStatus","Gateway memulangkan HTTP $httpStatus")
        else->text("The gateway could not be reached","Gateway tidak dapat dihubungi")
    }
    /** Only what the bars do not tell by themselves. */
    fun notice(text:(String,String)->String=::appText):String?=when{
        !connected||usage==null->label(text)
        !usage.paid->text("ILMU credit used up, Claw Free answers","Kredit ILMU habis, Claw Free menjawab")
        else->null
    }
    companion object{
        const val PROVIDER="ilmu"
        val UNREACHABLE=IlmuConnection("unreachable")
        /** Lists the provider's models through the gateway. No inference, so no charge. */
        suspend fun check(api:ChatApi):IlmuConnection=try{
            parse(api.post(BackendRoutes.CHAT,JSONObject().put("providerStatus",true).put("probe",true).put("probeProvider",PROVIDER)))
        }catch(e:ApiFailure){
            failed(e,ChatTransportBudget.previewGatewayEnabled&&api.origin==BackendRoutes.configuredOrigin)
        }
        internal fun failed(error:ApiFailure,preview:Boolean)=IlmuConnection(
            if(preview&&error.status==403&&error.message=="Gateway preview access denied.")"preview_access_denied" else "gateway_http",
            httpStatus=error.status)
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
            },IlmuUsage.parse(own.optJSONObject("usage")))
        }
    }
}
