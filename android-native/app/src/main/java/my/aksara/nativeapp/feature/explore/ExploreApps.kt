package my.aksara.nativeapp.feature.explore

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.chat.AksaraDialogHeader
import my.aksara.nativeapp.feature.chat.AksaraGlassModal
import my.aksara.nativeapp.feature.dashboard.dashboardModule

internal class Work(private val scope:CoroutineScope,private val failed:String,private val done:String){
    var busy by mutableStateOf(false)
    var message by mutableStateOf("")
    private var job:Job?=null
    fun cancel(){job?.cancel()}
    fun run(block:suspend ()->Unit){
        if(busy)return
        busy=true
        message=""
        job=scope.launch {
            try{block();if(message.isEmpty())message=done}
            catch(e:CancellationException){throw e}
            catch(_:Exception){message=failed}
            finally{busy=false}
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable internal fun ExploreApp(initial:String,reply:()->String,compose:(String)->Unit,speak:(String)->Unit,sendClassroom:(String)->Boolean,replyFor:(String)->String,chatReady:Boolean,onClose:()->Unit){
    val scope=rememberCoroutineScope()
    val failure=uiLabel("Could not complete this action. Check the source and try again.","Tindakan gagal. Semak sumber dan cuba lagi.")
    val done=uiLabel("Done","Selesai")
    val work=remember(scope){Work(scope,failure,done)}
    var page by remember(initial){mutableStateOf(initial)}
    var office by remember{mutableStateOf(OfficeDraft())}
    var study by remember{mutableStateOf("")}
    val history=remember(initial){mutableStateListOf<String>()}
    fun goBack(){
        if(history.isNotEmpty()){
            work.cancel()
            work.message=""
            page=history.removeAt(history.lastIndex)
        }else onClose()
    }
    BackHandler(enabled=history.isNotEmpty()&&LocalFluidPage.current?.live!=false){goBack()}
    fun send(to:String,text:String){
        if(to=="office")office=if(page in setOf("world","learning")&&'\t' in text)
            runCatching{OfficeDraft.grid(OfficeGrid.parse(text))}.getOrElse{OfficeDraft(body=text)}
            else OfficeDraft(body=text) else study=text
        work.message=""
        if(to!=page){history.add(page);page=to}
    }
    AksaraGlassModal(onClose=onClose,preferredHeight=Dp.Unspecified,expanded=true,open=true){
        Column(Modifier.fillMaxSize().imePadding().padding(horizontal=8.dp),
            verticalArrangement=Arrangement.spacedBy(4.dp)){
            AksaraDialogHeader(requireNotNull(dashboardModule(page)).primary,{goBack()},closeModal=history.isEmpty())
            val message=work.message.takeUnless{it==done}.orEmpty()
            if(work.busy||message.isNotBlank())Row(Modifier.fillMaxWidth().padding(horizontal=6.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                if(message.isNotBlank())AksaraText(message,Modifier.weight(1f),size=12f,maxLines=2)
                else Spacer(Modifier.weight(1f))
                if(work.busy)AksaraButton(uiLabel("Cancel","Batal"),{work.cancel()},height=32.dp)
            }
            key(page){
                // Every editor owns its own bounded viewport, scrolling gestures, and contextual controls.
                Box(Modifier.fillMaxWidth().weight(1f).semantics{testTagsAsResourceId=true}){
                    when(page){
                        "office"->OfficeWorkspace(work,office,{office=it},compose,reply){send("learning",it)}
                        "learning"->LearningWorkspace(work,study,{study=it},compose,speak,reply,sendClassroom,replyFor,chatReady){send("office",it)}
                        "world"->WorldWorkspace(compose,{send("learning",it)}){send("office",it)}
                        "video"->VideoWorkspace(compose,reply){send("office",it)}
                    }
                }
            }
        }
    }
}
