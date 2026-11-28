package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.BuildConfig
import my.aksara.nativeapp.core.design.*

/** Shared native controls and observed metadata; never display private chain-of-thought. */
@Composable internal fun NativeThinkingContent(state:ChatState,onMode:(String)->Unit){
    val native=BuildConfig.NATIVE_CORE_ENABLED
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=14.dp,border=AksaraModalStyle.border){
        Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
            AksaraText(if(native)"NATIVE THINKING · ADAPTIVE" else "THINKING · WEB GATEWAY",size=11f,weight=650,color=AksaraColors.gold)
            AksaraText("Mod dipilih: "+if(state.mode=="gelap")"Gelap" else "Cahaya",size=12f)
            AksaraText(if(state.busy)ChatResponseLifecycle.label(state.responsePhase).ifBlank{"Memproses"} else "Tiada permintaan aktif",size=10.5f,color=AksaraColors.muted)
            state.nativeTrace?.let{trace->
                AksaraText("Permintaan terakhir: "+trace.effort+" · "+trace.reasoning+" · "+trace.task,size=11f,line=15f)
                AksaraText("Mod permintaan: "+trace.mode+" · Bajet output: "+trace.outputBudget+" token (sasaran)",size=10f,line=15f,color=AksaraColors.muted)
                AksaraText(if(trace.privateContext)"Private · konteks terlindung" else "Standard · konteks biasa",size=10f,line=14f,color=if(trace.privateContext)ProviderStatusPalette.privateStatus else AksaraColors.muted)
                AksaraText("Provider/model: "+trace.provider.ifBlank{"Belum dilaporkan"}+" / "+trace.model.ifBlank{"Belum dilaporkan"},size=10f,line=15f,color=AksaraColors.muted)
                AksaraText("Outcome: "+trace.outcome+" · "+(trace.latencyMs?.let{"$it ms"}?:"Belum diukur"),size=10f,color=AksaraColors.muted)
            }?:AksaraText("Belum ada jejak inferens native dalam sesi ini.",size=10f,color=AksaraColors.muted)
        }
    }
    Spacer(Modifier.height(10.dp))
    SettingsGroup("Cahaya",(if(state.mode=="cahaya")"Aktif · " else "")+"Jelas dan praktikal. Effort adaptif mengikut kerumitan tugas.","sun",false,{if(!state.busy)onMode("cahaya")}){}
    Spacer(Modifier.height(10.dp))
    SettingsGroup("Gelap",(if(state.mode=="gelap")"Aktif · " else "")+"Analisis kritikal, andaian, alternatif dan batas bukti. Effort adaptif mengikut kerumitan tugas.","moon",false,{if(!state.busy)onMode("gelap")}){}
}
