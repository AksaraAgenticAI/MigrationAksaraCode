package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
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
internal fun AttachmentsPopover(composer:()->Rect?={null},onDismiss:()->Unit,onPick:(String)->Unit,onCamera:()->Unit,onSmartClipboard:()->Unit={},onSharedWorkspace:()->Unit={}) {
    AksaraInteractionMenu(uiLabel("Attachment","Lampiran"),attachmentMenuItems,AksaraMenuAnchor(composer,end=false),onDismiss) { item ->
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

@Composable internal fun VoicePopover(composer:()->Rect?={null},onDismiss:()->Unit,onSelect:(String)->Unit) {
    AksaraInteractionMenu("Audio",voiceMenuItems,AksaraMenuAnchor(composer,end=true),onDismiss) { onSelect(it.category) }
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

/** Attachment and Audio: one small menu above the button that opened it, as tall as its rows. Its name is only spoken. */
@Composable private fun AksaraInteractionMenu(name:String,items:List<AttachmentMenuItem>,above:AksaraMenuAnchor,onDismiss:()->Unit,onSelect:(AttachmentMenuItem)->Unit) {
    AksaraGlassModal(onClose=onDismiss,preferredHeight=Dp.Unspecified,border=Color.Transparent,bottomAligned=true,above=above){
        Column(Modifier.fillMaxWidth().semantics{paneTitle=name}.verticalScroll(rememberScrollState()).padding(vertical=5.dp)){
            items.forEach{item->
                Row(Modifier.fillMaxWidth().heightIn(min=48.dp).semantics{role=Role.Button}
                    .aksaraBouncyClick{onSelect(item)}.padding(horizontal=19.dp),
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
