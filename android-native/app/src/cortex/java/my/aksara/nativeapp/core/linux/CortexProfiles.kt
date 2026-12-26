package my.aksara.nativeapp.core.linux

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.chat.AksaraSettingsCluster
import my.aksara.nativeapp.feature.chat.AksaraSettingsRow
import my.aksara.nativeapp.feature.chat.AksaraSettingsAlignedRow
import my.aksara.nativeapp.feature.chat.ProviderBrandIcon
import kotlinx.coroutines.*

@Composable internal fun CortexProfiles(slot:CortexSlot,canChange:()->Boolean,onActivated:(CortexProfileInfo?)->Unit,evidence:CortexProviderEvidence?=null) {
    val context=LocalContext.current.applicationContext
    val scope=rememberCoroutineScope()
    var snapshot by remember(slot){mutableStateOf<CortexProfileSnapshot?>(null)}
    var notice by remember(slot){mutableStateOf("")}
    var modelProbe by remember(slot){mutableStateOf<CortexModelProbe?>(null)}
    var probing by remember(slot){mutableStateOf(false)}
    var busy by remember(slot){mutableStateOf(false)}
    var add by remember(slot){mutableStateOf(false)}
    var provider by remember(slot){mutableStateOf(CortexProfileRoutes.providers(slot).first())}
    var name by remember(slot){mutableStateOf("")}
    var model by remember(slot){mutableStateOf("")}
    var key by remember(slot){mutableStateOf("")}
    suspend fun refresh(){snapshot=withContext(Dispatchers.IO){CortexProfileVault.snapshot(context,slot)}}
    LaunchedEffect(slot){try{refresh()}catch(e:CancellationException){throw e}catch(_:Exception){notice="Credential Vault unavailable"}}
    fun mutate(action:()->Unit,activated:Boolean=false){
        if(busy)return
        if(!canChange()){notice="Stop the active runtime or pending task before changing profiles.";return}
        busy=true;notice=""
        scope.launch{
            try{
                withContext(Dispatchers.IO){action()}
                refresh()
                if(activated){modelProbe=null;onActivated(snapshot?.profiles?.firstOrNull{it.id==snapshot?.active})}
                key="";add=false
            }catch(e:CancellationException){throw e}
            catch(_:Exception){notice="Profile operation failed. Check input or vault availability."}
            finally{busy=false}
        }
    }
    val data=snapshot
    if(data!=null){
        AksaraSettingsCluster{
            AksaraSettingsRow("Free Tier","free-fallback",{mutate({CortexProfileVault.activate(context,slot,null)},true)},if(data.active==null)uiStatusLabel("Active") else null)
            data.profiles.forEach{profile->
                AksaraSettingsAlignedRow(profile.name,{mutate({CortexProfileVault.activate(context,slot,profile.id)},true)},value=if(profile.id==data.active)uiStatusLabel("Active") else null){ProviderBrandIcon(profile.provider,Modifier.size(20.dp),AksaraUnifiedGlass.primary)}
                if(profile.id==data.active){
                    AksaraText(profile.provider+" · "+profile.model,size=13f,color=AksaraUnifiedGlass.secondary)
                    AksaraText(when(profile.provider){"anthropic"->"https://api.anthropic.com/v1";else->CortexProfileRoutes.endpoint(profile.provider)},size=12f,color=AksaraUnifiedGlass.secondary)
                }
                else AksaraSettingsRow("Remove "+profile.name,"trash",{mutate({CortexProfileVault.remove(context,slot,profile.id)})})
            }
        }
        if(data.active!=null){
            AksaraButton(if(probing)"Checking…" else "Check Model Catalog",{
                if(probing||busy)return@AksaraButton
                val activeId=data.active
                probing=true;modelProbe=null
                scope.launch{
                    try{
                        val result=withContext(Dispatchers.IO){CortexProfileVault.probe(context,slot,activeId)}
                        if(snapshot?.active==activeId)modelProbe=result
                    }catch(e:CancellationException){throw e}catch(_:Exception){notice="Model catalog check failed"}
                    finally{probing=false}
                }
            },Modifier.fillMaxWidth(),enabled=!probing&&!busy)
            modelProbe?.let{probe->AksaraSettingsCluster{
                AksaraText("HTTP "+(probe.http?.toString()?:"—")+" · "+probe.elapsedMs+" ms",size=13f)
                AksaraText(probe.status,size=13f,color=AksaraUnifiedGlass.secondary)
                if(probe.http==200)AksaraText("Models observed: "+probe.count+" · "+if(probe.modelObserved)"Selected model listed" else "Selected model not observed",size=13f)
            }}
        }
        evidence?.let{receipt->AksaraSettingsCluster{
            AksaraText(if(receipt.verified)"Inference verified" else "Inference not verified",size=12f,weight=600)
            AksaraText(receipt.operation+" · Exit "+receipt.exit+" · "+receipt.elapsedMs+" ms",size=13f)
            AksaraText("Events: "+receipt.events+" · Text: "+receipt.textEvents+" · Tool results: "+receipt.toolResults,size=13f)
            if(receipt.diagnostic.isNotBlank())AksaraText(receipt.diagnostic,size=13f)
        }}
        AksaraButton(if(add)"Cancel" else "Your Own API Key",{add=!add;key=""},Modifier.fillMaxWidth(),enabled=!busy)
        if(add){
            AksaraSettingsCluster{
                AksaraText("Provider",size=12f,weight=600)
                CortexProfileRoutes.providers(slot).forEach{choice->
                    AksaraSettingsAlignedRow(when(choice){"openrouter"->"OpenRouter";"anthropic"->"Anthropic Claude";"openai"->"OpenAI";else->choice},{provider=choice;model="";key=""},value=if(choice==provider)uiStatusLabel("Selected") else null){ProviderBrandIcon(choice,Modifier.size(20.dp),AksaraUnifiedGlass.primary)}
                }
                CortexProfileField("Profile name",name,{name=it.take(48)})
                CortexProfileField("Model ID",model,{model=it.take(160)})
                CortexProfileField("API Key",key,{key=it.take(2048)},true)
                AksaraButton("Save Profile",{val n=name;val p=provider;val m=model.trim();val k=key.trim()
                    mutate({CortexProfileVault.add(context,slot,n,p,m,k)})
                },Modifier.fillMaxWidth(),enabled=!busy&&name.isNotBlank()&&model.isNotBlank()&&key.isNotBlank())
                AksaraText("Activating a personal provider may incur charges.",size=13f,color=AksaraUnifiedGlass.secondary)
            }
        }
        if(slot==CortexSlot.MAIN&&data.active!=null)AksaraText("Applies to the next Ubuntu shell. Programs in that shell can access the selected API key.",size=13f,color=AksaraUnifiedGlass.secondary)
    }
    if(busy)AksaraText("Working…",size=13f)
    if(notice.isNotBlank())AksaraText(notice,size=13f,color=AksaraUnifiedGlass.secondary)
}
@Composable private fun CortexProfileField(label:String,value:String,onValue:(String)->Unit,secret:Boolean=false){
    AksaraText(label,size=13f,color=AksaraUnifiedGlass.secondary)
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=12.dp,role=LiquidGlassRole.Row){
        BasicTextField(value,onValue,Modifier.fillMaxWidth().padding(10.dp),singleLine=true,
            textStyle=AksaraTypography.style(12f,18f,color=uiTextColor(AksaraUnifiedGlass.primary)),cursorBrush=SolidColor(uiAccent()),
            visualTransformation=if(secret)PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions=KeyboardOptions(keyboardType=if(secret)KeyboardType.Password else KeyboardType.Text))
    }
}
