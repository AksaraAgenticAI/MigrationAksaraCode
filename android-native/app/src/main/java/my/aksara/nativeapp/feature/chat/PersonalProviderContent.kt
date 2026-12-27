package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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

/** The AI Models pages: four rows, and behind them everything about each. */
@Composable internal fun AdaptiveAccessContent(
    state:ChatState,onRefresh:()->Unit,expandedId:String,onExpandedChange:(String)->Unit,overviewScrollable:Boolean=false,onMode:((String)->Unit)?=null
){
    Column(Modifier.fillMaxWidth().then(if(overviewScrollable||expandedId.isNotBlank())Modifier.verticalScroll(key(expandedId){rememberScrollState()}) else Modifier),
        verticalArrangement=Arrangement.spacedBy(AksaraSpacing.pageGroupGap)){
        when {
            expandedId==AdaptiveMenuRoutes.THINKING -> {
                if(onMode!=null) ThinkingModeSelector(state.mode,!state.busy){ id ->
                    onMode(id)
                    onExpandedChange("")
                }
            }
            expandedId==AdaptiveMenuRoutes.ILMU -> ProviderPage{IlmuContent(state.busy)}
            expandedId==AdaptiveMenuRoutes.DREAMING -> ProviderPage{AskesisMemoryContent(state)}
            expandedId==AdaptiveMenuRoutes.FREE -> {
                ProviderHealthContent(state,onRefresh,Modifier.fillMaxWidth(),
                    expandedId="",onExpandedChange={onExpandedChange(AdaptiveMenuRoutes.freeDetail(it))},showRefresh=true)
                AksaraSettingsCluster{AksaraSettingsLine("BYOK","key",null,Modifier.aksaraBouncyClick{onExpandedChange(AdaptiveMenuRoutes.BYOK)},true)}
            }
            AdaptiveMenuRoutes.isFreeDetail(expandedId) -> ProviderPage{ProviderHealthContent(state,onRefresh,Modifier.fillMaxWidth(),
                expandedId=AdaptiveMenuRoutes.detailId(expandedId),onExpandedChange={},showRefresh=false)}
            expandedId==AdaptiveMenuRoutes.BYOK||AdaptiveMenuRoutes.isByokDetail(expandedId) ->
                PersonalAccessContent(state.busy,if(expandedId==AdaptiveMenuRoutes.BYOK)"" else AdaptiveMenuRoutes.byokProvider(expandedId)){id->
                    onExpandedChange(if(id.isBlank())AdaptiveMenuRoutes.BYOK else AdaptiveMenuRoutes.byokDetail(id))}
            else -> AdaptiveMenuContent(state,showThinking=onMode!=null,onOpen=onExpandedChange)
        }
    }
}

/** The owner's own keys, and the way back to Adaptive while one of them answers instead. */
@Composable private fun PersonalAccessContent(busy:Boolean,provider:String,onProvider:(String)->Unit){
    val context=LocalContext.current.applicationContext
    val vault=remember(context){PersonalProviderVault(context)}
    val scope=rememberCoroutineScope()
    var access by remember{mutableStateOf(PersonalProviderVault.Access())}
    var readable by remember{mutableStateOf(true)}
    var changing by remember{mutableStateOf(false)}
    LaunchedEffect(vault){
        try{access=withContext(Dispatchers.IO){vault.access()}}
        catch(e:CancellationException){throw e}
        catch(_:Exception){readable=false}
    }
    if(provider.isBlank()&&access.mode=="BYOK")AksaraButton(uiLabel("Use Adaptive","Guna Adaptive"),{
        changing=true
        scope.launch{
            try{val a=PersonalProviderVault.Access();withContext(Dispatchers.IO){vault.activate(a)};access=a}
            catch(e:CancellationException){throw e}
            catch(_:Exception){readable=false}
            finally{changing=false}
        }
    },Modifier.fillMaxWidth(),height=50.dp,size=14f,enabled=!busy&&!changing&&readable)
    if(!readable)AksaraText(uiLabel("Personal vault not available","Vault peribadi tidak tersedia"),Modifier.padding(horizontal=16.dp),size=13f,line=18f,color=AksaraUnifiedGlass.secondary)
    PersonalProviderContent(busy,access,{access=it},provider,onProvider)
}

/** Everything about one provider on one piece of glass. */
@Composable private fun ProviderPage(content:@Composable ColumnScope.()->Unit)=
    AksaraSettingsCluster(readable=true){Column(Modifier.fillMaxWidth().padding(vertical=10.dp),verticalArrangement=Arrangement.spacedBy(8.dp),content=content)}

@Composable private fun PersonalProviderContent(chatBusy:Boolean,access:PersonalProviderVault.Access,onAccess:(PersonalProviderVault.Access)->Unit,selected:String,select:(String)->Unit){
    val context=LocalContext.current.applicationContext
    val vault=remember(context){PersonalProviderVault(context)}
    val scope=rememberCoroutineScope()
    var profiles by remember{mutableStateOf<List<PersonalProviderVault.Profile>>(emptyList())}
    var usageExpanded by remember(selected){mutableStateOf(false)}
    var advancedExpanded by remember(selected){mutableStateOf(false)}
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
    LaunchedEffect(selected){secret="";models=emptyList();filter="";checkedKey=false;visibleCount=8;status="";confirm=false;model=profiles.firstOrNull{it.provider==selected}?.model.orEmpty()}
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
    if(selected.isBlank()){
        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(AksaraSpacing.pageGroupGap)){
            AksaraSettingsCluster {
                // The row itself opens the provider; a line appears only once a key is kept.
                PersonalProviderCatalog.providers.sortedBy{listOf("anthropic","openrouter","deepseek","groq","openai","mistral","gemini").indexOf(it.id)}.forEach { p ->
                    val saved=profiles.firstOrNull{it.provider==p.id}
                    ProviderRow(p.name,if(saved!=null)uiLabel("Key saved","Kunci disimpan") else "",modifier=Modifier.aksaraBouncyClick(enabled=!busy&&readable){
                        secret="";models=emptyList();filter="";checkedKey=false;visibleCount=8;status="";confirm=false;select(p.id);model=saved?.model.orEmpty()
                    }){ProviderBrandIcon(p.id,Modifier.size(ProviderListIconSize),AksaraColors.muted,navigationInk=true)}
                }
            }
            AksaraSettingsCluster { AksaraSettingsLine(uiLabel("Refresh","Muat Semula"),"refresh",null,Modifier.aksaraBouncyClick(enabled=!busy){
                working=true
                scope.launch{
                    try{profiles=withContext(Dispatchers.IO){vault.profiles()};readable=true;status=""}
                    catch(e:CancellationException){throw e}
                    catch(_:Exception){readable=false;status="Encrypted vault unavailable"}
                    finally{working=false}
                }
            },!busy) }
            if(status.isNotBlank())AksaraText(status,Modifier.padding(horizontal=16.dp),size=13f,line=18f)
        }
    } else ProviderPage {
        run {
            val provider=PersonalProviderCatalog.provider(selected)
            val saved=profiles.firstOrNull{it.provider==selected}
            Row(verticalAlignment=Alignment.CenterVertically){
                ProviderBrandIcon(provider.id,Modifier.size(ProviderListIconSize),AksaraColors.muted,navigationInk=true)
                Spacer(Modifier.width(6.dp))
                AksaraText(provider.name,Modifier.weight(1f),size=13f,weight=650)
            }
            PersonalProviderField("API Key",secret,{
                secret=it;models=emptyList();checkedKey=false;model="";status="";confirm=false
            },password=true,enabled=!busy)
            if(saved!=null&&secret.isBlank()){
                AksaraText(uiLabel("Saved key","Kunci disimpan"),size=10f,color=AksaraColors.muted)
                if(saved.model.isNotBlank()) AksaraText(uiLabel("Model: ","Model: ")+saved.model,size=11f,color=AksaraUnifiedGlass.secondary)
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
                            if(display!=m.id)AksaraText(m.id,size=10f,color=AksaraColors.muted)
                            val limits=listOfNotNull(m.contextTokens?.let{"Context: "+it},m.outputTokens?.let{"Output: "+it}).joinToString("   ")
                            if(limits.isNotBlank())AksaraText(limits,size=10f,color=AksaraColors.muted)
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
                AksaraButton(uiLabel("Usage & Balance","Penggunaan & Baki"),{usageExpanded=!usageExpanded},Modifier.fillMaxWidth(),height=36.dp,icon=if(usageExpanded)"close" else "add")
                if(usageExpanded){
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
                AksaraButton(uiLabel("Advanced Settings","Tetapan Lanjutan"),{advancedExpanded=!advancedExpanded},Modifier.fillMaxWidth(),height=36.dp,icon=if(advancedExpanded)"close" else "add")
                if(advancedExpanded){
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
                    if(provider.id=="openai"||provider.id=="gemini")AksaraText(uiLabel("Every paid image, video or audio request shows an approval card first. Generation charges are separate from text tokens; cancelling locally may not cancel billing.","Setiap permintaan imej, video atau audio berbayar memaparkan kad kelulusan dahulu. Caj penjanaan berasingan daripada token teks; pembatalan tempatan mungkin tidak membatalkan caj."),size=10f,color=AksaraColors.muted)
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
                        try{withContext(Dispatchers.IO){vault.activate(next)};onAccess(next);confirm=false;status=if(next.mode=="Hybrid")"Active: Adaptive" else "Active: BYOK"}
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
@Composable private fun PersonalProviderField(label:String,value:String,onValue:(String)->Unit,password:Boolean=false,enabled:Boolean=true,hint:String=uiLabel("Enter your API key","Masukkan kunci API")){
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
            textStyle=TextStyle(color=uiTextColor(AksaraUnifiedGlass.primary),fontSize=12.sp),
            decorationBox={inner->Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.CenterStart){
                if(password&&value.isEmpty()) AksaraText(hint,Modifier.fillMaxWidth(),size=12f,color=AksaraUnifiedGlass.secondary,textAlign=TextAlign.Center)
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

/** The paid main provider. Aksara's gateway holds its API key; this device keeps only the owner token that may spend it. */
@Composable private fun IlmuContent(chatBusy:Boolean){
    val context=LocalContext.current.applicationContext
    val vault=remember(context){PersonalProviderVault(context)}
    val origin=my.aksara.nativeapp.BuildConfig.API_ORIGIN
    val scope=rememberCoroutineScope()
    var saved by remember{mutableStateOf<Boolean?>(null)}
    var token by remember{mutableStateOf("")}
    var connection by remember{mutableStateOf<IlmuConnection?>(null)}
    var working by remember{mutableStateOf(false)}
    val busy=chatBusy||working
    fun run(block:suspend ()->IlmuConnection?){
        working=true
        scope.launch{
            try{connection=block()}
            catch(e:CancellationException){throw e}
            catch(_:Exception){connection=IlmuConnection.UNREACHABLE}
            finally{working=false}
        }
    }
    LaunchedEffect(vault){
        try{
            saved=withContext(Dispatchers.IO){IlmuConnection.PROVIDER in vault.adaptiveRevisions()}
            if(saved==true)connection=IlmuConnection.check(my.aksara.nativeapp.core.network.ChatApi(origin).withAdaptiveVault(context))
        }catch(e:CancellationException){throw e}
        catch(_:Exception){connection=if(saved==null)IlmuConnection.VAULT else IlmuConnection.UNREACHABLE}
    }
    if(saved==true)AksaraText(connection?.label()?:uiLabel("Checking","Menyemak"),size=15f,line=20f,weight=600)
    else{
        PersonalProviderField("Owner Token",token,{token=it;connection=null},password=true,enabled=!busy,hint=uiLabel("Owner token","Token pemilik"))
        AksaraButton(uiLabel("Connect","Sambung"),{
            val draft=token.trim()
            run{
                // The check lists models, which costs nothing. Only a token the gateway accepts is kept.
                IlmuConnection.check(my.aksara.nativeapp.core.network.ChatApi(origin).withAdaptiveDraft(IlmuConnection.PROVIDER,draft)).also{
                    if(it.connected){withContext(Dispatchers.IO){vault.saveAdaptive(IlmuConnection.PROVIDER,draft)};saved=true;token=""}
                }
            }
        },Modifier.fillMaxWidth(),height=36.dp,enabled=!busy&&saved==false&&my.aksara.nativeapp.core.network.AdaptiveCredentialProviders.valid(IlmuConnection.PROVIDER,token.trim()))
        connection?.let{AksaraText(it.label(),size=13f,line=18f,color=AksaraUnifiedGlass.secondary)}
    }
    if(saved==true)Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
        AksaraButton(uiLabel("Check","Semak"),{run{IlmuConnection.check(my.aksara.nativeapp.core.network.ChatApi(origin).withAdaptiveVault(context))}},Modifier.weight(1f),height=36.dp,enabled=!busy)
        AksaraButton(uiLabel("Remove","Buang"),{run{withContext(Dispatchers.IO){vault.removeAdaptive(IlmuConnection.PROVIDER)};saved=false;null}},Modifier.weight(1f),height=36.dp,enabled=!busy)
    }
}
