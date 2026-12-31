package my.aksara.nativeapp.feature.chat

import android.app.Application
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.*
import kotlinx.coroutines.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

internal object AdaptiveMenuRoutes {
    const val ILMU="adaptive-ilmu"
    const val THINKING="adaptive-thinking"
    const val FREE="adaptive-free"
    /** The owner's own provider keys, opened from Free Fallback. */
    const val BYOK="adaptive-byok"
    private const val BYOK_DETAIL="byok-provider:"
    fun byokDetail(id:String)=BYOK_DETAIL+id
    fun isByokDetail(id:String)=id.startsWith(BYOK_DETAIL)
    fun byokProvider(id:String)=id.removePrefix(BYOK_DETAIL)
    private const val DETAIL="adaptive-free:"
    const val ASKESIS="adaptive-askesis"
    const val E5="adaptive-e5"
    /** Visual order only. Routing precedence is decided per request, never by this list. */
    val groups=listOf(ILMU,FREE,ASKESIS,E5)
    /** A row's name and the smaller grey words after it on the same line. Thinking Mode shows the chosen mode there. */
    fun identity(id:String):Pair<String,String> = when(id){
        ILMU->"ILMU" to "YTL AI Labs"
        FREE->"Aksara" to "Free Fallback"
        ASKESIS->"Askesis" to "On-Device LLM"
        E5->"E5-Small" to "Semantic Retrieval"
        else->requireNotNull(title(id)) to ""
    }
    fun freeDetail(id:String)=DETAIL+id
    fun isFreeDetail(id:String)=id.startsWith(DETAIL)
    fun detailId(id:String)=id.removePrefix(DETAIL)
    fun parent(id:String)=when{isByokDetail(id)->BYOK;isFreeDetail(id)||id==BYOK->FREE;else->""}
    fun title(id:String):String?=when(id){
        ILMU->"ILMU"
        BYOK->"BYOK"
        ASKESIS->"Askesis"
        E5->"E5-Small"
        THINKING->"Thinking Mode"
        FREE->"Aksara Free Fallback"
        else->if(isByokDetail(id))my.aksara.nativeapp.core.network.PersonalProviderCatalog.providers.firstOrNull{it.id==byokProvider(id)}?.name?:"AI Models" else if(isFreeDetail(id))ProviderIdentity.of(detailId(id))?.name?:detailId(id) else null
    }
}

/** Shared BYOK catalogue refresh signal; no provider credentials or inference are sent. */
@Stable internal class ByokCheck {
    var revision by mutableIntStateOf(0);private set
    fun again(){revision++}
}

/** The one refresh control of a model directory page, in its header. */
internal fun adaptiveRefresh(page:String,state:ChatState,ilmu:IlmuCheck,onProviders:()->Unit,byok:ByokCheck):(()->Unit)? = when(page){
    AdaptiveMenuRoutes.ILMU->ilmu::again
    AdaptiveMenuRoutes.FREE->{{if(!state.providerRefreshing)onProviders()}}
    AdaptiveMenuRoutes.BYOK->if(state.busy)null else byok::again
    else->null
}

internal fun dreamingDisplayStatus(memoryEnabled:Boolean):String = if(memoryEnabled)"Active" else "Off"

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

/** The Download control already says the model is not installed; every other state is spelled out. */
internal fun askesisRowStatus(status:String):String=if(status=="Not Installed")"" else status

/** E5 is built in and memory uses it by itself, so it is Active once unpacked (owner decision 2026-12-24). It is independent of Askesis. */
internal fun e5DisplayStatus(supported:Boolean,installed:Boolean):String =
    if(!supported)"Unavailable" else if(installed)"Active" else "On Demand"

// Model directory status uses secondary typography, not a separate rainbow palette.
internal fun aiModelStatusInk(label:String):androidx.compose.ui.graphics.Color =
    if(label.trim().lowercase(java.util.Locale.ROOT) in setOf("failed","error","auth error","offline","misconfigured","backend unreachable","runtime / dependency failure","timeout","rate limited","cooldown","install interrupted","interrupted","installed · degraded"))
        AksaraSemanticColour.status(label) else AksaraUnifiedGlass.secondary

/** Four rows of one line each: a name and smaller grey words after it. How each one stands is on its own page. */
@Composable internal fun AdaptiveMenuContent(state:ChatState,showThinking:Boolean,onOpen:(String)->Unit){
    AksaraSettingsCluster {
        (AdaptiveMenuRoutes.groups+listOfNotNull(AdaptiveMenuRoutes.THINKING.takeIf{showThinking})).forEach{id->
            val icon=when(id){
                AdaptiveMenuRoutes.ILMU->"ilmu"
                AdaptiveMenuRoutes.FREE->"free-fallback"
                AdaptiveMenuRoutes.ASKESIS->"askesis"
                AdaptiveMenuRoutes.E5->"memory"
                else->"thinking-mode"
            }
            val (name,detail)=AdaptiveMenuRoutes.identity(id)
            ProviderRow(name,if(id==AdaptiveMenuRoutes.THINKING)thinkingModeLabel(state.mode) else detail,inline=true,
                modifier=Modifier.aksaraBouncyClick(enabled=id!=AdaptiveMenuRoutes.THINKING||!state.busy){onOpen(id)}){
                AksaraIcon(icon,Modifier.size(ProviderListIconSize),directAsset=true,navigationInk=true)
            }
        }
    }
}

/** The shared row of the AI Models pages: a provider's own mark, its name and one quiet line, or [inline] quiet words after the name. */
@Composable internal fun ProviderRow(name:String,note:String,noteColor:androidx.compose.ui.graphics.Color=AksaraUnifiedGlass.secondary,modifier:Modifier=Modifier,trailing:(@Composable ()->Unit)?=null,inline:Boolean=false,icon:@Composable ()->Unit){
    Row(modifier.fillMaxWidth().heightIn(min=50.dp).padding(vertical=6.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(13.dp)){
        Box(Modifier.size(24.dp),contentAlignment=Alignment.Center){icon()}
        if(inline)Row(Modifier.weight(1f),horizontalArrangement=Arrangement.spacedBy(6.dp)){
            AksaraText(name,Modifier.alignByBaseline(),size=15f,line=20f,weight=600,maxLines=1)
            // Grey in every theme; the shared secondary ink is white on Dark and Liquid Glass.
            if(note.isNotBlank())AksaraText(note,Modifier.weight(1f,fill=false).alignByBaseline(),size=12f,line=17f,weight=AksaraTypeRole.STATUS.weight,
                color=uiTextColor(AksaraUnifiedGlass.primary).copy(alpha=.7f),maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }else Column(Modifier.weight(1f)){
            AksaraText(name,size=15f,line=20f,weight=600,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            if(note.isNotBlank())AksaraText(note,size=12f,line=17f,weight=AksaraTypeRole.STATUS.weight,color=noteColor)
        }
        if(trailing!=null)Box(Modifier.widthIn(max=116.dp)){trailing()}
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
    private fun publishNetwork(allowed:Boolean){
        networkWaiting=!allowed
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
                    val allowed=MutableStateFlow<Boolean?>(null)
                    var networkLost=false
                    val monitor=launch{my.aksara.nativeapp.core.network.DeviceNetwork.downloadable(app).collect{
                        publishNetwork(it);if(!it)networkLost=true;allowed.value=it}}
                    try{
                        allowed.first{it==true};networkLost=false
                        suspend fun attempt():String=try{block().orEmpty()}
                            catch(_:TimeoutCancellationException){"Model download timed out"}
                            catch(e:CancellationException){throw e}
                            catch(e:Exception){e.message?.take(120)?:"Model download failed"}
                        error=attempt()
                        // Retry an interrupted immutable transfer or an idempotent language pack only after network loss.
                        // The transfer can notice the loss a moment before the system reports it.
                        if(error.isNotBlank()&&(id.startsWith("translation:")||error.equals("INTERRUPTED",true))&&
                            (networkLost||withTimeoutOrNull(2_000L){allowed.first{it!=true}}!=null)){
                            allowed.first{it==true};error=attempt()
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
        if(action=="Download"){downloadLease=android.os.SystemClock.elapsedRealtimeNanos();ModelDownloadForegroundService.start(app,downloadLease);my.aksara.nativeapp.AksaraPermissions.offerNotifications(app)}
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

/** Askesis has its own model-management page. Dreaming Memory and E5 keep their existing runtime owners. */
@Composable internal fun AskesisContent(state:ChatState){
    val app=LocalContext.current.applicationContext as Application
    val owner=LocalModelOperationOwner
    LaunchedEffect(app){owner.refresh(app)}
    val progress by owner.progress.collectAsState()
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
            askesisRowStatus(askesisDisplayStatus(model,if(working)owner.operation else "",progress,owner.networkWaiting))){
            if(working&&owner.operation=="Download")AksaraCompactControl(uiLabel("Cancel","Batal"),true){owner.cancel()}
            else if(model?.available==true){
                val id=model.candidate.id
                if(model.installed)AksaraCompactControl(uiLabel("Manage","Urus"),idle){expanded=!expanded}
                else AksaraCompactControl(uiLabel("Download","Muat turun"),idle){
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
        if(owner.error.isNotBlank())AksaraText(owner.error,size=10f,color=AksaraUnifiedGlass.secondary)
    }
}

@Composable private fun AskesisStateRow(icon:String,label:String,status:String,control:(@Composable ()->Unit)?=null)=
    ProviderRow(label,if(status.isEmpty())"135M Instruct" else "135M Instruct · "+uiStatusLabel(status),aiModelStatusInk(status),trailing=control){AksaraIcon(icon,Modifier.size(ProviderListIconSize),directAsset=true,navigationInk=true)}

/** Read-only status exactly as before; opening the page does not load or modify E5. */
@Composable internal fun E5RetrievalContent(){
    val app=LocalContext.current.applicationContext as Application
    var status by remember(app){mutableStateOf("Checking")}
    LaunchedEffect(app){
        status=withContext(Dispatchers.IO){e5DisplayStatus(android.os.Build.SUPPORTED_ABIS.any{it=="arm64-v8a"},
            my.aksara.nativeapp.core.embedding.E5SmallEmbeddingRuntimeFactory.installed(app))}
    }
    ProviderRow("E5-Small Retrieval","",trailing={
        AksaraText(uiStatusLabel(status),size=12f,line=17f,weight=AksaraTypeRole.STATUS.weight,color=aiModelStatusInk(status))
    }){AksaraIcon("memory",Modifier.size(ProviderListIconSize),directAsset=true,navigationInk=true)}
}
