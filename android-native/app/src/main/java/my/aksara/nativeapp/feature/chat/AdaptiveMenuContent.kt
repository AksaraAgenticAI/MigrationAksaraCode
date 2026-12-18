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
    const val LOCAL="adaptive-llm"
    const val THINKING="adaptive-thinking"
    const val FREE="adaptive-free"
    const val AGENTIC="adaptive-agentic"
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
    val groups=listOf(CHATGPT,ALIBABA,AGENTIC,FREE,LOCAL,DREAMING)
    fun identity(id:String):Pair<String,String> = when(id){CHATGPT->"ChatGPT" to "Codex";ALIBABA->"Alibaba" to "Cloud";FREE->"Aksara" to "Free Fallback";LOCAL->"Aksara" to "On-Device LLM";DREAMING->"Aksara" to "Dreaming Memory";AGENTIC->"Agentic" to "Cortex Engine";else->requireNotNull(title(id)) to ""}
    fun freeDetail(id:String)=DETAIL+id
    fun isFreeDetail(id:String)=id.startsWith(DETAIL)
    fun detailId(id:String)=id.removePrefix(DETAIL)
    fun parent(id:String)=when{isHybridDetail(id)->HYBRID_PROVIDERS;isFreeDetail(id)->FREE;id==CHATGPT_ACCOUNTS||id==CHATGPT_DIAGNOSTICS->CHATGPT;else->""}
    fun title(id:String):String?=when(id){
        CHATGPT,CHATGPT_ACCOUNTS,CHATGPT_DIAGNOSTICS->"ChatGPT Codex"
        ALIBABA->"Alibaba Cloud"
        LOCAL->"On-Device LLM"
        DREAMING->"Aksara Dreaming Memory"
        THINKING->"Thinking Mode"
        FREE->"Aksara Free Fallback"
        AGENTIC->"Agentic Cortex Engine"
        else->if(isByokDetail(id))my.aksara.nativeapp.core.network.PersonalProviderCatalog.providers.firstOrNull{it.id==byokProvider(id)}?.name?:"AI Models" else if(isFreeDetail(id))ProviderIdentity.of(detailId(id))?.name?:detailId(id) else null
    }
}

@Composable internal fun AdaptiveAsset(drawable:Int,modifier:Modifier=Modifier.size(ProviderListIconSize)){
    Image(painterResource(drawable),contentDescription=null,modifier=modifier,contentScale=ContentScale.Fit)
}

internal fun dreamingDisplayStatus(memoryEnabled:Boolean,legacyMemorySelected:Boolean):String =
    if(!memoryEnabled)"Off" else if(legacyMemorySelected)"Hybrid" else "Active"

// Askesis remains an explicit, on-device evaluation with no automatic activation.
internal const val ON_DEVICE_MODEL_NAME="Askesis"
internal const val ON_DEVICE_MODEL_STATUS="Evaluating"

// Model directory status uses secondary typography, not a separate rainbow palette.
internal fun aiModelStatusInk(label:String):androidx.compose.ui.graphics.Color =
    if(label.trim().lowercase(java.util.Locale.ROOT) in setOf("failed","error","auth error","offline","misconfigured","backend unreachable","runtime / dependency failure","timeout","rate limited","cooldown","install interrupted","interrupted","installed · degraded"))
        AksaraSemanticColour.status(label) else AksaraUnifiedGlass.secondary

@Composable internal fun AdaptiveMenuContent(state:ChatState,onOpen:(String)->Unit){
    val app=LocalContext.current.applicationContext as Application
    var legacyMemorySelected by remember{mutableStateOf(false)}
    LaunchedEffect(app){
        try{legacyMemorySelected=LocalChatRuntime.legacyMemorySelected(app)}catch(e:CancellationException){throw e}catch(_:Exception){legacyMemorySelected=false}
    }
    val agents=rememberAgentHealth(true,poll=false).toList()
    val installed=agents.count{it in setOf("Installed","Verified","Installed (last inference passed)")}
    val verifiedFree=state.providerHealth?.providers?.count{it.id in ProviderConnectionStatus.expected&&it.status=="online"}
    val readyFree=state.providerHealth?.providers?.count{it.id in ProviderConnectionStatus.expected&&it.status=="ready"}
    val localStatus=ON_DEVICE_MODEL_STATUS
    val agentStatus=when{installed==2->"Installed";installed==1->"Partially Ready · 1/2";agents.any{it=="Checking"}->"Checking";agents.any{it=="Setup Required"}->"Setup required";agents.any{it=="Interrupted"}->"Interrupted";agents.all{it=="Not Installed"}->"Not installed";else->"Unverified"}
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(5.dp)){
        AdaptiveMenuRoutes.groups.forEach{id->
            Row(Modifier.fillMaxWidth().heightIn(min=44.dp).then(if(id==AdaptiveMenuRoutes.DREAMING)Modifier else Modifier.aksaraBouncyClick{onOpen(id)}).padding(horizontal=4.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                when(id){
                    AdaptiveMenuRoutes.CHATGPT->AksaraIcon("chatgpt",Modifier.size(ProviderListIconSize),directAsset=true,navigationInk=true)
                    AdaptiveMenuRoutes.ALIBABA->AksaraIcon("alibaba-cloud-navigation",Modifier.size(ProviderListIconSize),directAsset=true,navigationInk=true)
                    AdaptiveMenuRoutes.LOCAL->AksaraIcon("on-device-llm",Modifier.size(ProviderListIconSize),directAsset=true,navigationInk=true)
                    AdaptiveMenuRoutes.FREE->AksaraIcon("free-fallback",Modifier.size(ProviderListIconSize),directAsset=true,navigationInk=true)
                    AdaptiveMenuRoutes.DREAMING->AksaraIcon("dreaming-memory",Modifier.size(ProviderListIconSize),directAsset=true,navigationInk=true)
                    else->AksaraIcon("cortex",Modifier.size(ProviderListIconSize),directAsset=true,navigationInk=true)
                }
                val (name,qualifier)=AdaptiveMenuRoutes.identity(id)
                Row(Modifier.weight(1f),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
                    AksaraText(name,size=15f,weight=650,maxLines=1,softWrap=false)
                    AdaptiveQualifier(qualifier)
                }
                val providerStatus=when(id){AdaptiveMenuRoutes.CHATGPT->chatGptSyncStatus(ChatGptTrialOwner.status);AdaptiveMenuRoutes.ALIBABA->"Incoming";AdaptiveMenuRoutes.LOCAL->localStatus;AdaptiveMenuRoutes.DREAMING->dreamingDisplayStatus(state.memoryEnabled,legacyMemorySelected);AdaptiveMenuRoutes.FREE->when{verifiedFree==null->"Unverified";verifiedFree>0->"$verifiedFree online";(readyFree?:0)>0->"$readyFree ready";else->"Unverified"};else->agentStatus}
                val statusColour=aiModelStatusInk(providerStatus)
                AksaraText(uiStatusLabel(providerStatus),size=AksaraTypeRole.STATUS.size,line=14f,weight=AksaraTypeRole.STATUS.weight,color=statusColour,textAlign=androidx.compose.ui.text.style.TextAlign.End)
            }
        }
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

/** Research-only model directory; never pretend an evaluated artifact is installed. */
@Composable internal fun LocalModelCatalogContent(chatBusy:Boolean){
    val app=LocalContext.current.applicationContext as Application
    val owner=LocalModelOperationOwner
    LaunchedEffect(app){owner.refresh(app)}
    val model=owner.rows.firstOrNull{it.candidate.id==LocalModelUiCatalog.ASKESIS_ID}
    val idle=!chatBusy&&owner.workingId.isBlank()
    val active=uiLabel("Active","Aktif")
    val disable=uiLabel("Disable","Nyahaktif")
    var expanded by remember{mutableStateOf(false)}
    LaunchedEffect(idle){if(!idle)expanded=false}
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(5.dp)){
        Row(Modifier.fillMaxWidth().heightIn(min=54.dp).padding(horizontal=4.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
            AksaraIcon("askesis",Modifier.size(ProviderListIconSize),directAsset=true,navigationInk=true)
            Column(Modifier.weight(1f)){
                AksaraText(ON_DEVICE_MODEL_NAME,size=13f,weight=550)
                AksaraText(uiStatusLabel(ON_DEVICE_MODEL_STATUS),size=AksaraTypeRole.STATUS.size,
                    weight=AksaraTypeRole.STATUS.weight,color=aiModelStatusInk(ON_DEVICE_MODEL_STATUS))
            }
            if(model?.available==true){
                val id=model.candidate.id
                if(model.installed)AksaraCompactControl(if(model.selected)active else disable,idle){expanded=!expanded}
                else AksaraCompactControl(uiLabel("Download","Muat turun"),idle){
                    owner.start(app,id,"Download"){LocalChatRuntime.download(app,id,owner::report)}
                }
            }
        }
        if(expanded&&idle&&model?.available==true&&model.installed){
            AksaraGlobalSelector(listOf(active,disable),if(model.selected)active else disable,vertical=true){choice->
                expanded=false
                if(choice==active&&!model.selected)
                    owner.start(app,model.candidate.id,"Activating"){LocalChatRuntime.activate(app,model.candidate.id)}
                if(choice==disable&&model.selected)
                    owner.start(app,model.candidate.id,"Deactivating"){LocalChatRuntime.deactivate(app)}
            }
        }
        // Preserve fail-closed routing across upgrade until the owner explicitly
        // replaces the legacy selection or clears the stale marker.
        if(model?.available==true&&!model.selected&&LocalModelUiCatalog.hasSelectionMarker(app)){
            AksaraButton(uiLabel("Disable previous local model","Nyahaktif model setempat terdahulu"),{
                owner.start(app,"legacy-local","Deactivating"){LocalChatRuntime.deactivate(app)}
            },Modifier.fillMaxWidth(),height=36.dp,enabled=idle)
        }
        if(owner.workingId==model?.candidate?.id&&owner.operation=="Download"){
            val transfer by owner.progress.collectAsState()
            val progress=transfer
            val status=when{
                owner.networkWaiting->uiLabel("Waiting for network","Menunggu rangkaian")
                progress!=null&&progress.second>0->"${(progress.first*100/progress.second).coerceIn(0,100)}%"
                else->uiLabel("Downloading","Memuat turun")
            }
            AksaraText(status,size=10f,color=AksaraUnifiedGlass.secondary)
        }
        if(owner.error.isNotBlank())AksaraText(owner.error,size=10f,color=AksaraUnifiedGlass.secondary)
    }
}

/** Shared compact qualifier for Adaptive model and routing rows. */
@Composable internal fun AdaptiveQualifier(label:String){
    AksaraGlassSurface(Modifier.widthIn(max=122.dp),radius=7.dp,role=LiquidGlassRole.Row,border=androidx.compose.ui.graphics.Color.Transparent){
        AksaraText(label,Modifier.padding(horizontal=5.dp,vertical=2.dp),size=9.5f,line=12f,weight=500,color=AksaraUnifiedGlass.secondary,maxLines=1,softWrap=false)
    }
}
