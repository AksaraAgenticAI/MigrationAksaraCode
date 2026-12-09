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

/** The process owns this explicit trial, not a transient modal. No durable tokens
 * and no automatic routing until on-device eligibility has been verified. */
internal object ChatGptTrialOwner {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val owner=Any()
    var session by mutableStateOf<ChatGptPlanTrial.Session?>(null)
        private set
    var job by mutableStateOf<Job?>(null)
        private set
    var status by mutableStateOf("Not connected")
        private set
    var chosen by mutableStateOf("")
        private set
    private fun run(phase:String,block:suspend()->Unit){
        if(job!=null)return
        val next=scope.launch(start=CoroutineStart.LAZY){
            NativeRuntimeBus.publish("chatgpt.plan",phase)
            try{block()}catch(e:CancellationException){status="Cancelled";throw e}
            catch(_:Exception){status="Connection not verified"}
            finally{
                NativeRuntimeBus.publish("chatgpt.plan","idle")
                NativeRuntimeBus.cancellations.unregister("ChatGPT Plus",owner)
                job=null
            }
        }
        job=next
        NativeRuntimeBus.cancellations.register("ChatGPT Plus",owner){next.cancel()}
        next.start()
    }
    fun signIn(context:android.content.Context){
        if(session!=null)return
        val app=context.applicationContext
        run("signing-in"){
            status="Signing in"
            session=ChatGptPlanTrial.signIn(app,{url->app.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))},{phase->
                NativeRuntimeBus.publish("chatgpt.plan",phase)
            })
            chosen=session?.models?.firstOrNull()?.slug.orEmpty()
            status=if(session?.permitted==true)"Permission granted" else "Plan usage disabled"
        }
    }
    fun select(model:String){
        if(job!=null||session?.models?.none{it.slug==model}!=false)return
        chosen=model;status="Permission granted"
    }
    fun test(){
        val active=session?:return
        val model=chosen
        run("testing"){
            status="Testing"
            ChatGptPlanTrial.test(active,model)
            status="Inference verified"
        }
    }
    fun disconnect(){
        val active=session?:return
        run("disconnecting"){
            // Only clear after revocation succeeds; a failed attempt remains retryable.
            ChatGptPlanTrial.disconnect(active)
            session=null;chosen="";status="Not connected"
        }
    }
}

@Composable internal fun ChatGptPlanContent(){
    val context=LocalContext.current
    val trial=ChatGptTrialOwner
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)){
        AksaraText(trial.status,size=13f,color=AksaraUnifiedGlass.secondary)
        AksaraText("Connection trial",size=10f,color=AksaraUnifiedGlass.secondary)
        val active=trial.session
        if(active==null){
            AksaraButton("Continue with ChatGPT",{trial.signIn(context)},Modifier.fillMaxWidth(),height=40.dp,enabled=trial.job==null)
        }else{
            if(active.email.isNotBlank())AksaraText(active.email,size=12f)
            active.models.forEach{model->
                Row(Modifier.fillMaxWidth().heightIn(min=36.dp).aksaraBouncyClick(enabled=trial.job==null){trial.select(model.slug)},horizontalArrangement=Arrangement.SpaceBetween){
                    AksaraText(model.name,Modifier.weight(1f),size=12f)
                    if(trial.chosen==model.slug)AksaraText("Default",size=10f,color=AksaraUnifiedGlass.secondary)
                }
            }
            AksaraButton("Test Connection",{trial.test()},Modifier.fillMaxWidth(),height=38.dp,enabled=trial.job==null&&active.permitted&&trial.chosen.isNotBlank())
            AksaraButton("Disconnect",{trial.disconnect()},Modifier.fillMaxWidth(),height=38.dp,enabled=trial.job==null)
        }
    }
}
