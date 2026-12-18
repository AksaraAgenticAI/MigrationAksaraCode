package my.aksara.nativeapp.feature.today

import android.Manifest
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.foundation.background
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.BuildConfig
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.core.linux.AksaraLinuxRuntime
import my.aksara.nativeapp.core.linux.CortexAgentRuntime
import my.aksara.nativeapp.feature.chat.AksaraGlassModal
import my.aksara.nativeapp.feature.chat.AksaraDialogHeader
import my.aksara.nativeapp.feature.chat.AutonomousRuntimeCatalog

/** Read-only detection: no provider request, package installation, or permission prompt. */
internal object TutorialAvailability {
    data class Signal(val label:String,val available:Boolean?)
    fun snapshot(context:Context,memory:Boolean):Map<TutorialRegistry.Need,Signal>{
        val linux=runCatching{if(BuildConfig.CORTEX_PREVIEW)CortexAgentRuntime.installed(context) else AksaraLinuxRuntime.installed(context)}.getOrDefault(false)
        fun skill(id:String)=runCatching{AutonomousRuntimeCatalog.skills.firstOrNull{it.id==id}?.let{AutonomousRuntimeCatalog.available(context,it)}==true}.getOrDefault(false)
        val cm=context.getSystemService(ConnectivityManager::class.java)
        val network=cm?.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)==true
        val mic=context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED
        val notifications=context.getSystemService(NotificationManager::class.java)?.areNotificationsEnabled()==true
        return mapOf(
            TutorialRegistry.Need.NATIVE to Signal("Native Core",BuildConfig.NATIVE_CORE_ENABLED),
            TutorialRegistry.Need.INTERNET to Signal("Internet disahkan Android",network),
            TutorialRegistry.Need.KALI to Signal(if(BuildConfig.CORTEX_PREVIEW)"Cortex Ubuntu dikesan" else "Kali dikesan",linux),
            TutorialRegistry.Need.FFMPEG to Signal("FFmpeg dikesan",linux&&skill("ffmpeg")),
            TutorialRegistry.Need.PYTHON to Signal("Python dikesan",linux&&skill("python")),
            TutorialRegistry.Need.HERMES to Signal("Hermes dikesan",linux&&skill("hermes")),
            TutorialRegistry.Need.OPENCODE to Signal("OpenCode dikesan",linux&&skill("opencode")),
            TutorialRegistry.Need.LOCATION to Signal("Kebenaran lokasi",hasTodayLocationPermission(context)),
            TutorialRegistry.Need.MIC to Signal("Kebenaran mikrofon",mic),
            TutorialRegistry.Need.NOTIFICATIONS to Signal("Notifikasi Android",notifications),
            TutorialRegistry.Need.MEMORY to Signal("Memori dalam sesi",memory),
            TutorialRegistry.Need.STUDIO to Signal("Studio cloud · semak provider/kuota",null)
        )
    }
    fun label(lesson:TutorialRegistry.Lesson,signals:Map<TutorialRegistry.Need,Signal>):String=when{
        lesson.requirements.isEmpty()->"Panduan tersedia"
        lesson.requirements.any{signals[it]?.available==false}->"Perlu setup / kebenaran"
        lesson.requirements.any{signals[it]?.available!=true}->"Perlu semakan runtime"
        else->"Keperluan asas dikesan"
    }
}
@Composable internal fun TutorialScreen(memoryEnabled:Boolean,onClose:()->Unit,onTry:(String)->Unit,providers:List<Pair<String,String>> = emptyList()){
    val context=LocalContext.current
    var toolPage by rememberSaveable{mutableStateOf<String?>(null)}
    var query by rememberSaveable{mutableStateOf("")}
    var categoryId by rememberSaveable{mutableStateOf<String?>(null)}
    var lessonId by rememberSaveable{mutableStateOf<String?>(null)}
    var refresh by remember{mutableIntStateOf(0)}
    var copied by remember{mutableStateOf<String?>(null)}
    val signals by produceState<Map<TutorialRegistry.Need,TutorialAvailability.Signal>>(emptyMap(),refresh,memoryEnabled){
        value=withContext(Dispatchers.IO){TutorialAvailability.snapshot(context.applicationContext,memoryEnabled)}
    }
    val english=uiLabel("en","ms")=="en"
    val localizedCategories=TutorialRegistry.categoriesForLanguage(english)
    val category=localizedCategories.firstOrNull{it.id==categoryId}
    val lesson=localizedCategories.flatMap{it.lessons}.firstOrNull{it.id==lessonId}
    fun back(){when{toolPage!=null->toolPage=null;lessonId!=null->lessonId=null;categoryId!=null->categoryId=null;query.isNotBlank()->query="";else->onClose()}}
    val backProgress=fluidityBackProgress(enabled=true,animated=aksaraMotionAllowed(),onBack={back()})
    LaunchedEffect(copied){if(copied!=null){kotlinx.coroutines.delay(1500);copied=null}}
    CompositionLocalProvider(LocalFluidityBackProgress provides backProgress) {
    AksaraGlassModal(onClose={back()},preferredHeight=690.dp,refinedWallpaperOptics=true){
        Column(Modifier.fillMaxSize().imePadding().padding(13.dp),verticalArrangement=Arrangement.spacedBy(9.dp)){
            AksaraDialogHeader(uiLabel(TutorialRegistry.TITLE,"Tutorial Aksara"),onBack={back()})
            if(toolPage!=null){
                TutorialToolPage(toolPage!!,signals,providers,{refresh++},onTry,{id->
                    val found=TutorialRegistry.categories.firstOrNull{cat->cat.lessons.any{it.id==id}}
                    if(found!=null){categoryId=found.id;lessonId=id;toolPage=null}
                },Modifier.weight(1f).fillMaxWidth())
            }else if(lesson==null&&category==null){
                AksaraGlobalSearchField(query,{query=it},modifier=Modifier.testTag("tutorial-search"),contentDescription=uiLabel("Search tutorials","Cari tutorial"))
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    AksaraText(TutorialRegistry.categories.size.toString()+uiLabel(" categories · "," kategori · ")+TutorialRegistry.lessons.size+uiLabel(" guides"," panduan"),Modifier.weight(1f),size=10f,color=AksaraColors.muted)
                    AksaraButton(uiLabel("Refresh","Segarkan"),{refresh++},height=28.dp,size=9.5f)
                }
                if(query.isBlank())LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)){
                    item(key="tutorial-tools"){
                        Column(verticalArrangement=Arrangement.spacedBy(5.dp)){
                            AksaraText(uiLabel("Intelligence Toolkit","Kit Alat Kecerdasan"),size=12f,weight=650,color=AksaraColors.foregroundInk)
                            tutorialTools.chunked(2).forEach{row->Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)){
                                row.forEach{(id,label)->
                                    AksaraGlassSurface(Modifier.weight(1f).height(36.dp).aksaraBouncyClick{toolPage=id},radius=12.dp){
                                        Row(Modifier.fillMaxSize().padding(horizontal=7.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
                                            TutorialIcon(id,Modifier.size(17.dp),uiIconAccent())
                                            AksaraText(tutorialToolLabel(id,label,english),Modifier.weight(1f),size=10f,line=12f)
                                        }
                                    }
                                }
                                if(row.size==1)Spacer(Modifier.weight(1f))
                            }}
                        }
                    }
                    items(localizedCategories,key={it.id}){item->
                        TutorialRow(item.title,item.lessons.size.toString()+uiLabel(" guides"," panduan"),item.id){categoryId=item.id}
                    }
                }else{
                    val hits=remember(query,english){TutorialRegistry.search(query,english)}
                    if(hits.isEmpty())AksaraText(uiLabel("No matches. Try another keyword.","Tiada padanan. Cuba kata kunci lain."),Modifier.weight(1f),size=12f,color=AksaraColors.muted)
                    else LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)){
                        items(hits,key={it.lesson.id}){hit->TutorialRow(hit.lesson.title,hit.category.title,hit.category.id){categoryId=hit.category.id;lessonId=hit.lesson.id}}
                    }
                }
            }else if(lesson==null&&category!=null){
                AksaraText(category.title,size=16f,weight=700,color=AksaraColors.foregroundInk)
                LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)){
                    items(category.lessons,key={it.id}){item->TutorialRow(item.title,tutorialAvailabilityDisplay(TutorialAvailability.label(item,signals)),category.id){lessonId=item.id}}
                }
            }else if(lesson!=null){
                key(lesson.id){
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)){
                        AksaraText(lesson.title,size=19f,line=24f,weight=700,color=AksaraColors.foregroundInk)
                        AksaraText(lesson.engine,size=11f,color=AksaraColors.muted)
                        AksaraText(tutorialAvailabilityDisplay(TutorialAvailability.label(lesson,signals)),size=11f,color=when(TutorialAvailability.label(lesson,signals)){"Perlu setup / kebenaran"->AksaraSemanticColour.warning;"Perlu semakan runtime"->AksaraSemanticColour.status("not checked");else->AksaraSemanticColour.information})
                        TutorialParagraph(uiLabel("01 · What does it do?","01 · Apa fungsinya?"),lesson.purpose)
                        AksaraText(uiLabel("02 · Requirements & Setup","02 · Keperluan & Setup"),size=13f,weight=650,color=AksaraSemanticColour.primary)
                        if(lesson.requirements.isEmpty()){
                            AksaraText(uiLabel("No special requirements.","Tiada keperluan khas."),size=12f,line=18f,color=AksaraColors.muted)
                        }else{
                            lesson.requirements.forEach{need->
                                val signal=signals[need]
                                AksaraText(tutorialSignalLabel(signal?.label?:need.name,english)+" · "+when(signal?.available){true->uiLabel("Detected / permitted","dikesan / diizinkan");false->uiLabel("Unavailable","belum tersedia");null->uiLabel("Unverified","belum disahkan")},size=11f,line=16f,color=AksaraColors.muted)
                            }
                            AksaraText(uiLabel("Detection is not an execution test, provider access check or quota guarantee.","Pengesanan bukan ujian pelaksanaan, akses provider atau jaminan kuota."),size=10f,color=AksaraColors.muted)
                        }
                        TutorialParagraph(uiLabel("03 · How to use","03 · Cara menggunakan"),lesson.steps)
                        if(lesson.examples.isNotEmpty())AksaraText(uiLabel("04 · Example commands","04 · Contoh arahan"),size=13f,weight=650,color=AksaraSemanticColour.primary)
                        lesson.examples.forEach{example->
                            AksaraGlassSurface(Modifier.fillMaxWidth(),radius=12.dp){
                                Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                                    AksaraText(example.text,size=12f,line=17f,color=AksaraColors.foregroundInk)
                                    if(example.route==TutorialRegistry.Route.TEMPLATE)AksaraText(uiLabel("Replace the ID with its actual value first.","Gantikan ID dengan nilai sebenar dahulu."),size=10f,color=AksaraColors.muted)
                                    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                                        AksaraButton(if(copied==example.text)uiLabel("Copied","Disalin") else uiLabel("Copy","Salin"),{
                                            (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(TutorialRegistry.TITLE,example.text));copied=example.text
                                        },Modifier.weight(1f),height=34.dp,size=10f)
                                        AksaraButton(uiLabel("Try in Chat","Cuba dalam Chat"),{onTry(example.text)},Modifier.weight(1f),height=34.dp,size=10f)
                                    }
                                }
                            }
                        }
                        if(lesson.examples.isNotEmpty())AksaraText(uiLabel("Try in Chat only fills the draft. Review attachments and instructions before sending.","Cuba dalam Chat hanya mengisi draf. Semak lampiran dan arahan sebelum Send."),size=10.5f,line=15f,color=AksaraColors.muted)
                        TutorialParagraph(if(lesson.examples.isEmpty())uiLabel("04 · Check results & troubleshooting","04 · Semak hasil & Troubleshooting") else uiLabel("05 · Check results & troubleshooting","05 · Semak hasil & Troubleshooting"),lesson.trouble.ifBlank{uiLabel("Check feature status, connection, permissions and runtime if results are unavailable.","Semak status fungsi, sambungan, kebenaran dan runtime jika hasil tidak tersedia.")})
                    }
                }
            }
        }
    }
    }
}
@Composable private fun TutorialRow(title:String,subtitle:String,icon:String,onClick:()->Unit){
    AksaraGlassSurface(Modifier.fillMaxWidth().aksaraBouncyClick(onClick=onClick),radius=13.dp){
        Row(Modifier.fillMaxWidth().padding(10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
            TutorialIcon(icon,Modifier.size(24.dp),uiIconAccent())
            Column(Modifier.weight(1f)){
                AksaraText(title,size=13f,line=17f,weight=650)
                AksaraText(subtitle,size=10f,line=14f,color=AksaraColors.muted)
            }
        }
    }
}
@Composable private fun TutorialParagraph(title:String,body:String){
    AksaraText(title,size=13f,weight=650,color=AksaraColors.foregroundInk)
    AksaraText(body,size=12f,line=18f,color=AksaraColors.muted)
}

@Composable private fun tutorialAvailabilityDisplay(raw:String):String=when(raw){
    "Panduan tersedia"->uiLabel("Guide available",raw)
    "Perlu setup / kebenaran"->uiLabel("Setup / permission required",raw)
    "Perlu semakan runtime"->uiLabel("Runtime check required",raw)
    "Keperluan asas dikesan"->uiLabel("Basic requirements detected",raw)
    else->raw
}
