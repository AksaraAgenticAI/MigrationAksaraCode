package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import my.aksara.nativeapp.core.design.*
import org.json.JSONObject

/** In-memory, user-led topic discovery. No chat send, background inference or automatic memory write. */
@Composable internal fun SaraDiscoverySection(catalogue:JSONObject?,topic:String,english:Boolean,memoryAvailable:Boolean,onSave:(suspend(List<SaraDiscoveryAnswer>)->Boolean)?){
    var stage by remember{mutableStateOf("invitation")}
    var detail by remember{mutableStateOf("")}
    var shared by remember{mutableStateOf(emptyList<SaraDiscoveryAnswer>())}
    var approved by remember{mutableStateOf(emptyList<SaraDiscoveryAnswer>())}
    var consent by remember{mutableStateOf(false)}
    var receipt by remember{mutableStateOf("")}
    var saving by remember{mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    fun copy(id:String)=SaraContentCatalog.memoryLabel(SaraContentCatalog.entry(catalogue,id,english))
    fun reset(){stage="invitation";detail="";shared=emptyList();approved=emptyList();consent=false;receipt=""}
    LaunchedEffect(memoryAvailable){if(!memoryAvailable&&!saving){consent=false;shared=emptyList();approved=emptyList()}}
    val prompt=copy("sara.tell."+topic+"."+stage)
    if(prompt.isNotBlank())AksaraText(prompt,size=14f,line=21f)
    val current=SaraDiscoveryAnswer(topic,stage,prompt,detail.trim())
    val pending=shared+listOf(current).filter{stage!="finished"&&SaraDiscoveryPolicy.canOfferSave(it.detail)}
    val canSave=SaraDiscoveryPolicy.canSave(pending)
    if(stage!="finished"){
        AksaraGlassSurface(Modifier.fillMaxWidth().heightIn(min=60.dp,max=150.dp),radius=13.dp,role=LiquidGlassRole.Row){
            BasicTextField(detail,{detail=it.take(280);consent=false;approved=emptyList();receipt=""},Modifier.fillMaxWidth().padding(10.dp).semantics{testTag="sara-discovery-detail"},enabled=!saving,
                textStyle=AksaraTypography.style(12f,17f),cursorBrush=SolidColor(AksaraUnifiedGlass.primary))
        }
        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
            AksaraButton(uiLabel("Skip","Langkau"),{
                stage="finished";detail="";shared=emptyList();approved=emptyList();consent=false;receipt="skip"
            },Modifier.weight(1f),height=36.dp,enabled=!saving)
            AksaraButton(uiLabel("Share and continue","Kongsi dan teruskan"),{
                val next=SaraDiscoveryPolicy.nextStage(stage,detail)
                if(memoryAvailable&&SaraDiscoveryPolicy.canOfferSave(current.detail))shared=shared.filterNot{it.stage==stage}+current
                stage=next?:"finished";detail="";approved=emptyList();consent=false;receipt=""
            },Modifier.weight(1f),height=36.dp,size=10f,enabled=!saving&&SaraDiscoveryPolicy.canContinue(detail))
        }
    }
    if(memoryAvailable&&onSave!=null&&canSave&&!consent&&!saving){
        AksaraButton(uiLabel("Remember this","Ingat perkara ini"),{approved=pending.toList();consent=true;receipt=""},Modifier.fillMaxWidth(),height=36.dp)
    }
    if(consent&&memoryAvailable&&onSave!=null){
        AksaraText(copy("sara.tell.memory.consent"),size=12f,line=18f)
        approved.forEach{answer->AksaraText(answer.prompt+"\n"+answer.detail,size=12f,line=18f)}
        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
            AksaraButton(uiLabel("Don't save","Jangan simpan"),{consent=false;approved=emptyList();shared=emptyList();detail="";receipt="declined"},Modifier.weight(1f),height=36.dp,enabled=!saving)
            AksaraButton(uiLabel("Save","Simpan"),{
                val snapshot=approved.toList()
                saving=true
                scope.launch{
                    try{
                        val success=onSave(snapshot)
                        receipt=if(success)"saved" else "failed"
                        if(success){shared=emptyList();detail=""}
                    }finally{saving=false;consent=false;approved=emptyList()}
                }
            },Modifier.weight(1f).semantics{testTag="sara-discovery-confirm"},height=36.dp,enabled=!saving&&SaraDiscoveryPolicy.canSave(approved))
        }
    }
    if(stage=="finished")AksaraButton(uiLabel("Start again","Mula semula"),::reset,Modifier.fillMaxWidth(),height=36.dp,enabled=!saving)
    if(receipt.isNotBlank())AksaraText(copy("sara.tell.memory."+receipt),size=12f,line=18f)
}
