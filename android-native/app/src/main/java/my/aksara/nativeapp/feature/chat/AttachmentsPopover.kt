package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import my.aksara.nativeapp.core.design.*

internal data class AttachmentMenuItem(val label:String,val category:String,val icon:String)
internal val attachmentMenuItems = listOf(
    AttachmentMenuItem("Camera Vision","CameraVision","camera"),
    AttachmentMenuItem("Photos","Foto","attachment-gallery"),

    AttachmentMenuItem("Documents","Dokumen","attachment-folder-open"),
    AttachmentMenuItem("Connector","Connectors","attachment-connector"),
    AttachmentMenuItem("Web Search","WebSearch","search-module"),
    AttachmentMenuItem("Shared Workspace","SharedWorkspace","folder"),
    AttachmentMenuItem("Smart Clipboard","SmartClipboard","cortex-paste")
)

/** Anchored directly above the composer button; stay inside the visible window. */
internal fun attachmentPopupPosition(anchor:IntRect,window:IntSize,popup:IntSize,gap:Int):IntOffset {
    val x=anchor.left.coerceIn(0,(window.width-popup.width).coerceAtLeast(0))
    val above=anchor.top-popup.height-gap
    val below=anchor.bottom+gap
    val y=if(above>=0) above else if(below+popup.height<=window.height) below else above.coerceAtLeast(0)
    return IntOffset(x,y.coerceIn(0,(window.height-popup.height).coerceAtLeast(0)))
}

@Composable
internal fun AttachmentsPopover(onDismiss:()->Unit,onPick:(String)->Unit,onCameraVision:()->Unit,onConnectors:()->Unit,onSmartClipboard:()->Unit={},onWebSearch:()->Unit={},onSharedWorkspace:()->Unit={}) {
    AksaraInteractionSheet("Attachment",attachmentMenuItems,3,onDismiss) { item ->
        when(item.category) {
            "SmartClipboard" -> onSmartClipboard()
            "Connectors" -> onConnectors()
            "CameraVision" -> { onDismiss(); onCameraVision() }
            "WebSearch" -> onWebSearch()
            "SharedWorkspace" -> onSharedWorkspace()
            else -> { onDismiss(); onPick(item.category) }
        }
    }
}

internal val voiceMenuItems=listOf(
    AttachmentMenuItem("Microphone","microphone","mic"),
    AttachmentMenuItem("Voice Chat","voice","voice"),
    AttachmentMenuItem("Voice Notes","notes","voice-notes-signature"),
    AttachmentMenuItem("Listening Mode","listen","headphones"),
    AttachmentMenuItem("Live Translation","translation","live-translation")
)

@Composable internal fun VoicePopover(onDismiss:()->Unit,onSelect:(String)->Unit) {
    AksaraInteractionSheet("Voice & Audio",voiceMenuItems,2,onDismiss) { onSelect(it.category) }
}

/** Illustrated module artwork is distinct from the small action glyphs. */
@Composable private fun AttachmentArtwork(item:AttachmentMenuItem,modifier:Modifier){
    val artwork=when(item.category){
        "CameraVision"->"camera"
        "Foto"->"photos"
        "Dokumen"->"documents"
        "Connectors"->"connectors"
        "voice"->"voice"
        "notes"->"voice-notes"
        "listen"->"reading-mode"
        "translation"->"live-translation"
        else->null
    }
    if(artwork!=null && artwork!="plugin") AksaraIcon(artwork,modifier,AksaraUnifiedGlass.primary,directAsset=true,navigationInk=true)
    else AksaraIcon(item.icon,modifier,AksaraUnifiedGlass.primary,navigationInk=true)
}

/** Shared modal shell; no drag handle or second blur owner. */
@Composable private fun AksaraInteractionSheet(title:String,items:List<AttachmentMenuItem>,primaryCount:Int,onDismiss:()->Unit,onSelect:(AttachmentMenuItem)->Unit) {
    AksaraGlassModal(onClose=onDismiss,preferredHeight=Dp.Unspecified,border=Color.Transparent,bottomAligned=true){
        AksaraModalPages(Modifier.fillMaxWidth().padding(AksaraSpacing.dialogPadding),verticalArrangement=Arrangement.spacedBy(8.dp)){
            AksaraDialogHeader(title,onBack=onDismiss)
            if(primaryCount>0)Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(7.dp)){
                items.take(primaryCount).forEach{item->
                    AksaraGlassSurface(Modifier.weight(1f),radius=14.dp,role=LiquidGlassRole.Row,border=Color.Transparent){
                        Column(Modifier.fillMaxWidth().heightIn(min=82.dp).semantics{role=Role.Button}
                            .aksaraBouncyClick{onSelect(item)}.padding(horizontal=3.dp,vertical=10.dp),
                            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(7.dp)){
                            AttachmentArtwork(item,Modifier.size(26.dp))
                            AksaraText(item.label,size=11f,line=15f,weight=550,textAlign=androidx.compose.ui.text.style.TextAlign.Center,maxLines=2)
                        }
                    }
                }
            }
            items.drop(primaryCount).forEach{item->
                Row(Modifier.fillMaxWidth().heightIn(min=44.dp).semantics{role=Role.Button}
                    .aksaraBouncyClick{onSelect(item)}.padding(horizontal=5.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(11.dp)){
                    AttachmentArtwork(item,Modifier.size(23.dp))
                    AksaraText(item.label,size=14f,weight=550)
                }
            }
        }
    }
}

/** Informational child of Attachment; the normal search capability is always available. */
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
