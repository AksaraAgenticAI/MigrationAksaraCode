package my.aksara.nativeapp.feature.chat

import android.content.Intent
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.sp
import my.aksara.nativeapp.core.storage.ArtifactReadPreview
import my.aksara.nativeapp.core.storage.ArtifactTextPreview
import my.aksara.nativeapp.core.storage.ArtifactStaticHtml
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import my.aksara.nativeapp.core.design.*

/** Offered only while the task has a checkpoint that can continue without repeating inference, an agent or a charge. */
@Composable internal fun AutonomousContinueButton(id:String,onContinue:()->Unit){
    val context=LocalContext.current
    val activity by AutonomousMediaService.updates.collectAsState()
    val available by produceState(false,id,activity?.id,activity?.state){
        value=withContext(Dispatchers.IO){runCatching{AutonomousMediaService.continuation(context,id)!=null}.getOrDefault(false)}
    }
    if(available)AksaraButton(uiLabel("Continue","Sambung"),onContinue,Modifier.padding(horizontal=12.dp),height=36.dp,size=11f)
}

@Composable internal fun AutonomousVideoCard(id:String,onAttach:((android.net.Uri)->Unit)?=null){
    val context=LocalContext.current
    val artifact=remember(id){AutonomousArtifacts.lookup(context,id)}?:return
    val file=artifact.file
    val scope=rememberCoroutineScope()
    var playing by remember(id){mutableStateOf(false)}
    var preview by remember(id){mutableStateOf(false)}
    val supportsPreview=ArtifactReadPreview.isText(file.name)||artifact.kind in setOf(AutonomousCore.Kind.IMAGE,AutonomousCore.Kind.PDF)
    val isAudio=artifact.kind.mime.startsWith("audio/")
    fun openExternal():Boolean{
        return try{val uri=FileProvider.getUriForFile(context,context.packageName+".autonomous.files",file)
            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW).setDataAndType(uri,artifact.kind.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),"Open artifact"))
            true
        }catch(_:Exception){false}
    }
    var status by remember(id){mutableStateOf("")}
    DisposableEffect(id,playing,isAudio){
        val player=if(playing&&isAudio) android.media.MediaPlayer() else null
        if(player!=null){
            try{
                player.setDataSource(file.absolutePath)
                player.setOnPreparedListener{it.start()}
                player.setOnCompletionListener{playing=false}
                player.setOnErrorListener{_,_,_->status="Audio playback unavailable.";playing=false;true}
                player.prepareAsync()
            }catch(_:Exception){status="Audio playback unavailable.";playing=false}
        }
        onDispose{runCatching{player?.release()}}
    }
    val filename="Aksara_"+file.name
    var expanded by remember(id){mutableStateOf(false)}
    var selectedMember by remember(id){mutableStateOf<String?>(null)}
    var openingMember by remember(id){mutableStateOf(false)}
    var memberPreview by remember(id){mutableStateOf<java.io.File?>(null)}
    fun openMember(member:String){
        if(openingMember)return
        openingMember=true
        scope.launch{
            try{
                val f=withContext(Dispatchers.IO){AutonomousArtifactIndex.stageMember(context,file,member)}
                memberPreview=f
            }catch(e:CancellationException){throw e}catch(_:Exception){status="The file could not be opened."}
            finally{openingMember=false}
        }
    }
    val members by produceState(emptyList<String>(),file,expanded){
        if(expanded&&artifact.kind==AutonomousCore.Kind.ZIP)value=withContext(Dispatchers.IO){runCatching{AutonomousArtifactIndex.members(file)}.getOrDefault(emptyList())}
    }
    val saveMember=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")){uri->
        val name=selectedMember
        if(uri!=null&&name!=null)scope.launch{
            status=try{withContext(Dispatchers.IO){context.contentResolver.openOutputStream(uri,"w")?.use{AutonomousArtifactIndex.exportMember(file,name,it)}?:error("Output is unavailable")};"File saved."}
            catch(e:CancellationException){throw e}catch(_:Exception){"File export failed."}
        }
    }
    val aspect by produceState(16f/9f,file){
        if(artifact.kind!=AutonomousCore.Kind.VIDEO)return@produceState
        value=withContext(Dispatchers.IO){runCatching{
            val metadata=android.media.MediaMetadataRetriever()
            try{metadata.setDataSource(file.absolutePath)
                val w=metadata.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toFloatOrNull()?:16f
                val h=metadata.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toFloatOrNull()?:9f
                (w/h).coerceIn(9f/16f,16f/9f)
            }finally{metadata.release()}
        }.getOrDefault(16f/9f)}
    }
    val save=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(artifact.kind.mime)){uri->
        if(uri!=null)scope.launch{
            status=try{
                withContext(Dispatchers.IO){
                    val source=AutonomousArtifacts.lookup(context,id)?.file?:error("File is missing")
                    context.contentResolver.openOutputStream(uri,"w")?.use{out->source.inputStream().use{it.copyTo(out)}}?:error("File could not be written")
                }; "File saved."
            }catch(e:CancellationException){throw e}catch(_:Exception){"Export failed."}
        }
    }
    if(preview){
        var zoomBitmap by remember(id){mutableStateOf<android.graphics.Bitmap?>(null)}
        var renderHtml by remember(id){mutableStateOf(false)}
        var page by remember(id){mutableIntStateOf(0)}
        var count by remember(id){mutableIntStateOf(0)}
        var text by remember(id){mutableStateOf<String?>(null)}
        var bitmap by remember(id){mutableStateOf<android.graphics.Bitmap?>(null)}
        var failure by remember(id){mutableStateOf(false)}
        var loading by remember(id){mutableStateOf(true)}
        LaunchedEffect(id,page){
            loading=true;failure=false
            try{
                val f=withContext(Dispatchers.IO){AutonomousArtifacts.lookup(context,id)?.file?:error("File is missing")}
                when(artifact.kind){
                    AutonomousCore.Kind.PDF->{val pdf=withContext(Dispatchers.IO){ArtifactReadPreview.pdf(f,page)};bitmap=pdf.bitmap;count=pdf.count}
                    AutonomousCore.Kind.IMAGE->{bitmap=withContext(Dispatchers.IO){ArtifactReadPreview.image(f)};failure=bitmap==null}
                    else->text=withContext(Dispatchers.IO){ArtifactReadPreview.readText(f)}
                }
            }catch(e:CancellationException){throw e}catch(_:Exception){failure=true}finally{loading=false}
        }
        AksaraGlassAlertDialog(onDismissRequest={preview=false},title={Text(filename)},text={Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
            if(loading)Text(uiLabel("Loading…","Memuatkan…"))
            if(failure)Text(uiLabel("Preview unavailable. Use Open With.","Pratonton tidak tersedia. Gunakan Buka dengan."))
            bitmap?.let{image->Image(image.asImageBitmap(),contentDescription=filename,modifier=Modifier.fillMaxWidth().heightIn(max=340.dp).aksaraBouncyClick{zoomBitmap=image},contentScale=ContentScale.Fit)}
            text?.let{raw->
                if(artifact.kind==AutonomousCore.Kind.HTML)TextButton(onClick={renderHtml=!renderHtml}){Text(if(renderHtml)"View Source" else "Static HTML Preview")}
                if(renderHtml)ArtifactStaticHtml(raw) else ArtifactTextPreview(file.name,raw)
            }
            if(count>1)Row{TextButton(onClick={page--},enabled=page>0&&!loading){Text(uiLabel("Previous","Sebelumnya"))};Text((page+1).toString()+"/"+count);TextButton(onClick={page++},enabled=page<count-1&&!loading){Text(uiLabel("Next","Seterusnya"))}}
        }},confirmButton={TextButton(onClick={preview=false}){Text(uiLabel("Close","Close"))}},dismissButton={TextButton(onClick={if(!openExternal())failure=true}){Text(uiLabel("Open With","Buka dengan"))}})
        zoomBitmap?.let{image->my.aksara.nativeapp.feature.studio.StudioViewer(image,filename){zoomBitmap=null}}
    }
    memberPreview?.let{member->
        val mime=android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(member.extension.lowercase())?:"application/octet-stream"
        var zoomBitmap by remember(member){mutableStateOf<android.graphics.Bitmap?>(null)}
        var raw by remember(member){mutableStateOf<String?>(null)}
        var bitmap by remember(member){mutableStateOf<android.graphics.Bitmap?>(null)}
        var playMember by remember(member){mutableStateOf(false)}
        var failure by remember(member){mutableStateOf(false)}
        LaunchedEffect(member){
            try{
                if(ArtifactReadPreview.isText(member.name))raw=withContext(Dispatchers.IO){ArtifactReadPreview.readText(member)}
                else if(mime=="application/pdf")bitmap=withContext(Dispatchers.IO){ArtifactReadPreview.pdf(member,0).bitmap}
                else if(mime.startsWith("image/")&&!member.name.endsWith(".gif",true))bitmap=withContext(Dispatchers.IO){ArtifactReadPreview.image(member)}
            }catch(e:CancellationException){throw e}catch(_:Exception){failure=true}
        }
        AksaraGlassAlertDialog(onDismissRequest={memberPreview=null},title={Text(member.name)},text={Column(verticalArrangement=Arrangement.spacedBy(5.dp)){
            if(failure)Text(uiLabel("Preview unavailable.","Pratonton tidak tersedia."))
            if(playMember)AndroidView(factory={ctx->VideoView(ctx).apply{setVideoPath(member.absolutePath);setMediaController(MediaController(ctx).also{it.setAnchorView(this)});setOnPreparedListener{start()};setOnErrorListener{_,_,_->failure=true;true}}},modifier=Modifier.fillMaxWidth().height(220.dp),onRelease={it.stopPlayback()})
            else if(mime.startsWith("video/")||mime.startsWith("audio/"))TextButton(onClick={playMember=true}){Text(uiLabel("Play","Mainkan"))}
            else if(member.name.endsWith(".gif",true))my.aksara.nativeapp.core.storage.ArtifactAnimatedGif(member)
            else if(bitmap!=null)Image(bitmap!!.asImageBitmap(),contentDescription=member.name,modifier=Modifier.fillMaxWidth().heightIn(max=280.dp).aksaraBouncyClick{zoomBitmap=bitmap},contentScale=ContentScale.Fit)
            else raw?.let{ArtifactTextPreview(member.name,it)}
        }},confirmButton={TextButton(onClick={memberPreview=null}){Text(uiLabel("Close","Close"))}},dismissButton={TextButton(onClick={
            try{val uri=FileProvider.getUriForFile(context,context.packageName+".autonomous.files",member);context.startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW).setDataAndType(uri,mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),"Open artifact"))}catch(_:Exception){failure=true}
        }){Text(uiLabel("Open With","Buka dengan"))}})
        zoomBitmap?.let{image->my.aksara.nativeapp.feature.studio.StudioViewer(image,member.name){zoomBitmap=null}}
    }
    Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
        AksaraText(filename,size=13f,weight=650,color=AksaraColors.foregroundInk)
        AksaraText(file.length().toString()+" bytes · "+artifact.kind.name,size=10f,color=AksaraColors.muted)
        if(playing&&artifact.kind==AutonomousCore.Kind.VIDEO)AndroidView(factory={ctx->VideoView(ctx).apply{
            setVideoPath(file.absolutePath)
            setMediaController(MediaController(ctx).also{it.setAnchorView(this)})
            setOnPreparedListener{start()}
            setOnErrorListener{_,_,_->status="Video playback unavailable.";true}
        }},modifier=Modifier.fillMaxWidth().aspectRatio(aspect),onRelease={it.stopPlayback()})
        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
            if(artifact.kind!=AutonomousCore.Kind.VIDEO)AksaraButton("Open",{
                if(supportsPreview)preview=true else if(!openExternal())status="No app can open this file."
            },Modifier.weight(1f),height=36.dp,size=11f)
            if(artifact.kind==AutonomousCore.Kind.VIDEO||isAudio)AksaraButton(if(playing)if(isAudio)"Stop" else "Close" else "Play",{playing=!playing},Modifier.weight(1f),height=36.dp,size=11f)
            AksaraButton("Save",{save.launch(filename)},Modifier.weight(1f),height=36.dp,size=11f)
            AksaraButton("Share",{
                try{
                    val uri=FileProvider.getUriForFile(context,context.packageName+".autonomous.files",file)
                    val intent=Intent(Intent.ACTION_SEND).setType(artifact.kind.mime).putExtra(Intent.EXTRA_STREAM,uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    context.startActivity(Intent.createChooser(intent,"Share artifact"))
                }catch(_:Exception){status="Share failed."}
            },Modifier.weight(1f),height=36.dp,size=11f)
        }
        if(onAttach!=null&&(artifact.kind.mime.startsWith("image/")||artifact.kind.mime.startsWith("video/")||isAudio||artifact.kind==AutonomousCore.Kind.TEXT)){
            AksaraButton("Attach",{
                try{
                    val verified=requireNotNull(AutonomousArtifacts.lookup(context,id))
                    onAttach(FileProvider.getUriForFile(context,context.packageName+".autonomous.files",verified.file))
                }catch(_:Exception){status="Attachment unavailable."}
            },Modifier.fillMaxWidth(),height=36.dp,size=11f)
        }
        if(artifact.kind==AutonomousCore.Kind.ZIP){
            AksaraButton(if(expanded)"Hide project files" else "Individual files",{expanded=!expanded},Modifier.fillMaxWidth(),height=36.dp,size=11f)
            if(expanded){
                var page by remember(id){mutableIntStateOf(0)}
                if(openingMember)Text("Preparing file…",fontSize=11.sp)
                val pages=(members.size+11)/12
                members.drop(page*12).take(12).forEach{member->
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                        AksaraButton(member.substringAfterLast('/'),{openMember(member)},Modifier.weight(1f),height=36.dp,size=11f)
                        AksaraButton("Save",{selectedMember=member;saveMember.launch(member.substringAfterLast('/'))},Modifier.width(64.dp),height=36.dp,size=11f)
                    }
                }
                if(pages>1)Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    AksaraButton("Previous",{page=(page-1).coerceAtLeast(0)},Modifier.weight(1f),height=32.dp,size=10f)
                    AksaraText((page+1).toString()+"/"+pages,size=10f)
                    AksaraButton("Next",{page=(page+1).coerceAtMost(pages-1)},Modifier.weight(1f),height=32.dp,size=10f)
                }
            }
        }
        if(status.isNotBlank())AksaraText(status,size=11f)
    }
}
