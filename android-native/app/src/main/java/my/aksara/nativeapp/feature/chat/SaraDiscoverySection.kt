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
@Composable internal fun SaraDiscoverySection(catalogue:JSONObject?,topic:String,english:Boolean,memoryAvailable:Boolean,onSave:(suspend(String)->Boolean)?){
    var stage by remember{mutableStateOf("invitation")}
    var detail by remember{mutableStateOf("")}
    var savedDetail by remember{mutableStateOf("")}
    var consent by remember{mutableStateOf(false)}
    var receipt by remember{mutableStateOf("")}
    var saving by remember{mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    fun copy(id:String)=SaraContentCatalog.entry(catalogue,id,english)
    fun reset(){stage="invitation";detail="";savedDetail="";consent=false;receipt=""}
    LaunchedEffect(memoryAvailable){if(!memoryAvailable&&!saving){consent=false;savedDetail=""}}
    val prompt=copy("sara.tell."+topic+"."+stage)
    if(prompt.isNotBlank())AksaraText(prompt,size=14f,line=21f)
    if(stage!="finished"){
        AksaraGlassSurface(Modifier.fillMaxWidth().heightIn(min=60.dp,max=150.dp),radius=13.dp,role=LiquidGlassRole.Row){
            BasicTextField(detail,{detail=it.take(280);consent=false;receipt=""},Modifier.fillMaxWidth().padding(10.dp).semantics{testTag="sara-discovery-detail"},enabled=!saving,
                textStyle=AksaraTypography.style(12f,17f),cursorBrush=SolidColor(AksaraUnifiedGlass.primary))
        }
        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
            AksaraButton(uiLabel("Skip","Langkau"),{
                stage="finished";detail="";savedDetail="";consent=false;receipt="skip"
            },Modifier.weight(1f),height=36.dp,enabled=!saving)
            AksaraButton(uiLabel("Share and continue","Kongsi dan teruskan"),{
                val next=SaraDiscoveryPolicy.nextStage(stage,detail)
                stage=next?:"finished";detail="";savedDetail="";consent=false;receipt=""
            },Modifier.weight(1f),height=36.dp,size=10f,enabled=!saving&&SaraDiscoveryPolicy.canContinue(detail))
        }
        if(memoryAvailable&&onSave!=null&&SaraDiscoveryPolicy.canOfferSave(detail)&&!consent&&!saving){
            AksaraButton(uiLabel("Remember this","Ingat perkara ini"),{savedDetail=detail.trim();consent=true;receipt=""},Modifier.fillMaxWidth(),height=36.dp)
        }
        if(consent&&memoryAvailable&&onSave!=null){
            AksaraText(copy("sara.tell.memory.consent"),size=12f,line=18f)
            AksaraText(savedDetail,size=12f,line=18f)
            Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                AksaraButton(uiLabel("Don't save","Jangan simpan"),{consent=false;savedDetail="";receipt="declined"},Modifier.weight(1f),height=36.dp,enabled=!saving)
                AksaraButton(uiLabel("Save","Simpan"),{
                    val approved=savedDetail
                    saving=true
                    scope.launch{
                        try{receipt=if(onSave(approved))"saved" else "failed"}
                        finally{saving=false;consent=false;savedDetail=""}
                    }
                },Modifier.weight(1f).semantics{testTag="sara-discovery-confirm"},height=36.dp,enabled=!saving&&SaraDiscoveryPolicy.canOfferSave(savedDetail))
            }
        }
    }else AksaraButton(uiLabel("Start again","Mula semula"),::reset,Modifier.fillMaxWidth(),height=36.dp)
    if(receipt.isNotBlank())AksaraText(copy("sara.tell.memory."+receipt),size=12f,line=18f)
}
