package my.aksara.nativeapp.core.linux

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.res.painterResource
import my.aksara.nativeapp.R
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.chat.AksaraSettingsCluster
import my.aksara.nativeapp.feature.chat.AksaraSettingsRow
import my.aksara.nativeapp.feature.chat.AksaraSettingsSwitch
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import my.aksara.nativeapp.feature.chat.AksaraReportIssuePage
import my.aksara.nativeapp.feature.chat.LocalAccountSettings
import my.aksara.nativeapp.feature.chat.AksaraRuntimeJournal
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import android.content.SharedPreferences

/** Which dialog is open in the workspace, where it was opened from and what it is about. */
internal class CortexDialogState(private val inputPreferences:SharedPreferences,storageFolder:MutableState<String>) {
    var dialog by mutableStateOf("")
    var dialogOrigin by mutableStateOf("")
    var tutorialSubject by mutableStateOf("")
        private set
    /** What is typed in the Dashboard's search; null while its pill rests. Kept while a found tutorial is open. */
    var tutorialSearch by mutableStateOf<String?>(null)
    /** A project's files are a page of another card; closing it returns to the projects. */
    private var fromProjects by mutableStateOf(false)
    private var fromTutorial by mutableStateOf(false)
    var selectedMessage by mutableStateOf<CortexMessageSelection?>(null)
    var clipboardItems by mutableStateOf(emptyList<String>())
    var browserRequest by mutableStateOf<String?>(null)
    var storageFolder by storageFolder
    var extraKeys by mutableStateOf(inputPreferences.getBoolean("extra_keys",false))
        private set
    val open get()=dialog.isNotEmpty() || browserRequest!=null
    fun toggleExtraKeys() {
        extraKeys=!extraKeys
        inputPreferences.edit().putBoolean("extra_keys",extraKeys).apply()
    }
    /** Opened from the header, so closing it returns to the workspace. */
    fun openFromHeader(destination:String){dialogOrigin="";fromTutorial=false;fromProjects=false;tutorialSearch=null;dialog=destination}
    fun openFromExplore(destination:String){openFromHeader(destination);dialogOrigin="Explore"}
    /** Opened from the Dashboard, so closing it returns there. */
    fun openFromDashboard(destination:String,tutorialSubject:String=""){
        this.tutorialSubject=tutorialSubject
        dialogOrigin=DASHBOARD
        fromTutorial=false;fromProjects=false
        dialog=destination
    }
    /** The place a tutorial is about; closing it returns to that tutorial. */
    fun openFromTutorial(place:CortexTutorialPlace){
        fromTutorial=true
        dialog=place.route
    }
    fun openFromProjects(page:String){fromProjects=true;dialog=page}
    /** One step back: a page returns to the page it was opened from. */
    fun closeDialog(){
        clipboardItems=emptyList()
        val tutorial=fromTutorial&&CortexTutorialPlace.entries.any{it.route==dialog}
        if(tutorial)fromTutorial=false
        val projects=fromProjects&&dialog in setOf("Storage","Project Files")
        fromProjects=false
        dialog=when {
            projects -> "Projects"
            tutorial -> "Tutorial Library"
            dialog in setOf("Runtime Event Journal","Dependency Inventory") ->
                if(dialogOrigin in setOf(DASHBOARD,"Explore")) "Doctor" else "Settings:Doctor"
            dialog=="Uninstall Ubuntu" -> "Settings:Ubuntu"
            dialog=="Settings:Licences" -> "Settings:About Cortex"
            dialogOrigin==DASHBOARD && isCortexHubPage(dialog) -> {
                dialogOrigin=""
                DASHBOARD
            }
            dialogOrigin=="Explore"&&isCortexHubPage(dialog)->{dialogOrigin="";""}
            dialog.startsWith("Settings:") -> "Settings"
            else -> {
                dialogOrigin=""
                ""
            }
        }
    }
    companion object {
        const val DASHBOARD="Dashboard"
    }
}

/**
 * Every dialog of the Cortex workspace. Always composed, so a document picked for import or export still arrives when
 * the dialog that asked for it was closed.
 */
@Composable
internal fun CortexDialogState.CortexDialogs(vm:CortexPreviewViewModel,dashboardScroll:androidx.compose.foundation.lazy.grid.LazyGridState,setInput:(String)->Unit,onEraseLocal:suspend()->Boolean,privacyEnabled:Boolean) {
    val context=LocalContext.current
    val selectedSlot=vm.selectedSlot
    val mainSelected=selectedSlot==CortexSlot.MAIN
    val project=vm.ssh.selected
    fun openRuntimeSetup(){dialog="";dialogOrigin="";vm.selectSlot(CortexSlot.MAIN);if(vm.status !in setOf("Setup","Installing","Checking"))vm.checkRuntime()}
    val transcriptStore=remember(context.applicationContext){my.aksara.nativeapp.core.storage.SessionStore(context.applicationContext)}
    val transcriptScope=rememberCoroutineScope()
    var transcriptBusy by remember {mutableStateOf(false)}
    var transcriptNotice by remember {mutableStateOf("")}
    var savedOutput by remember {mutableStateOf<my.aksara.nativeapp.core.storage.TerminalOutputCheckpoint?>(null)}
    var outputSlot by remember {mutableStateOf(CortexSlot.MAIN)}
    var exportPath by rememberSaveable { mutableStateOf("") }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::importDocument) }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri -> uri?.let { vm.exportDocument(exportPath,it) } }
    fun command(value: String) {
        if(vm.ssh.taskLocked)return
        if(vm.ssh.selected!=null){
            vm.ssh.report("Switch to Local to use this Ubuntu command.")
        }else{
            vm.selectSlot(CortexSlot.MAIN)
            vm.mainDraft=value
        }
        dialog="";dialogOrigin=""
    }
    /** Runs where the user sees it; a busy Terminal gets the line in the composer instead. */
    fun terminal(line:String){
        if(vm.ssh.taskLocked)return
        vm.chooseSsh(null);vm.selectSlot(CortexSlot.MAIN)
        if(!vm.composer.runAtPrompt(line))vm.mainDraft=line
        dialog="";dialogOrigin=""
    }
    val browserLifecycle=androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    browserRequest?.let { url ->
        CortexModal("Open Cortex Browser",onClose={browserRequest=null}) {
            Text(url,color=uiTextColor(AksaraUnifiedGlass.primary),fontSize=12.sp)
            CortexModalAction("Open Cortex Browser","external") {
                if(browserRequest==url && vm.activeCount>0 &&
                    browserLifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)){
                    browserRequest=null
                    runCatching { my.aksara.nativeapp.feature.dashboard.openInBrowser(context,url) }
                }
            }
        }
    }
    if(dialog==CortexDialogState.DASHBOARD && browserRequest==null)CortexDashboard(dashboardScroll,tutorialSearch,{tutorialSearch=it},onClose={closeDialog()},
        onOpen={openFromDashboard(it)},onTutorials={openFromDashboard("Tutorial Library",it)})
    else if(dialog=="MCP Plugins" && browserRequest==null){
        my.aksara.nativeapp.feature.chat.McpPluginsDialog(onClose={closeDialog()})
    }
    else if(dialog=="Settings:Update" && browserRequest==null)my.aksara.nativeapp.feature.update.UpdatePage(onClose={closeDialog()})
    else if(dialog=="Message Actions" && browserRequest==null) selectedMessage?.let{message->
        val actions=buildList {
            add(my.aksara.nativeapp.feature.chat.MessageContextAction("Copy","copy"){
                val clipboard=context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Cortex",message.text))
            })
            if(message.fromUser&&selectedSlot==message.slot&&!vm.nativeAgents.isBusy(message.slot))add(my.aksara.nativeapp.feature.chat.MessageContextAction("Reuse","repeat"){setInput(message.text)})
            if(message.cacheIndex!=null&&message.expectedTurn!=null&&!vm.nativeAgents.isBusy(message.slot)&&!vm.nativeAgents.queueRunning(message.slot))
                add(my.aksara.nativeapp.feature.chat.MessageContextAction("Delete local copy","trash"){
                    vm.nativeAgents.deleteLocalMessage(message.slot,message.cacheIndex,message.expectedTurn,message.fromUser)
                })
            add(my.aksara.nativeapp.feature.chat.MessageContextAction("Details","inspector"){selectedMessage=message;dialog="Message Details"})
        }
        my.aksara.nativeapp.feature.chat.MessageContextDialog(actions,onClose={selectedMessage=null;closeDialog()},
            onSelect={action->selectedMessage=null;closeDialog();action.run()})
    }
    else if(dialog=="Message Details" && browserRequest==null) CortexModal("Details",onClose={selectedMessage=null;closeDialog()}){
        selectedMessage?.let{message->
            Text(if(message.fromUser)"Sent" else "Received",color=uiTextColor(AksaraUnifiedGlass.primary))
            Text(message.slot.label,color=uiTextColor(AksaraUnifiedGlass.primary))
            message.status?.let{Text(it,color=uiTextColor(AksaraUnifiedGlass.primary))}
            message.expectedTurn?.completedAtMs?.let{Text(java.time.Instant.ofEpochMilli(it).toString(),color=uiTextColor(AksaraUnifiedGlass.primary))}
            Text(uiLabel("Delete local copy affects only the encrypted display cache, not the engine session.","Padam salinan tempatan hanya menjejaskan cache paparan disulitkan, bukan sesi engine."),color=uiTextColor(AksaraUnifiedGlass.primary),fontSize=11.sp)
        }
    }
    else if(dialog.isNotEmpty() && browserRequest==null) CortexModal(
        title=dialog.substringAfter("Settings:").let {
            when(dialog) {
                "Settings:Runtime" -> "System Monitor"
                "Tutorial Library" -> "Tutorial Library"
                else -> it
            }
        },
        onClose={closeDialog()},
        runtimeEmpty=vm.status=="Setup"&&dialog.substringAfter("Settings:") in setOf("Ubuntu","OpenCode","Packages","GitHub","SSH","Doctor","Projects","Backup")
    ) {
            when(dialog.removePrefix("Settings:")) {
                "SSH" -> if(vm.status!="Ready")CortexRuntimeRequired(vm.status){openRuntimeSetup()} else CortexSshManagerPanel(vm,onTerminal={target,operation->
                    if(vm.openSshTerminal(target,operation)){dialog="";dialogOrigin=""}
                    else vm.ssh.report("No terminal slot available for this SSH operation.")
                })
                "Projects" -> if(vm.status!="Ready")CortexRuntimeRequired(vm.status){openRuntimeSetup()} else CortexProjectsPanel(vm,
                    onTerminal={terminal(it)},onFiles={folder->storageFolder=folder;openFromProjects("Storage")},
                    onServer={target,page->
                        vm.chooseSsh(target)
                        when(page){
                            ServerPage.TERMINAL->if(vm.openSshTerminal(target,"shell")){dialog="";dialogOrigin=""} else vm.ssh.report("No terminal slot available for this SSH operation.")
                            ServerPage.TASK->{dialog="";dialogOrigin=""}
                            ServerPage.FILES->openFromProjects("Project Files")
                        }
                    },onStarted={dialog="";dialogOrigin=""})
                "Backup" -> if(vm.status!="Ready")CortexRuntimeRequired(vm.status){openRuntimeSetup()} else CortexBackupPanel(vm.backup)
                "Project Files" -> project?.let { target->
                    Text(target.label,color=uiTextColor(AksaraUnifiedGlass.primary),fontSize=12.sp)
                    val inspector=if(mainSelected)CortexSlot.OPENCODE else selectedSlot
                    CortexProjectFiles(inspector,vm,target)
                }
                "Tutorial Library" -> CortexTutorialLibrary(tutorialSubject){place->
                    if(place==CortexTutorialPlace.TERMINAL){dialog="";dialogOrigin="";vm.selectSlot(CortexSlot.MAIN)} else openFromTutorial(place)
                }
                "Settings" -> SettingsMenu()
                "Account" -> LocalAccountSettings()
                "Keyboard" -> AksaraSettingsCluster {
                    AksaraSettingsSwitch("Terminal Extra Keys",extraKeys,{
                        toggleExtraKeys()
                        if(!extraKeys)vm.resetExtraModifiers()
                    },icon="keyboard")
                    // The very keys that stand above the keyboard, only to look at here.
                    Column(Modifier.padding(top=2.dp,bottom=12.dp).graphicsLayer{alpha=if(extraKeys)1f else .55f}.clearAndSetSemantics{},verticalArrangement=Arrangement.spacedBy(7.dp)) {
                        terminalExtraKeys.forEach{row->Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                            row.filter{it!="Keyboard"}.forEach{key->AksaraGlassSurface(Modifier.weight(1f).height(36.dp),radius=12.dp,border=Color.Transparent){AksaraText(key,Modifier.align(Alignment.Center),size=11f,line=14f,weight=600,maxLines=1,softWrap=false)}}
                        }}
                    }
                }
                "Ubuntu","OpenCode" -> {
                    val slot=if(dialog.substringAfter("Settings:")=="Ubuntu")CortexSlot.MAIN else CortexSlot.OPENCODE
                    if(vm.status!="Ready")CortexRuntimeRequired(vm.status){openRuntimeSetup()} else {
                    val idle={!vm.busy && !vm.rawActive(slot)&&!vm.nativeAgents.isBusy(slot)&&!vm.nativeAgents.queueRunning(slot)&&vm.nativeAgents.state(slot).pending==null}
                    CortexProfiles(slot,canChange=idle,onActivated={vm.nativeAgents.profileChanged(slot,it)},evidence=vm.nativeAgents.providerEvidence(slot))
                    CortexModalAction("Open "+slot.label,slot.icon){vm.selectSlot(slot);dialog="";dialogOrigin=""}
                    // Offered only while it can start; a running task would refuse it without a word.
                    if(slot!=CortexSlot.MAIN&&idle()) CortexModalAction("Test Connection","network"){
                        vm.selectSlot(slot);dialog="";dialogOrigin="";vm.requestNative(slot,"test","")
                    }
                    }
                    // Ubuntu's own lifecycle: reachable whenever an installation exists, also when it fails to start.
                    if(slot==CortexSlot.MAIN && vm.status !in setOf("Setup","Installing","Checking") && !vm.busy)
                        CortexModalAction(uiLabel("Uninstall Ubuntu","Nyahpasang Ubuntu"),"trash"){dialog="Uninstall Ubuntu"}
                }
                "Privacy" -> my.aksara.nativeapp.feature.chat.AksaraPrivacyDataControl(onErase=onEraseLocal,enabled=privacyEnabled)
                "Report a Problem" -> AksaraReportIssuePage()
                "About Cortex" -> CortexAbout{dialog="Settings:Licences"}
                "Licences" -> AksaraSettingsCluster(readable=true){Column(Modifier.padding(vertical=10.dp)){my.aksara.nativeapp.feature.chat.OpenSourceNotices()}}
                "Smart Clipboard" -> {
                    my.aksara.nativeapp.feature.chat.SmartClipboardContent(clipboardItems,selectedSlot.label,
                        onPaste={item->setInput(item);closeDialog()},
                        onClear={CortexClipboardHistory.clear(context);clipboardItems=emptyList()})
                }
                "Runtime" -> {
                    CortexMonitor(vm.activeCount,MAX_CORTEX_SESSIONS,vm.status,vm.readySince,vm.developerOverlayReady,rememberCortexMetrics(vm.readySince))
                    AksaraSettingsCluster {
                    if(!transcriptBusy && vm.session?.emulator!=null) AksaraSettingsRow("Save Output","save",{
                        val output=vm.session?.emulator?.screen?.transcriptText
                        if(output!=null) {
                            val snapshot=my.aksara.nativeapp.core.storage.TerminalOutputCheckpoint.capture(selectedSlot.name,output)
                            transcriptBusy=true
                            transcriptScope.launch {
                                try {transcriptStore.saveTerminalOutput(snapshot);transcriptNotice="Output saved"}
                                catch(e:CancellationException){throw e}
                                catch(_:Exception){transcriptNotice="Save failed"}
                                finally{transcriptBusy=false}
                            }
                        }
                    })
                    AksaraSettingsRow("Saved Output","archive",{
                        if(!transcriptBusy){outputSlot=selectedSlot;savedOutput=null;transcriptNotice="";dialog="Saved Output"}
                    })
                    }
                    if(transcriptNotice.isNotBlank()) Text(transcriptNotice,color=uiTextColor(AksaraUnifiedGlass.secondary),fontSize=11.sp)
                }
                "Saved Output" -> {
                    LaunchedEffect(outputSlot) {
                        transcriptBusy=true
                        try {savedOutput=transcriptStore.loadTerminalOutput(outputSlot.name)}
                        catch(e:CancellationException){throw e}
                        catch(_:Exception){transcriptNotice="Read failed"}
                        finally{transcriptBusy=false}
                    }
                    Text(outputSlot.label,color=uiTextColor(AksaraUnifiedGlass.primary),fontSize=12.sp)
                    val output=savedOutput
                    if(transcriptBusy)Text(uiLabel("Loading…","Memuatkan…"),color=uiTextColor(AksaraUnifiedGlass.secondary),fontSize=11.sp)
                    else if(output==null)Text(transcriptNotice.ifBlank{"No saved output"},color=uiTextColor(AksaraUnifiedGlass.secondary),fontSize=11.sp)
                    else {
                        Text(java.text.DateFormat.getDateTimeInstance().format(java.util.Date(output.savedAt)),color=uiTextColor(AksaraUnifiedGlass.secondary),fontSize=10.sp)
                        if(output.truncated)Text(uiLabel("Latest 65,536 characters","65,536 aksara terakhir"),color=uiTextColor(AksaraUnifiedGlass.secondary),fontSize=10.sp)
                        androidx.compose.foundation.text.selection.SelectionContainer {
                            Text(output.text,color=uiTextColor(AksaraUnifiedGlass.primary),fontFamily=FontFamily(my.aksara.nativeapp.core.design.KeptFont(R.font.jetbrains_mono_semibold)),fontSize=12.sp)
                        }
                        CortexModalAction("Delete Saved Output","trash") {
                            transcriptBusy=true
                            transcriptScope.launch {
                                try {transcriptStore.deleteTerminalOutput(outputSlot.name);savedOutput=null;transcriptNotice=""}
                                catch(e:CancellationException){throw e}
                                catch(_:Exception){transcriptNotice="Delete failed"}
                                finally{transcriptBusy=false}
                            }
                        }
                        if(transcriptNotice.isNotBlank())Text(transcriptNotice,color=uiTextColor(AksaraUnifiedGlass.secondary),fontSize=11.sp)
                    }
                }
                "Doctor" -> CortexDoctorPanel(vm.status,command={command(it)},recheck={openRuntimeSetup()},
                    onInventory={dialog="Dependency Inventory"},onJournal={dialog="Runtime Event Journal"})
                // Explicit, separate confirmation, opened from Ubuntu settings; nothing is removed from a list row itself.
                "Uninstall Ubuntu" -> {
                    Text(uiLabel("This stops every Terminal and agent and permanently deletes Ubuntu, including its home directory and workspaces. Shared storage shortcuts are removed as links; the files they point to are not deleted.","Ini menghentikan semua Terminal dan agent serta memadam Ubuntu secara kekal, termasuk direktori home dan ruang kerjanya. Pintasan storan kongsi dipadam sebagai pautan; fail yang ditunjuk tidak dipadam."),color=uiTextColor(AksaraUnifiedGlass.primary),fontSize=12.sp)
                    CortexModalAction(uiLabel("Uninstall permanently","Nyahpasang secara kekal"),"trash"){dialog="";vm.uninstallUbuntu()}
                    CortexModalAction(uiLabel("Keep Ubuntu","Kekalkan Ubuntu"),"close"){dialog="Settings:Ubuntu"}
                }
                "Dependency Inventory" -> CortexDependencyInventory()
                "Runtime Event Journal" -> AksaraRuntimeJournal()
                "Storage" -> {
                    val storage = CortexStorageStatus()
                    val granted = storage?.granted == true
                    CortexStatusLine(uiLabel("Storage Access","Akses Storan"),storage?.let{if(it.granted) "Granted" else "Not Granted"} ?: "Checking")
                    val used = storage?.let{if(it.total>0) (1f-it.free.toFloat()/it.total).coerceIn(0f,1f) else null}
                    CortexMeter("Storage Usage",used)
                    CortexStatusLine("Available Storage",storage?.let{android.text.format.Formatter.formatFileSize(context,it.free)} ?: "Checking")
                    if(storage!=null && !granted) CortexModalAction(uiLabel("Allow Access","Benarkan Akses"),"shield") {
                        runCatching { context.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,Uri.parse("package:"+context.packageName))) }
                            .recoverCatching { context.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
                    }
                    CortexModalAction(uiLabel("Clean Installer Cache","Bersihkan Cache Pemasang"),"trash"){vm.cleanInstallerCache()}
                    if(vm.maintenanceNotice.isNotBlank())Text(vm.maintenanceNotice,color=uiTextColor(AksaraUnifiedGlass.secondary),fontSize=11.sp)
                    CortexStorageBrowser(
                        vm=vm,folder=storageFolder,
                        onFolder={storageFolder=it},
                        onImport={importer.launch(arrayOf("*/*"))},
                        onExport={entry->
                            exportPath=entry.relative
                            exporter.launch(entry.name)
                        }
                    )
                }
                "GitHub" -> CortexGitHubPanel(vm.status,command={command(it)},onRuntimeSetup={openRuntimeSetup()})
                "Packages" -> CortexPackagesPanel(vm.status,command={command(it)},onRuntimeSetup={openRuntimeSetup()})
                else -> Unit
            }
    }
}

@Composable
internal fun CortexDialogState.SettingsMenu() {
    AksaraSettingsCluster { my.aksara.nativeapp.feature.chat.AksaraAccountCard { dialog="Settings:Account" } }
    AksaraSettingsCluster {
        AksaraSettingsRow("Ubuntu","ubuntu",{dialog="Settings:Ubuntu"},iconColor=AksaraUnifiedGlass.primary,navigationInk=true)
        AksaraSettingsRow("OpenCode","opencode",{dialog="Settings:OpenCode"},iconColor=AksaraUnifiedGlass.primary,navigationInk=true)
        AksaraSettingsRow("Keyboard","keyboard",{dialog="Settings:Keyboard"},iconColor=AksaraUnifiedGlass.primary)
        AksaraSettingsRow("System Monitor","system-monitor",{dialog="Settings:Runtime"},iconColor=AksaraUnifiedGlass.primary,navigationInk=true)
    }
    AksaraSettingsCluster {
        AksaraSettingsRow(uiLabel("Privacy","Privasi"),"privacy",{dialog="Settings:Privacy"},iconColor=AksaraUnifiedGlass.primary,navigationInk=true)
        AksaraSettingsRow("Update","download",{dialog="Settings:Update"},iconColor=AksaraUnifiedGlass.primary)
        AksaraSettingsRow(uiLabel("About","Tentang"),"info",{dialog="Settings:About Cortex"},iconColor=AksaraUnifiedGlass.primary)
        AksaraSettingsRow(uiLabel("Report a Problem","Laporkan Masalah"),"report-issue",{dialog="Settings:Report a Problem"},iconColor=AksaraUnifiedGlass.primary)
    }
}

@Composable
private fun CortexAbout(onLicences:()->Unit) {
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=26.dp,border=Color.Transparent,refractionScale=.7f,readable=true){
        Column(Modifier.fillMaxWidth().padding(horizontal=20.dp,vertical=26.dp),verticalArrangement=Arrangement.spacedBy(9.dp),horizontalAlignment=Alignment.CenterHorizontally){
            Box(Modifier.size(84.dp),contentAlignment=Alignment.Center){
                Image(
                    painter=painterResource(R.drawable.humanistic_ubuntu),
                    contentDescription="Ubuntu mark",
                    contentScale=androidx.compose.ui.layout.ContentScale.Fit,
                    modifier=Modifier.size(72.dp)
                )
            }
            AksaraText("AKSARA CORTEX",size=24f,weight=750,family=AksaraTypography.heading,color=AksaraUnifiedGlass.primary)
            AksaraText("UNIFIED EXECUTION ENGINE",size=12f,weight=650,tracking=1.1f,color=AksaraColors.muted)
            AksaraText("A native Linux environment for autonomous agents, software development and system execution on Android.",size=14f,line=21f,color=AksaraUnifiedGlass.secondary,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
            Spacer(Modifier.height(2.dp))
            AksaraText("Part of the Aksara ecosystem",size=13f,weight=550,color=AksaraUnifiedGlass.primary)
        }
    }
    AksaraSettingsCluster { AksaraSettingsRow(uiLabel("Open source licences","Lesen sumber terbuka"),"documents",onLicences) }
}
