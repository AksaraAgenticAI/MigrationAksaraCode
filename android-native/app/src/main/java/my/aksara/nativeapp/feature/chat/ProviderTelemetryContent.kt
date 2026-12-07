package my.aksara.nativeapp.feature.chat

import androidx.compose.runtime.*
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.core.network.ProviderTelemetry

/** Shared compact detail for Adaptive and personal providers. */
@Composable internal fun ProviderTelemetryContent(id:String){
    val rows by ProviderTelemetry.state.collectAsState()
    val row=rows[id]
    val usage=row?.usage
    fun n(value:Long?)=value?.toString()?:"Unavailable"
    AksaraText("Token Usage",size=10f,weight=650)
    AksaraText("Input: "+n(usage?.input)+" · Output: "+n(usage?.output),size=9f,color=AksaraColors.muted)
    AksaraText("Total: "+n(usage?.total?:usage?.let{if(it.input!=null&&it.output!=null)it.input+it.output else null}),size=9f,color=AksaraColors.muted)
    if((row?.reportedReplies?:0)>0)AksaraText("Observed this app run: "+row!!.observedTokens+" tokens",size=9f,color=AksaraColors.muted)
    usage?.costUsd?.let{AksaraText("Reported cost: USD "+it,size=9f,color=AksaraColors.muted)}
    if(id.startsWith("byok_")){
        row?.http?.let{AksaraText(if(it==402)"HTTP 402 · Billing rejected" else "HTTP "+it,size=9f,color=AksaraColors.muted)}
        AksaraText("Credit: "+(row?.balance?:"Unavailable"),size=9f,color=AksaraColors.muted)
        val fresh=row?.quotaAt?.let{System.currentTimeMillis()-it<60000}==true
        if(fresh&&row?.rateRemaining!=null){
            AksaraText("Token quota: "+row.rateRemaining+" / "+n(row.rateLimit),size=9f,color=AksaraColors.muted)
            row.reset?.let{AksaraText("Reset at observation: "+it,size=9f,color=AksaraColors.muted)}
        }else AksaraText("Token quota: Unavailable",size=9f,color=AksaraColors.muted)
    }
}
