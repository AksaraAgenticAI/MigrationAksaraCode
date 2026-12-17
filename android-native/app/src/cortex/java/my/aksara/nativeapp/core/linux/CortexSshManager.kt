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
import my.aksara.nativeapp.feature.chat.EngineeringRoutePolicy
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import android.util.Base64

internal data class CortexSshTurn(val prompt:String,val answer:String="",val status:String="Running",val tools:List<String> = emptyList())
internal data class CortexSshReview(
    val target:CortexProject,val slot:CortexSlot,val prompt:String,val session:String,val automatic:Boolean,val mode:String,
    val vaultProfile:CortexProfileInfo?
)

/** Named workspace navigation. The workspace launcher owns destination, execution and host pins. */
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
    private val drafts=mutableStateMapOf<Pair<String,CortexSlot?>,String>()
    private val turns=mutableStateMapOf<Pair<String,CortexSlot?>,List<CortexSshTurn>>()
    private data class SessionKey(val revision:String,val slot:CortexSlot,val vaultProfileId:String?)
    private val sessions=mutableStateMapOf<SessionKey,String>()
    private val projectVaultProfiles=mutableStateMapOf<Pair<String,CortexSlot>,CortexProfileInfo>()
    private val launcher="/usr/local/bin/aksara-workspace"
    private fun owner(slot:CortexSlot)=if(slot==CortexSlot.MAIN)CortexSlot.OPENCODE else slot
    private val automaticSlots=mutableStateMapOf<String,CortexSlot>()
    private val projectPlans=mutableStateMapOf<String,Boolean>()
    private var profileOperation:Job?=null
    private fun key(slot:CortexSlot,automatic:Boolean=false)=selected?.let{it.revision to slot.takeUnless{automatic}}
    fun draft(slot:CortexSlot,automatic:Boolean=false)=key(slot,automatic)?.let{drafts[it]}.orEmpty()
    fun setDraft(slot:CortexSlot,value:String,automatic:Boolean=false){
        key(slot,automatic)?.let{drafts[it]=value.take(16000)}
    }
    fun history(slot:CortexSlot,automatic:Boolean)=key(slot,automatic)?.let{turns[it]}.orEmpty()
    fun vaultProfile(slot:CortexSlot)=selected?.let{projectVaultProfiles[it.revision to slot]}
    fun session(slot:CortexSlot)=selected?.let{sessions[SessionKey(it.revision,slot,vaultProfile(slot)?.id)]}.orEmpty()
    fun selectVaultProfile(slot:CortexSlot){
        val target=selected?:return
        if(target.remote||slot==CortexSlot.MAIN||checking||taskLocked)return
        val key=target.revision to slot
        if(projectVaultProfiles.remove(key)!=null)return
        operation("Vault profile lookup"){
            val profile=withContext(Dispatchers.IO){CortexProfileVault.selected(app,slot)?.info}
                ?:throw OperationFailure("Activate an Android Vault profile in the capability settings first.")
            if(selected==target)projectVaultProfiles[key]=profile
        }
    }
    fun automaticSlot()=selected?.let{automaticSlots[it.revision]}
    fun planMode()=selected?.let{projectPlans[it.revision]}==true
    fun togglePlanMode(){
        val target=selected?:return
        if(!checking&&!taskLocked)projectPlans[target.revision]=!planMode()
    }
    fun newSession(slot:CortexSlot,automatic:Boolean){
        val target=selected?:return
        if(checking||taskLocked)return
        sessions.remove(SessionKey(target.revision,slot,vaultProfile(slot)?.id))
        if(automatic)automaticSlots.remove(target.revision)
    }
    fun restoreSession(slot:CortexSlot,automatic:Boolean){
        if(slot==CortexSlot.MAIN)return
        val target=selected?:return
        val profile=vaultProfile(slot)
        operation("Project session lookup") {
            checkCurrent(target)
            val backend=if(slot==CortexSlot.OPENCODE)"opencode" else "hermes"
            val result=command(listOf("recover",target.name,target.revision,backend)+
                (profile?.let{listOf("--vault-profile",it.id)}?:emptyList()))
            checkResult("Project session lookup",result)
            if(selected!=target)return@operation
            val checkpoint=runCatching{JSONObject(result.second.trim())}.getOrNull()
                ?:throw OperationFailure("Saved session metadata was invalid.")
            val saved=checkpoint.optString("session")
            val unknown=checkpoint.optString("outcome")=="unknown"
            if(saved.isEmpty()){
                notice=if(unknown)"Previous outcome is unknown. Inspect the workspace before sending another task."
                    else "No saved session for this profile and capability."
            }else if(saved.matches(Regex("[A-Za-z0-9_.:-]{1,160}"))){
                sessions[SessionKey(target.revision,slot,profile?.id)]=saved
                if(automatic)automaticSlots[target.revision]=slot
                if(slot==CortexSlot.OPENCODE){
                    when(checkpoint.optString("mode")){
                        "plan"->projectPlans[target.revision]=true
                        "build"->projectPlans[target.revision]=false
                    }
                }
                notice=if(unknown)"Last known session selected. Inspect the workspace before resuming an uncertain task."
                    else "Saved session selected. Review and send a new task to resume."
            }else{
                throw OperationFailure("Saved session metadata was invalid.")
            }
        }
    }
    fun select(target:CortexProject?){
        if(taskLocked)return
        if(target==null||target in profiles)selected=target
    }
    fun isVerified(target:CortexProject)=target.revision in verified
    fun invalidate(revision:String){verified=verified-revision}
    fun invalidateAll(){verified=emptySet();profileOperation?.cancel()}
    fun report(message:String){notice=message}
    fun canSubmit(slot:CortexSlot):Boolean{
        val target=selected?:return false
        val backend=owner(slot)
        return !checking&&!taskLocked&&target in profiles&&(!target.remote||isVerified(target))&&
            !controller.isBusy(backend)&&!controller.queueRunning(backend)&&controller.state(backend).pending==null
    }
    fun proposedSlot(slot:CortexSlot,prompt:String,automatic:Boolean):CortexSlot =
        if(automatic)automaticSlot()?:CortexSlot.valueOf(EngineeringRoutePolicy.preferred(prompt).name) else slot

    fun canReview(slot:CortexSlot,prompt:String,automatic:Boolean,ready:(CortexSlot)->Boolean):Boolean{
        val route=proposedSlot(slot,prompt,automatic)
        return ready(route)&&canSubmit(route)
    }
    fun review(slot:CortexSlot,prompt:String,automatic:Boolean,ready:(CortexSlot)->Boolean){
        val target=selected?:return
        val route=proposedSlot(slot,prompt,automatic)
        if(ready(route)&&canSubmit(route)&&prompt.isNotBlank()&&prompt.length<=16000){
            val mode=if(route==CortexSlot.OPENCODE&&planMode())"plan" else "build"
            pending=CortexSshReview(target,route,prompt,session(route),automatic,mode,vaultProfile(route))
        }
    }
    fun dismiss(){pending=null}
    fun confirm(ready:(CortexSlot)->Boolean){
        val request=pending?:return
        pending=null
        if(selected!=request.target||!ready(request.slot)||!canSubmit(request.slot)||
            session(request.slot)!=request.session||vaultProfile(request.slot)!=request.vaultProfile){
            notice="Project readiness, capability or provider changed. Review the task again."
            return
        }
        val key=request.target.revision to request.slot.takeUnless{request.automatic}
        val backend=owner(request.slot)
        val shell=request.slot==CortexSlot.MAIN
        val previous=turns[key].orEmpty()
        runningSlot=backend
        turns[key]=(previous+CortexSshTurn(request.prompt)).takeLast(30)
        val ok=controller.inspect(backend,if(shell)"project-shell" else "project-turn",
            project=CortexProjectRequest(request.target,prompt=request.prompt,session=request.session,mode=request.mode,vaultProfile=request.vaultProfile,
                progress={event,n->
                    val list=turns[key].orEmpty()
                    if(list.isNotEmpty())turns[key]=list.dropLast(1)+list.last().copy(status=event+" · "+n)
                })){rows->
            val result=if(shell)null else CortexNativeAgentEngine.projectResult(rows,request.session)
            if(result!=null)sessions[SessionKey(request.target.revision,request.slot,request.vaultProfile?.id)]=result.optString("session")
            val status=CortexNativeAgentEngine.projectStatus(shell,rows,result)
            if(request.target.remote&&rows.firstOrNull() in setOf("Exit 255","Project exit 255 · outcome unverified")){
                invalidate(request.target.revision)
            }
            val answer=result?.optString("answer")?:rows.joinToString("\n").take(24000)
            val list=turns[key].orEmpty()
            if(list.isNotEmpty())turns[key]=list.dropLast(1)+list.last().copy(
                answer=answer,status=status,tools=result?.let(CortexNativeAgentEngine::projectTools).orEmpty())
            runningSlot=null
        }
        if(ok){
            if(request.automatic)automaticSlots[request.target.revision]=request.slot
            drafts[key]=""
        }else{
            turns[key]=previous
            runningSlot=null
            notice="Task not started"
        }
    }
    fun cancel(){runningSlot?.let(controller::cancel)}
    fun controllerForApproval()=controller
    fun refresh(){operation("Profile list") { reload() }}
    fun probe(target:CortexProject){operation("Connection verification") {
        checkCurrent(target)
        verified=verified-target.revision
        val result=command(listOf("dispatch",target.name,target.revision,"/bin/true"))
        if(result.first==0){verified=verified+target.revision;notice="SSH verified"}
        else if(result.first==255){
            val diagnostic=sshDiagnostic(result.second)
            if(diagnostic!=null){
                notice="SSH verification exited 255. $diagnostic"
                return@operation
            }
            val stage=try {
                val transport=command(listOf("transport",target.name,target.revision))
                transport.second.lineSequence().lastOrNull { it.isNotBlank() }?.let(transportStages::get)
            } catch(e:OperationFailure) { null }
            notice="SSH verification exited 255. "+(stage ?: "Check the address, trusted host key and authentication.")
        }else{
            notice="SSH workspace verification exited ${result.first}. "+
                workspaceDetail(result.second,"Check the project directory and Python 3 on the selected host.")
        }
    }}
    fun remove(target:CortexProject){operation("Profile removal") {
        checkCurrent(target)
        val result=command(listOf("remove",target.name,"--revision",target.revision))
        checkResult("Profile removal",result)
        verified=verified-target.revision
        drafts.keys.removeAll{it.first==target.revision}
        turns.keys.removeAll{it.first==target.revision}
        sessions.keys.removeAll{it.revision==target.revision}
        projectVaultProfiles.keys.removeAll{it.first==target.revision}
        automaticSlots.remove(target.revision)
        projectPlans.remove(target.revision)
        reload()
        notice="Profile removed"
    }}
    fun registerLocal(name:String,path:String,onRegistered:()->Unit){
        operation("Local project registration") {
            if(!name.matches(Regex("[A-Za-z0-9_][A-Za-z0-9_-]{0,63}")))throw OperationFailure("Enter a valid project name.")
            if(!path.startsWith("/")||".." in path.split('/')||path.any{it.isISOControl()})throw OperationFailure("Enter an absolute Ubuntu project directory.")
            checkResult("Local project registration",command(listOf("local",name,path)))
            onRegistered()
            reload()
        }
    }
    fun register(name:String,host:String,port:String,user:String,path:String,publicKey:String,identity:String,onRegistered:()->Unit){
        operation("Profile registration") {
            if(!name.matches(Regex("[A-Za-z0-9_][A-Za-z0-9_-]{0,63}")))throw OperationFailure("Enter a valid connection name.")
            if(!host.matches(Regex("[A-Za-z0-9][A-Za-z0-9.-]*|[0-9A-Fa-f:.]+"))||host.length>255)throw OperationFailure("Enter a host name or IP address.")
            if(!user.matches(Regex("[A-Za-z0-9_][A-Za-z0-9_.-]*")))throw OperationFailure("Enter a valid SSH username.")
            if(!path.startsWith("/")||".." in path.split('/')||path.any{it.isISOControl()})throw OperationFailure("Enter an absolute project directory without parent segments.")
            if(port.toIntOrNull()?.let{it in 1..65535}!=true)throw OperationFailure("Enter a TCP port from 1 to 65535.")
            if(fingerprint(publicKey)==null)throw OperationFailure("Enter the trusted server public host key.")
            if(identity.isNotBlank()&&(!identity.startsWith("/")||identity.any{it.isISOControl()||it=='%'||it=='$'}))throw OperationFailure("Enter an absolute private key path.")
            val key=publicKey.trim().split(Regex("\\s+")).take(2).joinToString(" ")+"\n"
            val args=listOf("ssh",name,path,user,host,"-","--port",port)+
                if(identity.isBlank())emptyList() else listOf("--identity="+identity)
            checkResult("Profile registration",command(args,key))
            onRegistered()
            try {
                reload()
                notice="Profile registered. Verify the connection before sending a task."
            } catch(e:OperationFailure) {
                notice="Profile registered. Refresh the profile list. "+e.message.orEmpty()
            }
        }
    }
    private class OperationFailure(message:String):Exception(message)
    private fun checkCurrent(target:CortexProject){
        if(target !in profiles)throw OperationFailure("Profile changed. Refresh and select it again.")
    }
    private fun checkResult(operation:String,result:Pair<Int,String>){
        if(result.first!=0)throw OperationFailure("$operation exited ${result.first}. "+
            workspaceDetail(result.second,"Check the Ubuntu runtime and profile."))
    }
    private fun operation(label:String,block:suspend ()->Unit){
        if(checking||taskLocked)return
        checking=true
        notice=""
        val job=scope.launch(start=CoroutineStart.LAZY){
            try{block()}
            catch(e:CancellationException){throw e}
            catch(e:OperationFailure){notice=e.message.orEmpty()}
            catch(_:Exception){notice="$label could not read local workspace state."}
            finally{checking=false;profileOperation=null}
        }
        profileOperation=job
        job.start()
    }
    private suspend fun reload(){
        val result=command(listOf("profiles"))
        checkResult("Profile list",result)
        profiles=result.second.lineSequence().mapNotNull{line->runCatching{
            val row=JSONObject(line)
            CortexProject(row.getString("name"),row.getString("revision"),row.getString("label"),row.getString("kind")=="ssh")
        }.getOrNull()}.take(100).toList()
        verified=verified.intersect(profiles.map{it.revision}.toSet())
        // Never silently select Local when the selected registration disappears.
    }
    private suspend fun command(args:List<String>,publicKey:String?=null):Pair<Int,String> = withContext(Dispatchers.IO){
        try { CortexPreviewRuntime.prepareAgentScripts(app) }
        catch(_:Exception){throw OperationFailure("Ubuntu workspace scripts are unavailable. Check runtime initialization.")}
        val output=File.createTempFile("cortex-ssh-", ".out",app.cacheDir)
        var input:File?=null
        var process:Process?=null
        try{
            val child=try {
                val builder=CortexAgentRuntime.builder(app,CortexPreviewRuntime.home(app),listOf(launcher)+args)
                    .redirectErrorStream(true).redirectOutput(output)
                if(publicKey!=null){
                    val file=File.createTempFile("cortex-host-public-", ".pub",app.cacheDir)
                    input=file
                    file.writeText(publicKey)
                    builder.redirectInput(file)
                }
                builder.start()
            } catch(_:Exception){throw OperationFailure("Ubuntu workspace process could not start.")}
            process=child
            child.outputStream.close()
            val deadline=android.os.SystemClock.elapsedRealtime()+25000
            while(child.isAlive&&android.os.SystemClock.elapsedRealtime()<deadline&&output.length()<262144){
                ensureActive()
                delay(100)
            }
            if(output.length()>=262144)throw OperationFailure("Ubuntu workspace output exceeded the capture limit.")
            if(child.isAlive)throw OperationFailure("Ubuntu workspace process timed out.")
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
        }finally{process?.let{if(it.isAlive)it.destroyForcibly()};input?.delete();output.delete()}
    }
    companion object{
        private fun sshDiagnostic(output:String):String?=output.lineSequence().firstNotNullOfOrNull{line->
            when {
                line=="Host key verification failed." -> "OpenSSH rejected the host key. Verify the server fingerprint independently."
                Regex(".+: Permission denied \\([a-z,-]+\\)\\.").matches(line) ->
                    "OpenSSH rejected authentication. Check the account or authenticate in the terminal."
                line.startsWith("ssh: connect to host ")&&line.endsWith(": Connection refused") ->
                    "The TCP connection was refused. Check the address, port and server listener."
                line=="Connection timed out during banner exchange" ->
                    "TCP connected and OpenSSH timed out waiting for identification."
                else -> null
            }
        }
        private val transportStages=mapOf(
            "dns-failed" to "The follow-up probe could not resolve the host.",
            "tcp-failed" to "The follow-up probe could not establish TCP.",
            "identification-send-failed" to "The follow-up probe connected over TCP but could not send SSH identification.",
            "banner-closed" to "The follow-up probe connected over TCP. The server closed before sending an SSH banner.",
            "banner-timeout" to "The follow-up probe connected over TCP and timed out waiting for the SSH banner.",
            "banner-invalid" to "The follow-up probe connected over TCP and received invalid SSH identification.",
            "banner-read-failed" to "The follow-up probe connected over TCP but could not read the SSH banner.",
            "banner-received" to "The follow-up probe received an SSH banner. Check the trusted host key, login and terminal authentication."
        )
        private fun workspaceDetail(output:String,fallback:String):String=output.lineSequence().firstNotNullOfOrNull{line->
            when(line){
                "Workspace error: Invalid host" -> "Enter a valid host name or IP address."
                "Workspace error: Invalid public host key", "Workspace error: Host key validation failed" -> "OpenSSH rejected the supplied server public key."
                "Workspace error: Host key validator unavailable" -> "OpenSSH host key validation could not run."
                "Workspace error: Project name already exists" -> "Choose a different connection name."
                "Workspace error: Profile storage unavailable" -> "Check available storage and the Ubuntu profile directory."
                "Workspace error: Project changed. Select it again." -> "Refresh and select the current profile."
                else -> null
            }
        }?:fallback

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
    val status=if(manager.checking)"Checking" else if(manager.running)"Working" else if(manager.verified.isNotEmpty())"Verified" else if(manager.profiles.none{it.remote})"Not configured" else "Not verified"
    my.aksara.nativeapp.feature.chat.AksaraSettingsRow("SSH","ssh",open,value=uiStatusLabel(status),iconColor=AksaraUnifiedGlass.primary)
}

@Composable internal fun CortexSshManagerPanel(vm:CortexPreviewViewModel,onTerminal:(CortexProject,String)->Unit){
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
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(7.dp)) {
        val fingerprint=if(add)CortexSshManager.fingerprint(publicKey) else null
        key(add){
            Column(Modifier.weight(1f,fill=false).fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(7.dp)) {
    if(manager.notice.isNotBlank())Text(manager.notice,color=uiTextColor(AksaraUnifiedGlass.primary),fontSize=12.sp)
    if(manager.checking)LinearProgressIndicator(Modifier.fillMaxWidth(),color=if(AksaraThemeState.isLight)AksaraVisualPolicy.lightPrimary else Color.White,trackColor=(if(AksaraThemeState.isLight)Color.Black else Color.White).copy(alpha=.22f))
                if(!add){
    manager.profiles.filter{it.remote}.forEach{target->
        AksaraGlassSurface(Modifier.fillMaxWidth(),radius=12.dp,role=LiquidGlassRole.Row,border=Color.Transparent){
            Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                Text(target.label,color=uiTextColor(AksaraUnifiedGlass.primary),fontSize=13.sp)
                Text(if(manager.isVerified(target))"Last connection verified" else "Connection not verified",color=AksaraSemanticColour.status(if(manager.isVerified(target))"Verified" else "Unverified"),fontSize=11.sp)
                AgentButton("Verify Connection",enabled){manager.probe(target)}
                val selected=manager.selected==target
                AgentButton("Authenticate in Terminal",enabled&&(manager.selected==null||selected)&&!vm.sshMasterActive(target)){onTerminal(target,"connect")}
                if(selected){
                    AgentButton("Project Terminal",enabled){onTerminal(target,"shell")}
                    AgentButton("SFTP",enabled){onTerminal(target,"sftp")}
                    if(vm.selectedSlot!=CortexSlot.MAIN){
                        AgentButton("Interactive "+vm.selectedSlot.label,enabled){onTerminal(target,"agent")}
                    }
                }
                if(vm.sshMasterActive(target)||manager.isVerified(target))AgentButton("Disconnect",enabled){vm.disconnectSsh(target)}
                AgentButton("Use SSH in Code",enabled){vm.chooseSsh(target)}
                AgentButton("Remove",enabled&&!vm.sshMasterActive(target)){remove=target}
            }
        }
    }
    if(manager.selected?.remote==true){
        AgentButton("Switch to Local",enabled){vm.chooseSsh(null)}
    }
                } else {
        AgentField("Connection Name",name,64,placeholder="cortex-dev"){name=it}
        AgentField("Host",host,255,placeholder="server.example.com"){host=it;verifiedKey=false}
        AgentField("Port",port,5,placeholder="22"){port=it;verifiedKey=false}
        AgentField("Username",user,80,placeholder="cortex"){user=it}
        AgentField("Project Directory",directory,1024,placeholder="/home/user/project"){directory=it}
        Row(verticalAlignment=Alignment.CenterVertically){
            RadioButton(selected=keyAuth,onClick={keyAuth=true},colors=RadioButtonDefaults.colors(selectedColor=uiAccent(),unselectedColor=uiTextColor(AksaraUnifiedGlass.secondary)));Text("SSH Key",fontSize=12.sp,color=uiTextColor(AksaraUnifiedGlass.primary))
            RadioButton(selected=!keyAuth,onClick={keyAuth=false},colors=RadioButtonDefaults.colors(selectedColor=uiAccent(),unselectedColor=uiTextColor(AksaraUnifiedGlass.secondary)));Text("Password",fontSize=12.sp,color=uiTextColor(AksaraUnifiedGlass.primary))
        }
        if(keyAuth)AgentField("Private key path on Ubuntu",identity,1024,placeholder="/home/cortex/.ssh/id_ed25519"){identity=it}
        else Text("Enter passwords only in the SSH terminal. They are not stored here.",color=uiTextColor(AksaraUnifiedGlass.primary),fontSize=11.sp)
        AgentField("Trusted server public host key",publicKey,16384,placeholder="ssh-ed25519 ..."){publicKey=it;verifiedKey=false}
        fingerprint?.let{SelectionContainer{Text(it,color=uiTextColor(AksaraUnifiedGlass.primary),fontSize=11.sp)}}
        Row(verticalAlignment=Alignment.CenterVertically){
            Checkbox(checked=verifiedKey,onCheckedChange={verifiedKey=it},enabled=fingerprint!=null,colors=CheckboxDefaults.colors(checkedColor=uiAccent(),uncheckedColor=uiTextColor(AksaraUnifiedGlass.secondary)))
            Text("I verified this fingerprint independently with the server administrator.",color=uiTextColor(AksaraUnifiedGlass.primary),fontSize=11.sp)
        }
                }
            }
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            if(!add){
                Box(Modifier.weight(1f)){AgentButton("Refresh",enabled){manager.refresh()}}
                Box(Modifier.weight(1f)){AgentButton("Add Connection",enabled){add=true}}
            } else {
                Box(Modifier.weight(1f)){
        AgentButton("Register",enabled&&verifiedKey&&fingerprint!=null&&(!keyAuth||identity.isNotBlank())){
            manager.register(name,host,port,user,directory,publicKey,if(keyAuth)identity else ""){
                verifiedKey=false;publicKey="";add=false
            }
        }
                }
                Box(Modifier.weight(1f)){AgentButton("Cancel",!manager.checking){add=false;verifiedKey=false}}
            }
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
    var addLocal by remember{mutableStateOf(false)}
    var removeLocal by remember{mutableStateOf<CortexProject?>(null)}
    var name by remember{mutableStateOf("")}
    var path by remember{mutableStateOf("")}
    LaunchedEffect(Unit){if(vm.status=="Ready")manager.refresh()}
    val enabled=!manager.taskLocked&&!manager.checking&&vm.status=="Ready"
    AgentButton("Ubuntu Home",!manager.taskLocked){vm.chooseSsh(null);close()}
    manager.profiles.forEach{target->
        AgentButton(target.label,enabled){vm.chooseSsh(target);close()}
        if(!target.remote)AgentButton("Remove "+target.name,enabled){removeLocal=target}
    }
    if(manager.notice.isNotBlank())Text(manager.notice,color=uiAccent(),fontSize=12.sp)
    AgentButton("Add Local Project",enabled){addLocal=!addLocal}
    if(addLocal){
        AgentField("Project Name",name,64,placeholder="my-project"){name=it}
        AgentField("Ubuntu Project Directory",path,1024,placeholder="/home/cortex/project"){path=it}
        AgentButton("Register Project",enabled){manager.registerLocal(name,path){addLocal=false}}
    }
    removeLocal?.let{target->
        AksaraGlassAlertDialog(onDismissRequest={removeLocal=null},title={Text("Remove project registration?")},
            text={Text("Project files remain in "+target.label)},
            confirmButton={TextButton(onClick={removeLocal=null;manager.remove(target)}){Text("Remove")}},
            dismissButton={TextButton(onClick={removeLocal=null}){Text("Cancel")}})
    }
}

@Composable internal fun CortexSshConversation(
    manager:CortexSshManager,slot:CortexSlot,automatic:Boolean,modifier:Modifier=Modifier,
    onProjectFiles:()->Unit,onTerminal:()->Unit,onInteractiveAgent:()->Unit,onMcp:()->Unit,ready:(CortexSlot)->Boolean
){
    val target=manager.selected?:return
    val scroll=rememberScrollState()
    val history=manager.history(slot,automatic)
    LaunchedEffect(history.size){scroll.animateScrollTo(scroll.maxValue)}
    Column(modifier.verticalScroll(scroll).padding(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        Text(target.label,color=uiAccent(),fontSize=12.sp)
        if(manager.notice.isNotBlank())Text(manager.notice,color=uiAccent(),fontSize=11.sp)
        val available=manager.canSubmit(if(automatic)manager.automaticSlot()?:slot else slot)
        if(target.remote&&!manager.isVerified(target))Text("Verify this SSH connection in Cortex HUB before sending tasks.",color=uiAccent(),fontSize=12.sp)
        AgentButton(uiLabel("Project Files","Fail Projek"),available,onProjectFiles)
        AgentButton("Project Terminal",!manager.taskLocked,onTerminal)
        AgentButton(uiLabel("MCP Plugins","Plugin MCP"),!manager.taskLocked,onMcp)
        if(!automatic&&slot!=CortexSlot.MAIN)AgentButton(uiLabel("Interactive CLI","CLI Interaktif")+" · "+slot.label,!manager.taskLocked,onInteractiveAgent)
        if(if(automatic)manager.automaticSlot()==CortexSlot.OPENCODE else slot==CortexSlot.OPENCODE){
            AgentButton(if(manager.planMode())"Mode · Plan" else "Mode · Build",!manager.taskLocked){manager.togglePlanMode()}
        }
        val sessionSlot=if(automatic)manager.automaticSlot() else slot.takeUnless{it==CortexSlot.MAIN}
        val providerSlot=manager.proposedSlot(slot,manager.draft(slot,automatic),automatic)
        if(!target.remote&&providerSlot!=CortexSlot.MAIN){
            val profile=manager.vaultProfile(providerSlot)
            val enabled=ready(providerSlot)&&!manager.checking&&!manager.taskLocked
            AgentButton(if(profile==null)uiLabel("Use Android Vault","Guna Vault Android")+" · "+providerSlot.label
                else uiLabel("Use project CLI configuration","Guna konfigurasi CLI projek"),enabled){
                manager.selectVaultProfile(providerSlot)
            }
            if(profile!=null)Text(profile.name+" · "+profile.model,color=uiAccent(),fontSize=11.sp)
        }
        if(sessionSlot!=null){
            val enabled=ready(sessionSlot)&&!manager.checking&&!manager.taskLocked
            if(manager.session(sessionSlot).isEmpty()&&!automatic)AgentButton("Select Last Project Session",enabled){manager.restoreSession(sessionSlot,false)}
            else AgentButton("Start New Project Session",enabled){manager.newSession(sessionSlot,automatic)}
        }else if(automatic){
            AgentButton(uiLabel("Select Last Session","Pilih Sesi Terakhir")+" · "+providerSlot.label,
                ready(providerSlot)&&!manager.checking&&!manager.taskLocked){manager.restoreSession(providerSlot,true)}
        }
        history.forEach{turn->
            CortexAgentBubble(slot,turn.prompt,true)
            if(turn.answer.isNotBlank())CortexAgentBubble(slot,turn.answer,false,turn.status)
            else Text(turn.status,color=uiAccent(),fontSize=11.sp)
            if(turn.tools.isNotEmpty())SelectionContainer{Text(turn.tools.joinToString("\n"),fontSize=11.sp)}
        }
    }
    manager.runningSlot?.let{CortexSharedAgentApproval(it,manager.controllerForApproval())}
    manager.pending?.let{request->
        AksaraGlassAlertDialog(onDismissRequest=manager::dismiss,title={Text("Run in project?")},
            text={Column(Modifier.heightIn(max=320.dp).verticalScroll(rememberScrollState())){
                Text(request.target.label,color=uiAccent(),fontSize=13.sp)
                Text(if(request.slot==CortexSlot.MAIN)"Bash command" else request.slot.label,color=uiAccent(),fontSize=12.sp)
                if(request.slot==CortexSlot.OPENCODE)Text("Mode · "+request.mode,fontSize=11.sp)
                if(request.session.isNotEmpty())Text("Resume selected project session",fontSize=11.sp)
                SelectionContainer{Text(request.prompt,fontSize=12.sp)}
                if(request.slot!=CortexSlot.MAIN){
                    val profile=request.vaultProfile
                    Text(if(profile==null)uiLabel("Uses the project's CLI configuration and permissions.","Menggunakan konfigurasi CLI dan keizinan projek.")
                        else uiLabel("Android Vault on this device","Vault Android pada peranti ini")+" · "+profile.name+" · "+profile.model,fontSize=11.sp)
                    if(profile!=null)Text(uiLabel("Use Vault credentials only with local project configuration you trust.",
                        "Guna kelayakan Vault hanya dengan konfigurasi projek tempatan yang dipercayai."),fontSize=11.sp)
                }
            }},
            confirmButton={TextButton(onClick={manager.confirm(ready)}){Text("Send and Run")}},
            dismissButton={TextButton(onClick=manager::dismiss){Text("Cancel")}})
    }
}
