package my.aksara.nativeapp.feature.tools

import android.app.ActivityManager
import android.content.Context
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import my.aksara.engine.runtime.RuntimeClient
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.chat.ChatState
import okhttp3.Request
import java.net.InetAddress
import java.net.URI
import java.util.concurrent.TimeUnit

@Composable private fun NativeInput(value:String,onValue:(String)->Unit,hint:String,max:Int=300) {
    AksaraGlassSurface(Modifier.fillMaxWidth().height(49.dp),radius=13.dp){
        BasicTextField(value,{if(it.length<=max)onValue(it)},Modifier.fillMaxSize().padding(12.dp),
            singleLine=true,textStyle=AksaraTypography.style(12f,18f,color=uiTextColor(AksaraUnifiedGlass.primary)),cursorBrush=SolidColor(AksaraColors.foregroundInk),
            decorationBox={inner->Box{if(value.isBlank())AksaraText(hint,size=12f,color=AksaraColors.muted);inner()}})
    }
}

@Composable fun KnowledgeContent(onAsk:(String)->Unit) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val runtime=remember{RuntimeClient(context)}
    var tab by rememberSaveable{mutableStateOf("wiki")}
    var topic by rememberSaveable{mutableStateOf("")}
    var result by remember{mutableStateOf("")}
    Spacer(Modifier.height(13.dp))
    AksaraText(uiLabel("Knowledge & References","Pusat Pengetahuan & Rujukan"),size=13f,weight=650)
    AksaraText(uiLabel("Original works are in the offline Library. Public references are sent to Aksara through Chat.","Karya asal ada dalam Perpustakaan offline. Rujukan awam dihantar kepada Aksara melalui chat."),size=11f,color=AksaraColors.muted)
    Spacer(Modifier.height(10.dp))
    val tabs=listOf("wiki" to "Wikipedia","url" to "URL","calc" to "Kira")
    my.aksara.nativeapp.feature.chat.AksaraGlobalSelector(tabs.map{it.second},tabs.firstOrNull{it.first==tab}?.second.orEmpty()){choice->tab=tabs.first{it.second==choice}.first;result=""}
    Spacer(Modifier.height(12.dp))
    NativeInput(topic,{topic=it},when(tab){"wiki"->"Contoh: relativiti khas";"url"->"https://example.com/artikel";else->"(12+8)*3"},1600)
    Spacer(Modifier.height(10.dp))
    if(tab=="calc") {
        AksaraButton(uiLabel("Calculate in sandbox","Kira dalam sandbox"),{
            val expr=topic.trim()
            if(expr.isBlank()||expr.length>85||!expr.matches(Regex("[0-9+*\\-/().\\s]+"))){
                result="The expression may contain only numbers, +, -, *, / and brackets."
            }else scope.launch {
                try{result=runtime.execute("javascript",expr)}
                catch(e:Exception){result=e.message?:"Calculation failed."}
            }
        },Modifier.fillMaxWidth())
    } else {
        AksaraButton(uiLabel("Send to Aksara","Hantar kepada Aksara"),{
            val q=topic.trim()
            if(tab=="wiki"&&q.length>=2)onAsk("Cari rujukan Wikipedia tentang "+q+". Nyatakan sumber dan batas bukti.")
            else if(tab=="url"){
                val uri=runCatching{URI(q)}.getOrNull()
                if(uri?.scheme=="https"&&uri.host!=null&&uri.userInfo==null&&uri.port in listOf(-1,443)
                    &&!uri.host!!.equals("localhost",true)){
                    onAsk("Baca halaman awam ini: "+q+". Nyatakan dengan jelas sama ada URL berjaya dibaca atau hanya petikan carian.")
                }else result="Enter a valid public HTTPS URL."
            } else result="Enter a topic to search."
        },Modifier.fillMaxWidth())
    }
    if(result.isNotBlank()){Spacer(Modifier.height(10.dp));AksaraText(result,size=12f,line=18f)}
}

@Composable fun MetricsContent(state:ChatState,onRefresh:()->Unit) {
    val context=LocalContext.current
    var total by remember{mutableLongStateOf(0)}
    var available by remember{mutableLongStateOf(0)}
    var pss by remember{mutableLongStateOf(0)}
    var sampled by remember{mutableStateOf(false)}
    fun refresh() {
        val manager=context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mem=ActivityManager.MemoryInfo()
        manager.getMemoryInfo(mem)
        total=mem.totalMem/1048576L
        available=mem.availMem/1048576L
        pss=android.os.Debug.getPss()/1024L
        sampled=true
    }
    LaunchedEffect(Unit){refresh()}
    Spacer(Modifier.height(13.dp))
    AksaraText(uiLabel("Android diagnostics · Local readings","Diagnostik Android · Bacaan tempatan"),size=13f,weight=650)
    AksaraText(uiLabel("These values are read from the phone when the panel opens, not estimated from CI.","Nilai ini diambil daripada telefon semasa panel dibuka, bukan anggaran CI."),size=11f,color=AksaraColors.muted)
    Spacer(Modifier.height(10.dp))
    listOf(
        "Device RAM" to if(sampled)total.toString()+" MiB" else "Loading",
        "Available RAM" to if(sampled)available.toString()+" MiB" else "Loading",
        "Aksara process PSS" to if(sampled)pss.toString()+" MiB" else "Loading",
        "Messages in this session" to state.messages.size.toString(),
        "Encrypted archive messages" to state.archive.size.toString(),
        "Request status" to if(state.busy)"Replying" else "No active request"
    ).forEach{(name,value)->AksaraGlassSurface(Modifier.fillMaxWidth().height(43.dp),radius=12.dp){
        Row(Modifier.fillMaxSize().padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically){
            AksaraText(name,Modifier.weight(1f),size=11.5f)
            AksaraText(value,size=11f,color=AksaraColors.foregroundInk)
        }
    };Spacer(Modifier.height(7.dp))}
    AksaraText(uiLabel("Backend intelligence contract","Kontrak kecerdasan backend"),size=12f,weight=600)
    listOf(
        "Session summary" to state.summaryStatus,
        "Saved memory" to if(state.memoryEnabled)"On" else "Off",
        "Last reply provider" to state.lastProvider.ifBlank { "Not verified" },
        "Last reply model" to state.lastModel.ifBlank { "Not verified" },
        "Research status" to state.lastResearchStatus.ifBlank { "Not tested yet" },
        "Evidence level (backend report)" to state.lastEvidenceLevel,
        "Tools reported used" to state.lastToolsUsed.joinToString(", ").ifBlank { "None reported" }
    ).forEach { (name,value) ->
        AksaraText(name+": "+value,size=10.5f,color=AksaraColors.muted)
        Spacer(Modifier.height(5.dp))
    }
    AksaraText(uiLabel("Backend providers","Penyedia backend"),size=12f,weight=600)
    state.providers.forEach{(id,status)->AksaraText(id+" · "+status,size=11f,color=AksaraColors.muted)}
    Spacer(Modifier.height(10.dp))
    AksaraButton(uiLabel("Refresh metrics and providers","Segarkan metrik dan provider"), {refresh();onRefresh()},Modifier.fillMaxWidth())
}

private object HeaderAudit {
    private val client=my.aksara.nativeapp.core.network.SharedHttp.builder().followRedirects(false).followSslRedirects(false)
        .connectTimeout(10,TimeUnit.SECONDS).readTimeout(12,TimeUnit.SECONDS).build()
    suspend fun inspect(text:String):String=withContext(Dispatchers.IO) {
        val uri=try{URI(text.trim())}catch(_:Exception){throw IllegalArgumentException("URL is invalid.")}
        require(uri.scheme.equals("https",true)&&uri.host!=null&&uri.userInfo==null&&uri.port in listOf(-1,443)){
            "The audit accepts only public HTTPS URLs on port 443."
        }
        val host=uri.host!!
        require(host.length<=190&&!host.equals("localhost",true)&&!host.endsWith(".local",true)){
            "Local hosts are not allowed."
        }
        require(InetAddress.getAllByName(host).all{addr->
            !addr.isAnyLocalAddress&&!addr.isLoopbackAddress&&!addr.isSiteLocalAddress&&!addr.isLinkLocalAddress&&!addr.isMulticastAddress
        }) {"URL mesti menghala ke alamat awam."}
        client.newCall(Request.Builder().url(uri.toString()).head().build()).execute().use{res->
            val headers=listOf("Strict-Transport-Security","Content-Security-Policy","X-Content-Type-Options","Referrer-Policy","X-Frame-Options")
            buildString {
                appendLine("HTTP "+res.code+" · "+host)
                headers.forEach{header->appendLine(header+": "+(res.header(header)?.take(160)?:"Not sent"))}
                appendLine("Passive HEAD check only. A missing header is not proof of an exploit.")
            }
        }
    }
}

@Composable fun SecurityContent(){
    val scope=rememberCoroutineScope()
    var url by rememberSaveable{mutableStateOf("")}
    var report by remember{mutableStateOf("No test yet.")}
    var checking by remember{mutableStateOf(false)}
    Spacer(Modifier.height(14.dp))
    AksaraText(uiLabel("Security Lab · Passive audit","Security Lab · Audit pasif"),size=13f,weight=650)
    AksaraText(uiLabel("Inspect HTTPS security headers on sites you own or are authorized to test. No brute force, port scan or exploit is sent.","Semak header keselamatan HTTPS milik sendiri atau yang kau dibenarkan menguji. Tiada brute force, port scan atau eksploit dihantar."),size=11f,color=AksaraColors.muted)
    Spacer(Modifier.height(10.dp))
    NativeInput(url,{url=it},"https://allowed-domain.example",1200)
    Spacer(Modifier.height(9.dp))
    AksaraButton(if(checking)uiLabel("Checking…","Menyemak…") else uiLabel("Audit HTTPS headers","Audit header HTTPS"),{
        if(!checking){scope.launch{
            checking=true
            try{report=HeaderAudit.inspect(url)}
            catch(e:Exception){report=e.message?:"Audit failed."}
            finally{checking=false}
        }}
    },Modifier.fillMaxWidth(),enabled=!checking&&url.startsWith("https://"))
    Spacer(Modifier.height(12.dp))
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=13.dp){
        AksaraText(report,Modifier.fillMaxWidth().padding(12.dp),size=11f,line=18f)
    }
}

@Composable fun RuntimeHealthContent(onNavigate:(String)->Unit){
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val runtime=remember{RuntimeClient(context)}
    var checking by remember{mutableStateOf(false)}
    var results by remember{mutableStateOf(mapOf<String,String>())}
    Spacer(Modifier.height(12.dp))
    AksaraText(uiLabel("Native runtime checks","Semakan runtime native"),size=13f,weight=650)
    AksaraText(uiLabel("Only an actually executed separate process can be marked PASS.","Hanya hasil proses berasingan yang benar-benar dijalankan boleh dilabel LULUS."),size=10.5f,color=AksaraColors.muted)
    Spacer(Modifier.height(9.dp))
    listOf("javascript" to "JavaScript (Rhino)","sql" to "SQL (SQLite bundled)","shell" to "Android shell (sandbox)").forEach{(id,label)->
        AksaraGlassSurface(Modifier.fillMaxWidth().height(49.dp),radius=12.dp){
            Row(Modifier.fillMaxSize().padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically){
                AksaraText(label,Modifier.weight(1f),size=11.5f)
                AksaraText(results[id]?:"Not tested yet",size=10f,color=if(results[id]=="LULUS")Color(0xff96dbb5) else AksaraColors.muted)
            }
        }
        Spacer(Modifier.height(6.dp))
    }
    AksaraButton(if(checking)uiLabel("Testing…","Menguji…") else uiLabel("Test three actual runtimes","Uji tiga runtime sebenar"),{
        if(!checking)scope.launch{
            checking=true
            val tests=listOf(Triple("javascript","1+1","2"),Triple("sql","SELECT 1+1 AS result","2"),Triple("shell","printf AKSARA","AKSARA"))
            for((lang,code,expected) in tests) {
                try{
                    val value=runtime.execute(lang,code)
                    results=results+(lang to if(value.contains(expected))"LULUS" else "GAGAL")
                }catch(e:Exception){results=results+(lang to "GAGAL")}
            }
            checking=false
        }
    },Modifier.fillMaxWidth(),enabled=!checking)
    Spacer(Modifier.height(10.dp))
    AksaraButton(uiLabel("Open Code Workspace / Terminal","Buka Code Workspace / Terminal"),{onNavigate("terminal")},Modifier.fillMaxWidth())
    Spacer(Modifier.height(13.dp))
    AksaraText(uiLabel("Unavailable here: Python/Pyodide, TypeScript, C++20, native HTML/CSS preview, Linux userland. This panel does not pretend to be an installed compiler.","Belum tersedia: Python/Pyodide, TypeScript, C++20, HTML/CSS preview native, Linux userland. Paparan ini tidak menyamar sebagai compiler yang belum dipasang."),size=11f,line=17f,color=AksaraColors.muted)
}

@Composable fun AdvancedEnginesContent(){
    Spacer(Modifier.height(12.dp))
    AksaraText(uiLabel("Advanced Android engines","Enjin lanjutan Android"),size=13f,weight=650)
    listOf(
        "Linux userland" to "Ubuntu ARM64 runs in Cortex.",
        "Studio FLUX Cloud" to "Available in Studio."
    ).forEach{(name,description)->
        Spacer(Modifier.height(9.dp))
        AksaraGlassSurface(Modifier.fillMaxWidth(),radius=13.dp){
            Column(Modifier.fillMaxWidth().padding(12.dp)){
                AksaraText(name,size=12f,weight=600)
                Spacer(Modifier.height(4.dp))
                AksaraText(description,size=11f,line=17f,color=AksaraColors.muted)
            }
        }
    }
}
