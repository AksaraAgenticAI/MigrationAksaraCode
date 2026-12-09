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

    AttachmentMenuItem("Documents","Dokumen","document-intelligence"),
    AttachmentMenuItem("Skill Plugins","Plugins","plugin"),
    AttachmentMenuItem("MCP Plugins","McpPlugins","attachment-mcp-nodes")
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
internal fun AttachmentsPopover(onDismiss:()->Unit,onPick:(String)->Unit,onPlugins:()->Unit,onCameraVision:()->Unit,onMcpPlugins:()->Unit) {
    AksaraAnchoredMenu(attachmentMenuItems,onDismiss) { item ->
        when(item.category) {
            "Plugins" -> onPlugins()
            "McpPlugins" -> onMcpPlugins()
            "CameraVision" -> { onDismiss(); onCameraVision() }
            else -> { onDismiss(); onPick(item.category) }
        }
    }
}

internal val voiceMenuItems=listOf(
    AttachmentMenuItem("Microphone","microphone","mic"),
    AttachmentMenuItem("Voice Chat","voice","voice"),
    AttachmentMenuItem("Voice Notes","notes","document-intelligence"),
    AttachmentMenuItem("Listening Mode","listen","headphones"),
    AttachmentMenuItem("Live Translation","translation","live-translation")
)

@Composable internal fun VoicePopover(onDismiss:()->Unit,onVoiceChat:()->Unit) {
    // The audio engine is the next PR. Do not invoke legacy recording or pretend it works.
    AksaraAnchoredMenu(voiceMenuItems,onDismiss,alignEnd=true,enabled={it.category=="voice"}) { onVoiceChat() }
}

@Composable private fun AksaraAnchoredMenu(items:List<AttachmentMenuItem>,onDismiss:()->Unit,alignEnd:Boolean=false,
    enabled:(AttachmentMenuItem)->Boolean={true},onSelect:(AttachmentMenuItem)->Unit) {
    var closing by remember { mutableStateOf(false) }
    val motion=aksaraMotionAllowed()
    val latestDismiss by rememberUpdatedState(onDismiss)
    fun dismiss() { if(motion) closing=true else onDismiss() }
    LaunchedEffect(closing) {
        if(closing) { kotlinx.coroutines.delay(AksaraMotionTokens.exitMs.toLong()); latestDismiss() }
    }
    val density=androidx.compose.ui.platform.LocalDensity.current
    val gap=with(density){8.dp.roundToPx()}
    val position=remember(gap,alignEnd){object:PopupPositionProvider {
        override fun calculatePosition(anchorBounds:IntRect,windowSize:IntSize,layoutDirection:LayoutDirection,popupContentSize:IntSize):IntOffset {
            val pos=attachmentPopupPosition(anchorBounds,windowSize,popupContentSize,gap)
            return if(alignEnd) pos.copy(x=(anchorBounds.right-popupContentSize.width).coerceIn(0,(windowSize.width-popupContentSize.width).coerceAtLeast(0))) else pos
        }
    }}
    Popup(popupPositionProvider=position,onDismissRequest={dismiss()},
        properties=PopupProperties(focusable=true,dismissOnBackPress=true,dismissOnClickOutside=true)) {
        AksaraGlassSurface(Modifier.width(220.dp).aksaraAttachmentEntrance(closing,if(alignEnd)1f else 0f),radius=28.dp,role=LiquidGlassRole.Floating,border=Color.Transparent) {
            Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                items.forEach { item ->
                    val available=enabled(item)
                    Row(Modifier.fillMaxWidth().height(45.dp)
                        .semantics { role=Role.Button }
                        .aksaraBouncyClick(enabled=!closing&&available) { onSelect(item) },
                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        AksaraGlassSurface(Modifier.size(36.dp),radius=999.dp,shape=CircleShape,role=LiquidGlassRole.Row,border=Color.Transparent) {
                            AksaraIcon(item.icon,Modifier.align(Alignment.Center).size(20.dp),if(available)AksaraUnifiedGlass.primary else AksaraUnifiedGlass.secondary)
                        }
                        AksaraText(item.label,size=14f,line=18f,weight=500,color=if(available)AksaraUnifiedGlass.primary else AksaraUnifiedGlass.secondary)
                    }
                }
            }
        }
    }
}
