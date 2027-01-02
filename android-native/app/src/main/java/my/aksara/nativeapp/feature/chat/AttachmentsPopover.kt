package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.*
import my.aksara.nativeapp.core.design.*

internal data class AttachmentMenuItem(val label:String,val category:String,val icon:String)
internal val attachmentMenuItems = listOf(
    AttachmentMenuItem("Camera","Camera","camera"),
    AttachmentMenuItem("Photos","Foto","attachment-gallery"),
    AttachmentMenuItem("Documents","Dokumen","attachment-folder-open"),
    AttachmentMenuItem("Smart Clipboard","SmartClipboard","cortex-paste")
)

@Composable
internal fun AttachmentsPopover(onDismiss:()->Unit,onPick:(String)->Unit,onCamera:()->Unit,onSmartClipboard:()->Unit={},onSharedWorkspace:()->Unit={}) {
    AksaraInteractionSheet("Attachment",attachmentMenuItems,onDismiss) { item ->
        when(item.category) {
            "SmartClipboard" -> onSmartClipboard()
            "Camera" -> { onDismiss(); onCamera() }
            "SharedWorkspace" -> onSharedWorkspace()
            else -> { onDismiss(); onPick(item.category) }
        }
    }
}

/** Out of sight for now (owner decision 2027-01-01). Dictation itself is whole: put this back into [voiceMenuItems] to show it. */
internal val microphoneMenuItem=AttachmentMenuItem("Microphone","microphone","mic")
internal val voiceMenuItems=listOf(
    AttachmentMenuItem("Voice Chat","voice","waveform"),
    AttachmentMenuItem("Voice Notes","notes","voice-notes-signature"),
    AttachmentMenuItem("Listening Mode","listen","headphones"),
    AttachmentMenuItem("Live Translation","translation","live-translation")
)

@Composable internal fun VoicePopover(onDismiss:()->Unit,onSelect:(String)->Unit) {
    AksaraInteractionSheet("Audio",voiceMenuItems,onDismiss) { onSelect(it.category) }
}

/** Illustrated module artwork is distinct from the small action glyphs. */
@Composable private fun AttachmentArtwork(item:AttachmentMenuItem,modifier:Modifier){
    val artwork=when(item.category){
        "Camera"->"camera"
        "Foto"->"photos"
        "Dokumen"->"documents"
        "notes"->"voice-notes"
        "listen"->"reading-mode"
        "translation"->"live-translation"
        else->null
    }
    if(artwork!=null) AksaraIcon(artwork,modifier,AksaraUnifiedGlass.primary,directAsset=true,navigationInk=true)
    else AksaraIcon(item.icon,modifier,AksaraUnifiedGlass.primary,navigationInk=true)
}

/** Attachment and Audio: one sheet, one kind of row, as tall as its rows. No drag handle or second blur owner. */
@Composable private fun AksaraInteractionSheet(title:String,items:List<AttachmentMenuItem>,onDismiss:()->Unit,onSelect:(AttachmentMenuItem)->Unit) {
    AksaraGlassModal(onClose=onDismiss,preferredHeight=Dp.Unspecified,border=Color.Transparent,bottomAligned=true){
        AksaraModalPages(Modifier.fillMaxWidth().padding(AksaraSpacing.dialogPadding),verticalArrangement=Arrangement.spacedBy(8.dp)){
            AksaraDialogHeader(title,onBack=onDismiss)
            items.forEach{item->
                Row(Modifier.fillMaxWidth().heightIn(min=48.dp).semantics{role=Role.Button}
                    .aksaraBouncyClick{onSelect(item)}.padding(horizontal=5.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(11.dp)){
                    AttachmentArtwork(item,Modifier.size(23.dp))
                    AksaraText(item.label,size=14f,weight=550)
                }
            }
        }
    }
}

/** Informational child of the Dashboard; the normal search capability is always available. */
@Composable internal fun WebSearchInfoDialog(onBack:()->Unit) {
    AksaraGlassModal(onClose=onBack,preferredHeight=Dp.Unspecified,border=Color.Transparent){
        Column(Modifier.fillMaxWidth().padding(AksaraSpacing.dialogPadding),
            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(12.dp)){
            AksaraDialogHeader("Web Search",onBack=onBack)
            Spacer(Modifier.height(4.dp))
            AksaraIcon("globe",Modifier.size(32.dp),AksaraUnifiedGlass.primary)
            AksaraText(uiLabel("Always available","Sentiasa tersedia"),size=16f,weight=550,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
            AksaraText(uiLabel("Aksara searches the web when needed\nfor relevant, up-to-date information.","Aksara mencari di web apabila perlu\nuntuk maklumat terkini dan relevan."),
                Modifier.fillMaxWidth(),size=12f,line=18f,color=AksaraUnifiedGlass.secondary,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
            Spacer(Modifier.height(4.dp))
        }
    }
}
