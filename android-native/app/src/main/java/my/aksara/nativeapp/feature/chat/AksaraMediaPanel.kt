package my.aksara.nativeapp.feature.chat

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.core.linux.AksaraMediaEngine
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS

@Composable internal fun AksaraMediaPanel(){
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var input by remember{mutableStateOf<Uri?>(null)}
    var seconds by remember{mutableStateOf("60")}
    var status by remember{mutableStateOf("Pilih audio atau video.")}
    var job by remember{mutableStateOf<Job?>(null)}
    my.aksara.nativeapp.feature.chat.RegisterWorkspaceCancellation("Media",job!=null){job?.cancel()}
    var result by remember{mutableStateOf<AksaraMediaEngine.Result?>(null)}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->input=uri;result=null;status=if(uri==null)"Tiada media." else "Media dipilih."}
    val exporter=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")){uri->
        val file=result?.file
        if(uri!=null&&file!=null)scope.launch{
            try{withContext(Dispatchers.IO){
                context.contentResolver.openOutputStream(uri,"wt")?.use{out->
                    Files.newInputStream(file.toPath(),NOFOLLOW_LINKS).use{WorkspaceOperations.copyBounded(it,out)}
                }?:error("Destinasi tidak boleh ditulis.")
            };status="Media dieksport."}catch(e:CancellationException){throw e}catch(e:Exception){status="Eksport gagal."}
        }
    }
    fun start(mode:AksaraMediaEngine.Mode){
        val uri=input?:return
        val duration=seconds.toIntOrNull()?.takeIf{it in 1..300}?:return
        if(job!=null)return
        result=null
        job=scope.launch{
            val started=android.os.SystemClock.elapsedRealtime()
            NativeRuntimeBus.publish("media.process","running")
            status="FFmpeg sedang berjalan…"
            try{result=AksaraMediaEngine.process(context.applicationContext,uri,mode,duration);status="Selesai. Output: "+result?.folder?.name;NativeRuntimeBus.publish("media.process","ok",android.os.SystemClock.elapsedRealtime()-started,true)}
            catch(e:CancellationException){status="Dibatalkan.";NativeRuntimeBus.publish("media.process","cancelled");throw e}
            catch(e:Exception){status=e.message?.take(180)?:"FFmpeg gagal.";NativeRuntimeBus.publish("media.process","unavailable",android.os.SystemClock.elapsedRealtime()-started,true)}
            finally{job=null}
        }
    }
    AksaraText(uiLabel("MEDIA ENGINE · FFmpeg","ENJIN MEDIA · FFmpeg"),size=13f,weight=700,color=AksaraColors.foregroundInk)
    AksaraButton(uiLabel("Select media","Pilih media"),{picker.launch(arrayOf("audio/*","video/*"))},Modifier.fillMaxWidth(),height=35.dp,enabled=job==null)
    AksaraText(uiLabel("Duration from start (1–300 seconds)","Tempoh dari awal (1–300 saat)"),size=10f,color=AksaraColors.muted)
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=10.dp){
        BasicTextField(seconds,{seconds=it.filter(Char::isDigit).take(3)},Modifier.fillMaxWidth().padding(10.dp),textStyle=AksaraTypography.style(12f,17f,color=uiTextColor(AksaraUnifiedGlass.primary)),cursorBrush=SolidColor(AksaraColors.foregroundInk))
    }
    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
        AksaraButton(uiLabel("Extract WAV","Ekstrak WAV"),{start(AksaraMediaEngine.Mode.AUDIO_WAV)},Modifier.weight(1f),height=36.dp,enabled=job==null&&input!=null&&(seconds.toIntOrNull()?:0) in 1..300)
        AksaraButton(uiLabel("MP4 clip","Klip MP4"),{start(AksaraMediaEngine.Mode.VIDEO_CLIP)},Modifier.weight(1f),height=36.dp,enabled=job==null&&input!=null&&(seconds.toIntOrNull()?:0) in 1..300)
    }
    if(job!=null)AksaraButton(uiLabel("Stop","Henti"),{job?.cancel()},Modifier.fillMaxWidth(),height=36.dp)
    result?.let{saved->AksaraButton(uiLabel("Export ","Eksport ")+saved.file.name,{exporter.launch(saved.file.name)},Modifier.fillMaxWidth(),height=36.dp)}
    val displayStatus=when(status){
        "Pilih audio atau video."->uiLabel("Select audio or video.",status)
        "Tiada media."->uiLabel("No media.",status)
        "Media dipilih."->uiLabel("Media selected.",status)
        "Media dieksport."->uiLabel("Media exported.",status)
        "Eksport gagal."->uiLabel("Export failed.",status)
        "FFmpeg sedang berjalan…"->uiLabel("FFmpeg running…",status)
        "Dibatalkan."->uiLabel("Cancelled.",status)
        "FFmpeg gagal."->uiLabel("FFmpeg failed.",status)
        else->if(status.startsWith("Selesai. Output: "))uiLabel("Completed. Output: ","Selesai. Output: ")+status.removePrefix("Selesai. Output: ") else status
    }
    AksaraText(displayStatus,size=11f,line=16f)
    AksaraText(uiLabel("Local only · up to 256 MiB input/output · video stream-copy depends on codec; no upload.","Local sahaja · maksimum 256 MiB input/output · video stream-copy bergantung pada codec; tiada upload."),size=10f,color=AksaraColors.muted)
}
