package my.aksara.nativeapp.core.linux

import android.app.Application
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.chat.NativeRuntimeBus
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import android.util.Base64

internal data class CortexSshTurn(val prompt:String,val answer:String="",val status:String="Running")
internal data class CortexSshReview(val target:CortexProject,val slot:CortexSlot,val prompt:String)

/** UI routing only. The existing workspace launcher owns SSH, host pinning, and agent execution. */
internal class CortexSshManager(
    private val app:Application,private val scope:CoroutineScope,
    private val controller:CortexNativeAgentController
){
    var profiles by mutableStateOf(emptyList<CortexProject>())
        private set
    var selected by mutableStateOf<CortexProject?>(null)
        private set
    var verified by mutableStateOf(emptySet<String>())
        private set
    var notice by mutableStateOf("")
        private set
    var checking by mutableStateOf(false)
        private set
    var pending by mutableStateOf<CortexSshReview?>(null)
        private set
    var runningSlot by mutableStateOf<CortexSlot?>(null)
        private set
    val running get()=runningSlot!=null
    val taskLocked get()=running||pending!=null
    private val drafts=mutableStateMapOf<Pair<String,CortexSlot>,String>()
    private val turns=mutableStateMapOf<Pair<String,CortexSlot>,List<CortexSshTurn>>()
    private val sessions=mutableMapOf<Pair<String,CortexSlot>,String>()
    private val launcher="/usr/local/bin/aksara-workspace"
    private fun owner(slot:CortexSlot)=if(slot==CortexSlot.MAIN)CortexSlot.OPENCODE else slot
    private fun key(slot:CortexSlot)=selected?.let{it.revision to slot}
    fun draft(slot:CortexSlot)=key(slot)?.let{drafts[it]}.orEmpty()
    fun setDraft(slot:CortexSlot,value:String){key(slot)?.let{drafts[it]=value.take(16000)}}
    fun history(slot:CortexSlot)=key(slot)?.let{turns[it]}.orEmpty()
    fun select(target:CortexProject?){
        if(taskLocked)return
        if(target==null||target in profiles)selected=target
    }
    fun isVerified(target:CortexProject)=target.revision in verified
    fun invalidate(revision:String){verified=verified-revision}
    fun invalidateAll(){verified=emptySet()}
    fun report(message:String){notice=message}
    fun canSubmit(slot:CortexSlot):Boolean{
        val target=selected?:return false
        val backend=owner(slot)
        return !checking&&!taskLocked&&target in profiles&&isVerified(target)&&
            !controller.isBusy(backend)&&!controller.queueRunning(backend)&&controller.state(backend).pending==null
    }
    fun review(slot:CortexSlot,prompt:String){
        val target=selected?:return
        if(canSubmit(slot)&&prompt.isNotBlank()&&prompt.length<=16000)pending=CortexSshReview(target,slot,prompt)
    }
    fun dismiss(){pending=null}
    fun confirm(){
        val request=pending?:return
        pending=null
        if(selected!=request.target||!canSubmit(request.slot))return
        val key=request.target.revision to request.slot
        val backend=owner(request.slot)
        val shell=request.slot==CortexSlot.MAIN
        val previous=turns[key].orEmpty()
        runningSlot=backend
        turns[key]=(previous+CortexSshTurn(request.prompt)).takeLast(30)
        val agent=if(backend==CortexSlot.OPENCODE)"opencode" else "hermes"
        val activityLabel=if(backend==CortexSlot.OPENCODE)"OpenCode" else "Hermes"
        val cancellationOwner=Any()
        val started=android.os.SystemClock.elapsedRealtime()
        val session=sessions[key].orEmpty()
        val ok=controller.inspect(backend,if(shell)"project-shell" else "project-turn",
            project=CortexProjectRequest(request.target,prompt=request.prompt,session=session,
                progress={event,n->
                    val list=turns[key].orEmpty()
                    if(list.isNotEmpty())turns[key]=list.dropLast(1)+list.last().copy(status=event+" · "+n)
                })){rows->
            val event=if(shell)null else runCatching{JSONObject(rows.last())}.getOrNull()
            val result=event?.optString("type")=="result"
            val shellResult=shell&&rows.firstOrNull()=="Exit 0"
            val success=result||shellResult
            if(result){
                val id=event!!.optString("session")
                if(id.matches(Regex("[A-Za-z0-9_.:-]{1,160}")))sessions[key]=id
            }
            if(!success)verified=verified-request.target.revision
            val answer=if(result)event!!.optString("answer") else rows.joinToString("\n").take(24000)
            val list=turns[key].orEmpty()
            if(list.isNotEmpty())turns[key]=list.dropLast(1)+list.last().copy(answer=answer,status=if(success)"Completed" else "Outcome Unknown")
            runningSlot=null
            NativeRuntimeBus.cancellations.unregister(activityLabel,cancellationOwner)
            if(!shell)NativeRuntimeBus.publishAgentState(agent,if(success)"Completed" else "Outcome Unknown",android.os.SystemClock.elapsedRealtime()-started)
        }
        if(ok){
            drafts[key]=""
            NativeRuntimeBus.cancellations.register(activityLabel,cancellationOwner){controller.cancel(backend)}
            if(!shell)NativeRuntimeBus.publishAgentState(agent,"Running")
        }else{
            turns[key]=previous
            runningSlot=null
            notice="Task not started"
        }
    }
    fun cancel(){runningSlot?.let(controller::cancel)}
    fun controllerForApproval()=controller
    fun refresh(){operation { reload() }}
    fun probe(target:CortexProject){operation {
        require(target in profiles)
        verified=verified-target.revision
        val result=command(listOf("dispatch",target.name,target.revision,"/bin/true"))
        if(result.first==0){verified=verified+target.revision;notice="SSH verified"}
        else notice="SSH unavailable. Authenticate or check host, directory and key."
    }}
    fun remove(target:CortexProject){operation {
        require(target in profiles)
        val result=command(listOf("remove",target.name,"--revision",target.revision))
        require(result.first==0)
        verified=verified-target.revision
        reload()
        notice="Profile removed"
    }}
    fun register(name:String,host:String,port:String,user:String,path:String,publicKey:String,identity:String){
        operation {
            require(name.matches(Regex("[A-Za-z0-9_][A-Za-z0-9_-]{0,63}")))
            require(host.isNotBlank()&&!host.startsWith("-")&&host.none{it.isWhitespace()})
            require(user.matches(Regex("[A-Za-z0-9_][A-Za-z0-9_.-]*")))
            require(path.startsWith("/")&&path.none{it.isISOControl()})
            require(port.toIntOrNull()?.let{it in 1..65535}==true)
            require(fingerprint(publicKey)!=null)
            require(identity.isBlank()||identity.startsWith("/")&&identity.none{it.isISOControl()})
            val home=CortexPreviewRuntime.home(app)
            val temporary=withContext(Dispatchers.IO){File.createTempFile("ssh-host-public-", ".pub",home).apply{writeText(publicKey.trim().split(Regex("\\s+")).take(2).joinToString(" ")+"\n")}}
            try{
                val args=listOf("ssh",name,path,user,host,CortexPreviewRuntime.agentPath(app,temporary.absolutePath),"--port",port)+
                    if(identity.isBlank())emptyList() else listOf("--identity="+identity)
                require(command(args).first==0)
                reload()
                notice="Profile registered. Verify the connection before sending a task."
            }finally{withContext(NonCancellable+Dispatchers.IO){temporary.delete()}}
        }
    }
    private fun operation(block:suspend ()->Unit){
        if(checking||taskLocked)return
        checking=true
        notice=""
        scope.launch{
            try{block()}catch(e:CancellationException){throw e}catch(_:Exception){notice="SSH operation unavailable. Check the runtime and profile."}
            finally{checking=false}
        }
    }
    private suspend fun reload(){
        val result=command(listOf("profiles"))
        require(result.first==0)
        profiles=result.second.lineSequence().mapNotNull{line->runCatching{
            val row=JSONObject(line)
            CortexProject(row.getString("name"),row.getString("revision"),row.getString("label"),row.getString("kind")=="ssh")
        }.getOrNull()}.filter{it.remote}.take(100).toList()
        verified=verified.intersect(profiles.map{it.revision}.toSet())
        // Never silently select Local when the selected registration disappears.
    }
    private suspend fun command(args:List<String>):Pair<Int,String> = withContext(Dispatchers.IO){
        CortexPreviewRuntime.prepareAgentScripts(app)
        val output=File.createTempFile("cortex-ssh-", ".out",app.cacheDir)
        var process:Process?=null
        try{
            val child=CortexAgentRuntime.builder(app,CortexPreviewRuntime.home(app),listOf(launcher)+args)
                .redirectErrorStream(true).redirectOutput(output).start()
            process=child
            child.outputStream.close()
            val deadline=android.os.SystemClock.elapsedRealtime()+25000
            while(child.isAlive&&android.os.SystemClock.elapsedRealtime()<deadline&&output.length()<262144){
                ensureActive()
                delay(100)
            }
            if(child.isAlive){child.destroyForcibly();throw IllegalStateException("SSH timeout")}
            val bytes=output.inputStream().use{stream->
                val buffer=ByteArray(8192)
                val data=java.io.ByteArrayOutputStream()
                while(data.size()<262144){
                    val n=stream.read(buffer,0,minOf(buffer.size,262144-data.size()))
                    if(n<0)break
                    data.write(buffer,0,n)
                }
                data.toByteArray()
            }
            child.exitValue() to bytes.toString(Charsets.UTF_8)
        }finally{process?.let{if(it.isAlive)it.destroyForcibly()};output.delete()}
    }
    companion object{
        fun fingerprint(publicKey:String):String?=runCatching{
            val parts=publicKey.trim().split(Regex("\\s+"))
            require(publicKey.length<=16384&&parts.size>=2&&parts[0].matches(Regex("(ssh-(ed25519|rsa)|ecdsa-sha2-nistp(256|384|521))")))
            val bytes=Base64.decode(parts[1],Base64.DEFAULT)
            require(bytes.isNotEmpty())
            "SHA256:"+Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(bytes),Base64.NO_WRAP or Base64.NO_PADDING)
        }.getOrNull()
    }
}

@Composable internal fun CortexSshHubRow(manager:CortexSshManager,open:()->Unit){
    LaunchedEffect(Unit){manager.refresh()}
    AksaraGlassSurface(Modifier.fillMaxWidth().height(48.dp).aksaraBouncyClick(onClick=open),radius=12.dp,role=LiquidGlassRole.Floating,border=Color.Transparent){
        Row(Modifier.fillMaxSize().padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
            AksaraIcon("server",Modifier.size(20.dp),AksaraUnifiedGlass.primary)
            Text("SSH",color=uiAccent(),fontSize=13.sp,modifier=Modifier.weight(1f))
            Text(if(manager.checking)"Checking" else if(manager.running)"Working" else if(manager.verified.isNotEmpty())"Verified" else if(manager.profiles.isEmpty())"Not configured" else "Not verified",color=uiAccent(),fontSize=11.sp)
        }
    }
}

@Composable internal fun CortexSshManagerPanel(vm:CortexPreviewViewModel,onAuthenticate:(CortexProject)->Unit){
    val manager=vm.ssh
    var add by remember{mutableStateOf(false)}
    var remove by remember{mutableStateOf<CortexProject?>(null)}
    var name by remember{mutableStateOf("")}
    var host by remember{mutableStateOf("")}
    var port by remember{mutableStateOf("22")}
    var user by remember{mutableStateOf("")}
    var directory by remember{mutableStateOf("")}
    var identity by remember{mutableStateOf("")}
    var publicKey by remember{mutableStateOf("")}
    var keyAuth by remember{mutableStateOf(true)}
    var verifiedKey by remember{mutableStateOf(false)}
    val enabled=!manager.checking&&!manager.taskLocked&&vm.status=="Ready"
    LaunchedEffect(Unit){manager.refresh()}
    if(vm.status!="Ready")Text("Initialize Ubuntu first.",color=uiAccent(),fontSize=12.sp)
    if(manager.notice.isNotBlank())Text(manager.notice,color=uiAccent(),fontSize=12.sp)
    if(manager.checking)LinearProgressIndicator(Modifier.fillMaxWidth())
    manager.profiles.forEach{target->
        AksaraGlassSurface(Modifier.fillMaxWidth(),radius=12.dp,role=LiquidGlassRole.Floating,border=Color.Transparent){
            Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                Text(target.label,color=uiAccent(),fontSize=13.sp)
                Text(if(manager.isVerified(target))"Last connection verified" else "Connection not verified",color=uiAccent(),fontSize=11.sp)
                AgentButton("Verify Connection",enabled){manager.probe(target)}
                AgentButton("Authenticate in Terminal",enabled&&manager.selected==null&&!vm.sshMasterActive(target)){onAuthenticate(target)}
                if(vm.sshMasterActive(target)||manager.isVerified(target))AgentButton("Disconnect",enabled){vm.disconnectSsh(target)}
                AgentButton("Use SSH in Code",enabled){vm.chooseSsh(target)}
                AgentButton("Remove",enabled&&!vm.sshMasterActive(target)){remove=target}
            }
        }
    }
    if(manager.selected!=null){
        AgentButton("Switch to Local",enabled){vm.chooseSsh(null)}
    }
    AgentButton("Refresh",enabled){manager.refresh()}
    AgentButton("Add Connection",enabled){add=!add}
    if(add){
        AgentField("Connection Name",name,64){name=it}
        AgentField("Host",host,255){host=it;verifiedKey=false}
        AgentField("Port",port,5){port=it;verifiedKey=false}
        AgentField("Username",user,80){user=it}
        AgentField("Project Directory",directory,1024){directory=it}
        Row(verticalAlignment=Alignment.CenterVertically){
            RadioButton(selected=keyAuth,onClick={keyAuth=true});Text("SSH Key",fontSize=12.sp,color=uiAccent())
            RadioButton(selected=!keyAuth,onClick={keyAuth=false});Text("Password",fontSize=12.sp,color=uiAccent())
        }
        if(keyAuth)AgentField("Private key path on Ubuntu",identity,1024){identity=it}
        else Text("Enter passwords only in the SSH terminal. They are not stored here.",color=uiAccent(),fontSize=11.sp)
        AgentField("Trusted server public host key",publicKey,16384){publicKey=it;verifiedKey=false}
        val fingerprint=CortexSshManager.fingerprint(publicKey)
        fingerprint?.let{SelectionContainer{Text(it,color=uiAccent(),fontSize=11.sp)}}
        Row(verticalAlignment=Alignment.CenterVertically){
            Checkbox(checked=verifiedKey,onCheckedChange={verifiedKey=it},enabled=fingerprint!=null)
            Text("I verified this fingerprint independently with the server administrator.",color=uiAccent(),fontSize=11.sp)
        }
        AgentButton("Register",enabled&&verifiedKey&&fingerprint!=null&&(!keyAuth||identity.isNotBlank())){
            manager.register(name,host,port,user,directory,publicKey,if(keyAuth)identity else "")
            verifiedKey=false;publicKey="";add=false
        }
    }
    remove?.let{target->
        AksaraGlassAlertDialog(onDismissRequest={remove=null},title={Text("Remove SSH profile?")},text={Text(target.label)},
            confirmButton={TextButton(onClick={remove=null;manager.remove(target)}){Text("Remove")}},
            dismissButton={TextButton(onClick={remove=null}){Text("Cancel")}})
    }
}

@Composable internal fun CortexSshEnvironmentPanel(vm:CortexPreviewViewModel,close:()->Unit){
    val manager=vm.ssh
    LaunchedEffect(Unit){manager.refresh()}
    AgentButton("Local",!manager.taskLocked){vm.chooseSsh(null);close()}
    manager.profiles.forEach{target->
        AgentButton("SSH · "+target.label,!manager.taskLocked){vm.chooseSsh(target);close()}
    }
    if(manager.profiles.isEmpty())Text("Register a host in Cortex HUB → SSH.",color=uiAccent(),fontSize=12.sp)
}

@Composable internal fun CortexSshConversation(manager:CortexSshManager,slot:CortexSlot,modifier:Modifier=Modifier,ready:()->Boolean){
    val target=manager.selected?:return
    val scroll=rememberScrollState()
    val history=manager.history(slot)
    LaunchedEffect(history.size){scroll.animateScrollTo(scroll.maxValue)}
    Column(modifier.verticalScroll(scroll).padding(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        Text(target.label,color=uiAccent(),fontSize=12.sp)
        if(manager.notice.isNotBlank())Text(manager.notice,color=uiAccent(),fontSize=11.sp)
        if(!manager.isVerified(target))Text("Verify this SSH connection in Cortex HUB before sending tasks.",color=uiAccent(),fontSize=12.sp)
        history.forEach{turn->
            CortexAgentBubble(slot,turn.prompt,true)
            if(turn.answer.isNotBlank())CortexAgentBubble(slot,turn.answer,false,turn.status)
            else Text(turn.status,color=uiAccent(),fontSize=11.sp)
        }
    }
    manager.runningSlot?.let{CortexSharedAgentApproval(it,manager.controllerForApproval())}
    manager.pending?.let{request->
        AksaraGlassAlertDialog(onDismissRequest=manager::dismiss,title={Text("Run on SSH host?")},
            text={Column(Modifier.heightIn(max=320.dp).verticalScroll(rememberScrollState())){
                Text(request.target.label,color=uiAccent(),fontSize=13.sp)
                Text(if(request.slot==CortexSlot.MAIN)"Bash command" else request.slot.label,color=uiAccent(),fontSize=12.sp)
                SelectionContainer{Text(request.prompt,fontSize=12.sp)}
                Text("This operation uses the remote account and its permissions. No local fallback.",fontSize=11.sp)
            }},
            confirmButton={TextButton(onClick={if(ready())manager.confirm() else{manager.dismiss();manager.report("Runtime not ready. Task not started.")}}){Text("Send and Run")}},
            dismissButton={TextButton(onClick=manager::dismiss){Text("Cancel")}})
    }
}
