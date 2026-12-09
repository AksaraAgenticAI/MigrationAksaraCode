package my.aksara.nativeapp.feature.chat

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.core.network.ChatGptPlanTrial

/** Trial is explicit. No change to Guest, BYOK or Adaptive routing. */
@Composable internal fun ChatGptPlanContent(){
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var session by remember{mutableStateOf<ChatGptPlanTrial.Session?>(null)}
    var job by remember{mutableStateOf<Job?>(null)}
    var status by remember{mutableStateOf("Not connected")}
    var chosen by remember{mutableStateOf("")}
    var verified by remember{mutableStateOf(false)}
    fun run(phase:String,block:suspend()->Unit){
        if(job!=null)return
        job=scope.launch{
            NativeRuntimeBus.publish("chatgpt.plan",phase)
            try{block()}catch(e:CancellationException){status="Cancelled";throw e}
            catch(_:Exception){status="Connection not verified";verified=false}
            finally{NativeRuntimeBus.publish("chatgpt.plan","idle");job=null}
        }
    }
    RegisterWorkspaceCancellation("ChatGPT Plus",job!=null){job?.cancel()}
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)){
        AksaraText(status,size=13f,color=AksaraUnifiedGlass.secondary)
        AksaraText("Connection trial",size=10f,color=AksaraUnifiedGlass.secondary)
        val active=session
        if(active==null){
            AksaraButton("Continue with ChatGPT",{
                run("signing-in"){
                    status="Signing in"
                    session=ChatGptPlanTrial.signIn(context,{url->context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)))},{phase->
                        NativeRuntimeBus.publish("chatgpt.plan",phase)
                    })
                    chosen=session?.models?.firstOrNull()?.slug.orEmpty()
                    status=if(session?.permitted==true)"Permission granted" else "Plan usage disabled"
                }
            },Modifier.fillMaxWidth(),height=40.dp,enabled=job==null)
        }else{
            if(active.email.isNotBlank())AksaraText(active.email,size=12f)
            active.models.take(12).forEach{model->
                Row(Modifier.fillMaxWidth().heightIn(min=36.dp).aksaraBouncyClick(enabled=job==null){chosen=model.slug;verified=false;status="Permission granted"},horizontalArrangement=Arrangement.SpaceBetween){
                    AksaraText(model.name,Modifier.weight(1f),size=12f)
                    if(chosen==model.slug)AksaraText("Default",size=10f,color=AksaraUnifiedGlass.secondary)
                }
            }
            AksaraButton("Test Connection",{
                run("testing"){
                    verified=false;status="Testing"
                    ChatGptPlanTrial.test(active,chosen)
                    verified=true;status="Inference verified"
                }
            },Modifier.fillMaxWidth(),height=38.dp,enabled=job==null&&active.permitted&&chosen.isNotBlank())
            AksaraButton("Disconnect",{
                run("disconnecting"){
                    try{ChatGptPlanTrial.disconnect(active);status="Not connected"}
                    finally{session=null;chosen="";verified=false}
                }
            },Modifier.fillMaxWidth(),height=38.dp,enabled=job==null)
        }
    }
}
