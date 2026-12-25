package my.aksara.nativeapp.feature.selection

import android.app.Application
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.core.linux.CortexClipboardHistory
import my.aksara.nativeapp.feature.chat.*

private const val LIMIT_MS=90_000L

/** [answer] is a parameter so a test can reply without a network. */
@Composable internal fun SelectedTextSheet(text:String,editable:Boolean,locked:Boolean,onUnlock:(()->Unit,(String)->Unit)->Unit,
    onClose:()->Unit,onReplace:(String)->Unit,onChat:(String)->Unit,
    answer:suspend (Application,String,(String)->Unit)->String={app,question,delta->OneQuestion.answer(app,question,SelectedText.ROLE,delta)}) {
    val context=LocalContext.current
    val appearance=remember(context.applicationContext){AksaraAppearanceController(context)}
    val photo=rememberAksaraWallpaperPhoto(appearance)
    val scene=remember{HazeState()}
    CompositionLocalProvider(LocalAksaraAppearance provides appearance,LocalAksaraWallpaperPhoto provides photo,
        LocalBackdrop provides scene,LocalFluidityEnabled provides true) {
        Box(Modifier.fillMaxSize()) {
            // The other app stays visible around the sheet. The glass still needs Aksara's own wallpaper to refract, so
            // the still picture is recorded for it here at an opacity nobody can see.
            CompositionLocalProvider(LocalAksaraMotionLocked provides true) {
                Box(Modifier.fillMaxSize().graphicsLayer{alpha=.004f}){ChatWallpaper(Modifier.fillMaxSize().hazeSource(scene))}
            }
            AksaraGlassModal(onClose,Dp.Unspecified,border=Color.Transparent,bottomAligned=true,imeAware=true,sound=true) {
                SelectedTextContent(text,editable,locked,onUnlock,onReplace,onChat,answer)
            }
        }
    }
}

@Composable private fun SelectedTextContent(text:String,editable:Boolean,locked:Boolean,onUnlock:(()->Unit,(String)->Unit)->Unit,
    onReplace:(String)->Unit,onChat:(String)->Unit,answer:suspend (Application,String,(String)->Unit)->String) {
    val context=LocalContext.current
    val app=context.applicationContext as Application
    val english=uiLabel("en","ms")=="en"
    val scope=rememberCoroutineScope()
    val onDevice=remember{LocalModelUiCatalog.selectedForChat(app)}
    var unlocked by rememberSaveable{mutableStateOf(!locked)}
    var ask by rememberSaveable{mutableStateOf("")}
    var task by remember{mutableStateOf<SelectedTextTask?>(null)}
    var result by remember{mutableStateOf("")}
    var error by remember{mutableStateOf("")}
    var copied by remember{mutableStateOf(false)}
    var work by remember{mutableStateOf<Job?>(null)}
    val busy=work!=null
    val cannotUnlock=uiLabel("Unlock Aksara first.","Buka kunci Aksara dahulu.")
    val slow=uiLabel("The answer took too long. Try again.","Jawapan mengambil masa terlalu lama. Cuba lagi.")
    fun run(next:SelectedTextTask) {
        work?.cancel()
        task=next;result="";error="";copied=false
        SelectedText.refusal(text,onDevice,english)?.let{error=it;work=null;return}
        lateinit var job:Job
        job=scope.launch(start=kotlinx.coroutines.CoroutineStart.LAZY) {
            try{
                val reply=withTimeout(LIMIT_MS){answer(app,SelectedText.prompt(next,text,ask,english)){part->scope.launch{if(work===job)result+=part}}}
                if(work===job)result=SelectedText.result(UnifiedContextEngine.visibleAssistantText(reply))
            }catch(_:TimeoutCancellationException){if(work===job){result="";error=slow}}
            catch(e:CancellationException){throw e}
            catch(e:Exception){if(work===job){result="";error=ChatTurnFailure.message(e,false).trim()}}
            finally{if(work===job)work=null}
        }
        work=job
        job.start()
    }
    fun choose(next:SelectedTextTask) {
        if(next==SelectedTextTask.ASK&&ask.isBlank())return
        if(unlocked)run(next) else onUnlock({unlocked=true;run(next)}){error=it.ifBlank{cannotUnlock}}
    }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(AksaraSpacing.dialogPadding),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        AksaraRoleText("Aksara",AksaraTypeRole.DIALOG_TITLE)
        AksaraText(text.trim(),Modifier.testTag("selected-text"),size=13f,line=18f,color=AksaraUnifiedGlass.secondary,maxLines=3,overflow=TextOverflow.Ellipsis)
        for(row in listOf(SelectedTextTask.TRANSLATE to SelectedTextTask.SUMMARISE,SelectedTextTask.EXPLAIN to SelectedTextTask.CORRECT))
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                for(item in row.toList())AksaraButton(uiLabel(item.en,item.ms),{choose(item)},
                    Modifier.weight(1f).testTag("selected-"+item.name.lowercase()),icon=item.icon,size=12.5f,height=44.dp,radius=999.dp)
            }
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            AksaraGlassSurface(Modifier.weight(1f),radius=22.dp,border=Color.Transparent) {
                Box(Modifier.fillMaxWidth().heightIn(min=44.dp).padding(horizontal=15.dp,vertical=11.dp),contentAlignment=Alignment.CenterStart) {
                    val hint=uiLabel("Ask about this text","Tanya tentang teks ini")
                    if(ask.isEmpty())AksaraText(hint,size=12.5f,color=AksaraUnifiedGlass.secondary)
                    BasicTextField(ask,{ask=it.take(SelectedText.MAX_ASK)},Modifier.fillMaxWidth().testTag("selected-ask-field").semantics{contentDescription=hint},maxLines=3,
                        textStyle=AksaraTypography.style(13f,18f,color=AksaraUnifiedGlass.primary),cursorBrush=SolidColor(AksaraColors.foregroundInk),
                        keyboardOptions=KeyboardOptions(imeAction=ImeAction.Send),keyboardActions=KeyboardActions(onSend={choose(SelectedTextTask.ASK)}))
                }
            }
            AksaraButton("",{choose(SelectedTextTask.ASK)},Modifier.size(44.dp).testTag("selected-ask").semantics{contentDescription=uiLabelNow(english,"Ask","Tanya")},icon="send",enabled=ask.isNotBlank())
        }
        if(busy&&result.isBlank())AksaraText(uiLabel("Working…","Sedang bekerja…"),Modifier.testTag("selected-working"),size=12f,color=AksaraUnifiedGlass.secondary)
        if(result.isNotBlank())AksaraGlassSurface(Modifier.fillMaxWidth(),radius=16.dp,role=LiquidGlassRole.Row,border=Color.Transparent) {
            Box(Modifier.fillMaxWidth().heightIn(max=280.dp).verticalScroll(rememberScrollState()).padding(14.dp)) {
                FluidityMarkdown(result,Modifier.testTag("selected-result"),size=14f,line=20f)
            }
        }
        if(error.isNotBlank())AksaraText(error,Modifier.testTag("selected-error"),size=12f,line=17f,color=AksaraSemanticColour.error)
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            val ready=!busy&&result.isNotBlank()
            if(ready)AksaraButton(if(copied)uiLabel("Copied","Disalin") else uiLabel("Copy","Salin"),
                {CortexClipboardHistory.copy(context,"Aksara",result,persist=false);copied=true},Modifier.weight(1f).testTag("selected-copy"),height=42.dp)
            if(ready&&editable&&task?.replaces==true)AksaraButton(uiLabel("Replace","Ganti"),{onReplace(result)},Modifier.weight(1f).testTag("selected-replace"),height=42.dp)
            if(busy)AksaraButton(uiLabel("Stop","Henti"),{work?.cancel();work=null},Modifier.weight(1f).testTag("selected-stop"),height=42.dp)
            else AksaraButton(uiLabel("Continue in Chat","Sambung dalam Chat"),{onChat(SelectedText.draft(text,result,english))},Modifier.weight(1.4f).testTag("selected-chat"),height=42.dp)
        }
        AksaraText(if(onDevice)uiLabel("Answered by Askesis on this phone. Nothing is saved.","Dijawab oleh Askesis dalam telefon ini. Tiada apa disimpan.")
            else uiLabel("Sent to your AI only when you choose. Nothing is saved to Chat.","Dihantar kepada AI anda hanya bila anda pilih. Tiada apa disimpan dalam Chat."),size=10.5f,line=14f,color=AksaraUnifiedGlass.secondary)
    }
}
private fun uiLabelNow(english:Boolean,en:String,ms:String)=if(english)en else ms
