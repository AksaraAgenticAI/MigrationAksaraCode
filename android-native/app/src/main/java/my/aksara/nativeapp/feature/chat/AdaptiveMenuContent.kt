package my.aksara.nativeapp.feature.chat

import android.app.Application
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.R
import my.aksara.nativeapp.core.design.*
import kotlinx.coroutines.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

internal object AdaptiveMenuRoutes {
    const val CHATGPT="adaptive-chatgpt"
    const val CHATGPT_ACCOUNTS="adaptive-chatgpt-accounts"
    const val CHATGPT_DIAGNOSTICS="adaptive-chatgpt-diagnostics"
    fun isChatGpt(id:String)=id in setOf(CHATGPT,CHATGPT_ACCOUNTS,CHATGPT_DIAGNOSTICS)
    const val ALIBABA="adaptive-alibaba"
    const val THINKING="adaptive-thinking"
    const val FREE="adaptive-free"
    const val HYBRID_PRIMARY="hybrid-primary"
    const val HYBRID_PROVIDERS="hybrid-providers"
    const val HYBRID_FALLBACK="hybrid-fallback"
    private const val BYOK_DETAIL="byok-provider:"
    fun byokDetail(id:String)=BYOK_DETAIL+id
    fun isByokDetail(id:String)=id.startsWith(BYOK_DETAIL)
    fun byokProvider(id:String)=id.removePrefix(BYOK_DETAIL)
    private const val HYBRID_DETAIL="hybrid-provider:"
    fun hybridDetail(id:String)=HYBRID_DETAIL+id
    fun isHybridDetail(id:String)=id.startsWith(HYBRID_DETAIL)
    fun hybridProvider(id:String)=id.removePrefix(HYBRID_DETAIL)
    fun isHybrid(id:String)=id in setOf(HYBRID_PRIMARY,HYBRID_PROVIDERS,HYBRID_FALLBACK)||isHybridDetail(id)
    private const val DETAIL="adaptive-free:"
    const val DREAMING="adaptive-dreaming"
    /** Visual order only. Routing precedence is decided per request, never by this list. */
    val groups=listOf(ALIBABA,CHATGPT,FREE,DREAMING,THINKING)
    fun identity(id:String):Pair<String,String> = when(id){
        ALIBABA->"Alibaba" to "Cloud"
        CHATGPT->"ChatGPT" to "Codex"
        FREE->"Aksara" to "Free Fallback"
        DREAMING->ON_DEVICE_MODEL_NAME to "Dreaming Memory"
        THINKING->"Thinking Mode" to "Routing"
        else->requireNotNull(title(id)) to ""
    }
    fun freeDetail(id:String)=DETAIL+id
    fun isFreeDetail(id:String)=id.startsWith(DETAIL)
    fun detailId(id:String)=id.removePrefix(DETAIL)
    fun parent(id:String)=when{isHybridDetail(id)->HYBRID_PROVIDERS;isFreeDetail(id)->FREE;id==CHATGPT_ACCOUNTS||id==CHATGPT_DIAGNOSTICS->CHATGPT;else->""}
    fun title(id:String):String?=when(id){
        CHATGPT,CHATGPT_ACCOUNTS,CHATGPT_DIAGNOSTICS->"ChatGPT Codex"
        ALIBABA->"Alibaba Cloud"
        DREAMING->"Askesis Dreaming Memory"
        THINKING->"Thinking Mode"
        FREE->"Aksara Free Fallback"
        else->if(isByokDetail(id))my.aksara.nativeapp.core.network.PersonalProviderCatalog.providers.firstOrNull{it.id==byokProvider(id)}?.name?:"AI Models" else if(isFreeDetail(id))ProviderIdentity.of(detailId(id))?.name?:detailId(id) else null
    }
}

@Composable internal fun AdaptiveAsset(drawable:Int,modifier:Modifier=Modifier.size(ProviderListIconSize)){
    Image(painterResource(drawable),contentDescription=null,modifier=modifier,contentScale=ContentScale.Fit)
}

internal fun dreamingDisplayStatus(memoryEnabled:Boolean,legacyMemorySelected:Boolean):String =
    if(!memoryEnabled)"Off" else if(legacyMemorySelected)"Hybrid" else "Active"

// Askesis is an explicit on-device model with no automatic download or activation.
internal const val ON_DEVICE_MODEL_NAME="Askesis"

/** Askesis only. Memory state must never make the generative model look installed. */
internal fun askesisDisplayStatus(row:LocalModelUiRow?,operation:String="",progress:Pair<Long,Long>?=null,networkWaiting:Boolean=false):String = when{
    row==null->"Checking"
    operation=="Download"&&networkWaiting->"Waiting for network"
    operation=="Download"->progress?.takeIf{it.second>0}?.let{"Downloading "+((it.first.toDouble()/it.second)*100).toInt().coerceIn(0,100)+"%"}?:"Downloading"
    operation=="Activating"->"Validating"
    operation.isNotBlank()->operation
    !row.available->"Unavailable"
    row.selected&&row.installed->"Active"
    row.installed->"Installed"
    else->"Not Installed"
}

/** E5 is the packaged retrieval model used by memory. It is independent of Askesis. */
internal fun e5DisplayStatus(supported:Boolean,installed:Boolean):String =
    if(!supported)"Unavailable" else if(installed)"Installed" else "On Demand"

// Model directory status uses secondary typography, not a separate rainbow palette.
internal fun aiModelStatusInk(label:String):androidx.compose.ui.graphics.Color =
    if(label.trim().lowercase(java.util.Locale.ROOT) in setOf("failed","error","auth error","offline","misconfigured","backend unreachable","runtime / dependency failure","timeout","rate limited","cooldown","install interrupted","interrupted","installed · degraded"))
        AksaraSemanticColour.status(label) else AksaraUnifiedGlass.secondary

/** Five rows with one shared layout. Every value is a live runtime state. */
@Composable internal fun AdaptiveMenuContent(state:ChatState,showThinking:Boolean,onOpen:(String)->Unit){
    val app=LocalContext.current.applicationContext as Application
    var legacyMemorySelected by remember{mutableStateOf(false)}
    LaunchedEffect(app){
        try{legacyMemorySelected=LocalChatRuntime.legacyMemorySelected(app)}catch(e:CancellationException){throw e}catch(_:Exception){legacyMemorySelected=false}
    }
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(5.dp)){
        AdaptiveMenuRoutes.groups.filter{showThinking||it!=AdaptiveMenuRoutes.THINKING}.forEach{id->
            val (icon,status)=when(id){
                AdaptiveMenuRoutes.ALIBABA->"alibaba-cloud-navigation" to "Incoming"
                AdaptiveMenuRoutes.CHATGPT->"chatgpt" to chatGptSyncStatus(ChatGptTrialOwner.status)
                AdaptiveMenuRoutes.FREE->"free-fallback" to ProviderStatusPalette.overview(state.providerHealth)
                AdaptiveMenuRoutes.DREAMING->"dreaming-memory" to dreamingDisplayStatus(state.memoryEnabled,legacyMemorySelected)
                else->"thinking-mode" to thinkingModeLabel(state.mode)
            }
            AdaptiveMenuRow(id,icon,status,enabled=id!=AdaptiveMenuRoutes.THINKING||!state.busy){onOpen(id)}
        }
    }
}

@Composable private fun AdaptiveMenuRow(id:String,icon:String,status:String,enabled:Boolean,onOpen:()->Unit){
    Row(Modifier.fillMaxWidth().heightIn(min=44.dp).aksaraBouncyClick(enabled=enabled,onClick=onOpen).padding(horizontal=4.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
        AksaraIcon(icon,Modifier.size(ProviderListIconSize),directAsset=true,navigationInk=true)
        val (name,qualifier)=AdaptiveMenuRoutes.identity(id)
        Row(Modifier.weight(1f),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
            AksaraText(name,size=15f,weight=650,maxLines=1,softWrap=false)
            AdaptiveQualifier(qualifier)
        }
        AksaraText(uiStatusLabel(status),size=AksaraTypeRole.STATUS.size,line=14f,weight=AksaraTypeRole.STATUS.weight,color=aiModelStatusInk(status),textAlign=androidx.compose.ui.text.style.TextAlign.End)
    }
}

/** Single process owner for user-initiated model operations. Navigation only observes it. */
internal object LocalModelOperationOwner {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    var rows by mutableStateOf<List<LocalModelUiRow>>(emptyList());private set
    var workingId by mutableStateOf("");private set
    var operation by mutableStateOf("");private set
    var error by mutableStateOf("");private set
    var job by mutableStateOf<Job?>(null);private set
    var downloadLease by mutableStateOf(0L);private set
    val progress=MutableStateFlow<Pair<Long,Long>?>(null)
    var networkWaiting by mutableStateOf(false);private set
    private fun networkAllowed(app:Application):Boolean=runCatching{
        val cm=app.getSystemService(android.net.ConnectivityManager::class.java)?:return@runCatching false
        val capabilities=cm.getNetworkCapabilities(cm.activeNetwork)?:return@runCatching false
        capabilities.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)&&!(cm.isActiveNetworkMetered&&cm.restrictBackgroundStatus==android.net.ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED)
    }.getOrDefault(false)
    private fun publishNetwork(app:Application){
        networkWaiting=!networkAllowed(app)
        val phase=if(networkWaiting)"waiting-network" else "downloading"
        if(NativeRuntimeBus.state.value.latest["model.operation"]?.status!=phase)NativeRuntimeBus.publish("model.operation",phase)
    }
    suspend fun provision(app:Application,id:String,block:suspend ()->String?){
        while(job?.isCompleted==true)yield()
        val existing=job
        if(existing!=null)check(workingId==id){"Another model operation is active"}
        val next=existing?:start(app,id,"Download",block)?:error("Model operation unavailable")
        try{
            next.join()
            check(!next.isCancelled){"Model request cancelled"}
            check(error.isBlank()){error}
            while(job===next)yield()
        }finally{if(existing==null&&!currentCoroutineContext().isActive)next.cancel()}
    }
    suspend fun refresh(app:Application){
        if(job!=null)return
        try{rows=LocalChatRuntime.models(app)}
        catch(e:CancellationException){throw e}
        catch(_:Exception){error="Model catalog unavailable"}
    }
    fun start(app:Application,id:String,action:String,block:suspend ()->String?):Job?{
        if(job!=null)return null
        workingId=id;operation=action;error="";progress.value=null;networkWaiting=false
        val next=scope.launch(start=CoroutineStart.LAZY){
            try{
                if(action=="Download"){
                    publishNetwork(app)
                    while(networkWaiting){delay(750L);publishNetwork(app)}
                    var observedNetworkLoss=false
                    val monitor=launch{while(isActive){delay(750L);publishNetwork(app);if(networkWaiting)observedNetworkLoss=true}}
                    try{
                        suspend fun attempt():String=try{block().orEmpty()}
                            catch(_:TimeoutCancellationException){"Model download timed out"}
                            catch(e:CancellationException){throw e}
                            catch(e:Exception){e.message?.take(120)?:"Model download failed"}
                        error=attempt()
                        // Retry an interrupted immutable transfer or an idempotent ML Kit pack only after network loss.
                        if(error.isNotBlank()&&(observedNetworkLoss||!networkAllowed(app))&&(id.startsWith("translation:")||error.equals("INTERRUPTED",true))){
                            while(!networkAllowed(app)){delay(750L);publishNetwork(app)}
                            publishNetwork(app);error=attempt()
                        }
                    }finally{monitor.cancel()}
                }else error=block().orEmpty()
            }
            catch(e:CancellationException){throw e}
            catch(e:Exception){error=e.message?.take(120)?: "Model operation failed"}
        }
        job=next
        NativeRuntimeBus.cancellations.register("Model",next){next.cancel()}
        NativeRuntimeBus.publish("model.operation",if(action=="Download")"downloading" else action.lowercase())
        NativeRuntimeBus.publish("model.progress","idle")
        next.invokeOnCompletion{
            scope.launch{
                if(job===next){
                    NativeRuntimeBus.cancellations.unregister("Model",next)
                    NativeRuntimeBus.publish("model.operation","idle")
                    NativeRuntimeBus.publish("model.progress","idle")
                    workingId="";operation="";progress.value=null;networkWaiting=false;job=null
                    if(action=="Download")downloadLease=0L
                    refresh(app)
                }
            }
        }
        if(action=="Download"){downloadLease=android.os.SystemClock.elapsedRealtimeNanos();ModelDownloadForegroundService.start(app,downloadLease)}
        next.start()
        return next
    }
    fun report(done:Long,total:Long){
        progress.value=done to total
        if(total>0){
            val percent=((done.toDouble()/total)*100).toInt().coerceIn(0,100).toString()
            if(NativeRuntimeBus.state.value.latest["model.progress"]?.status!=percent)NativeRuntimeBus.publish("model.progress",percent)
        }
    }
    fun cancel(){job?.cancel()}
    suspend fun cancelAndJoin(){job?.cancelAndJoin()}
}

/** One dialog for Askesis and Dreaming Memory. Each row reports its own runtime owner,
 * so an absent Askesis never reads as disabled memory and active memory never reads as an installed model. */
@Composable internal fun AskesisMemoryContent(state:ChatState){
    val app=LocalContext.current.applicationContext as Application
    val owner=LocalModelOperationOwner
    LaunchedEffect(app){owner.refresh(app)}
    val progress by owner.progress.collectAsState()
    var hybridMemory by remember{mutableStateOf(false)}
    var e5Status by remember{mutableStateOf("Checking")}
    LaunchedEffect(app,owner.workingId){
        try{hybridMemory=LocalChatRuntime.legacyMemorySelected(app)}catch(e:CancellationException){throw e}catch(_:Exception){hybridMemory=false}
        e5Status=withContext(Dispatchers.IO){e5DisplayStatus(android.os.Build.SUPPORTED_ABIS.any{it=="arm64-v8a"},
            my.aksara.nativeapp.core.embedding.E5SmallEmbeddingRuntimeFactory.installed(app))}
    }
    val model=owner.rows.firstOrNull{it.candidate.id==LocalModelUiCatalog.ASKESIS_ID}
    val working=owner.workingId==LocalModelUiCatalog.ASKESIS_ID
    val idle=!state.busy&&owner.workingId.isBlank()
    val active=uiLabel("Active","Aktif")
    val disable=uiLabel("Disable","Nyahaktif")
    val remove=uiLabel("Remove","Buang")
    var expanded by remember{mutableStateOf(false)}
    LaunchedEffect(idle){if(!idle)expanded=false}
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(5.dp)){
        AskesisStateRow("askesis",ON_DEVICE_MODEL_NAME,
            askesisDisplayStatus(model,if(working)owner.operation else "",progress,owner.networkWaiting)){
            if(working&&owner.operation=="Download")AksaraCompactControl(uiLabel("Cancel","Batal"),true,AskesisControl){owner.cancel()}
            else if(model?.available==true){
                val id=model.candidate.id
                if(model.installed)AksaraCompactControl(uiLabel("Manage","Urus"),idle,AskesisControl){expanded=!expanded}
                else AksaraCompactControl(uiLabel("Download","Muat turun"),idle,AskesisControl){
                    owner.start(app,id,"Download"){LocalChatRuntime.download(app,id,owner::report)}
                }
            }
        }
        if(expanded&&idle&&model?.available==true&&model.installed){
            // The runtime requires an explicit deactivation before files are removed.
            AksaraGlobalSelector(listOfNotNull(active,disable,remove.takeIf{!model.selected}),if(model.selected)active else disable,vertical=true){choice->
                expanded=false
                val id=model.candidate.id
                if(choice==active&&!model.selected)owner.start(app,id,"Activating"){LocalChatRuntime.activate(app,id)}
                if(choice==disable&&model.selected)owner.start(app,id,"Deactivating"){LocalChatRuntime.deactivate(app)}
                if(choice==remove&&!model.selected)owner.start(app,id,"Removing"){LocalChatRuntime.remove(app,id)}
            }
        }
        // Preserve fail-closed routing across upgrade until the owner explicitly
        // replaces the legacy selection or clears the stale marker.
        if(model?.available==true&&!model.selected&&LocalModelUiCatalog.hasSelectionMarker(app)){
            AksaraButton(uiLabel("Disable previous local model","Nyahaktif model setempat terdahulu"),{
                owner.start(app,"legacy-local","Deactivating"){LocalChatRuntime.deactivate(app)}
            },Modifier.fillMaxWidth(),height=36.dp,enabled=idle)
        }
        AskesisStateRow("dreaming-memory","Dreaming Memory",if(state.memoryEnabled)"Active" else "Off")
        AskesisStateRow("memory","E5-Small Retrieval",e5Status)
        AskesisStateRow("adaptive-routing","Hybrid Memory",if(state.memoryEnabled&&hybridMemory)"Active" else "Off")
        if(owner.error.isNotBlank())AksaraText(owner.error,size=10f,color=AksaraUnifiedGlass.secondary)
    }
}

/** Leaves the name and the status room on a 360 dp screen. */
private val AskesisControl=Modifier.width(92.dp)

@Composable private fun AskesisStateRow(icon:String,label:String,status:String,control:@Composable ()->Unit={}){
    Row(Modifier.fillMaxWidth().heightIn(min=44.dp).padding(horizontal=4.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
        AksaraIcon(icon,Modifier.size(ProviderListIconSize),directAsset=true,navigationInk=true)
        AksaraText(label,Modifier.weight(1f),size=13f,weight=550)
        AksaraText(uiStatusLabel(status),size=AksaraTypeRole.STATUS.size,line=14f,weight=AksaraTypeRole.STATUS.weight,color=aiModelStatusInk(status),textAlign=androidx.compose.ui.text.style.TextAlign.End)
        control()
    }
}

/** Shared compact qualifier for Adaptive model and routing rows. */
@Composable internal fun AdaptiveQualifier(label:String){
    AksaraGlassSurface(Modifier.widthIn(max=122.dp),radius=7.dp,role=LiquidGlassRole.Row,border=androidx.compose.ui.graphics.Color.Transparent){
        AksaraText(label,Modifier.padding(horizontal=5.dp,vertical=2.dp),size=9.5f,line=12f,weight=500,color=AksaraUnifiedGlass.secondary,maxLines=1,softWrap=false)
    }
}
