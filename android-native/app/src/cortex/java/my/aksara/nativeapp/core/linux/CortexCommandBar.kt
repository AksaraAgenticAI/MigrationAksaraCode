package my.aksara.nativeapp.core.linux

import androidx.compose.foundation.*
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.chat.AdaptiveComposerLayout
import my.aksara.nativeapp.feature.chat.AksaraComposerPlaceholder
import my.aksara.nativeapp.feature.chat.AksaraSendGlyph
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*

/** Back to the running or finished task while the shell is in front. */
@Composable
internal fun CortexTaskReturn(running:Boolean,onOpen:()->Unit) {
    AksaraButton(if(running)uiLabel("Task running · Show","Tugasan berjalan · Papar") else uiLabel("Show last task","Papar tugasan terakhir"),
        onOpen,Modifier.fillMaxWidth(),height=33.dp,radius=999.dp,size=11f)
}

/** Terminal keys a touch keyboard lacks. Ctrl and Alt latch for one key press. */
@Composable
internal fun CortexExtraKeys(vm:CortexPreviewViewModel) {
    terminalExtraKeys.forEach { keys ->
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(3.dp)) {
            keys.forEach { key ->
                val active=(key=="Ctrl" && vm.extraCtrl)||(key=="Alt" && vm.extraAlt)
                AksaraGlassSurface(Modifier.weight(1f).height(31.dp).aksaraBouncyClick { vm.extraKey(key) },radius=9.dp,border=if(active)uiAccent() else Color.Transparent) {
                    Box(Modifier.fillMaxSize().semantics { contentDescription=if(key=="Keyboard") "Show terminal keyboard" else key },contentAlignment=Alignment.Center){
                        val artwork=when(key){
                            "↑"->"up";"↓"->"down";"←"->"arrow-left";"→"->"arrow-right";"Keyboard"->"keyboard";else->null
                        }
                        if(artwork!=null) AksaraIcon(artwork,Modifier.size(16.dp),if(active)uiAccent() else AksaraUnifiedGlass.primary)
                        else AksaraText(key,size=11.5f,line=14f,weight=600,color=if(active)uiAccent() else AksaraUnifiedGlass.primary,maxLines=1,softWrap=false)
                    }
                }
            }
        }
    }
}

/** Why the last line was kept instead of running, with the choice when it could be a command or a task. */
@Composable
internal fun CortexComposerNotice(vm:CortexPreviewViewModel,value:String,onAccepted:()->Unit) {
    vm.composer.composerNotice?.let{hold->
        Text(when(hold){
            CortexComposer.ComposerHold.TASK_RUNNING->uiLabel("A task is still running. Your instruction was kept, not sent to the shell; send it when the task finishes.","Tugasan masih berjalan. Arahan anda disimpan, tidak dihantar ke shell; hantar selepas tugasan selesai.")
            CortexComposer.ComposerHold.AGENT_NOT_READY->uiLabel("The engineering agent is not ready. Your instruction was kept, not sent to the shell.","Agen kejuruteraan belum sedia. Arahan anda disimpan, tidak dihantar ke shell.")
            CortexComposer.ComposerHold.DIRECTORY_UNAVAILABLE->vm.composer.directoryIssue?.let{CortexWorkingDirectory.explain(it,uiLabel("en","ms")=="en")}.orEmpty()
            CortexComposer.ComposerHold.SHELL_OR_TASK->if(vm.composer.interpreting)uiLabel("This could be a command or a task. Asking your AI provider; you can choose now.","Ini mungkin command atau tugasan. Sedang bertanya AI provider anda; anda boleh pilih sekarang.") else uiLabel("This could be a command or a task. Nothing has run yet.","Ini mungkin command atau tugasan. Tiada apa-apa dijalankan lagi.")
            CortexComposer.ComposerHold.TOO_LONG->uiLabel("This instruction is longer than an agent accepts. Shorten it or put the details in a file.","Arahan ini lebih panjang daripada had agent. Pendekkan atau letakkan butiran dalam fail.")
        },color=uiTextColor(AksaraUnifiedGlass.primary),fontSize=11.sp)
        if(hold==CortexComposer.ComposerHold.SHELL_OR_TASK)Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
            AksaraButton(uiLabel("Run in Terminal","Jalankan di Terminal"),{vm.composer.confirmCommand(value)},Modifier.weight(1f),height=36.dp)
            AksaraButton(uiLabel("Send to Agent","Hantar kepada Agent"),{if(vm.composer.routeComposer(value,asTask=true))onAccepted()},Modifier.weight(1f),height=36.dp)
        }
    }
}

/** One glass command dock; Enter remains valid with an empty command (interactive shells).
 * Long-press Enter sends the existing PTY interrupt without a permanent header button. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun CortexCommandBar(
    value:String,enabled:Boolean,placeholder:String,onValueChange:(String)->Unit,
    onPaste:()->Unit,onEnter:()->Unit,onInterrupt:()->Unit,canInterrupt:Boolean,
    syntaxHighlight:Boolean=false,suggestion:String="",adaptive:Boolean=false,onFocused:()->Unit={}
) {
    var focused by remember { mutableStateOf(false) }
    val edge by animateColorAsState(if(focused && enabled) uiAccent().copy(alpha=.88f) else Color.Transparent,
        animationSpec=tween(140),label="Command focus")
    // Main Chat's composer typography (16/24 Inter at the shared optical weight, adaptive contrast shadow).
    val style=AksaraTypography.style(16f,24f,color=uiTextColor(AksaraUnifiedGlass.primary)).copy(fontFamily=FluidityTypography.body)
    if(adaptive) {
        AksaraGlassSurface(Modifier.fillMaxWidth().heightIn(min=48.dp,max=164.dp),radius=24.dp,blur=1.dp,
            role=LiquidGlassRole.Floating,border=edge) {
            AdaptiveComposerLayout(draft=value,style=style,animate=aksaraAnimationsEnabled(),
                attachment={
                    Box(Modifier.size(40.dp).clip(RoundedCornerShape(20.dp))
                        .semantics{contentDescription="Paste command"}.aksaraBouncyClick(enabled=enabled,onClick=onPaste),
                        contentAlignment=Alignment.Center) {
                        AksaraIcon("cortex-paste",Modifier.size(21.dp),if(enabled)uiIconAccent() else AksaraUnifiedGlass.secondary.copy(alpha=.45f))
                    }
                },
                editor={
                    BasicTextField(value=value,onValueChange=onValueChange,enabled=enabled,
                        modifier=Modifier.fillMaxWidth().padding(horizontal=3.dp,vertical=2.dp)
                            .onFocusChanged{focused=it.isFocused;if(it.isFocused)onFocused()}.semantics{contentDescription="Agent message"},
                        textStyle=style,singleLine=false,minLines=1,maxLines=Int.MAX_VALUE,cursorBrush=SolidColor(uiTextColor(AksaraUnifiedGlass.primary)),
                        keyboardOptions=KeyboardOptions(imeAction=ImeAction.Default),
                        decorationBox={inner->Box(contentAlignment=Alignment.CenterStart){
                            if(value.isEmpty())AksaraComposerPlaceholder(placeholder)
                            inner()
                        }})
                },
                actions={
                    Box(Modifier.size(40.dp).semantics{contentDescription=if(canInterrupt)"Enter; long press to interrupt session" else "Enter"}
                        .aksaraMotionCombinedClick(enabled=enabled||canInterrupt,onClickLabel="Enter",
                            onLongClickLabel=if(canInterrupt)"Interrupt session" else null,
                            onLongClick=if(canInterrupt)onInterrupt else null,onClick={if(enabled)onEnter()}),
                        contentAlignment=Alignment.Center){AksaraSendGlyph(enabled||canInterrupt)}
                })
        }
        return
    }
    AksaraGlassSurface(Modifier.fillMaxWidth().height(48.dp),radius=24.dp,blur=1.dp,
        role=LiquidGlassRole.Floating,border=edge) {
        Row(Modifier.fillMaxSize().padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(20.dp))
                .semantics { contentDescription="Paste command" }.clickable(enabled=enabled,onClick=onPaste),
                contentAlignment=Alignment.Center) {
                AksaraIcon("cortex-paste",Modifier.size(21.dp),if(enabled)uiIconAccent() else AksaraUnifiedGlass.secondary.copy(alpha=.45f))
            }
            BasicTextField(value=value,onValueChange=onValueChange,
                modifier=Modifier.weight(1f).fillMaxHeight().onFocusChanged { focused=it.isFocused;if(it.isFocused)onFocused() },
                enabled=enabled,singleLine=true,
                visualTransformation=if(syntaxHighlight) androidx.compose.ui.text.input.VisualTransformation{ source ->
                    val annotated=androidx.compose.ui.text.AnnotatedString.Builder(source)
                    Regex("""'[^']*'|"[^"]*"|(?<!\S)--?[\w-]+|\b\d+\b|[|;&<>]""").findAll(source.text).forEach{m->
                        annotated.addStyle(androidx.compose.ui.text.SpanStyle(color=if(m.value.startsWith("-"))AksaraUnifiedGlass.primary else AksaraUnifiedGlass.ready),m.range.first,m.range.last+1)
                    }
                    androidx.compose.ui.text.input.TransformedText(annotated.toAnnotatedString(),androidx.compose.ui.text.input.OffsetMapping.Identity)
                } else androidx.compose.ui.text.input.VisualTransformation.None,
                textStyle=style,
                cursorBrush=SolidColor(uiTextColor(AksaraUnifiedGlass.primary)),
                keyboardOptions=KeyboardOptions(imeAction=ImeAction.Send),
                keyboardActions=KeyboardActions(onSend={if(enabled) onEnter()}),
                decorationBox={inner ->
                    Box(Modifier.fillMaxSize().padding(horizontal=7.dp),contentAlignment=Alignment.CenterStart) {
                        if(value.isEmpty()) AksaraComposerPlaceholder(placeholder)
                        Row(verticalAlignment=Alignment.CenterVertically){
                            Box(Modifier.weight(1f)){inner()}
                            if(suggestion.isNotEmpty()&&focused) Text(suggestion.removePrefix(value),style=style.copy(color=uiTextColor(AksaraUnifiedGlass.secondary)),maxLines=1,overflow=TextOverflow.Ellipsis,
                                modifier=Modifier.widthIn(max=100.dp).clickable{onValueChange(suggestion)}.semantics{contentDescription="Complete command from history"})
                        }
                    }
                })
            Box(Modifier.size(40.dp)
                .semantics { contentDescription=if(canInterrupt) "Enter; long press to interrupt session" else "Enter" }
                .aksaraMotionCombinedClick(enabled=enabled || canInterrupt,onClickLabel="Enter",
                    onLongClickLabel=if(canInterrupt) "Interrupt session" else null,
                    onLongClick=if(canInterrupt) onInterrupt else null,
                    onClick={if(enabled) onEnter()}),contentAlignment=Alignment.Center) {
                AksaraSendGlyph(enabled || canInterrupt)
            }
        }
    }
}

/** The two rows above the keyboard. Settings shows the same ones. */
internal val terminalExtraKeys=listOf(listOf("Esc","Tab","Ctrl","Alt","Home","↑","End"),listOf("Ins","Del","PgUp","←","↓","→","PgDn","Keyboard"))
