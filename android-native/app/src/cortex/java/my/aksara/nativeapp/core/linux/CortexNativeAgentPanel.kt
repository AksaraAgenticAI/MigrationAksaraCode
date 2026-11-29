package my.aksara.nativeapp.core.linux

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import my.aksara.nativeapp.core.design.*

private val agentGold=Color(0xFFDFC18B)
private val agentText=Color(0xFFE8E5DF)
private val agentMuted=Color(0xFFB5A9A0)
private val agentGreen=Color(0xFF77D3A0)
private val agentRed=Color(0xFFE07A88)
private val agentEdge=Color(0x669B7761)

@Composable
private fun AgentButton(label:String,enabled:Boolean=true,action:()->Unit) {
    AksaraGlassSurface(Modifier.fillMaxWidth().clickable(enabled=enabled,onClick=action),radius=13.dp,blur=4.dp,brush=GlassGradient,border=agentEdge) {
        Text(label,color=if(enabled)agentGold else agentMuted,fontSize=12.sp,modifier=Modifier.padding(horizontal=10.dp,vertical=11.dp))
    }
}

@Composable
private fun AgentLine(label:String,value:String,color:Color=agentMuted) {
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
        Text(label,color=agentText,fontSize=12.sp,modifier=Modifier.weight(1f))
        Text(value,color=color,fontSize=11.sp)
    }
}

@Composable
private fun AgentField(label:String,value:String,onValue:(String)->Unit) {
    Text(label,color=agentMuted,fontSize=11.sp)
    BasicTextField(value=value,onValueChange={onValue(it.take(160))},singleLine=true,
        textStyle=AksaraTypography.style(size=12f,color=agentText),cursorBrush=SolidColor(agentGold),
        modifier=Modifier.fillMaxWidth().border(1.dp,agentEdge,RoundedCornerShape(10.dp)).padding(9.dp),
        decorationBox={inner->Box{if(value.isEmpty())Text("Default / Empty",color=agentMuted,fontSize=12.sp);inner()}})
}

@Composable
internal fun CortexNativeAgentPanel(slot:CortexSlot,vm:CortexPreviewViewModel,modifier:Modifier=Modifier,onArtifacts:()->Unit) {
    val controller=vm.nativeAgents
    val s=controller.state(slot)
    val health=vm.slotStatus(slot)
    val busy=controller.isBusy(slot)
    val raw=vm.rawActive(slot)
    val usable=health in setOf("Installed","Verified","Setup Required")
    var settings by remember(slot){mutableStateOf(false)}
    var showHistory by remember(slot){mutableStateOf(false)}
    var showEvents by remember(slot){mutableStateOf(false)}
    var showLogs by remember(slot){mutableStateOf(false)}
    val scroll=rememberScrollState()
    LaunchedEffect(s.answer.length,s.activity.size,busy) {
        if(busy&&scroll.maxValue-scroll.value<160)scroll.scrollTo(scroll.maxValue)
    }
    Column(modifier.verticalScroll(scroll).padding(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            AksaraIcon(slot.icon,Modifier.size(36.dp),agentGold)
            Column(Modifier.weight(1f)){
                Text(slot.label,color=agentGold,fontSize=19.sp,fontFamily=AksaraTypography.heading,fontWeight=FontWeight.SemiBold)
                Text(if(slot==CortexSlot.OPENCODE)"Agentic Coding Engine" else "Autonomous Intelligence Engine",color=agentMuted,fontSize=11.sp)
            }
            Text(health,color=if(health in setOf("Verified","Active"))agentGreen else agentGold,fontSize=11.sp)
        }
        AgentLine("Workspace",s.workspace)
        AgentLine("Execution Mode",if(slot==CortexSlot.OPENCODE)s.mode.replaceFirstChar{it.uppercase()} else "Autonomous")
        AgentLine("Model",s.model.ifEmpty{"Engine Default"})
        if(s.session.isNotEmpty())Text("Session: "+s.session,color=agentMuted,fontSize=10.sp)
        if(vm.status!="Ready"){
            Text("Initialize Ubuntu dalam Main Session dahulu.",color=agentMuted,fontSize=12.sp);return@Column
        }
        if(raw){
            Text("Raw Terminal sedang aktif. Hentikan sesi itu sebelum menggunakan Native Interface.",color=agentGold,fontSize=12.sp)
            AgentButton("Open Raw Terminal"){vm.showRaw(slot)}
            AgentButton("Stop Raw Terminal"){vm.stopRaw(slot)}
            return@Column
        }
        s.pending?.let{request->
            HorizontalDivider(color=agentEdge)
            Text(when(request.operation){"install"->"Install / Repair Agent";"test"->"Verify Provider Inference";else->"Approve Agent Execution"},color=agentGold,fontFamily=AksaraTypography.heading,fontSize=15.sp)
            Text(when(request.operation){
                "install"->"Pasang atau repair agent rasmi dan dependency Ubuntu yang diperlukan. Internet dan storage diperlukan; profil sedia ada dikekalkan."
                "test"->"Satu inference sebenar menggunakan provider yang dikonfigurasi. Kuota atau caj provider mungkin digunakan."
                else->"Agent menggunakan provider dan permission polisi asal. Ia boleh menjalankan tools atau mengubah fail; workspace bukan sandbox tambahan. Caj provider mungkin berlaku. Tiada auto-approval atau bypass ditambah."
            },color=agentText,fontSize=12.sp)
            if(request.prompt.isNotEmpty())Text(request.prompt.take(1800),color=agentText,fontSize=12.sp)
            AgentButton("Confirm"){vm.confirmNative(slot)}
            AgentButton("Cancel"){controller.dismiss(slot)}
            if(s.status=="Resource Restricted") Text("RAM atau suhu peranti tidak mengizinkan kerja berat.",color=agentRed,fontSize=11.sp)
            return@Column
        }
        if(s.operation=="install"&&(busy||s.stages.isNotEmpty()||s.status=="Failed")) {
            Text("Native Installation Progress",color=agentGold,fontFamily=AksaraTypography.heading,fontSize=14.sp)
            val stages=if(slot==CortexSlot.OPENCODE)listOf("preflight" to "Environment Preflight","download" to "Download & SHA256 Verification","extract" to "Binary Extraction","launcher" to "Native Launcher Verification","receipt" to "Installation Receipt")
                else listOf("preflight" to "Environment Preflight","source" to "Pinned Repository","environment" to "UV & Python Environment","compatibility" to "Native Child Execution","dependencies" to "Python Dependencies","products" to "Runtime Products","launcher" to "Launcher Verification","receipt" to "Installation Receipt")
            val completed=stages.count{s.stages[it.first]=="completed"}
            LinearProgressIndicator(progress={completed.toFloat()/stages.size},modifier=Modifier.fillMaxWidth(),color=agentGold)
            for((key,label)in stages){
                val value=when(s.stages[key]){"completed"->"Verified";"running"->if(busy)"Running" else "Interrupted";else->"Pending / Skipped"}
                AgentLine(label,value,if(value=="Verified")agentGreen else if(value=="Running")agentGold else agentMuted)
            }
            Text("Stage count, bukan peratus download. Checkpoint atau pemasangan sedia ada boleh melangkau stage.",color=agentMuted,fontSize=10.sp)
        }
        if(s.status!="Idle") AgentLine("Last Operation",s.status,if(s.status in setOf("Completed","Verified","Installed"))agentGreen else if(s.status=="Failed")agentRed else agentGold)
        s.exit?.let{AgentLine("Exit Code",it.toString())}
        if(busy){
            LinearProgressIndicator(modifier=Modifier.fillMaxWidth(),color=agentGold)
            AgentButton("Cancel Operation"){controller.cancel(slot)}
        }
        if(s.prompt.isNotEmpty()) {
            Text("Objective",color=agentGold,fontSize=12.sp)
            Text(s.prompt.take(2000),color=agentText,fontSize=12.sp)
        }
        if(s.answer.isNotEmpty()) {
            Text("Agent Response",color=agentGold,fontFamily=AksaraTypography.heading,fontSize=14.sp)
            SelectionContainer{Text(s.answer.take(100000),color=agentText,fontSize=13.sp)}
        }
        if(s.logs.isNotEmpty()){
            TextButton(onClick={showLogs=!showLogs}){Text(if(showLogs)"Hide Installer Logs" else "View Live Logs",color=agentGold)}
            if(showLogs){Text("Private diagnostic output; common credential patterns are masked, but review before sharing.",color=agentMuted,fontSize=10.sp);SelectionContainer{Text(s.logs.joinToString("\n"),color=agentMuted,fontSize=10.sp)}}
        }
        if(s.activity.isNotEmpty()){
            TextButton(onClick={showEvents=!showEvents}){Text(if(showEvents)"Hide Live Events" else "View Live Events (${s.activity.size})",color=agentGold)}
            val events=if(showEvents)s.activity else s.activity.takeLast(3)
            events.forEach{Text(it,color=agentMuted,fontSize=11.sp)}
        }
        if(s.inspection.isNotEmpty()){
            Text(s.inspection.replaceFirstChar{it.uppercase()},color=agentGold,fontFamily=AksaraTypography.heading,fontSize=14.sp)
            if(s.inspection=="workspaces"&&!busy){s.results.forEach{name->AgentButton("Use "+name){controller.selectWorkspace(slot,name)}}}
            else if(s.inspection=="history"&&slot==CortexSlot.OPENCODE&&!busy){
                s.results.forEach{row->val id=row.substringBefore(" · ");if(id.startsWith("ses_")&&Regex("[A-Za-z0-9_.:-]{1,160}").matches(id))AgentButton("Resume "+row){controller.resumeSession(slot,id)}else Text(row,color=agentText,fontSize=11.sp)}
            }else SelectionContainer{Column(verticalArrangement=Arrangement.spacedBy(3.dp)){s.results.forEach{Text(it,color=agentText,fontSize=11.sp)}}}
            if(!busy)TextButton(onClick={controller.closeInspection(slot)}){Text("Close Details",color=agentGold)}
        }
        if(busy)return@Column
        if(!usable){
            if(health=="Checking"){Text("Checking executable health…",color=agentMuted,fontSize=11.sp);return@Column}
            AgentButton(if(health in setOf("Degraded","Interrupted"))"Repair Agent" else "Install Agent"){vm.requestNative(slot,"install")}
            AgentButton("Refresh Health"){vm.refreshNative()}
            AgentButton("Raw Terminal"){vm.showRaw(slot)}
            Text("Pemasangan native memerlukan pengesahan; raw terminal kekal sebagai fallback.",color=agentMuted,fontSize=11.sp)
            return@Column
        }
        HorizontalDivider(color=agentEdge)
        if(settings) {
            var workspace by remember(slot,s.workspace){mutableStateOf(s.workspace)}
            var model by remember(slot,s.model){mutableStateOf(s.model)}
            var provider by remember(slot,s.provider){mutableStateOf(s.provider)}
            var session by remember(slot,s.session){mutableStateOf(s.session)}
            var mode by remember(slot,s.mode){mutableStateOf(s.mode)}
            var error by remember{mutableStateOf(false)}
            AgentField("Workspace Name",workspace){workspace=it}
            if(slot==CortexSlot.OPENCODE)Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){
                TextButton(onClick={mode="plan"}){Text(if(mode=="plan")"✓ Plan" else "Plan",color=agentGold)}
                TextButton(onClick={mode="build"}){Text(if(mode=="build")"✓ Build" else "Build",color=agentGold)}
            }
            AgentField("Model Override (Not API Key)",model){model=it}
            if(slot==CortexSlot.HERMES)AgentField("Provider Override",provider){provider=it}
            AgentField("Resume Session ID",session){session=it}
            Text("Kosongkan session untuk sesi baharu. Tukar workspace memulakan sesi baharu.",color=agentMuted,fontSize=10.sp)
            AgentButton("Apply Settings"){if(controller.settings(slot,workspace,mode,model,provider,session))settings=false else error=true}
            if(error)Text("Workspace atau format ID/model tidak sah.",color=agentRed,fontSize=11.sp)
            TextButton(onClick={settings=false}){Text("Cancel",color=agentGold)}
        }else{
            AgentButton("Workspace, Model & Session"){settings=true}
            AgentButton("Select Existing Workspace"){controller.inspect(slot,"workspaces")}
            AgentButton("Configure Provider"){vm.showRaw(slot,"provider")}
            AgentButton("Verify Default Provider Inference"){vm.requestNative(slot,"test")}
            AgentButton("Engine Session History"){controller.inspect(slot,"history")}
            if(slot==CortexSlot.OPENCODE){
                AgentButton("Available Models"){controller.inspect(slot,"models")}
                AgentButton("Files Changed"){controller.inspect(slot,"changes")}
                AgentButton("Git Diff"){controller.inspect(slot,"diff")}
            }else{
                AgentButton("Memory Explorer"){controller.inspect(slot,"memory")}
                AgentButton("Local Skills"){controller.inspect(slot,"skills")}
                AgentButton("Tool Configuration Summary"){controller.inspect(slot,"tools")}
            }
            AgentButton("Workspace Artifacts"){controller.inspect(slot,"artifacts")}
            AgentButton("Open Storage Manager",action=onArtifacts)
            if(s.turns.isNotEmpty()){
                TextButton(onClick={showHistory=!showHistory}){Text(if(showHistory)"Hide Local Turns" else "Local Turns (${s.turns.size})",color=agentGold)}
                if(showHistory)s.turns.asReversed().forEach{turn->
                    Text("${turn.workspace} · ${turn.status}",color=agentGold,fontSize=11.sp)
                    Text(turn.prompt.take(500),color=agentMuted,fontSize=11.sp)
                    Text(turn.answer.take(2000),color=agentText,fontSize=12.sp)
                }
            }
            AgentButton("New Session"){controller.resumeSession(slot,"")}
            AgentButton("Raw Terminal"){vm.showRaw(slot)}
            AgentButton("Refresh Health"){vm.refreshNative()}
        }
        Text("Native Interface menggunakan event rasmi engine. Tiada fasa planning, tool atau test yang direka. Provider credential menggunakan wizard rasmi.",color=agentMuted,fontSize=10.sp)
    }
}
