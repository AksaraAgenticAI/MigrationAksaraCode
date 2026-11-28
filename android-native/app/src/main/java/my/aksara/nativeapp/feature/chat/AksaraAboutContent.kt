package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import my.aksara.nativeapp.BuildConfig
import my.aksara.nativeapp.core.design.*

@Composable internal fun AksaraAboutContent(state:ChatState){
    val native=BuildConfig.NATIVE_CORE_ENABLED
    val context=LocalContext.current
    val runtime by NativeRuntimeBus.state.collectAsState()
    AksaraText("AKSARA A.I.",size=22f,weight=700,color=AksaraColors.gold,family=AksaraTypography.heading)
    AksaraText("oleh Shaiful Ridhwan · The Coder Poet",size=12f,color=AksaraColors.muted)
    AksaraText("Antara Aksara dan Code",size=11f,color=AksaraColors.gold)
    AksaraText("Ekosistem Android yang menyatukan sastera, kecerdasan adaptif dan runtime setempat.",size=11f,line=16f)
    AboutSection("BUILD & IDENTITY",listOf(
        "Versi APK" to BuildConfig.VERSION_NAME,
        "Intelligence" to if(native)"Native V9 · 150 Skill Playbooks" else "Legacy Web Gateway",
        "Source commit" to BuildConfig.SOURCE_COMMIT_SHA.ifBlank{"Tidak dilaporkan"},
        "Android" to (android.os.Build.VERSION.RELEASE+" · API "+android.os.Build.VERSION.SDK_INT),
        "ABI peranti" to android.os.Build.SUPPORTED_ABIS.joinToString()
    ))
    AboutSection("SENI BINA",listOf(
        "Client" to "Kotlin · Jetpack Compose · Liquid Glass",
        "Cognitive policy" to if(native)"Native intent, konteks, retrieval, effort dan routing" else "Web Gateway",
        "Gateway" to if(native)BuildConfig.NATIVE_API_ORIGIN else BuildConfig.API_ORIGIN,
        "Inferens" to "Gemini · Groq · Cloudflare Workers AI · NVIDIA NIM · OpenRouter",
        "Voice" to "Gemini Live · audio dupleks",
        "Aksara Kali Linux" to "ARM64 · rootless · on-demand",
        "Studio" to "FLUX · Cloudflare Workers AI",
        "Game" to "Stockfish Engine"
    ))
    AboutSection("RUNTIME · PEMERHATIAN",listOf(
        "Thinking" to if(state.mode=="gelap")"Gelap" else "Cahaya",
        "Memori" to if(state.memoryEnabled)"ON" else "OFF",
        "Provider terakhir" to state.lastProvider.ifBlank{"Belum dilaporkan"},
        "Model terakhir" to state.lastModel.ifBlank{"Belum dilaporkan"},
        "Gateway" to (if(state.providerHealth==null)"Belum ada snapshot" else ProviderConnectionStatus.label(state.providers)),
        "Alat berdaftar" to NativeToolRouter.Tool.entries.size.toString(),
        "Panggilan alat (proses)" to runtime.metrics.values.sumOf{it.calls}.toString(),
        "Respons selesai / gagal (sesi)" to "${state.completedRequests} / ${state.failedRequests}"
    ))
    AboutSection("PRIVASI & PEMBELAJARAN",listOf(
        "Penyimpanan" to "Sesi dan memori tersulit setempat",
        "Pembelajaran" to "Refleksi, draf, ujian kontrak, kelulusan dan rollback",
        "Akses alat" to "Skop berjenis; tiada shell arbitrari secara autonomi",
        "Literature" to "Novel & Perpustakaan dilindungi"
    ))
    AksaraText("Android mengurus polisi dan runtime, bukan berat model awan. Senarai integrasi ialah seni bina; status sebenar bergantung pada bukti runtime.",size=10f,line=15f,color=AksaraColors.muted)
    AksaraButton("Salin identiti build",{
        val clipboard=context.getSystemService(android.content.ClipboardManager::class.java)
        clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("Aksara build",BuildConfig.VERSION_NAME+"\n"+BuildConfig.SOURCE_COMMIT_SHA))
    },Modifier.fillMaxWidth(),height=36.dp,size=11f)
}
@Composable private fun AboutSection(title:String,rows:List<Pair<String,String>>){
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=14.dp,border=AksaraModalStyle.border){
        Column(Modifier.padding(11.dp),verticalArrangement=Arrangement.spacedBy(7.dp)){
            AksaraText(title,size=11f,weight=650,color=AksaraColors.gold)
            rows.forEach{(label,value)->
                AksaraText(label,size=10f,color=AksaraColors.muted)
                AksaraText(value,size=11.5f,line=16f)
            }
        }
    }
}
