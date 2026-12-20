package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.core.network.PersonalProviderCatalog
import my.aksara.nativeapp.core.network.PersonalProviderDiscovery
import my.aksara.nativeapp.core.network.PersonalProviderVault
import my.aksara.nativeapp.core.network.ProviderTelemetry

/** Configuration surfaces only until the common inference/permission integration is verified. */
@Composable internal fun AdaptiveAccessContent(
    state:ChatState,onRefresh:()->Unit,expandedId:String,onExpandedChange:(String)->Unit,overviewScrollable:Boolean=false,onHybridInfo:(()->Unit)?=null,onMode:((String)->Unit)?=null
){
    val context=LocalContext.current.applicationContext
    val vault=remember(context){PersonalProviderVault(context)}
    val scope=rememberCoroutineScope()
    var access by remember{mutableStateOf(PersonalProviderVault.Access())}
    var tab by remember{mutableStateOf("Adaptive")}
    var accessReadable by remember{mutableStateOf(false)}
    var changing by remember{mutableStateOf(false)}
    LaunchedEffect(vault){
        try{access=withContext(Dispatchers.IO){vault.access()};tab=if(access.mode=="BYOK")"BYOK" else "Adaptive";accessReadable=true}
        catch(e:CancellationException){throw e}
        catch(_:Exception){accessReadable=false}
    }
    val pageScroll=key(tab,expandedId){rememberScrollState()}
    Column(Modifier.fillMaxWidth().then(if(overviewScrollable||tab!="Adaptive"||expandedId.isNotBlank())Modifier.verticalScroll(pageScroll) else Modifier),
        verticalArrangement=Arrangement.spacedBy(6.dp)){
        if(expandedId.isBlank()||AdaptiveMenuRoutes.isByokDetail(expandedId)){
            val modes=listOf("Adaptive","BYOK")
            AksaraModeSegments(modes,tab,!state.busy){tab=it;onExpandedChange("")}
        }
        if(expandedId.isBlank()&&tab=="Adaptive"&&access.mode=="BYOK"){
            AksaraButton(uiLabel("Use Adaptive","Guna Adaptive"),{
                changing=true
                scope.launch{
                    try{val a=PersonalProviderVault.Access();withContext(Dispatchers.IO){vault.activate(a)};access=a}
                    catch(e:CancellationException){throw e}
                    catch(_:Exception){accessReadable=false}
                    finally{changing=false}
                }
            },Modifier.fillMaxWidth(),height=34.dp,enabled=!state.busy&&!changing&&accessReadable)
        }
        if(!accessReadable&&expandedId.isBlank())AksaraText(uiLabel("Personal vault not available","Vault peribadi tidak tersedia"),size=10f,color=AksaraColors.muted)
        when {
            expandedId==AdaptiveMenuRoutes.THINKING -> {
                if(onMode!=null) ThinkingModeSelector(state.mode,!state.busy){ id ->
                    onMode(id)
                    onExpandedChange("")
                }
            }
            AdaptiveMenuRoutes.isByokDetail(expandedId) -> Unit
            AdaptiveMenuRoutes.isChatGpt(expandedId) -> ChatGptPlanContent(state.busy,expandedId,onExpandedChange)
            expandedId==AdaptiveMenuRoutes.ALIBABA -> Box(Modifier.fillMaxWidth().height(108.dp),contentAlignment=Alignment.Center){
                AksaraText(uiLabel("Incoming","Akan Datang"),size=15f,weight=600)
            }
            expandedId==AdaptiveMenuRoutes.LOCAL -> LocalModelCatalogContent(state.busy)
            expandedId==AdaptiveMenuRoutes.FREE -> ProviderHealthContent(state,onRefresh,Modifier.fillMaxWidth(),
                expandedId="",onExpandedChange={onExpandedChange(AdaptiveMenuRoutes.freeDetail(it))},showRefresh=true,showAgentic=false)
            AdaptiveMenuRoutes.isFreeDetail(expandedId) -> ProviderHealthContent(state,onRefresh,Modifier.fillMaxWidth(),
                expandedId=AdaptiveMenuRoutes.detailId(expandedId),onExpandedChange={},showRefresh=false,showAgentic=false)
            expandedId==AdaptiveMenuRoutes.AGENTIC -> ProviderHealthContent(state,onRefresh,Modifier.fillMaxWidth(),
                expandedId="opencode",onExpandedChange={},showRefresh=false)
            tab=="Adaptive"&&expandedId.isBlank() -> AdaptiveMenuContent(state,onExpandedChange)
            tab=="Adaptive"||expandedId.isNotBlank() -> ProviderHealthContent(state,onRefresh,
                Modifier.fillMaxWidth(),expandedId=expandedId,onExpandedChange=onExpandedChange,showRefresh=tab=="Adaptive")
        }
        if(tab=="BYOK"&&(expandedId.isBlank()||AdaptiveMenuRoutes.isByokDetail(expandedId))){
            key(tab){PersonalProviderContent(state.busy,tab,access,{access=it},null,showRefresh=true,
                hybridSelection=expandedId.takeIf(AdaptiveMenuRoutes::isByokDetail)?.let(AdaptiveMenuRoutes::byokProvider).orEmpty(),
                onHybridSelection={id->onExpandedChange(if(id.isBlank())"" else AdaptiveMenuRoutes.byokDetail(id))})}
        }
        if(tab=="Adaptive"&&expandedId.isBlank()&&onMode!=null){
            Row(Modifier.fillMaxWidth().heightIn(min=44.dp).aksaraBouncyClick(enabled=!state.busy){onExpandedChange(AdaptiveMenuRoutes.THINKING)}.padding(horizontal=4.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                AksaraIcon("thinking-mode",Modifier.size(ProviderListIconSize),directAsset=true,navigationInk=true)
                Row(Modifier.weight(1f),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
                    AksaraText(uiLabel("Thinking Mode","Mod Pemikiran"),size=13f,weight=550,maxLines=1,softWrap=false)
                    AdaptiveQualifier(uiLabel("Routing","Laluan"))
                }
                AksaraText(thinkingModeLabel(state.mode),size=AksaraTypeRole.STATUS.size,weight=AksaraTypeRole.STATUS.weight,color=aiModelStatusInk(thinkingModeLabel(state.mode)))
            }
        }
    }
}

@Composable private fun PersonalProviderContent(chatBusy:Boolean,tab:String,access:PersonalProviderVault.Access,onAccess:(PersonalProviderVault.Access)->Unit,builtInRefresh:(()->Unit)?,showRefresh:Boolean=true,onActivated:()->Unit={},hybridSelection:String?=null,onHybridSelection:(String)->Unit={}){
    val context=LocalContext.current.applicationContext
    val vault=remember(context){PersonalProviderVault(context)}
    val scope=rememberCoroutineScope()
    var profiles by remember{mutableStateOf<List<PersonalProviderVault.Profile>>(emptyList())}
    var localSelected by remember{mutableStateOf("")}
    val selected=hybridSelection?:localSelected
    var usageExpanded by remember(selected,tab){mutableStateOf(false)}
    var advancedExpanded by remember(selected,tab){mutableStateOf(false)}
    fun select(id:String){if(hybridSelection!=null)onHybridSelection(id)else localSelected=id}
    var secret by remember{mutableStateOf("")}
    var models by remember{mutableStateOf<List<PersonalProviderCatalog.Model>>(emptyList())}
    var model by remember{mutableStateOf("")}
    var filter by remember{mutableStateOf("")}
    var status by remember{mutableStateOf("")}
    var working by remember{mutableStateOf(false)}
    var readable by remember{mutableStateOf(false)}
    var checkedKey by remember{mutableStateOf(false)}
    var visibleCount by remember{mutableStateOf(8)}
    var budget by remember{mutableStateOf(access.outputBudget.toString())}
    var calls by remember{mutableStateOf(access.maxCalls.toString())}
    var publicResearch by remember{mutableStateOf(access.publicResearch)}
    var billingFallback by remember{mutableStateOf(if(access.provider.isBlank())true else access.billingFallback)}
    var automaticAccess by remember{mutableStateOf(access.mode=="Hybrid")}
    var confirm by remember{mutableStateOf(false)}
    val busy=chatBusy||working
    LaunchedEffect(vault){
        try{profiles=withContext(Dispatchers.IO){vault.profiles()};readable=true}
        catch(e:CancellationException){throw e}
        catch(_:Exception){status="Encrypted vault unavailable"}
    }
    LaunchedEffect(hybridSelection){if(hybridSelection!=null){secret="";models=emptyList();filter="";checkedKey=false;visibleCount=8;status="";confirm=false;model=profiles.firstOrNull{it.provider==hybridSelection}?.model.orEmpty()}}
    // Never carry a previous provider's consent or limits into a newly selected provider.
    LaunchedEffect(selected,access){
        val own=access.provider==selected&&selected.isNotBlank()
        budget=if(own)access.outputBudget.toString() else "8192"
        calls=if(own)access.maxCalls.toString() else "1"
        publicResearch=own&&access.publicResearch
        automaticAccess=own&&access.mode=="Hybrid"
        billingFallback=if(own)access.billingFallback else true
        confirm=false
    }
    // Draft keys are not rememberSaveable and are cleared on provider changes and successful save.
    fun reset(){select("");secret="";models=emptyList();model="";filter="";checkedKey=false;visibleCount=8;status="";confirm=false}
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(6.dp)){
        if(selected.isBlank()){
            (if(tab=="BYOK") PersonalProviderCatalog.providers.sortedBy{listOf("anthropic","openrouter","deepseek","groq","openai","mistral","gemini").indexOf(it.id)} else PersonalProviderCatalog.providers).forEach { p ->
                val saved=profiles.firstOrNull{it.provider==p.id}
                Row(Modifier.fillMaxWidth().heightIn(min=44.dp).aksaraBouncyClick(enabled=!busy&&readable){
                    secret="";models=emptyList();filter="";checkedKey=false;visibleCount=8;status="";confirm=false;select(p.id);model=saved?.model.orEmpty()
                }.padding(horizontal=4.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                    ProviderBrandIcon(p.id,Modifier.size(ProviderListIconSize),AksaraColors.muted,navigationInk=tab=="BYOK")
                    AksaraText(p.name,Modifier.weight(1f),size=13f,weight=550)
                    AksaraText(if(saved!=null) uiLabel("Saved","Disimpan") else uiLabel("Configure","Konfigurasi"),size=10f,weight=AksaraTypeRole.STATUS.weight,color=AksaraUnifiedGlass.secondary)
                }
            }
            if(showRefresh)AksaraButton(uiLabel("Refresh","Muat Semula"),{
                builtInRefresh?.invoke()
                working=true
                scope.launch{
                    try{profiles=withContext(Dispatchers.IO){vault.profiles()};readable=true;status=""}
                    catch(e:CancellationException){throw e}
                    catch(_:Exception){readable=false;status="Encrypted vault unavailable"}
                    finally{working=false}
                }
            },Modifier.fillMaxWidth(),height=36.dp,enabled=!busy)
        }else{
            val provider=PersonalProviderCatalog.provider(selected)
            val saved=profiles.firstOrNull{it.provider==selected}
            Row(verticalAlignment=Alignment.CenterVertically){
                ProviderBrandIcon(provider.id,Modifier.size(ProviderListIconSize),AksaraColors.muted,navigationInk=tab=="BYOK")
                Spacer(Modifier.width(6.dp))
                AksaraText(provider.name,Modifier.weight(1f),size=13f,weight=650)
            }
            PersonalProviderField("API Key",secret,{
                secret=it;models=emptyList();checkedKey=false;model="";status="";confirm=false
            },password=true,enabled=!busy)
            if(saved!=null&&secret.isBlank()){
                AksaraText(uiLabel("Saved key","Kunci disimpan"),size=10f,color=AksaraColors.muted)
                if(tab=="BYOK"&&saved.model.isNotBlank()) AksaraText(uiLabel("Model: ","Model: ")+saved.model,size=11f,color=AksaraUnifiedGlass.secondary)
            }
            AksaraButton(uiLabel("Verify Connection","Sahkan sambungan"),{
                val id=selected;val draft=secret
                working=true;status="";models=emptyList();checkedKey=false
                scope.launch{
                    try{
                        models=if(draft.isNotBlank())PersonalProviderDiscovery.models(id,draft)
                        else withContext(Dispatchers.IO){vault.credential(id)}?.useKey{PersonalProviderDiscovery.models(id,it)}
                            ?:error("No saved key")
                        checkedKey=true
                        status="Catalogue observed: "+models.size+" models. Inference not tested."
                        if(models.none{it.id==model})model=""
                    }catch(e:CancellationException){throw e}
                    catch(_:Exception){status="Connection or catalogue verification failed"}
                    finally{working=false}
                }
            },Modifier.fillMaxWidth(),height=36.dp,enabled=!busy&&readable&&(PersonalProviderCatalog.validKey(secret)||(secret.isBlank()&&saved!=null)))
            if(checkedKey){
                PersonalProviderField("Search Models",filter,{filter=it;visibleCount=8},enabled=!busy)
                val matches=models.filter{it.id.contains(filter,true)||PersonalProviderCatalog.displayName(provider.id,it.id).contains(filter,true)}
                matches.take(visibleCount).forEach{m->
                    AksaraGlassSurface(Modifier.fillMaxWidth().clickable(enabled=!busy){model=m.id},radius=10.dp,role=LiquidGlassRole.Row,
                        border=if(model==m.id)AksaraUnifiedGlass.primary else androidx.compose.ui.graphics.Color.Transparent){
                        Column(Modifier.fillMaxWidth().padding(9.dp)){
                            val display=PersonalProviderCatalog.displayName(provider.id,m.id)
                            AksaraText(display,size=11f,weight=if(model==m.id)700 else 500)
                            if(display!=m.id)AksaraText(m.id,size=9f,color=AksaraColors.muted)
                            val limits=listOfNotNull(m.contextTokens?.let{"Context: "+it},m.outputTokens?.let{"Output: "+it}).joinToString("   ")
                            if(limits.isNotBlank())AksaraText(limits,size=9f,color=AksaraColors.muted)
                        }
                    }
                }
                if(matches.size>visibleCount)AksaraButton(uiLabel("More Models","Model Tambahan"),{visibleCount+=8},Modifier.fillMaxWidth(),height=32.dp,enabled=!busy)
            }
            AksaraButton(uiLabel("Save Configuration","Simpan konfigurasi"),{
                val id=selected;val chosen=models.firstOrNull{it.id==model}?:return@AksaraButton;val draft=secret
                working=true
                scope.launch{
                    try{
                        withContext(Dispatchers.IO){
                            if(draft.isNotBlank())vault.save(id,chosen,draft)
                            else (vault.credential(id)?:error("No saved key")).useKey{vault.save(id,chosen,it)}
                        }
                        profiles=withContext(Dispatchers.IO){vault.profiles()}
                        onAccess(withContext(Dispatchers.IO){vault.access()})
                        secret="";status="Configuration saved";checkedKey=false;models=emptyList();confirm=false
                    }catch(e:CancellationException){throw e}
                    catch(_:Exception){status="Configuration not saved"}
                    finally{working=false}
                }
            },Modifier.fillMaxWidth(),height=36.dp,enabled=!busy&&checkedKey&&models.any{it.id==model})
            if(saved!=null&&secret.isBlank()&&!checkedKey){
                if(tab=="BYOK") AksaraButton(uiLabel("Usage & Balance","Penggunaan & Baki"),{usageExpanded=!usageExpanded},Modifier.fillMaxWidth(),height=36.dp,icon=if(usageExpanded)"close" else "add")
                if(tab!="BYOK"||usageExpanded){
                ProviderTelemetryContent("byok_"+selected)
                if(selected in setOf("deepseek","openrouter"))AksaraButton(uiLabel("Refresh Balance","Muat Semula Baki"),{
                    val id=selected;working=true
                    scope.launch{
                        try{val c=withContext(Dispatchers.IO){vault.credential(id)}?:error("No saved key");c.useKey{ProviderTelemetry.refreshBalance(id,it)}}
                        catch(e:CancellationException){throw e}catch(_:Exception){ProviderTelemetry.balanceUnavailable("byok_"+id)}
                        finally{working=false}
                    }
                },Modifier.fillMaxWidth(),height=32.dp,enabled=!busy)
                }
                if(access.mode=="Hybrid"&&access.provider==selected)AksaraButton(uiLabel("Revoke automatic access","Batalkan akses automatik"),{
                    working=true
                    scope.launch{
                        try{val next=PersonalProviderVault.Access();withContext(Dispatchers.IO){vault.activate(next)};onAccess(next);automaticAccess=false;status="Automatic access revoked"}
                        catch(e:CancellationException){throw e}
                        catch(_:Exception){status="Access not changed"}
                        finally{working=false}
                    }
                },Modifier.fillMaxWidth(),height=36.dp,enabled=!busy)
                if(tab=="BYOK") AksaraButton(uiLabel("Advanced Settings","Tetapan Lanjutan"),{advancedExpanded=!advancedExpanded},Modifier.fillMaxWidth(),height=36.dp,icon=if(advancedExpanded)"close" else "add")
                if(tab!="BYOK"||advancedExpanded){
                PersonalProviderField("Output token allowance",budget,{budget=it.filter(Char::isDigit).take(6);confirm=false},enabled=!busy)
                PersonalProviderField("Maximum model calls per task",calls,{calls=it.filter(Char::isDigit).take(2);confirm=false},enabled=!busy)
                AksaraButton(uiLabel("Public Research: ","Kajian Awam: ")+if(publicResearch)uiLabel("On","Aktif") else uiLabel("Off","Tidak Aktif"),{
                    publicResearch=!publicResearch;confirm=false
                },Modifier.fillMaxWidth(),height=36.dp,enabled=!busy)
                AksaraButton(uiLabel("Automatic Adaptive use: ","Penggunaan Adaptive automatik: ")+if(automaticAccess)uiLabel("On","Aktif") else uiLabel("Off","Tidak Aktif"),{
                    automaticAccess=!automaticAccess;confirm=false
                },Modifier.fillMaxWidth(),height=36.dp,enabled=!busy)
                AksaraButton(uiLabel("Fallback: ","Laluan sandaran: ")+if(billingFallback)uiLabel("On","Aktif") else uiLabel("Off","Tidak Aktif"),{
                    billingFallback=!billingFallback;confirm=false
                },Modifier.fillMaxWidth(),height=36.dp,enabled=!busy)
                }
                val allowedBudget=budget.toIntOrNull()?.takeIf{it in 1..131072}
                val allowedCalls=calls.toIntOrNull()?.takeIf{it in 1..20}
                if(confirm){
                    AksaraText(uiLabel("Selected context is sent directly to "+provider.name+". Provider charges may apply. Set a spending limit with the provider. Selected image attachments may be sent to a supported provider adapter. Other media and live tools depend on Aksara modules.","Konteks dipilih dihantar terus kepada "+provider.name+". Caj provider mungkin dikenakan. Tetapkan had perbelanjaan dengan provider. Lampiran imej dipilih mungkin dihantar melalui adapter provider yang disokong. Media dan tool lain bergantung pada modul Aksara."),size=10f,color=AksaraColors.muted)
                    if(provider.id=="openai"||provider.id=="gemini")AksaraText(uiLabel("Premium media requires an explicit /agent run premiumimage, premiumedit, premiumvideo or premiumanimate command. Generation charges are separate from text tokens; cancelling locally may not cancel billing.","Media premium memerlukan arahan eksplisit /agent run premiumimage, premiumedit, premiumvideo atau premiumanimate. Caj penjanaan berasingan daripada token teks; pembatalan tempatan mungkin tidak membatalkan caj."),size=10f,color=AksaraColors.muted)
                    if(saved.toolCalling&&(allowedCalls?:0)>=2)AksaraText(uiLabel("Explicit supported native tool requests may use one additional model call for selection, within the per-task allowance.","Permintaan tool native yang disokong secara eksplisit boleh menggunakan satu panggilan model tambahan untuk pemilihan, dalam had setiap tugasan."),size=10f,color=AksaraColors.muted)
                    if(publicResearch)AksaraText(uiLabel("Explicit public research topics may be sent to built-in Gateway search providers for evidence; synthesis uses your personal model. With Web Search on, Anthropic, Gemini or OpenAI search models may also use their own web search, billed to your key. Do not include confidential information.","Topik kajian awam eksplisit mungkin dihantar kepada provider carian Gateway untuk bukti; sintesis menggunakan model peribadi. Jika Carian Web aktif, Anthropic, Gemini atau model carian OpenAI mungkin turut guna carian web sendiri, dicaj pada kunci anda. Jangan sertakan maklumat sulit."),size=10f,color=AksaraColors.muted)
                    if(billingFallback)AksaraText(if(automaticAccess)uiLabel("Before output, HTTP 402, 429, 502, 503, 504 or connection failure or timeout may route eligible text and bounded complete non-sensitive history to Adaptive. The first request may still incur charges. Memory notes, attachments and protected context stay local.","Sebelum output, HTTP 402, 429, 502, 503, 504 atau kegagalan sambungan atau had masa boleh menghalakan teks yang layak dan sejarah lengkap tidak sensitif yang terhad kepada Adaptive. Permintaan pertama mungkin masih dikenakan caj. Nota memori, lampiran dan konteks terlindung kekal tempatan.") else uiLabel("On HTTP 402 before output, eligible text and bounded non-sensitive history may go to Adaptive. Memory notes, attachments and protected context stay local.","Pada HTTP 402 sebelum output, teks layak dan sejarah tidak sensitif terhad mungkin dihantar kepada Adaptive. Nota memori, lampiran dan konteks terlindung kekal tempatan."),size=10f,color=AksaraColors.muted)
                    if(automaticAccess)AksaraText(uiLabel("Personal calls are allowed on deep or high-effort requests; other requests use Adaptive and its existing context-sharing policy.","Panggilan peribadi dibenarkan untuk permintaan mendalam atau usaha tinggi; permintaan lain menggunakan Adaptive dan polisi perkongsian konteks sedia ada."),size=10f,color=AksaraColors.muted)
                }
                AksaraButton(if(confirm)uiLabel("Confirm","Sahkan") else if(automaticAccess)uiLabel("Use with Adaptive","Guna dengan Adaptive") else uiLabel("Use BYOK","Guna BYOK"),{
                    if(!confirm){confirm=true;return@AksaraButton}
                    val next=PersonalProviderVault.Access(if(automaticAccess)"Hybrid" else "BYOK",selected,requireNotNull(allowedBudget),requireNotNull(allowedCalls),publicResearch,billingFallback,automaticAccess&&billingFallback)
                    working=true
                    scope.launch{
                        try{withContext(Dispatchers.IO){vault.activate(next)};onAccess(next);confirm=false;status=if(next.mode=="Hybrid")"Active: Adaptive" else "Active: BYOK";onActivated()}
                        catch(e:CancellationException){throw e}
                        catch(_:Exception){status="Access not enabled"}
                        finally{working=false}
                    }
                },Modifier.fillMaxWidth(),height=36.dp,enabled=!busy&&readable&&allowedBudget!=null&&allowedCalls!=null)
            }
            if(saved!=null)AksaraButton(uiLabel("Remove Key","Buang kunci"),{
                val id=selected;working=true
                scope.launch{
                    try{profiles=withContext(Dispatchers.IO){vault.remove(id);vault.profiles()};onAccess(withContext(Dispatchers.IO){vault.access()});reset()}
                    catch(e:CancellationException){throw e}
                    catch(_:Exception){status="Key removal failed"}
                    finally{working=false}
                }
            },Modifier.fillMaxWidth(),height=36.dp,enabled=!busy)
        }
        if(status.isNotBlank())AksaraText(when(status){
            "Encrypted vault unavailable"->uiLabel("Encrypted vault unavailable","Vault terenkripsi tidak tersedia")
            "Connection or catalogue verification failed"->uiLabel("Connection or catalogue verification failed","Pengesahan sambungan atau katalog gagal")
            "Configuration saved"->uiLabel("Configuration saved","Konfigurasi disimpan")
            "Configuration not saved"->uiLabel("Configuration not saved","Konfigurasi tidak disimpan")
            "Automatic access revoked"->uiLabel("Automatic access revoked","Akses automatik dibatalkan")
            "Access not changed"->uiLabel("Access not changed","Akses tidak berubah")
            "Access not enabled"->uiLabel("Access not enabled","Akses tidak diaktifkan")
            "Key removal failed"->uiLabel("Key removal failed","Gagal membuang kunci")
            else->status
        },size=10f,color=AksaraColors.muted)
    }
}
@Composable private fun PersonalProviderField(label:String,value:String,onValue:(String)->Unit,password:Boolean=false,enabled:Boolean=true){
    ProtectSensitiveCapture(password&&value.isNotBlank())
    val requester=remember{BringIntoViewRequester()}
    var focused by remember{mutableStateOf(false)}
    val density=LocalDensity.current
    val ime=WindowInsets.ime
    val keyboardVisible by remember(ime,density){derivedStateOf{ime.getBottom(density)>0}}
    LaunchedEffect(focused,keyboardVisible){if(focused&&keyboardVisible)requester.bringIntoView()}
    if(!password)AksaraText(label,size=10f,color=AksaraColors.muted)
    AksaraGlassSurface(Modifier.fillMaxWidth().heightIn(min=38.dp),radius=10.dp){
        BasicTextField(value=value,onValueChange={onValue(it.take(if(password)4096 else 200))},
            modifier=Modifier.fillMaxWidth().bringIntoViewRequester(requester).onFocusChanged{focused=it.isFocused}.padding(9.dp),singleLine=true,enabled=enabled,
            keyboardOptions=KeyboardOptions(keyboardType=if(password)KeyboardType.Password else KeyboardType.Text),
            visualTransformation=if(password)PasswordVisualTransformation() else VisualTransformation.None,
            textStyle=TextStyle(color=liquidGlassOrdinaryTextInk(AksaraUnifiedGlass.primary),fontSize=12.sp),
            decorationBox={inner->Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.CenterStart){
                if(password&&value.isEmpty()) AksaraText(uiLabel("Enter your API key","Masukkan kunci API"),Modifier.fillMaxWidth(),size=12f,color=AksaraUnifiedGlass.secondary,textAlign=TextAlign.Center)
                inner()
            }})
    }
}


/** Uses the existing encrypted vault, key field and Liquid Glass controls; no mode or model settings. */
@Composable internal fun AdaptiveFallbackCredentialContent(provider:String,chatBusy:Boolean,onChanged:()->Unit){
    val context=LocalContext.current.applicationContext
    val vault=remember(context){PersonalProviderVault(context)}
    val api=remember{my.aksara.nativeapp.core.network.ChatApi(my.aksara.nativeapp.BuildConfig.API_ORIGIN)}
    val scope=rememberCoroutineScope()
    var saved by remember(provider){mutableStateOf(false)}
    var readable by remember(provider){mutableStateOf(false)}
    var editing by remember(provider){mutableStateOf(false)}
    var secret by remember(provider){mutableStateOf("")}
    var account by remember(provider){mutableStateOf("")}
    var freeTier by remember(provider){mutableStateOf(false)}
    var verified by remember(provider){mutableStateOf(false)}
    var working by remember(provider){mutableStateOf(false)}
    var status by remember(provider){mutableStateOf("")}
    val busy=chatBusy||working
    LaunchedEffect(vault,provider){
        try{saved=withContext(Dispatchers.IO){provider in vault.adaptiveRevisions()};readable=true}
        catch(e:CancellationException){throw e}
        catch(_:Exception){status="Vault unavailable"}
    }
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(6.dp)){
        if(saved)AksaraText(uiLabel("Personal key configured","Kunci peribadi dikonfigurasi"),size=10f,color=AksaraColors.muted)
        AksaraButton(uiLabel("Change API Key","Tukar API Key"),{
            editing=!editing;secret="";account="";freeTier=false;verified=false;status=""
        },Modifier.fillMaxWidth(),height=36.dp,enabled=!busy&&readable)
        if(editing){
            PersonalProviderField("API Key",secret,{secret=it;verified=false;status=""},password=true,enabled=!busy)
            if(provider=="workers_ai")PersonalProviderField("Cloudflare Account ID",account,{account=it;verified=false;status=""},enabled=!busy)
            if(provider=="groq")AksaraButton(uiLabel("Free-tier account: ","Akaun pelan percuma: ")+if(freeTier)uiLabel("Confirmed","Disahkan") else uiLabel("Confirm","Sahkan"),{
                freeTier=!freeTier;verified=false;status=""
            },Modifier.fillMaxWidth(),height=36.dp,enabled=!busy)
            AksaraText(uiLabel("Your key is encrypted on this device and sent securely to Aksara Native Gateway for this provider. Adaptive Routing stays automatic. Provider quotas and charges may apply. Verify Connection sends a small test request.","Kunci anda dienkripsi pada peranti dan dihantar secara selamat ke Aksara Native Gateway untuk provider ini. Adaptive Routing kekal automatik. Kuota dan caj provider mungkin dikenakan. Sahkan sambungan menghantar permintaan ujian kecil."),size=10f,color=AksaraColors.muted)
            val valid=my.aksara.nativeapp.core.network.AdaptiveCredentialProviders.valid(provider,secret,account)&&(provider!="groq"||freeTier)
            AksaraButton(uiLabel("Verify Connection","Sahkan sambungan"),{
                val key=secret;val accountId=account
                working=true;verified=false;status=""
                scope.launch{
                    try{
                        val result=api.withAdaptiveDraft(provider,key,accountId).post(my.aksara.nativeapp.core.network.BackendRoutes.CHAT,
                            org.json.JSONObject().put("providerStatus",true).put("probe",true).put("probeProvider",provider))
                        val rows=result.getJSONArray("providers")
                        val row=(0 until rows.length()).map{rows.getJSONObject(it)}.first{it.optString("id")==provider}
                        verified=result.optInt("adaptiveCredentialRevision")==1&&result.optString("probeStatus")=="completed"&&
                            row.optString("credentialRevision").let{it.isNotBlank()&&it!="default"}&&row.optInt("http") in 200..299&&row.optString("status") in setOf("ready","online")
                        status=if(verified)"Verified" else "Verification failed or unavailable"
                    }catch(e:CancellationException){throw e}
                    catch(_:Exception){status="Verification failed or unavailable"}
                    finally{working=false}
                }
            },Modifier.fillMaxWidth(),height=36.dp,enabled=!busy&&valid)
            AksaraButton(uiLabel("Save Key","Simpan kunci"),{
                val key=secret;val accountId=account
                working=true
                scope.launch{
                    try{
                        withContext(Dispatchers.IO){vault.saveAdaptive(provider,key,accountId)}
                        saved=true;secret="";account="";verified=false;editing=false;status="Key saved";onChanged()
                    }catch(e:CancellationException){throw e}
                    catch(_:Exception){status="Key not saved"}
                    finally{working=false}
                }
            },Modifier.fillMaxWidth(),height=36.dp,enabled=!busy&&readable&&valid&&verified)
        }
        if(saved)AksaraButton(uiLabel("Remove Key","Buang kunci"),{
            working=true
            scope.launch{
                try{
                    withContext(Dispatchers.IO){vault.removeAdaptive(provider)}
                    saved=false;secret="";account="";verified=false;editing=false;status="Default route restored";onChanged()
                }catch(e:CancellationException){throw e}
                catch(_:Exception){status="Key removal failed"}
                finally{working=false}
            }
        },Modifier.fillMaxWidth(),height=36.dp,enabled=!busy&&readable)
        if(status.isNotBlank())AksaraText(when(status){
            "Vault unavailable"->uiLabel("Encrypted vault unavailable","Vault terenkripsi tidak tersedia")
            "Verified"->uiLabel("Connection verified","Sambungan disahkan")
            "Verification failed or unavailable"->uiLabel("Verification failed or unavailable","Pengesahan gagal atau tidak tersedia")
            "Key saved"->uiLabel("Key saved · connection status refreshing","Kunci disimpan · status sambungan dimuat semula")
            "Key not saved"->uiLabel("Key not saved","Kunci tidak disimpan")
            "Default route restored"->uiLabel("Default credential route restored","Laluan kelayakan lalai dipulihkan")
            else->uiLabel("Key removal failed","Gagal membuang kunci")
        },size=10f,color=AksaraColors.muted)
    }
}
