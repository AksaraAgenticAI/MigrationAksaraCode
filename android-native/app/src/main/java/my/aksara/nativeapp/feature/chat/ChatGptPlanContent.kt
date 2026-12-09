package my.aksara.nativeapp.feature.chat

import android.content.Context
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
import my.aksara.nativeapp.core.network.ChatGptPlanVault
import my.aksara.nativeapp.core.network.ChatGptPlanFailure
import org.json.JSONArray

/** One process owner serializes authentication, refresh, selection and inference.
 * Only a verified, explicitly activated registration can route Main Chat. */
internal object ChatGptTrialOwner {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val owner=Any()
    private var vault:ChatGptPlanVault?=null
    private var snapshot by mutableStateOf(ChatGptPlanVault.Snapshot())
    val session get()=snapshot.active
    val accounts get()=snapshot.accounts
    val chosen get()=snapshot.model
    val enabled get()=snapshot.enabled
    val routeSelected get()=enabled||snapshot.blocked.isNotBlank()
    val blocked get()=snapshot.blocked
    var job by mutableStateOf<Job?>(null)
        private set
    var status by mutableStateOf("Not connected")
        private set
    var inFlight by mutableStateOf(false)
        private set
    var readable by mutableStateOf(false)
        private set
    private var verifiedClient=""
    private var verifiedModel=""
    private var initializing=false
    private fun describe():String=when{
        !readable->"Storage unavailable"
        blocked.isNotBlank()->blocked
        session==null||session?.hasCredentials()!=true->"Not connected"
        session?.permitted!=true->"Plan usage disabled"
        session?.models?.isEmpty()==true->"Models not verified"
        enabled->"Active"
        verifiedClient==session?.clientId&&verifiedModel==chosen->"Inference verified"
        else->"Permission granted"
    }
    suspend fun initialize(context:Context){
        if(vault!=null||initializing)return
        initializing=true
        try{
            val next=ChatGptPlanVault(context.applicationContext)
            snapshot=withContext(Dispatchers.IO){next.load()}
            vault=next;readable=true;status=describe()
        }catch(e:CancellationException){throw e}
        catch(_:Exception){readable=false;status="Storage unavailable"}
        finally{initializing=false}
    }
    private suspend fun save(next:ChatGptPlanVault.Snapshot){
        withContext(NonCancellable){
            withContext(Dispatchers.IO){requireNotNull(vault).save(next)}
            snapshot=next
        }
    }
    private fun run(phase:String,block:suspend()->Unit){
        if(job!=null||inFlight||!readable)return
        val next=scope.launch(start=CoroutineStart.LAZY){
            NativeRuntimeBus.publish("chatgpt.plan",phase)
            try{block()}catch(e:CancellationException){status="Cancelled";throw e}
            catch(e:ChatGptPlanFailure){status=if(blocked.isNotBlank())blocked else if(e.pause.isNotBlank())e.pause else e.message.orEmpty()}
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
    fun signIn(context:Context,prior:ChatGptPlanTrial.Session?=null){
        if(prior==null&&accounts.size>=8)return
        val app=context.applicationContext
        run("signing-in"){
            status="Signing in"
            val next=ChatGptPlanTrial.signIn(app,{url->app.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))},{phase->
                NativeRuntimeBus.publish("chatgpt.plan",phase)
            },prior)
            try{save(snapshot.replace(next,next.models.firstOrNull()?.slug.orEmpty(),false,""))}
            catch(e:Exception){withContext(NonCancellable){runCatching{ChatGptPlanTrial.disconnect(next)}};throw e}
            verifiedClient="";verifiedModel="";status=describe()
            if(next.permitted){
                NativeRuntimeBus.publish("chatgpt.plan","models")
                val ready=ChatGptPlanTrial.refreshModels(next)
                save(snapshot.replace(ready,ready.models.firstOrNull()?.slug.orEmpty(),false,""))
                status=describe()
            }
        }
    }
    fun refreshCatalog(){
        run("models"){
            val active=current()
            val ready=ChatGptPlanTrial.refreshModels(active)
            val model=chosen.takeIf{slug->ready.models.any{it.slug==slug}}?:ready.models.firstOrNull()?.slug.orEmpty()
            val retain=enabled&&model==chosen&&model.isNotBlank()
            save(snapshot.replace(ready,model,retain,blocked))
            if(!retain){verifiedClient="";verifiedModel=""}
            status=describe()
        }
    }
    fun switch(account:ChatGptPlanTrial.Session,context:Context){
        if(!account.hasCredentials()||!account.permitted){signIn(context,account);return}
        run("models"){
            val next=withContext(NonCancellable){ChatGptPlanTrial.renew(account).also{
                // Keep the former active registration active until discovery succeeds.
                save(ChatGptPlanVault.Snapshot(snapshot.accounts.map{row->if(row.clientId==it.clientId)it else row},snapshot.selected,snapshot.model,snapshot.enabled,snapshot.blocked))
            }}
            val ready=ChatGptPlanTrial.refreshModels(next)
            save(snapshot.replace(ready,ready.models.firstOrNull()?.slug.orEmpty(),false,""))
            verifiedClient="";verifiedModel="";status=describe()
        }
    }
    private suspend fun current():ChatGptPlanTrial.Session{
        val active=requireNotNull(session)
        return withContext(NonCancellable){
            val next=try{ChatGptPlanTrial.renew(active)}catch(e:ChatGptPlanFailure){
                if(e.terminalRefresh){
                    verifiedClient="";verifiedModel=""
                    save(snapshot.replace(active.signedOut(),"",false,if(routeSelected)"Sign in again" else ""))
                    status="Sign in again"
                }
                throw e
            }
            if(next!==active)save(snapshot.replace(next,chosen,enabled&&next.permitted,
                if(!next.permitted&&routeSelected)"Plan usage disabled" else blocked))
            check(next.permitted){"ChatGPT plan permission not granted"}
            next
        }
    }
    fun select(model:String){
        if(session?.models?.none{it.slug==model}!=false)return
        run("models"){
            save(ChatGptPlanVault.Snapshot(accounts,snapshot.selected,model,false))
            verifiedClient="";verifiedModel="";status=describe()
        }
    }
    fun test(){
        val model=chosen
        run("testing"){
            status="Testing"
            val active=current()
            try{ChatGptPlanTrial.test(active,model)}catch(e:ChatGptPlanFailure){recordFailure(e);throw e}
            if(blocked.isNotBlank())save(snapshot.replace(active,model,false,""))
            verifiedClient=active.clientId;verifiedModel=model;status=describe()
        }
    }
    fun activate(value:Boolean){
        run("verifying"){
            check(!value||(session?.clientId==verifiedClient&&chosen==verifiedModel&&chosen.isNotBlank()))
            save(ChatGptPlanVault.Snapshot(accounts,snapshot.selected,chosen,value))
            status=describe()
        }
    }
    fun disconnect(){
        val active=session?:return
        run("disconnecting"){
            // Disable routing before remote revocation; a failed revocation is retryable.
            save(ChatGptPlanVault.Snapshot(accounts,snapshot.selected,chosen,false))
            ChatGptPlanTrial.disconnect(active)
            save(snapshot.replace(active.signedOut(),"",false,""))
            verifiedClient="";verifiedModel="";status=describe()
        }
    }
    suspend fun respond(input:JSONArray,onDelta:(String)->Unit):Pair<String,String>{
        check(blocked.isBlank()){blocked+". Open Adaptive settings to reconnect, test or deactivate."}
        check(enabled&&readable&&job==null&&!inFlight){"ChatGPT account unavailable or busy"}
        inFlight=true
        try{
            val active=current()
            val model=chosen
            val text=ChatGptPlanTrial.respond(active,model,input,onDelta)
            status=describe()
            return model to text
        }catch(e:ChatGptPlanFailure){recordFailure(e);throw e}
        finally{inFlight=false}
    }
    private suspend fun recordFailure(e:ChatGptPlanFailure){
        if(e.pause.isNotBlank()&&routeSelected&&blocked.isBlank()){
            save(ChatGptPlanVault.Snapshot(accounts,snapshot.selected,chosen,false,e.pause))
            verifiedClient="";verifiedModel=""
        }
        status=if(blocked.isNotBlank())blocked else if(e.pause.isNotBlank())e.pause else e.message.orEmpty()
    }
    suspend fun erase(context:Context){
        job?.cancelAndJoin()
        check(!inFlight)
        withContext(NonCancellable){
            val target=vault?:ChatGptPlanVault(context)
            withContext(Dispatchers.IO){target.clear()}
            snapshot=ChatGptPlanVault.Snapshot()
            vault=target;readable=true;verifiedClient="";verifiedModel="";status=describe()
        }
    }
    fun canActivate()=session?.clientId==verifiedClient&&chosen==verifiedModel&&chosen.isNotBlank()
}

@Composable internal fun ChatGptPlanContent(chatBusy:Boolean=false){
    val context=LocalContext.current
    val trial=ChatGptTrialOwner
    LaunchedEffect(context){trial.initialize(context)}
    val idle=trial.job==null&&!trial.inFlight&&!chatBusy&&trial.readable
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)){
        AksaraText(trial.status,size=13f,color=AksaraUnifiedGlass.secondary)
        trial.accounts.forEach{account->
            val active=account.clientId==trial.session?.clientId
            Row(Modifier.fillMaxWidth().heightIn(min=38.dp).aksaraBouncyClick(enabled=idle&&!active){trial.switch(account,context)},horizontalArrangement=Arrangement.SpaceBetween){
                AksaraText(account.email.ifBlank{"ChatGPT account"}+" · "+account.clientId.takeLast(6),Modifier.weight(1f),size=12f)
                if(active)AksaraText("Default",size=10f,color=AksaraUnifiedGlass.secondary)
            }
        }
        val active=trial.session
        if(active==null||!active.hasCredentials()){
            AksaraButton("Continue with ChatGPT",{trial.signIn(context,active)},Modifier.fillMaxWidth(),height=40.dp,enabled=idle)
        }else{
            active.models.forEach{model->
                Row(Modifier.fillMaxWidth().heightIn(min=36.dp).aksaraBouncyClick(enabled=idle){trial.select(model.slug)},horizontalArrangement=Arrangement.SpaceBetween){
                    AksaraText(model.name,Modifier.weight(1f),size=12f)
                    if(trial.chosen==model.slug)AksaraText("Default",size=10f,color=AksaraUnifiedGlass.secondary)
                }
            }
            AksaraButton("Refresh Models",{trial.refreshCatalog()},Modifier.fillMaxWidth(),height=38.dp,enabled=idle&&active.permitted)
            AksaraButton("Test Connection",{trial.test()},Modifier.fillMaxWidth(),height=38.dp,enabled=idle&&active.permitted&&trial.chosen.isNotBlank())
            AksaraText("Activation sends eligible text and enabled session memory directly to OpenAI using your ChatGPT plan. Private, attachment, tool and BYOK requests retain existing routing.",size=10f,color=AksaraUnifiedGlass.secondary)
            AksaraButton(if(trial.routeSelected)"Deactivate" else "Activate", {trial.activate(!trial.routeSelected)},Modifier.fillMaxWidth(),height=38.dp,enabled=idle&&(trial.routeSelected||trial.canActivate()))
            AksaraButton("Reconnect",{trial.signIn(context,active)},Modifier.fillMaxWidth(),height=38.dp,enabled=idle)
            AksaraButton("Disconnect",{trial.disconnect()},Modifier.fillMaxWidth(),height=38.dp,enabled=idle)
        }
        if(trial.routeSelected&&active?.hasCredentials()!=true)AksaraButton("Deactivate",{trial.activate(false)},Modifier.fillMaxWidth(),height=38.dp,enabled=idle)
        if(trial.accounts.isNotEmpty()&&trial.accounts.size<8)AksaraButton("Add account",{trial.signIn(context)},Modifier.fillMaxWidth(),height=38.dp,enabled=idle)
        AksaraButton("Manage usage",{runCatching{context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://chatgpt.com/#settings/usage")))}},Modifier.fillMaxWidth(),height=38.dp)
    }
}
