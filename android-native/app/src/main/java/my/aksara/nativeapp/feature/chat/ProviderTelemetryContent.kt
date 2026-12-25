package my.aksara.nativeapp.feature.chat

import androidx.compose.runtime.*
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.core.network.ProviderTelemetry

/** Shared compact detail for Adaptive and personal providers. */
@Composable internal fun ProviderTelemetryContent(id:String,probe:ProviderCheckEvidence?=null){
    val rows by ProviderTelemetry.state.collectAsState()
    val row=rows[id]
    val usage=row?.usage
    val probeUsage=probe?.usage?.takeIf{probe.http==200&&probe.reason in setOf("synthetic_inference_verified","anonymous_free_inference_verified")}
    var now by remember{mutableStateOf(System.currentTimeMillis())}
    // Only a quota observed in the last minute has a countdown to show.
    LaunchedEffect(row?.quotaAt){
        val observed=row?.quotaAt?:return@LaunchedEffect
        do{now=System.currentTimeMillis();kotlinx.coroutines.delay(1000)}while(now-observed in 0..60000)
    }
    val unavailable=uiLabel("Unavailable","Tidak tersedia")
    fun n(value:Long?)=value?.toString()?:unavailable
    AksaraText(uiLabel("Token Usage","Penggunaan token"),size=10f,weight=650)
    if(usage!=null)AksaraText(uiLabel("Last reported reply","Respons terakhir dengan metadata"),size=10f,color=AksaraColors.muted)
    AksaraText(uiLabel("Input: ","Input: ")+n(usage?.input)+uiLabel(" · Output: "," · Output: ")+n(usage?.output),size=10f,color=AksaraColors.muted)
    AksaraText(uiLabel("Total: ","Jumlah: ")+n(usage?.total),size=10f,color=AksaraColors.muted)
    usage?.calls?.let{calls->AksaraText(uiLabel("Inference calls: "+(usage.reportedCalls?.toString()?:"?")+" / $calls with usage","Panggilan inferens: "+(usage.reportedCalls?.toString()?:"?")+" / $calls dengan metadata"),size=10f,color=AksaraColors.muted)}
    usage?.reasoning?.let{AksaraText(uiLabel("Reported reasoning: $it","Reasoning dilaporkan: $it"),size=10f,color=AksaraColors.muted)}
    usage?.cachedInput?.let{AksaraText(uiLabel("Reported cached input: $it","Input cache dilaporkan: $it"),size=10f,color=AksaraColors.muted)}
    val other=usage?.let{u->if(u.input!=null&&u.output!=null&&u.total!=null) (u.total-u.input-u.output).takeIf{it>0} else null}
    other?.let{AksaraText(uiLabel("Total minus input/output: $it","Jumlah tolak input/output: $it"),size=10f,color=AksaraColors.muted)}
    probeUsage?.let{p->
        AksaraText(uiLabel("Health probe","Ujian sambungan")+(probe?.model?.takeIf{it.isNotBlank()}?.let{" · "+it}.orEmpty()),size=10f,weight=550)
        AksaraText(uiLabel("Input: ","Input: ")+n(p.input)+uiLabel(" · Output: "," · Output: ")+n(p.output)+uiLabel(" · Total: "," · Jumlah: ")+n(p.total),size=10f,color=AksaraColors.muted)
    }
    if(row?.totalsObserved==true){
        val day=java.time.LocalDate.now().toString()
        AksaraText(uiLabel("Today: ","Hari ini: ")+(if(row.day==day)row.dailyTokens else 0)+uiLabel(" · Month: "," · Bulan: ")+(if(row.month==day.take(7))row.monthlyTokens else 0)+uiLabel(" observed tokens"," token diperhatikan"),size=10f,color=AksaraColors.muted)
    }
    usage?.costUsd?.let{AksaraText(uiLabel("Reported cost: USD ","Kos dilaporkan: USD ")+it,size=10f,color=AksaraColors.muted)}
    if(id.startsWith("byok_")){
        row?.http?.let{AksaraText(if(it==402)uiLabel("HTTP 402 · Billing rejected","HTTP 402 · Bil ditolak") else "HTTP "+it,size=10f,color=AksaraColors.muted)}
        AksaraText(uiLabel("Credit: ","Kredit: ")+(row?.balance?:unavailable),size=10f,color=AksaraColors.muted)
    }else AksaraText(uiLabel("Credit: Not exposed by shared gateway","Kredit: Tidak didedahkan gateway kongsi"),size=10f,color=AksaraColors.muted)
    val fresh=row?.quotaAt?.let{now-it in 0..60000}==true
    if(fresh&&row?.rateRemaining!=null){
        AksaraText(uiLabel("Token quota: ","Kuota token: ")+row.rateRemaining+" / "+n(row.rateLimit)+uiLabel(" (observed)"," (diperhatikan)"),size=10f,color=AksaraColors.muted)
        row.reset?.let{reset->
            val m=Regex("""(?:(\d+)h)?(?:(\d+)m)?(?:(\d+(?:\.\d+)?)s)?""").matchEntire(reset)
            val seconds=m?.takeIf{reset.isNotBlank()}?.let{(it.groupValues[1].toLongOrNull()?:0)*3600.0+(it.groupValues[2].toLongOrNull()?:0)*60.0+(it.groupValues[3].toDoubleOrNull()?:0.0)}
            if(seconds!=null&&seconds in 0.0..86400.0){
                val remaining=(seconds-((now-(row.quotaAt?:now))/1000.0)).coerceAtLeast(0.0)
                AksaraText(if(remaining>0)uiLabel("Quota reset: ","Tetapan semula kuota: ")+kotlin.math.ceil(remaining).toLong()+"s" else uiLabel("Quota reset elapsed · refresh after next reply","Tempoh kuota tamat · segarkan selepas respons seterusnya"),size=10f,color=AksaraColors.muted)
            }else AksaraText(uiLabel("Reset at observation: ","Tetapan semula semasa semakan: ")+reset,size=10f,color=AksaraColors.muted)
        }
    }else AksaraText(uiLabel("Token quota: Unavailable","Kuota token: Tidak tersedia"),size=10f,color=AksaraColors.muted)
}
