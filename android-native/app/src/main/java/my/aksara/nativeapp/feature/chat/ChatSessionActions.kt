package my.aksara.nativeapp.feature.chat

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.core.storage.SessionMarks

/** The person chooses the receiving app in the system sheet; nothing is sent here. */
internal fun shareConversation(context:Context,session:ArchivedConversation,sheetTitle:String,userLabel:String) {
    val body=session.messages.joinToString("\n\n"){message->
        (if(message.role=="user")userLabel else "Aksara")+": "+message.text
    }
    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,body),sheetTitle))
}
internal suspend fun deleteConversation(startId:String,delete:suspend(String)->Boolean):Boolean {
    val deleted=try{delete(startId)}catch(e:CancellationException){throw e}catch(_:Exception){false}
    if(!deleted||!DefaultPinnedChats.permanent(startId))NativeRuntimeBus.publishNotice(if(deleted)WorkspaceNoticeKind.SESSION_DELETED else WorkspaceNoticeKind.SESSION_DELETE_FAILED)
    return deleted
}

/** Pin, rename, share, export and delete for one saved conversation. */
@Composable internal fun ConversationActionsDialog(
    session:ArchivedConversation,marks:SessionMarks,enabled:Boolean,onClose:()->Unit,
    onPin:suspend(String,Boolean)->Boolean,onRename:suspend(String,String)->Boolean,
    onExport:(String?)->Unit,onDelete:suspend(String)->Boolean
) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val id=session.startId
    val title=conversationTitle(session,marks)
    val pinned=id in marks.pinned
    val permanent=DefaultPinnedChats.permanent(id)
    var page by rememberSaveable(id){mutableStateOf("")}
    var name by rememberSaveable(id){mutableStateOf(title)}
    var working by remember{mutableStateOf(false)}
    fun back(){if(page.isNotEmpty())page="" else onClose()}
    val backProgress=fluidityBackProgress(enabled=true,animated=aksaraMotionAllowed(),pages=null,closes={page.isEmpty()},onBack={back()})
    fun mark(change:suspend()->Boolean){
        if(working)return
        working=true
        scope.launch{
            try{if(change())onClose() else NativeRuntimeBus.publishNotice(WorkspaceNoticeKind.SESSION_MARK_FAILED)}
            finally{working=false}
        }
    }
    CompositionLocalProvider(LocalFluidityBackProgress provides backProgress) {
    AksaraGlassModal(onClose={back()},preferredHeight=Dp.Unspecified,imeAware=true,refinedWallpaperOptics=true) {
        AksaraModalPages(Modifier.fillMaxWidth().padding(AksaraSpacing.dialogPadding),verticalArrangement=Arrangement.spacedBy(9.dp)) {
            AksaraDialogHeader(when(page){
                "rename"->uiLabel("Rename Chat","Namakan Semula Chat")
                "delete"->if(permanent)uiLabel("Clear Messages","Kosongkan Mesej") else uiLabel("Delete Chat","Padam Chat")
                else->uiLabel("Chat","Chat")
            },onBack={back()})
            when(page) {
                "rename"->{
                    val field=uiLabel("Chat name","Nama chat")
                    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=13.dp,role=LiquidGlassRole.Row,border=Color.Transparent) {
                        BasicTextField(name,{name=it.take(SessionMarks.TITLE_MAX)},
                            Modifier.fillMaxWidth().padding(12.dp).semantics{contentDescription=field},singleLine=true,
                            textStyle=AksaraTypography.style(14f,20f,color=uiTextColor(AksaraUnifiedGlass.primary)).copy(fontFamily=FluidityTypography.body),
                            cursorBrush=SolidColor(uiAccent()))
                    }
                    AksaraText(uiLabel("Leave it empty to use the first message.","Kosongkan untuk guna mesej pertama."),size=11f,line=16f,color=AksaraUnifiedGlass.secondary)
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        AksaraButton(uiLabel("Cancel","Batal"),{page=""},Modifier.weight(1f),enabled=!working)
                        AksaraButton(uiLabel("Save","Simpan"),{mark{onRename(id,name)}},Modifier.weight(1f),enabled=!working)
                    }
                }
                "delete"->{
                    AksaraText(title,size=12f,weight=600)
                    AksaraText(if(permanent)uiLabel("Clear all messages in this chat? The chat itself will remain.","Kosongkan semua mesej? Chat ini akan kekal.") else uiLabel("Permanently delete this session from local storage? This cannot be undone.","Padam sesi ini secara kekal dari storan tempatan? Tindakan ini tidak boleh dibatalkan."),size=11f,line=17f)
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        AksaraButton(uiLabel("Cancel","Batal"),{page=""},Modifier.weight(1f),enabled=!working)
                        AksaraButton(if(permanent)uiLabel("Clear","Kosongkan") else uiLabel("Yes, delete","Ya, padam"),{
                            working=true
                            scope.launch{try{if(deleteConversation(id,onDelete))onClose()}finally{working=false}}
                        },Modifier.weight(1f),enabled=enabled&&!working)
                    }
                }
                else->{
                    val shareTitle=uiLabel("Share Aksara conversation","Kongsi perbualan Aksara")
                    val userLabel=uiLabel("You","Kau")
                    AksaraText(title,size=12f,line=17f,weight=600,color=AksaraUnifiedGlass.secondary)
                    AksaraSettingsCluster {
                        if(!permanent)AksaraSettingsRow(if(pinned)uiLabel("Unpin","Nyahsemat") else uiLabel("Pin","Semat"),"pin",{mark{onPin(id,!pinned)}})
                        if(!permanent)AksaraSettingsRow(uiLabel("Rename","Namakan Semula"),"pencil",{name=title;page="rename"})
                        AksaraSettingsRow(uiLabel("Share","Kongsi"),"share",{shareConversation(context,session,shareTitle,userLabel)})
                        AksaraSettingsRow(uiLabel("Export JSON","Eksport JSON"),"download",{if(enabled)onExport(id)})
                        AksaraSettingsRow(if(permanent)uiLabel("Clear Messages","Kosongkan Mesej") else uiLabel("Delete","Padam"),"trash",{if(enabled)page="delete"},iconColor=AksaraSemanticColour.error)
                    }
                }
            }
        }
    }
    }
}
