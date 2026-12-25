package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.design.appText
import org.json.JSONObject
import my.aksara.nativeapp.core.network.ProviderUsage

/** Only actual backend evidence is displayed; configured/listed is never a successful inference. */
data class ProviderSlotHealth(
    val slot: Int, val status: String, val model: String,
    val http: Int?, val latencyMs: Long?, val checkedAt: Long?, val reason: String
)
data class ProviderCheckEvidence(val http:Int?,val latencyMs:Long?,val checkedAt:Long?,val reason:String,val usage:ProviderUsage?=null,val model:String="")
data class ProviderHealthDetail(
    val id: String, val name: String, val status: String, val model: String,
    val http: Int?, val latencyMs: Long?, val reason: String,
    val slots: List<ProviderSlotHealth>,
    val retryAfterSeconds: Long? = null, val lastInference: ProviderCheckEvidence? = null,
    val connectionProbe: ProviderCheckEvidence? = null, val credentialRevision:String="default",
    /** Models that can be asked now, of those the provider lists. A provider can work while some models rest. */
    val models:Pair<Int,Int>?=null
)
data class ObservedProviderRuntime(val id:String,val successes:Int,val failures:Int,val averageMs:Long?,val cooldownSeconds:Long?)
data class ProviderCapabilityDetail(val id:String,val supported:Boolean,val configured:Boolean,val execution:String,val verified:Boolean,val verifiedModel:String="",val verifiedAt:Long?=null)
data class ProviderCapabilityGroup(val id:String,val features:List<ProviderCapabilityDetail>,val catalogCount:Int?=null)
data class NetlifyEnvironmentEntry(val group:String,val key:String,val scope:String,val description:String,val value:String,val source:String)
data class NetlifyEnvironmentSnapshot(val checkedAt:Long?,val rows:List<NetlifyEnvironmentEntry>)
data class ProviderHealthSnapshot(
    val checkedAt: Long?, val providers: List<ProviderHealthDetail>,
    val catalogModels: List<String>, val catalogTotal: Int,
    val catalogStatus: String, val runtime:List<ObservedProviderRuntime> = emptyList(), val probeStatus:String = "",
    val potential:List<ProviderCapabilityGroup> = emptyList(), val sharedTools:Map<String,Boolean> = emptyMap(), val environment:NetlifyEnvironmentSnapshot? = null, val probeTarget:String = ""
) {
    val connectedCount get() = providers.count { it.status == "online" }
    val readyCount get() = providers.count { it.status == "ready" }
}

/** Only exact-model recent completed chat evidence, never capability claims from metadata. */
internal fun ProviderHealthSnapshot.withObservedChat(provider:String,model:String,at:Long,now:Long):ProviderHealthSnapshot {
    if(provider !in ProviderConnectionStatus.expected||model.isBlank()||at<=0||at>now||now-at>15*60_000L)return this
    val row=providers.firstOrNull{it.id==provider}?:return this
    if(row.model!=model||row.status !in setOf("ready","online"))return this
    return copy(potential=potential.map{group->
        if(group.id!=provider)group else group.copy(features=group.features.map{feature->
            if(feature.id!="chat"||!feature.supported||!feature.configured||
                (feature.verifiedAt?:0L)>=at)feature else
                feature.copy(verified=true,verifiedModel=model,verifiedAt=at)
        })
    })
}
/** A concurrent chat may promote only the exact ready model, never a changed model or outage. */
internal fun ProviderHealthSnapshot.withConcurrentChatEvidence(prior:ProviderHealthSnapshot?,provider:String?,now:Long):ProviderHealthSnapshot {
    val id=provider?:return this
    val evidence=prior?.providers?.firstOrNull{it.id==id}?.lastInference?:return this
    val at=evidence.checkedAt?:return this
    if(id !in ProviderConnectionStatus.expected||evidence.reason!="session_inference"||evidence.http!=200||
        evidence.model.isBlank()||at<=0||at>now||now-at>15*60_000L)return this
    val current=providers.firstOrNull{it.id==id}?:return this
    if(current.credentialRevision!=prior?.providers?.firstOrNull{it.id==id}?.credentialRevision||current.status!="ready"||current.model!=evidence.model||
        (current.lastInference?.checkedAt?:0L)>at)return this
    return copy(providers=providers.map{row->if(row.id==id)
        row.copy(status="online",http=200,latencyMs=evidence.latencyMs,reason=evidence.reason,lastInference=evidence)
        else row})
}
internal fun ProviderHealthSnapshot.withRetainedChatEvidence(prior:ProviderHealthSnapshot?,now:Long):ProviderHealthSnapshot {
    return prior?.providers.orEmpty().fold(this){next,row->
        val evidence=row.lastInference
        if(providers.firstOrNull{it.id==row.id}?.credentialRevision==row.credentialRevision&&evidence?.reason=="session_inference"&&evidence.http==200&&evidence.checkedAt!=null)
            next.withObservedChat(row.id,evidence.model,evidence.checkedAt,now).let{merged->
                val current=merged.providers.firstOrNull{it.id==row.id}
                if(current?.model==evidence.model&&current.status in setOf("ready","online")&&now>=evidence.checkedAt&&now-evidence.checkedAt<=15*60_000L&&
                    (current.lastInference?.checkedAt?:0L)<evidence.checkedAt)
                    merged.copy(providers=merged.providers.map{if(it.id==row.id)it.copy(lastInference=evidence)else it})
                else merged
            }
        else next
    }
}

internal object ProviderHealthParser {
    /** The providers the Native Gateway may report on. */
    private val names = my.aksara.nativeapp.core.network.AdaptiveProviders.all.filter { it.gatewayOrder != null }.associate { it.id to it.name }
    private fun JSONObject?.string(name:String,limit:Int=140):String =
        this?.optString(name).orEmpty().takeIf { it != "null" }?.take(limit).orEmpty()
    private fun JSONObject?.number(name:String,max:Long):Long? {
        if(this==null || !has(name) || isNull(name)) return null
        val value=optLong(name,-1)
        return value.takeIf { it in 0..max }
    }
    private fun evidence(row:JSONObject?):ProviderCheckEvidence? = row?.let {
        ProviderCheckEvidence(it.number("http",599)?.toInt()?.takeIf{code->code>=100},it.number("latencyMs",120000),it.number("checkedAt",4_102_444_800_000),it.string("reason",180),ProviderUsage.parse(it.optJSONObject("usage")),it.string("model"))
    }
    fun parse(response:JSONObject):ProviderHealthSnapshot {
        val array=response.optJSONArray("providers")
            ?: throw IllegalArgumentException("Provider health has no providers array")
        val rows=(0 until array.length()).mapNotNull rowLoop@{ index ->
            val entry=array.optJSONObject(index)?:return@rowLoop null
            val id=entry.string("id",35)
            val name=names[id]?:return@rowLoop null
            val pool=entry.optJSONArray("pool")
            val slots=(0 until (pool?.length()?:0).coerceAtMost(8)).mapNotNull slotLoop@{ j ->
                val slot=pool?.optJSONObject(j)?:return@slotLoop null
                val slotNumber=slot.optInt("slot",0)
                if (slotNumber<=0) return@slotLoop null
                ProviderSlotHealth(slotNumber,slot.string("status",32),
                    slot.string("model"),slot.number("http",599)?.toInt(),
                    slot.number("latencyMs",120_000),slot.number("checkedAt",4_102_444_800_000),
                    slot.string("reason",180))
            }
            ProviderHealthDetail(id,name,ProviderConnectionStatus.state(entry.string("status",32),entry.optInt("http"),entry.string("reason",180)),
                entry.string("model"),entry.number("http",599)?.toInt()?.takeIf{it>=100},
                entry.number("latencyMs",120_000),entry.string("reason",180),slots,
                entry.number("retryAfterSeconds",86400),evidence(entry.optJSONObject("lastInference")),evidence(entry.optJSONObject("connectionProbe")),entry.string("credentialRevision",36).ifBlank{"default"})
        }.distinctBy { it.id }
        val catalogue=response.optJSONObject("freeModels")
        val raw=catalogue?.optJSONArray("models")
        val models=(0 until (raw?.length()?:0).coerceAtMost(150)).mapNotNull modelLoop@{ i ->
            val model=raw?.optJSONObject(i)?:return@modelLoop null
            model.string("name").ifBlank { model.string("id") }.takeIf { it.isNotBlank() }
        }
        val runtime=response.optJSONArray("runtime")
        val checked=response.number("checkedAt",4_102_444_800_000)
        val observed=(0 until minOf(runtime?.length()?:0,16)).mapNotNull { i ->
            val row=runtime?.optJSONObject(i)?:return@mapNotNull null
            val id=row.string("id",35)
            if(id !in names||row.optLong("at",0)<=0)return@mapNotNull null
            val until=row.number("until",4_102_444_800_000)
            ObservedProviderRuntime(id,row.optInt("ok").coerceAtLeast(0),row.optInt("fail").coerceAtLeast(0),row.number("ms",180000)?.takeIf{it>0},if(checked!=null&&until!=null)((until-checked).coerceAtLeast(0)+999)/1000 else null)
        }.distinctBy{it.id}
        val capabilityRoot=response.optJSONObject("providerPotential")
        val potentialRows=capabilityRoot?.optJSONArray("providers")
        val catalogRows=response.optJSONArray("providerCatalog")
        val potential=(0 until (potentialRows?.length()?:0).coerceAtMost(16)).mapNotNull group@{ i ->
            val row=potentialRows?.optJSONObject(i)?:return@group null
            val id=row.string("id",35)
            // Horde is a media-only capability group, never a chat provider health row.
            if(id !in names&&id!="ai_horde")return@group null
            val features=row.optJSONObject("features")?:return@group null
            val items=features.keys().asSequence().take(24).mapNotNull { key ->
                val item=features.optJSONObject(key)?:return@mapNotNull null
                ProviderCapabilityDetail(key.take(50),item.optBoolean("supported"),item.optBoolean("configured"),item.string("execution",80),item.optBoolean("verified"),item.string("verifiedModel",140).takeIf{it.matches(Regex("[a-zA-Z0-9._:/-]{1,140}"))}.orEmpty(),item.number("verifiedAt",4_102_444_800_000))
            }.toList()
            val catalogCount=(0 until (catalogRows?.length()?:0).coerceAtMost(16)).mapNotNull { j ->
                catalogRows?.optJSONObject(j)?.takeIf{it.string("id",35)==id&&it.string("status",35) in setOf("metadata_ready","metadata_stale")}?.optJSONArray("models")?.length()
            }.firstOrNull()
            ProviderCapabilityGroup(id,items,if(id=="openrouter"&&catalogue?.optString("status") in setOf("ready","stale"))catalogue?.optInt("total") else catalogCount)
        }.distinctBy{it.id}
        val shared=capabilityRoot?.optJSONObject("shared")
        val sharedTools=listOf("nativeRead","nativeCrawl","calculator","workersRest").mapNotNull { key ->
            if(shared?.has(key)==true)key to shared.optBoolean(key) else null
        }.toMap()
        val envRoot=response.optJSONObject("environmentCatalogue")
        val environment=envRoot?.takeIf{it.optInt("revision")==1&&it.optString("scope")=="allowlisted_non_secret_function_environment"}?.let{root->
            val rawRows=root.optJSONArray("rows")
            val safeValues=setOf("true","false","mixed","auto","default","preview","invalid","gemini-3.6-flash","gemini-3.8-flash","gemini-3.5-flash-lite","gemini-3.1-flash-lite","gemini-2.5-flash","gemini-2.5-flash-lite")
            val envRows=(0 until (rawRows?.length()?:0).coerceAtMost(100)).mapNotNull row@{ i ->
                val item=rawRows?.optJSONObject(i)?:return@row null
                val key=item.string("key",80)
                val value=item.string("value",80)
                val source=item.string("source",16)
                val providerPresence=key in setOf("SEA-LION","CrowLLM","AI Horde","NaraRouter")&&source=="presence"&&value in setOf("configured","not configured")
                if(!providerPresence&&(!key.matches(Regex("[A-Z][A-Z0-9_]{2,79}"))||(key!="ENABLE_URL_CONTEXT"&&Regex("KEY|TOKEN|SECRET|PASSWORD|CREDENTIAL|SALT|URL|OWNER_ID|ACCOUNT_ID").containsMatchIn(key))||(value !in safeValues&&!(key in setOf("AKSARA_TAVILY_MONTHLY_CREDITS","AKSARA_CHAT_DAILY_REQUESTS","AKSARA_TELEGRAM_PUBLIC_DAILY","AKSARA_TELEGRAM_PUBLIC_USER_DAILY")&&value.matches(Regex("[0-9]{1,6}"))&&value.toIntOrNull()?.let{it in 0..100000}==true))||source !in setOf("explicit","default","invalid")))return@row null
                NetlifyEnvironmentEntry(item.string("group",60),key,item.string("scope",40),item.string("description",160),value,source)
            }.distinctBy{it.key}
            NetlifyEnvironmentSnapshot(root.number("checkedAt",4_102_444_800_000),envRows)
        }
        return ProviderHealthSnapshot(
            response.number("checkedAt",4_102_444_800_000),rows,models,
            (catalogue?.optInt("total",models.size)?:models.size).coerceAtLeast(models.size),
            catalogue.string("status",35),observed,response.string("probeStatus",64),potential,sharedTools,environment,response.string("probeTarget",35).takeIf{it in names}.orEmpty())
    }
}

/** Report existing gateway observations, never synthesize a successful probe from Online alone. */
internal fun targetedProviderReport(snapshot:ProviderHealthSnapshot?,id:String,refresh:Boolean):String=buildString{
    val name=ProviderIdentity.of(id)?.name?:id
    append("**"+name+appText(" · Adaptive AI diagnostics**\n\n"," · Diagnostik Adaptive AI**\n\n"))
    val row=snapshot?.providers?.firstOrNull{it.id==id}
    if(row==null){append(appText("No status yet. No successful test is confirmed.","Status belum tersedia. Tiada ujian berjaya disahkan."));return@buildString}
    append("Status: "+row.status+"\n")
    if(row.model.isNotBlank())append("Model: "+row.model+"\n")
    if(refresh)append(if(snapshot?.probeTarget==id)appText("The selected provider was checked; a metadata check does not prove that it answers.\n","Probe provider terpilih; semakan metadata bukan bukti inference.\n") else appText("The gateway did not confirm a check of the selected provider.\n","Gateway tidak mengesahkan probe provider terpilih.\n"))
    val probe=row.connectionProbe
    if(refresh&&(snapshot?.probeTarget!=id||snapshot.probeStatus!="completed"))append(appText("The live test is not confirmed: ","Ujian langsung belum disahkan: ")+snapshot?.probeStatus.orEmpty().ifBlank{"unavailable"}+"\n")
    if(probe!=null){
        append(appText("Check: ","Bukti probe: ")+(probe.http?.let{"HTTP $it"}?:appText("HTTP not reported","HTTP tidak dilaporkan"))+" · "+probe.reason)
        probe.latencyMs?.let{append(" · $it ms")}
        probe.checkedAt?.let{append(" · "+java.time.Instant.ofEpochMilli(it))}
        append("\n")
        probe.usage?.let{u->append(appText("Check tokens: input ","Token probe: input ")+(u.input?.toString()?:"Unavailable")+" · output "+(u.output?.toString()?:"Unavailable")+" · total "+(u.total?.toString()?:"Unavailable")+"\n")}
    }else append(appText("No check has been recorded.\n","Tiada bukti probe dalam snapshot.\n"))
    snapshot.potential.firstOrNull{it.id==id}?.features?.forEach{f->
        append("- "+f.id+": "+(if(f.verified)"Verified" else if(f.configured)"Configured" else if(f.supported)"Not enabled" else "Unsupported")+"\n")
    }
}
