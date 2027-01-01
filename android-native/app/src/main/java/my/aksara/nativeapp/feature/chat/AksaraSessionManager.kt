package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import my.aksara.nativeapp.core.design.*

/** Import, export, share and delete across saved conversations. Opened from Settings and from the Dashboard. */
@Composable
internal fun AksaraSessionManager(
    state: ChatState,
    onClose: () -> Unit,
    onExportSessions: () -> Unit,
    onExportSession: (String?) -> Unit,
    onImportSessions: () -> Unit,
    onDeleteSession: suspend (String) -> Boolean
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedSessionId by rememberSaveable { mutableStateOf<String?>(null) }
    var choosingSession by rememberSaveable { mutableStateOf(false) }
    var sessionAction by rememberSaveable { mutableStateOf("") }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val sessions = remember(state.archive, state.sessionStarts, state.messages) { conversationList(state) }
    val selected = sessions.firstOrNull { it.startId == selectedSessionId }
    val canManage = state.loaded && !state.busy && !deleting

    fun back(){when {confirmDelete->confirmDelete=false;choosingSession->choosingSession=false;else->onClose()}}
    val backProgress=fluidityBackProgress(enabled=true,animated=aksaraMotionAllowed(),onBack={back()})
    CompositionLocalProvider(LocalFluidityBackProgress provides backProgress) {
    AksaraGlassModal(onClose = {back()}, preferredHeight = androidx.compose.ui.unit.Dp.Unspecified) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            AksaraDialogHeader(uiLabel("Session","Sesi"),onBack={back()})
            Spacer(Modifier.height(13.dp))
            AksaraModalPages(
                Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                val shareTitle=uiLabel("Share Aksara conversation","Kongsi perbualan Aksara")
                val userLabel=uiLabel("You","Kau")
                fun choose(action:String){
                    sessionAction=action;selectedSessionId=null;choosingSession=true;confirmDelete=false
                }
                if(choosingSession){
                    AksaraText(when(sessionAction){
                        "export"->uiLabel("Export Session","Eksport sesi")
                        "share"->uiLabel("Share Session","Kongsi sesi")
                        else->uiLabel("Delete or Clear Session","Padam atau Kosongkan Sesi")
                    },size=12f,weight=600)
                    AksaraFixedLazyPages(Modifier.fillMaxWidth().heightIn(max=230.dp),
                        verticalArrangement=Arrangement.spacedBy(6.dp)){
                        items(sessions,key={"manage-"+it.startId}){session->
                            AksaraGlassSurface(Modifier.fillMaxWidth().aksaraBouncyClick(enabled=canManage){
                                selectedSessionId=session.startId;choosingSession=false
                                when(sessionAction){
                                    "export"->{onExportSession(session.startId);selectedSessionId=null}
                                    "share"->{shareConversation(context,session,shareTitle,userLabel);selectedSessionId=null}
                                    "delete"->confirmDelete=true
                                }
                            },radius=12.dp){
                                AksaraText(conversationTitle(session,state.sessionMarks),Modifier.fillMaxWidth().padding(10.dp),size=11f)
                            }
                        }
                    }
                    AksaraButton(uiLabel("Cancel","Batal"),{choosingSession=false;selectedSessionId=null},Modifier.fillMaxWidth())
                }else if(confirmDelete&&selected!=null){
                    val permanent=DefaultPinnedChats.permanent(selected.startId)
                    AksaraText(conversationTitle(selected,state.sessionMarks),size=12f,weight=600)
                    AksaraText(if(permanent)uiLabel("Clear all messages in this chat? The chat itself will remain.","Kosongkan semua mesej? Chat ini akan kekal.") else uiLabel("Permanently delete this session from local storage? This cannot be undone.","Padam sesi ini secara kekal dari storan tempatan? Tindakan ini tidak boleh dibatalkan."),size=11f,line=17f)
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        AksaraButton(uiLabel("Cancel","Batal"),{confirmDelete=false;selectedSessionId=null},Modifier.weight(1f),enabled=!deleting)
                        AksaraButton(if(permanent)uiLabel("Clear","Kosongkan") else uiLabel("Yes, delete","Ya, padam"),{
                            val target=selectedSessionId?:return@AksaraButton
                            deleting=true
                            scope.launch{
                                try{if(deleteConversation(target,onDeleteSession)){selectedSessionId=null;confirmDelete=false}}
                                finally{deleting=false}
                            }
                        },Modifier.weight(1f),enabled=canManage)
                    }
                }else{
                    AksaraButton("Import JSON",onImportSessions,Modifier.fillMaxWidth(),height=43.dp,size=11f,enabled=canManage)
                    AksaraButton(uiLabel("Export All Sessions","Eksport semua sesi"),onExportSessions,Modifier.fillMaxWidth(),height=43.dp,size=11f,enabled=canManage&&sessions.isNotEmpty())
                    AksaraButton(uiLabel("Export Session","Eksport sesi"),{choose("export")},Modifier.fillMaxWidth(),height=43.dp,size=11f,enabled=canManage&&sessions.isNotEmpty())
                    AksaraButton(uiLabel("Share Session","Kongsi sesi"),{choose("share")},Modifier.fillMaxWidth(),height=43.dp,size=11f,enabled=canManage&&sessions.isNotEmpty())
                    AksaraButton(uiLabel("Delete or Clear Session","Padam atau Kosongkan Sesi"),{choose("delete")},Modifier.fillMaxWidth(),height=43.dp,size=11f,enabled=canManage&&sessions.isNotEmpty())
                }
            }
        }
    }
    }
}
