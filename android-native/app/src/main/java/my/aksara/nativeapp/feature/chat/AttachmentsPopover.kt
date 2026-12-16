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
    AttachmentMenuItem("Skills","PluginHub","plugin"),
    AttachmentMenuItem("Connector","Connectors","attachment-connector"),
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
internal fun AttachmentsPopover(onDismiss:()->Unit,onPick:(String)->Unit,onPlugins:()->Unit,onCameraVision:()->Unit,onMcpPlugins:()->Unit,onConnectors:()->Unit,onSmartClipboard:()->Unit={}) {
    AksaraInteractionSheet("Attachment",attachmentMenuItems,3,onDismiss) { item ->
        when(item.category) {
            "PluginHub" -> onPlugins()
            "SmartClipboard" -> onSmartClipboard()
            "Connectors" -> onConnectors()
            "CameraVision" -> { onDismiss(); onCameraVision() }
            else -> { onDismiss(); onPick(item.category) }
        }
    }
}

/** Navigation only: keep each original plugin catalog and execution owner. */
internal val pluginMenuItems=listOf(
    AttachmentMenuItem("Skills","Plugins","plugin"),
    AttachmentMenuItem("MCP Plugins","McpPlugins","attachment-mcp-nodes")
)

@Composable internal fun PluginsPopover(onDismiss:()->Unit,onSkills:()->Unit,onMcp:()->Unit){
    AksaraInteractionSheet("Skills",pluginMenuItems,0,onDismiss){item->
        if(item.category=="Plugins")onSkills() else onMcp()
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
        "PluginHub"->"plugin"
        "Plugins"->"skills"
        "McpPlugins"->"mcp-plugins"
        "Connectors"->"connectors"
        "voice"->"voice"
        "notes"->"voice-notes"
        "listen"->"reading-mode"
        "translation"->"live-translation"
        else->null
    }
    if(artwork!=null && artwork!="plugin") AksaraIcon(artwork,modifier,AksaraUnifiedGlass.primary,directAsset=true)
    else AksaraIcon(item.icon,modifier,AksaraUnifiedGlass.primary)
}

/** Shared modal shell; no drag handle or second blur owner. */
@Composable private fun AksaraInteractionSheet(title:String,items:List<AttachmentMenuItem>,primaryCount:Int,onDismiss:()->Unit,onSelect:(AttachmentMenuItem)->Unit) {
    AksaraGlassModal(onClose=onDismiss,preferredHeight=Dp.Unspecified,border=Color.Transparent,bottomAligned=true){
        Column(Modifier.fillMaxWidth().padding(AksaraSpacing.dialogPadding),verticalArrangement=Arrangement.spacedBy(8.dp)){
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
