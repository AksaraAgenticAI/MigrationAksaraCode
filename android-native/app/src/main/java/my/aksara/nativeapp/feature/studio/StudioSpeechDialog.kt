package my.aksara.nativeapp.feature.studio

import android.media.MediaPlayer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.*
import my.aksara.nativeapp.core.design.*
import java.io.File

/** Standalone synthesis, never connected to the live voice conversation. */
@Composable internal fun StudioSpeechDialog(onClose:()->Unit){
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var text by remember{mutableStateOf("")}
    var provider by remember{mutableStateOf("gemini")}
    var language by remember{mutableStateOf("ms")}
    var result by remember{mutableStateOf<StudioGateway.Speech?>(null)}
    var message by remember{mutableStateOf("Teks sahaja dihantar kepada provider pilihan.")}
    var job by remember{mutableStateOf<Job?>(null)}
    var busy by remember{mutableStateOf(false)}
    var playing by remember{mutableStateOf(false)}
    var player by remember{mutableStateOf<MediaPlayer?>(null)}
    var file by remember{mutableStateOf<File?>(null)}
    fun stop(){
        player?.let{runCatching{it.release()}}
        player=null;playing=false;file?.delete();file=null
    }
    val exporter=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/wav")){uri->
        val bytes=result?.bytes
        if(uri!=null&&bytes!=null)scope.launch{
            try{withContext(Dispatchers.IO){context.contentResolver.openOutputStream(uri)?.use{it.write(bytes)}?:error("Fail eksport tidak dapat dibuka.")};message="WAV disimpan."}
            catch(e:CancellationException){throw e}catch(e:Exception){message=e.message?:"Eksport gagal."}
        }
    }
    val phase=if(busy)"generating" else if(playing)"playing" else "idle"
    LaunchedEffect(phase){my.aksara.nativeapp.feature.chat.NativeRuntimeBus.publish("studio.speech",phase)}
    my.aksara.nativeapp.feature.chat.RegisterWorkspaceCancellation("Studio Audio",busy||playing){if(busy)job?.cancel() else stop()}
    DisposableEffect(Unit){onDispose{job?.cancel();stop();my.aksara.nativeapp.feature.chat.NativeRuntimeBus.publish("studio.speech","idle")}}
    AksaraNativeGlassDialog(onDismissRequest=onClose){
        AksaraGlassSurface(Modifier.fillMaxWidth(),radius=28.dp,role=LiquidGlassRole.Modal,border=androidx.compose.ui.graphics.Color.Transparent){
            Column(Modifier.heightIn(max=560.dp).verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                my.aksara.nativeapp.feature.chat.AksaraDialogHeader("Studio Audio",onClose)
                if(my.aksara.nativeapp.feature.chat.LocalWorkspaceInlineActivity.current) CompositionLocalProvider(my.aksara.nativeapp.feature.chat.LocalWorkspaceIslandOpen provides null){
                    my.aksara.nativeapp.feature.chat.WorkspaceLiveActivity(false,forceVisible=true,extra=listOfNotNull(when(phase){
                        "generating"->my.aksara.nativeapp.feature.chat.WorkspaceActivity("Studio Audio","Generating Audio")
                        "playing"->my.aksara.nativeapp.feature.chat.WorkspaceActivity("Studio Audio","Playing Audio")
                        else->null
                    }))
                }
                AksaraText(uiLabel("Text-to-Speech · WAV · 200 characters","Text-to-Speech · WAV · 200 aksara"),size=11f,color=AksaraColors.muted)
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    listOf("gemini" to "Gemini", "groq" to "Groq").forEach{(id,label)->
                        AksaraButton(label,{provider=id;if(id=="groq"&&language=="ms")language="en";stop();result=null},Modifier.weight(1f),enabled=!busy,contentColor=if(provider==id)AksaraColors.foregroundInk else AksaraColors.muted)
                    }
                }
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    listOf("ms" to "Melayu", "en" to "English", "ar" to "Arab").forEach{(id,label)->
                        AksaraButton(label,{language=id;stop();result=null},Modifier.weight(1f),size=10f,enabled=!busy&&(id!="ms"||provider=="gemini"),contentColor=if(language==id)AksaraColors.foregroundInk else AksaraColors.muted)
                    }
                }
                AksaraText(if(provider=="groq")"Orpheus · English / Arab Saudi" else "Gemini Flash TTS · Aoede",size=10f,color=AksaraColors.muted)
                AksaraGlassSurface(Modifier.fillMaxWidth().height(105.dp),radius=14.dp){
                    BasicTextField(text,{if(it.length<=200&&!busy)text=it},Modifier.fillMaxSize().padding(12.dp),textStyle=AksaraTypography.style(13f,19f,color=uiTextColor(AksaraUnifiedGlass.primary)),cursorBrush=SolidColor(AksaraColors.foregroundInk))
                }
                AksaraText(text.length.toString()+"/200",size=10f,color=AksaraColors.muted)
                AksaraButton(if(busy)uiLabel("Cancel","Batal") else uiLabel("Generate audio","Jana audio"),{if(busy)job?.cancel()else{
                    stop();result=null;busy=true;message="Menjana audio…"
                    job=scope.launch{
                        try{result=StudioGateway.speech(text,provider,language);message="Audio siap · "+result!!.model}
                        catch(e:CancellationException){message="Dibatalkan.";throw e}catch(e:Exception){message=e.message?:"Audio gagal."}
                        finally{busy=false;job=null}
                    }
                }},Modifier.fillMaxWidth(),height=42.dp,enabled=busy||text.isNotBlank(),contentColor=AksaraColors.foregroundInk)
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    AksaraButton(if(playing)uiLabel("Stop","Henti") else uiLabel("Play","Main"),{if(playing)stop()else{
                        try{
                            val bytes=result?.bytes?:return@AksaraButton
                            stop()
                            val output=File.createTempFile("aksara-speech-",".wav",context.cacheDir);file=output;output.writeBytes(bytes)
                            val p=MediaPlayer();player=p
                            p.setDataSource(output.absolutePath)
                            p.setOnCompletionListener{stop()}
                            p.setOnErrorListener{_,_,_->stop();message="Audio gagal dimainkan.";true}
                            p.prepare();p.start();playing=true
                        }catch(e:Exception){stop();message=e.message?:"Audio gagal dimainkan."}
                    }},Modifier.weight(1f),enabled=result!=null&&!busy)
                    AksaraButton(uiLabel("Save WAV","Simpan WAV"),{exporter.launch("aksara-audio.wav")},Modifier.weight(1f),enabled=result!=null&&!busy)
                }
                AksaraText(message,size=11f,color=AksaraColors.muted)
                AksaraButton(uiLabel("Close","Tutup"),onClose,Modifier.fillMaxWidth(),height=36.dp)
            }
        }
    }
}
