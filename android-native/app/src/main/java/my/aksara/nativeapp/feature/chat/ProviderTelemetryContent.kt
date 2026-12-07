package my.aksara.nativeapp.feature.chat

import androidx.compose.runtime.*
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.core.network.ProviderTelemetry

/** Shared compact detail for Adaptive and personal providers. */
@Composable internal fun ProviderTelemetryContent(id:String){
    val rows by ProviderTelemetry.state.collectAsState()
    val row=rows[id]
    val usage=row?.usage
    var now by remember{mutableStateOf(System.currentTimeMillis())}
    LaunchedEffect(row?.quotaAt){while(true){now=System.currentTimeMillis();kotlinx.coroutines.delay(1000)}}
    fun n(value:Long?)=value?.toString()?:"Unavailable"
    AksaraText("Token Usage",size=10f,weight=650)
    AksaraText("Input: "+n(usage?.input)+" · Output: "+n(usage?.output),size=9f,color=AksaraColors.muted)
    AksaraText("Total: "+n(usage?.total?:usage?.let{if(it.input!=null&&it.output!=null)it.input+it.output else null}),size=9f,color=AksaraColors.muted)
    if(row?.totalsObserved==true){
        val day=java.time.LocalDate.now().toString()
        AksaraText("Today: "+(if(row.day==day)row.dailyTokens else 0)+" · Month: "+(if(row.month==day.take(7))row.monthlyTokens else 0)+" observed tokens",size=9f,color=AksaraColors.muted)
    }
    usage?.costUsd?.let{AksaraText("Reported cost: USD "+it,size=9f,color=AksaraColors.muted)}
    if(id.startsWith("byok_")){
        row?.http?.let{AksaraText(if(it==402)"HTTP 402 · Billing rejected" else "HTTP "+it,size=9f,color=AksaraColors.muted)}
        AksaraText("Credit: "+(row?.balance?:"Unavailable"),size=9f,color=AksaraColors.muted)
    }else AksaraText("Credit: Unavailable",size=9f,color=AksaraColors.muted)
    val fresh=row?.quotaAt?.let{now-it in 0..60000}==true
    if(fresh&&row?.rateRemaining!=null){
        AksaraText("Token quota: "+row.rateRemaining+" / "+n(row.rateLimit)+" (observed)",size=9f,color=AksaraColors.muted)
        row.reset?.let{reset->
            val m=Regex("""(?:(\d+)h)?(?:(\d+)m)?(?:(\d+(?:\.\d+)?)s)?""").matchEntire(reset)
            val seconds=m?.takeIf{reset.isNotBlank()}?.let{(it.groupValues[1].toLongOrNull()?:0)*3600.0+(it.groupValues[2].toLongOrNull()?:0)*60.0+(it.groupValues[3].toDoubleOrNull()?:0.0)}
            if(seconds!=null&&seconds in 0.0..86400.0){
                val remaining=(seconds-((now-(row.quotaAt?:now))/1000.0)).coerceAtLeast(0.0)
                AksaraText(if(remaining>0)"Quota reset: "+kotlin.math.ceil(remaining).toLong()+"s" else "Quota reset elapsed · refresh after next reply",size=9f,color=AksaraColors.muted)
            }else AksaraText("Reset at observation: "+reset,size=9f,color=AksaraColors.muted)
        }
    }else AksaraText("Token quota: Unavailable",size=9f,color=AksaraColors.muted)
}
