package my.aksara.nativeapp.feature.today

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.chat.AutonomousRuntimeCatalog
import my.aksara.nativeapp.feature.chat.AutonomousVideo
import my.aksara.nativeapp.feature.chat.ProviderConnectionStatus

internal val tutorialTools=listOf("builder" to "Command Builder","readiness" to "Runtime Readiness","fix" to "Troubleshooting","tests" to "Capability Testing","changes" to "What's New")

@Composable private fun ToolInput(value:String,onChange:(String)->Unit,placeholder:String,singleLine:Boolean=true){
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=12.dp){
        BasicTextField(value,onChange,Modifier.fillMaxWidth().padding(12.dp),singleLine=singleLine,
            textStyle=AksaraTypography.style(12f,18f,color=uiTextColor(AksaraUnifiedGlass.primary)).copy(fontFamily=FluidityTypography.body),cursorBrush=SolidColor(AksaraColors.foregroundInk),
            decorationBox={inner->Box{if(value.isBlank())AksaraText(placeholder,size=12f,color=AksaraColors.muted);inner()}})
    }
}
@Composable private fun ToolChoice(options:List<String>,selected:String,onSelect:(String)->Unit){
    if(options.isNotEmpty())my.aksara.nativeapp.feature.chat.AksaraGlobalSelector(options,selected,vertical=options.size>3,onSelect=onSelect)
}
@Composable private fun CommandActions(command:String,onTry:(String)->Unit){
    val context=LocalContext.current
    var copied by remember(command){mutableStateOf(false)}
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
        AksaraButton(if(copied)uiLabel("Copied","Disalin") else uiLabel("Copy","Salin"),{
            (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(TutorialRegistry.TITLE,command));copied=true
        },Modifier.weight(1f),height=36.dp,size=10f)
        AksaraButton(uiLabel("Try in Chat","Cuba dalam Chat"),{onTry(command)},Modifier.weight(1f),height=36.dp,size=10f)
    }
}
@Composable internal fun TutorialToolPage(page:String,signals:Map<TutorialRegistry.Need,TutorialAvailability.Signal>,providers:List<Pair<String,String>>,
    onRefresh:()->Unit,onTry:(String)->Unit,onLesson:(String)->Unit,modifier:Modifier=Modifier){
    val english=uiLabel("en","ms")=="en"
    when(page){
        "builder"->TutorialBuilder(onTry,modifier,signals,onRefresh)
        "readiness"->{
            val context=LocalContext.current
            var tick by remember{mutableIntStateOf(0)}
            val inventory by produceState(if(english)"Checking…" else "Memeriksa…",tick,english){value=withContext(Dispatchers.IO){AutonomousRuntimeCatalog.inventory(context.applicationContext)}}
            Column(modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
                AksaraText(uiLabel("Runtime Readiness","Kesediaan Runtime"),size=17f,weight=700,color=AksaraColors.foregroundInk)
                AksaraText(uiLabel("OS, binary and last chat-provider status snapshot. No automatic cloud probes.","Snapshot OS, binari dan status provider terakhir daripada chat. Tiada probe cloud automatik."),size=11f,line=16f,color=AksaraColors.muted)
                AksaraButton(uiLabel("Refresh locally","Refresh setempat"),{tick++;onRefresh()},Modifier.fillMaxWidth(),height=36.dp)
                signals.values.forEach{s->AksaraText(tutorialSignalLabel(s.label,english)+" · "+tutorialDetected(s.available,english),size=12f,line=17f)}
                AksaraText(uiLabel("Adaptive AI · last reported status","Adaptive AI · status terakhir"),size=13f,weight=650,color=AksaraColors.foregroundInk)
                ProviderConnectionStatus.expected.forEach{id->AksaraText(id+" · "+(providers.firstOrNull{it.first==id}?.second?:uiLabel("Not reported","Belum dilaporkan")),size=11f,line=16f)}
                AksaraText(uiLabel("Skill inventory","Inventori Skill"),size=13f,weight=650,color=AksaraColors.foregroundInk)
                AksaraText(inventory,size=11f,line=16f,color=AksaraColors.muted)
                CommandActions("status adaptive ai",onTry)
                CommandActions("/agent diagnostics",onTry)
                AksaraText(uiLabel("Detection is not inference verification or a tool test.","Pengesanan bukan pengesahan inference atau ujian tool."),size=10f,color=AksaraColors.muted)
            }
        }
        "fix"->{
            var query by rememberSaveable{mutableStateOf("")}
            Column(modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
                AksaraText(uiLabel("Intelligent Troubleshooting","Penyelesaian Masalah"),size=17f,weight=700,color=AksaraColors.foregroundInk)
                ToolInput(query,{query=it.take(300)},uiLabel("Example: 429, timeout, FFmpeg…","Contoh: 429, timeout, FFmpeg…"))
                if(signals.values.any{it.available==false})AksaraText(uiLabel("Local snapshot: ","Snapshot setempat: ")+signals.values.filter{it.available==false}.joinToString{tutorialSignalLabel(it.label,english)},size=10f,line=15f,color=AksaraColors.muted)
                val fixes=remember(query){TutorialIntelligence.fixes(query)}
                if(fixes.isEmpty())AksaraText(uiLabel("No matches. Check actual diagnostics.","Tiada padanan. Semak diagnostik sebenar."),size=12f)
                fixes.forEach{fix->
                    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=12.dp){
                        Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                            AksaraText(tutorialFixCopy(fix,english).first,size=13f,weight=650,color=AksaraColors.foregroundInk)
                            AksaraText(tutorialFixCopy(fix,english).second,size=11f,line=16f)
                            AksaraButton(uiLabel("Open guide","Buka panduan"),{onLesson(fix.lesson)},Modifier.fillMaxWidth(),height=32.dp,size=10f)
                            fix.command?.let{CommandActions(it,onTry)}
                        }
                    }
                }
                AksaraText(uiLabel("Suggestions are based on symptoms and snapshots, not automatic full-log diagnosis.","Cadangan berdasarkan simptom dan snapshot, bukan diagnosis automatik log penuh."),size=10f,color=AksaraColors.muted)
            }
        }
        "tests"->{
            var tick by remember{mutableIntStateOf(0)}
            val checks by produceState<List<TutorialIntelligence.Check>>(emptyList(),tick){value=withContext(Dispatchers.Default){TutorialIntelligence.checks()}}
            Column(modifier,verticalArrangement=Arrangement.spacedBy(8.dp)){
                AksaraText(uiLabel("Capability Testing","Ujian Keupayaan"),size=17f,weight=700,color=AksaraColors.foregroundInk)
                AksaraText(uiLabel("Local parser check only. No API, shell, installation or rendering is run. Actual functional tests must be started separately.","Semakan parser setempat sahaja. Tiada API, shell, pemasangan atau render dijalankan. Semua ujian fungsi sebenar perlu dimulakan sendiri."),size=11f,line=16f,color=AksaraColors.muted)
                AksaraText("PASS "+checks.count{it.result=="PASS"}+" · FAIL "+checks.count{it.result=="FAIL"}+" · MANUAL "+checks.count{it.result=="MANUAL"},size=12f,color=AksaraColors.foregroundInk)
                AksaraButton(uiLabel("Repeat parser check","Ulang semakan parser"),{tick++},Modifier.fillMaxWidth(),height=34.dp,size=10f)
                LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)){
                    items(checks){c->
                        AksaraGlassSurface(Modifier.fillMaxWidth(),radius=12.dp){
                            Column(Modifier.padding(9.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                                AksaraText(c.result+" · "+tutorialCheckLesson(c.lesson,english),size=11f,weight=650,color=AksaraColors.foregroundInk)
                                AksaraText(c.command,size=11f,line=16f)
                                AksaraText(tutorialCheckDetail(c.detail,english),size=10f,color=AksaraColors.muted)
                            }
                        }
                    }
                }
            }
        }
        "changes"->Column(modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(9.dp)){
            AksaraText(uiLabel("Feature Changelog","Catatan Perubahan"),size=17f,weight=700,color=AksaraColors.foregroundInk)
            TutorialIntelligence.changelog.reversed().forEach{(version,description)->
                AksaraGlassSurface(Modifier.fillMaxWidth(),radius=12.dp){
                    Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){
                        AksaraText(version,size=13f,weight=650,color=AksaraColors.foregroundInk)
                        AksaraText(tutorialChangelogCopy(version,description,english),size=12f,line=17f)
                    }
                }
            }
            AksaraText(uiLabel("Changelog is bundled in the APK; no repository polling or automatic QA claim.","Changelog terkandung dalam APK; tiada polling repo atau dakwaan QA automatik."),size=10f,color=AksaraColors.muted)
        }
    }
}
@Composable private fun TutorialBuilder(onTry:(String)->Unit,modifier:Modifier,signals:Map<TutorialRegistry.Need,TutorialAvailability.Signal>,onRefresh:()->Unit){
    var selected by rememberSaveable{mutableStateOf("VIDEO")}
    var subject by rememberSaveable{mutableStateOf("neuron")}
    var seconds by rememberSaveable{mutableStateOf("10")}
    var resolution by rememberSaveable{mutableStateOf("720p")}
    var fps by rememberSaveable{mutableStateOf("24")}
    var ratio by rememberSaveable{mutableStateOf("16:9")}
    val type=TutorialIntelligence.Builder.valueOf(selected)
    val english=uiLabel("en","ms")=="en"
    val result=remember(type,subject,seconds,resolution,fps,ratio){if(subject.isBlank())null else runCatching{
        TutorialIntelligence.build(TutorialIntelligence.Request(type,subject,seconds.toIntOrNull()?:0,resolution,fps.toInt(),ratio))
    }}
    Column(modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
        AksaraText(uiLabel("Interactive Command Builder","Pembina Arahan Interaktif"),size=17f,weight=700,color=AksaraColors.foregroundInk)
        AksaraText(uiLabel("Choose an output, enter parameters and review the draft. No task is submitted automatically.","Pilih hasil, isi parameter dan semak draf. Tiada tugasan dihantar automatik."),size=11f,line=16f,color=AksaraColors.muted)
        ToolChoice(TutorialIntelligence.Builder.entries.map{it.label},type.label){label->selected=TutorialIntelligence.Builder.entries.first{it.label==label}.name;subject=if(selected=="VIDEO")"neuron" else ""}
        ToolInput(subject,{subject=it.take(2000)},if(type==TutorialIntelligence.Builder.PYTHON)uiLabel("Literal Python code","Kod Python literal") else uiLabel("Topic or objective","Topik atau objektif"),type==TutorialIntelligence.Builder.VIDEO)
        if(type==TutorialIntelligence.Builder.VIDEO){
            AksaraText(uiLabel("Duration (1–300 seconds)","Durasi (1–300 saat)"),size=11f,color=AksaraColors.muted)
            ToolInput(seconds,{seconds=it.filter(Char::isDigit).take(3)},"10")
            AksaraText(uiLabel("Resolution","Resolusi"),size=11f,color=AksaraColors.muted)
            ToolChoice(AutonomousVideo.resolutions,resolution){resolution=it}
            AksaraText("FPS",size=11f,color=AksaraColors.muted)
            ToolChoice(AutonomousVideo.frameRates.map{it.toString()},fps){fps=it}
            AksaraText(uiLabel("Aspect ratio","Nisbah"),size=11f,color=AksaraColors.muted)
            ToolChoice(AutonomousVideo.ratios,ratio){ratio=it}
        }
        result?.getOrNull()?.let{command->
            AksaraGlassSurface(Modifier.fillMaxWidth(),radius=12.dp){AksaraText(command,Modifier.padding(12.dp),size=12f,line=18f,color=AksaraColors.foregroundInk)}
            CommandActions(command,onTry)
        }?:AksaraText(if(subject.isBlank()) (if(type==TutorialIntelligence.Builder.PYTHON)uiLabel("Enter Python code first.","Masukkan kod Python dahulu.") else uiLabel("Enter a topic or objective first.","Masukkan topik atau objektif dahulu.")) else tutorialBuilderError(result?.exceptionOrNull()?.message,english),size=11f,line=16f,color=AksaraColors.muted)
        BuilderSetup(type,signals,onRefresh,result?.getOrNull()?.startsWith("/agent run media:")==true)
    }
}
@Composable private fun BuilderSetup(type:TutorialIntelligence.Builder,signals:Map<TutorialRegistry.Need,TutorialAvailability.Signal>,onRefresh:()->Unit,mediaAgent:Boolean=false){
    val english=uiLabel("en","ms")=="en"
    val needs=if(mediaAgent)setOf(TutorialRegistry.Need.NATIVE,TutorialRegistry.Need.KALI,TutorialRegistry.Need.INTERNET) else TutorialIntelligence.builderNeeds(type)
    val needsAgent=mediaAgent||type==TutorialIntelligence.Builder.PROJECT || type==TutorialIntelligence.Builder.TEAM
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=12.dp){
        Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
            AksaraText(uiLabel("Requirements & Setup","Keperluan & Setup"),size=13f,weight=650,color=AksaraSemanticColour.primary)
            needs.forEach{need->
                val label=when(need){
                    TutorialRegistry.Need.KALI->if(my.aksara.nativeapp.BuildConfig.CORTEX_PREVIEW)"Cortex Ubuntu" else "Kali Linux"
                    TutorialRegistry.Need.HERMES->"Hermes Agent"
                    TutorialRegistry.Need.OPENCODE->"OpenCode"
                    TutorialRegistry.Need.FFMPEG->"FFmpeg"
                    TutorialRegistry.Need.PYTHON->"Python"
                    else->tutorialSignalLabel(signals[need]?.label?:need.name,english)
                }
                val status=tutorialDetected(signals[need]?.available,english)
                AksaraText("$label · $status",size=11f,line=15f,color=AksaraColors.muted)
            }
            if(needsAgent){
                val a=signals[TutorialRegistry.Need.OPENCODE]?.available
                val h=signals[TutorialRegistry.Need.HERMES]?.available
                if(type==TutorialIntelligence.Builder.PROJECT||mediaAgent){
                    val status=if(a==true||h==true)uiLabel("Agent detected","Agent dikesan") else if(a==false&&h==false)uiLabel("Not installed","Belum dipasang") else uiLabel("Unverified","Belum disahkan")
                    AksaraText(uiLabel("OpenCode / Hermes Agent (either) · ","OpenCode / Hermes Agent (salah satu) · ")+status,size=11f,line=15f)
                }
            }
            if(TutorialRegistry.Need.KALI in needs){
                AksaraText(uiLabel("1. Open Aksara Linux, enter the setup confirmation and wait for installation.","1. Buka Aksara Linux, taip setuju dan tunggu pemasangan selesai."),size=11f,line=16f)
                if(needsAgent){
                    AksaraText(uiLabel("2. Open OpenCode or Hermes in the Linux runtime. Complete installation and provider setup if needed. ","2. Buka slot OpenCode atau Hermes dalam runtime Linux. Lengkapkan pemasangan dan konfigurasi provider jika diperlukan. ")+if(type==TutorialIntelligence.Builder.TEAM)uiLabel("Team needs both.","Team memerlukan kedua-duanya.") else uiLabel("Project needs at least one agent.","Project memerlukan sekurang-kurangnya satu agent."),size=11f,line=16f)
                }else if(TutorialRegistry.Need.FFMPEG in needs){
                    AksaraText(uiLabel("2. Check FFmpeg in the Linux runtime; install it through skill setup if unavailable.","2. Semak FFmpeg dalam runtime Linux; pasang melalui skill setup jika belum tersedia."),size=11f,line=16f)
                }else if(TutorialRegistry.Need.PYTHON in needs){
                    AksaraText(uiLabel("2. Check Python in the Linux runtime; install it through skill setup if unavailable.","2. Semak Python dalam runtime Linux; pasang melalui skill setup jika belum tersedia."),size=11f,line=16f)
                }
            }else{
                AksaraText(uiLabel("Use the native / gateway route for this output. Linux runtime, OpenCode and Hermes are optional unless the task requires them.","Gunakan laluan native / gateway untuk hasil ini. Runtime Linux, OpenCode dan Hermes tidak wajib kecuali tugasan memerlukannya."),size=11f,line=16f)
            }
            AksaraText(uiLabel("Local detection only; provider configuration, quota and actual execution are not tested. A draft can be prepared without installing the runtime.","Pengesanan setempat sahaja; konfigurasi provider, kuota dan pelaksanaan sebenar belum diuji. Draf boleh disediakan tanpa memasang runtime."),size=10f,line=15f,color=AksaraColors.muted)
            AksaraButton(uiLabel("Refresh status","Segarkan status"),{onRefresh()},Modifier.fillMaxWidth(),height=32.dp,size=10f)
        }
    }
}
