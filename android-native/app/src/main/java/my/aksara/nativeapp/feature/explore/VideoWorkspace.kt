package my.aksara.nativeapp.feature.explore

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.view.TextureView
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.annotation.OptIn
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.activity.compose.BackHandler
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.chat.AksaraGlobalSelector
import my.aksara.nativeapp.feature.studio.StudioEditor
import java.io.File
import java.util.Locale
import kotlin.math.roundToLong

private fun timeLabel(ms:Long):String {
    val seconds=ms.coerceAtLeast(0)/1000
    return String.format(Locale.ROOT,"%02d:%02d.%03d",seconds/60,seconds%60,ms.coerceAtLeast(0)%1000)
}
private fun sourceInfo(context:Context,uri:Uri):VideoMedia {
    ExploreStore.requireDocumentUri(uri)
    val retriever=MediaMetadataRetriever()
    try{
        retriever.setDataSource(context,uri)
        require(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)=="yes")
        val duration=checkNotNull(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)).toLong()
        val name=context.contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use{
            if(it.moveToFirst())it.getString(0) else null
        }?.take(240)?.takeIf{it.isNotBlank()}?:"Video"
        return VideoMedia(uri.toString(),name,duration)
    }finally{retriever.release()}
}
private fun mediaItem(c:VideoSlice)=MediaItem.Builder().setUri(Uri.parse(c.source))
    .setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setStartPositionMs(c.start)
        .setEndPositionMs(c.end).setStartsAtKeyFrame(false).build()).build()

/** A native editing workspace backed by the same precise Media3 renderer and
 * OpenReel source-range engine as the original Explore port. */
@OptIn(UnstableApi::class)
@Composable internal fun VideoWorkspace(compose:(String)->Unit,reply:()->String,initialCatalog:VideoCatalog?=null,report:(String)->Unit){
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val untitled=uiLabel("Untitled","Tanpa tajuk")
    val failed=uiLabel("Could not complete this action. Check media access.","Tindakan gagal. Semak akses media.")
    val savedLabel=uiLabel("Saved","Disimpan")
    val previewFailed=uiLabel("Video preview unavailable","Pratonton tidak tersedia")
    val saveLock=remember{Mutex()}
    var catalog by remember{mutableStateOf<VideoCatalog?>(null)}
    var playhead by remember{mutableLongStateOf(0)}
    var selected by remember{mutableIntStateOf(0)}
    var panel by remember{mutableStateOf("")}
    var trimControls by remember{mutableStateOf(false)}
    var message by remember{mutableStateOf("")}
    var busy by remember{mutableStateOf(true)}
    var progress by remember{mutableStateOf<Int?>(null)}
    var job by remember{mutableStateOf<Job?>(null)}
    var dirty by remember{mutableStateOf(false)}
    var history by remember{mutableStateOf(emptyList<VideoProject>())}
    var future by remember{mutableStateOf(emptyList<VideoProject>())}
    var proposal by remember{mutableStateOf<List<VideoSlice>?>(null)}
    var editGoal by remember{mutableStateOf("")}
    var title by remember{mutableStateOf("")}
    var deleteCandidate by remember{mutableStateOf<String?>(null)}
    var receipt by remember{mutableStateOf("")}
    var rendered by remember{mutableStateOf<File?>(null)}
    var renderedPlayer by remember{mutableStateOf<VideoView?>(null)}
    var zoom by remember{mutableFloatStateOf(1f)}
    var videoRatio by remember{mutableFloatStateOf(16f/9f)}
    var playing by remember{mutableStateOf(false)}
    var frameReady by remember{mutableStateOf(false)}
    val project=catalog?.project
    val clips=project?.clips.orEmpty()
    val total=remember(clips){VideoTimeline.duration(clips)}
    val options=project?.options?:VideoOptions()
    val player=remember(project?.id,clips.isNotEmpty()){
        if(clips.isEmpty())null else ExoPlayer.Builder(context).build()
    }
    val latestTotal by rememberUpdatedState(total)
    val latestRendered by rememberUpdatedState(rendered)
    val latestRenderedPlayer by rememberUpdatedState(renderedPlayer)
    DisposableEffect(Unit){onDispose{
        latestRenderedPlayer?.stopPlayback();latestRendered?.delete()
    }}
    DisposableEffect(player){
        val listener=object:Player.Listener{
            override fun onRenderedFirstFrame(){frameReady=true}
            override fun onVideoSizeChanged(videoSize:VideoSize){
                if(videoSize.width>0&&videoSize.height>0)videoRatio=(videoSize.width.toFloat()*videoSize.pixelWidthHeightRatio/videoSize.height).coerceIn(.15f,8f)
            }
            override fun onIsPlayingChanged(isPlaying:Boolean){playing=isPlaying}
            override fun onPlaybackStateChanged(playbackState:Int){if(playbackState==Player.STATE_ENDED)playhead=latestTotal}
            override fun onPlayerError(error:PlaybackException){message=previewFailed}
        }
        player?.addListener(listener)
        onDispose{player?.removeListener(listener);player?.release()}
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP){player?.pause();renderedPlayer?.pause()}
    LaunchedEffect(player,clips,options.effect,options.mute,options.soundtrack){
        playing=false;frameReady=false
        player?.let{p->
            p.pause()
            val pos=VideoWorkspaceTimeline.at(clips,playhead)?:return@let
            p.volume=if(options.mute||options.soundtrack!=null)0f else 1f
            p.setVideoEffects(PreciseVideoExport.effects(options.effect))
            p.setMediaItems(clips.map(::mediaItem),pos.clip,pos.offset.coerceAtMost(clips[pos.clip].length))
            p.prepare()
        }
    }
    LaunchedEffect(player,playing,clips){
        if(playing&&player!=null){
            while(isActive&&player.isPlaying){
                if(player.currentMediaItemIndex in clips.indices){
                    selected=player.currentMediaItemIndex
                    playhead=VideoWorkspaceTimeline.time(clips,VideoWorkspaceTimeline.Position(selected,player.currentPosition))
                }
                delay(100)
            }
        }
    }
    fun seek(time:Long,selection:Boolean=true){
        playhead=time.coerceIn(0,total)
        val pos=VideoWorkspaceTimeline.at(clips,playhead)?:return
        if(selection)selected=pos.clip
        player?.seekTo(pos.clip,pos.offset)
    }
    fun replace(next:VideoProject,undo:Boolean=true){
        val base=catalog?:return
        if(undo){history=(history+base.project.copy(playhead=playhead.coerceIn(0,total))).takeLast(24);future=emptyList()}
        player?.pause()
        // Naming, media catalogue and export/audio option changes must not rewind the transport.
        // Undo/redo restore the actual recorded position instead.
        val restored=if(undo&&next.clips==base.project.clips)next.copy(playhead=playhead.coerceIn(0,total)) else next
        catalog=base.update(restored)
        playhead=restored.playhead
        selected=VideoWorkspaceTimeline.at(restored.clips,playhead)?.clip?:0
        proposal=null;receipt="";dirty=true
    }
    fun edit(items:List<VideoSlice>,time:Long=playhead){
        val p=catalog?.project?:return
        replace(p.withClips(items,time))
    }
    fun work(block:suspend ()->Unit){
        if(busy)return
        busy=true;message="";progress=null
        player?.pause()
        job=scope.launch{
            try{block()}
            catch(e:CancellationException){throw e}
            catch(_:Exception){message=failed}
            finally{busy=false;progress=null}
        }
    }
    suspend fun persist(value:VideoCatalog):VideoCatalog{
        val snapshot=value.update(value.project.copy(playhead=playhead.coerceIn(0,VideoTimeline.duration(value.project.clips))))
        saveLock.withLock{withContext(Dispatchers.IO){VideoProjectStore.save(context,snapshot)}}
        return snapshot
    }
    fun store(){
        val value=catalog?:return
        work{catalog=persist(value);dirty=false;message=savedLabel}
    }
    LaunchedEffect(Unit){
        try{
            val loaded=initialCatalog?:withContext(Dispatchers.IO){VideoProjectStore.load(context,untitled)}
            catalog=loaded;playhead=loaded.project.playhead
            if(initialCatalog==null)withContext(Dispatchers.IO){VideoProjectStore.requireGrants(context,loaded.project)}
            selected=VideoWorkspaceTimeline.at(loaded.project.clips,playhead)?.clip?:0
            receipt=withContext(Dispatchers.IO){ExploreStore.read(context,"video")}
        }catch(e:CancellationException){throw e}
        catch(_:Exception){message=failed}
        finally{busy=false}
    }
    LaunchedEffect(catalog,dirty,busy){
        val snapshot=catalog
        if(initialCatalog==null&&snapshot!=null&&dirty&&!busy){
            try{
                // Keep local project edits even if the owner leaves right after an edit.
                // Serialize with explicit Save/switch/export; never race the active timeline reader.
                val value=withContext(NonCancellable){persist(snapshot)}
                if(catalog==snapshot){catalog=value;dirty=false}
            }catch(e:CancellationException){throw e}
            catch(_:Exception){message=failed}
        }
    }
    val pick=rememberLauncherForActivityResult(OpenMultipleDocuments()){uris->
        if(uris.isNotEmpty()&&!busy){
            if(catalog==null){val fresh=VideoProject(name=untitled);catalog=VideoCatalog(fresh.id,listOf(fresh))}
            val current=catalog?.project
            if(current!=null)work{
                val imported=withContext(Dispatchers.IO){
                    require(uris.size<=64)
                    uris.distinct().map{ensureActive();sourceInfo(context,it)}
                }
                val existing=(imported+current.media).distinctBy{it.uri}
                val appended=current.clips+imported.map{VideoSlice(it.uri,0,it.duration)}
                val at=VideoTimeline.duration(current.clips)
                // Validate the entire batch and project limits before retaining long-lived grants.
                val next=current.copy(media=existing,clips=appended,playhead=at)
                withContext(Dispatchers.IO){imported.forEach{ensureActive();VideoProjectStore.persistRead(context,Uri.parse(it.uri))}}
                replace(next)
                selected=current.clips.size
                panel=""
                catalog=persist(checkNotNull(catalog));dirty=false
            }
        }
    }
    val audioPicker=rememberLauncherForActivityResult(OpenDocument()){uri->
        val p=catalog?.project
        if(uri!=null&&p!=null)work{
            withContext(Dispatchers.IO){
                ExploreStore.requireDocumentUri(uri)
                val meta=MediaMetadataRetriever()
                try{meta.setDataSource(context,uri);require(meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)=="yes")}
                finally{meta.release()}
                VideoProjectStore.persistRead(context,uri)
            }
            replace(p.copy(options=p.options.copy(soundtrack=uri.toString(),mute=false)))
        }
    }
    fun render(destination:Uri?,preview:Boolean=false){
        val current=catalog?.project?:return
        if(current.clips.isEmpty())return
        val snapshot=catalog?:return
        work{
            destination?.let(ExploreStore::requireDocumentUri)
            catalog=persist(snapshot);dirty=false
            val timeline=current.clips.map{ClipExport.Cut(Uri.parse(it.source),it.start,it.end)}
            val audio=current.options.soundtrack?.let(Uri::parse)
            val folder=File(context.cacheDir,"studio-editor")
            val temp=withContext(Dispatchers.IO){folder.mkdirs();File.createTempFile("clip-",".mp4",folder)}
            var handed=false
            try{
                val opt=current.options
                val result=if(opt.precise)PreciseVideoExport.write(context,timeline,audio,opt.mute,temp,opt.height,opt.effect){progress=it}.report()
                    else withContext(Dispatchers.IO){ClipExport.write(context,timeline,audio,opt.mute,temp){value->scope.launch{progress=value}}.report()}
                if(destination!=null)withContext(Dispatchers.IO){
                    requireNotNull(context.contentResolver.openOutputStream(destination,"wt")).use{out->
                        temp.inputStream().use{input->
                            val bytes=ByteArray(65536)
                            while(true){ensureActive();val n=input.read(bytes);if(n<0)break;out.write(bytes,0,n)}
                        }
                    }
                }
                if(preview){rendered?.delete();rendered=temp;handed=true;panel=""}
                else{
                    if(destination==null){StudioEditor.open(context,temp,"video/mp4");handed=true}
                    receipt=result
                    withContext(Dispatchers.IO){ExploreStore.save(context,"video",result)}
                    panel="export";message=savedLabel
                }
            }finally{if(!handed)temp.delete()}
        }
    }
    val saveMp4=rememberLauncherForActivityResult(CreateDocument("video/mp4")){if(it!=null)render(it)}
    fun closeRendered(){
        renderedPlayer?.stopPlayback();renderedPlayer=null;rendered?.delete();rendered=null
    }
    BackHandler(enabled=rendered!=null&&!busy){closeRendered()}
    fun openPanel(value:String){player?.pause();trimControls=false;panel=value;title=project?.name.orEmpty();deleteCandidate=null}
    BackHandler(enabled=trimControls&&panel.isEmpty()&&rendered==null&&!busy){trimControls=false}
    BackHandler(enabled=panel.isNotEmpty()&&rendered==null&&!busy){panel="";deleteCandidate=null}
    val shape=RoundedCornerShape(18.dp)
    val ink=uiTextColor(AksaraUnifiedGlass.primary)
    val quiet=uiTextColor(AksaraUnifiedGlass.secondary)
    val allowed=!busy
    val p=project
    val pos=VideoWorkspaceTimeline.at(clips,playhead)
    val trimAllowed=allowed&&pos!=null&&pos.clip==selected&&selected in clips.indices&&pos.offset>0&&pos.offset<clips[selected].length
    Column(Modifier.fillMaxSize().testTag("video-workspace"),verticalArrangement=Arrangement.spacedBy(5.dp)){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            AksaraText(p?.name?:untitled,Modifier.weight(1f),size=15f,weight=650,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            if(dirty)AksaraText("*",size=15f,weight=650)
            VideoTool("save",uiLabel("Save","Simpan"),allowed&&p!=null){store()}
            VideoTool("more",uiLabel("Project options","Pilihan projek"),allowed){openPanel("menu")}
            AksaraButton(uiLabel("Export","Eksport"),{openPanel("export")},height=36.dp,size=11f,enabled=allowed&&clips.isNotEmpty())
        }
        if(busy){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                AksaraText(if(progress==null)uiLabel("Working…","Memproses…") else "${progress}%",Modifier.weight(1f),size=12f)
                VideoTool("close",uiLabel("Cancel","Batal"),job!=null){job?.cancel()}
            }
            val amount=progress
            if(amount!=null)Canvas(Modifier.fillMaxWidth().height(3.dp)){
                drawRect(quiet.copy(alpha=.18f));drawRect(ink,size=androidx.compose.ui.geometry.Size(size.width*amount/100f,size.height))
            }
        }else if(message.isNotBlank())AksaraText(message,size=11f,color=quiet)
        val file=rendered
        if(file!=null){
            AksaraGlassSurface(Modifier.weight(1f).fillMaxWidth(),radius=18.dp,role=LiquidGlassRole.Content){
                AndroidView(factory={ctx->VideoView(ctx).also{view->
                    renderedPlayer=view;view.setVideoPath(file.path);view.setMediaController(android.widget.MediaController(ctx))
                    view.setOnPreparedListener{view.start()}
                }},modifier=Modifier.fillMaxSize())
            }
            AksaraButton(uiLabel("Back to timeline","Kembali ke garis masa"),{closeRendered()},Modifier.fillMaxWidth(),height=40.dp)
        }else if(panel.isNotEmpty()){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                AksaraText(when(panel){"projects"->uiLabel("Projects","Projek");"media"->uiLabel("Media","Media");"export"->uiLabel("Export","Eksport");"audio"->uiLabel("Audio","Audio");"menu"->uiLabel("Project options","Pilihan projek");else->uiLabel("AI edit","Sunting AI")},Modifier.weight(1f),weight=650,size=17f)
                VideoTool("close",uiLabel("Close","Tutup"),allowed){panel=""}
            }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(9.dp)){
                when(panel){
                    "menu"->{
                        AksaraButton(uiLabel("Projects","Projek"),{openPanel("projects")},Modifier.fillMaxWidth(),icon="folder",enabled=allowed)
                        AksaraButton(uiLabel("AI edit","Sunting AI"),{openPanel("ai")},Modifier.fillMaxWidth(),icon="thinking-mode",enabled=allowed&&clips.isNotEmpty())
                        AksaraButton(uiLabel("Export settings","Tetapan eksport"),{openPanel("export")},Modifier.fillMaxWidth(),icon="settings",enabled=allowed&&clips.isNotEmpty())
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                            AksaraButton(uiLabel("Previous clip","Klip sebelumnya"),{seek(if(selected>0)VideoTimeline.startOf(clips,selected-1) else 0L);panel=""},Modifier.weight(1f),icon="media-previous",enabled=allowed&&clips.isNotEmpty())
                            AksaraButton(uiLabel("Next clip","Klip seterusnya"),{seek(if(selected<clips.lastIndex)VideoTimeline.startOf(clips,selected+1) else total);panel=""},Modifier.weight(1f),icon="media-next",enabled=allowed&&clips.isNotEmpty())
                        }
                    }
                    "projects"->{
                        VideoTextField(title,uiLabel("Project name","Nama projek")){title=it.take(100)}
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            AksaraButton(uiLabel("Rename","Namakan"),{
                                if(p!=null){replace(p.copy(name=title.trim()));store()}
                            },Modifier.weight(1f),height=38.dp,enabled=allowed&&p!=null&&title.isNotBlank())
                            AksaraButton(uiLabel("New project","Projek baharu"),{
                                work{
                                    val old=catalog
                                    val base=old?.let{persist(it)}
                                    val fresh=VideoProject(name=title.trim().takeUnless{it==p?.name}.orEmpty().ifBlank{untitled})
                                    val next=base?.add(fresh)?:VideoCatalog(fresh.id,listOf(fresh))
                                    withContext(Dispatchers.IO){VideoProjectStore.save(context,next)}
                                    catalog=next;playhead=0;selected=0;history=emptyList();future=emptyList();receipt="";dirty=false;panel="";proposal=null
                                }
                            },Modifier.weight(1f),height=38.dp,enabled=allowed&&(catalog?.projects?.size?:0)<30)
                        }
                        catalog?.projects?.forEach{item->
                            AksaraGlassSurface(Modifier.fillMaxWidth(),radius=14.dp,role=LiquidGlassRole.Row){
                                Row(Modifier.fillMaxWidth().padding(8.dp),verticalAlignment=Alignment.CenterVertically){
                                    Column(Modifier.weight(1f).clickable(enabled=allowed){work{
                                        val base=persist(checkNotNull(catalog));val next=base.select(item.id)
                                        withContext(Dispatchers.IO){VideoProjectStore.requireGrants(context,next.project);VideoProjectStore.save(context,next)}
                                        catalog=next;playhead=next.project.playhead;selected=VideoWorkspaceTimeline.at(next.project.clips,playhead)?.clip?:0
                                        history=emptyList();future=emptyList();receipt="";proposal=null;dirty=false;panel=""
                                    }}){
                                        AksaraText(item.name,weight=600)
                                        AksaraText("${item.clips.size} · ${timeLabel(VideoTimeline.duration(item.clips))}",size=11f,color=quiet)
                                    }
                                    if(item.id==p?.id)AksaraText(uiLabel("Open","Dibuka"),size=11f,color=quiet)
                                    else VideoTool("trash",uiLabel("Delete project","Buang projek"),allowed){deleteCandidate=item.id}
                                }
                            }
                        }
                        deleteCandidate?.let{id->
                            AksaraText(uiLabel("Delete this saved project? Media files are kept.","Buang projek tersimpan ini? Fail media dikekalkan."),size=12f)
                            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                AksaraButton(uiLabel("Delete project","Buang projek"),{work{
                                    val next=persist(checkNotNull(catalog)).delete(id)
                                    withContext(Dispatchers.IO){VideoProjectStore.save(context,next)}
                                    catalog=next;deleteCandidate=null;dirty=false
                                }},enabled=allowed)
                                AksaraButton(uiLabel("Cancel","Batal"),{deleteCandidate=null},enabled=allowed)
                            }
                        }
                    }
                    "media"->{
                        AksaraButton(uiLabel("Import video","Import video"),{pick.launch(arrayOf("video/*"))},icon="add",height=40.dp,enabled=allowed)
                        p?.media?.forEach{media->
                            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                                VideoThumb(VideoSlice(media.uri,0,media.duration),Modifier.size(72.dp,48.dp).clip(RoundedCornerShape(8.dp)))
                                Column(Modifier.weight(1f)){
                                    AksaraText(media.name,maxLines=2,weight=600)
                                    AksaraText(timeLabel(media.duration),size=11f,color=quiet)
                                }
                                VideoTool("add",uiLabel("Add to timeline","Tambah ke garis masa"),allowed&&clips.size<120){
                                    edit(clips+VideoSlice(media.uri,0,media.duration),total);selected=clips.size;panel=""
                                }
                                if(clips.none{it.source==media.uri})VideoTool("trash",uiLabel("Remove media","Buang media"),allowed){
                                    p?.let{replace(it.copy(media=it.media.filterNot{source->source.uri==media.uri}))}
                                }
                            }
                        }
                    }
                    "export"->{
                        AksaraText("MP4",weight=650)
                        val precise=uiLabel("Precise","Tepat");val fast=uiLabel("Fast copy","Salin pantas")
                        AksaraGlobalSelector(listOf(precise,fast),if(options.precise)precise else fast,enabled=allowed){mode->
                            p?.let{replace(it.copy(options=if(mode==precise)options.copy(precise=true) else options.copy(precise=false,height=0,effect=VideoEffect.NONE)))}
                        }
                        val heights=listOf(0,480,720,1080)
                        val original=uiLabel("Source","Sumber")
                        val labels=heights.map{if(it==0)original else "${it}p"}
                        AksaraText(uiLabel("Resolution","Resolusi"),weight=600)
                        AksaraGlobalSelector(labels,labels[heights.indexOf(options.height)],enabled=allowed&&options.precise,horizontalScroll=true){height->
                            p?.let{replace(it.copy(options=options.copy(height=heights[labels.indexOf(height)])))}
                        }
                        val effects=VideoEffect.entries
                        val effectLabels=listOf(uiLabel("Original","Asal"),uiLabel("Mono","Mono"),uiLabel("Rotate","Putar"))
                        AksaraText(uiLabel("Effect","Kesan"),weight=600)
                        AksaraGlobalSelector(effectLabels,effectLabels[options.effect.ordinal],enabled=allowed&&options.precise,horizontalScroll=true){effect->
                            p?.let{replace(it.copy(options=options.copy(effect=effects[effectLabels.indexOf(effect)])))}
                        }
                        VideoAudioControls(options,allowed,{audioPicker.launch(arrayOf("audio/*"))}){next->
                            p?.let{replace(it.copy(options=next))}
                        }
                        if(!options.precise)AksaraText(uiLabel("Fast copy starts at the previous keyframe.","Salinan pantas bermula pada bingkai utama sebelumnya."),size=11f,color=quiet)
                        if(options.soundtrack!=null)AksaraText(uiLabel("Render preview includes replacement audio.","Pratonton render menyertakan audio gantian."),size=11f,color=quiet)
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            AksaraButton(uiLabel("Preview","Pratonton"),{render(null,true)},Modifier.weight(1f),height=42.dp,enabled=allowed&&clips.isNotEmpty())
                            AksaraButton(uiLabel("Export MP4","Eksport MP4"),{saveMp4.launch("Aksara-clip.mp4")},Modifier.weight(1f),height=42.dp,enabled=allowed&&clips.isNotEmpty())
                        }
                        if(StudioEditor.available(context))AksaraButton(uiLabel("Open rendered copy in Editor","Buka salinan render dalam Editor"),{render(null)},height=40.dp,enabled=allowed&&clips.isNotEmpty())
                        if(receipt.isNotEmpty()){
                            AksaraText(receipt,size=12f)
                            AksaraButton(uiLabel("Send details to Office","Hantar butiran ke Office"),{report(receipt)},height=40.dp,enabled=allowed)
                        }
                    }
                    "audio"->{
                        VideoAudioControls(options,allowed,{audioPicker.launch(arrayOf("audio/*"))},showTitle=false){next->
                            p?.let{replace(it.copy(options=next))}
                        }
                        if(options.soundtrack!=null){
                            AksaraText(uiLabel("Render preview includes replacement audio.","Pratonton render menyertakan audio gantian."),size=11f,color=quiet)
                            AksaraButton(uiLabel("Preview","Pratonton"),{render(null,true)},Modifier.fillMaxWidth(),height=42.dp,enabled=allowed&&clips.isNotEmpty())
                        }
                    }
                    "ai"->{
                        VideoTextField(editGoal,uiLabel("Edit goal","Matlamat suntingan")){editGoal=it}
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            AksaraButton(uiLabel("Draft in Chat","Draf dalam Chat"),{
                                val value=catalog?:return@AksaraButton
                                work{
                                    val request=VideoEditPlan.request(clips)
                                    catalog=persist(value);dirty=false
                                    withContext(Dispatchers.IO){ExploreStore.save(context,"video-plan",request.save())}
                                    compose(VideoEditPlan.prompt(request,clips,editGoal))
                                }
                            },Modifier.weight(1f),height=40.dp,enabled=allowed&&editGoal.isNotBlank()&&clips.isNotEmpty())
                            AksaraButton(uiLabel("Review reply","Semak jawapan"),{
                                val answer=reply()
                                work{proposal=withContext(Dispatchers.IO){VideoEditPlan.parse(answer,VideoEditPlan.restore(ExploreStore.read(context,"video-plan")),clips)}}
                            },Modifier.weight(1f),height=40.dp,enabled=allowed&&clips.isNotEmpty())
                        }
                        proposal?.let{plan->
                            AksaraText(uiLabel("Proposed timeline","Cadangan garis masa"),weight=650)
                            plan.forEachIndexed{i,clip->AksaraText("${i+1} · ${timeLabel(clip.start)} – ${timeLabel(clip.end)}",size=12f)}
                            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                AksaraButton(uiLabel("Apply","Guna"),{work{
                                    val current=catalog?.project?:return@work
                                    withContext(Dispatchers.IO){ExploreStore.save(context,"video-plan","")}
                                    require(plan.size<=120);replace(current.withClips(plan).copy(options=current.options.copy(precise=true)))
                                    panel="";catalog=persist(checkNotNull(catalog));dirty=false
                                }},enabled=allowed)
                                AksaraButton(uiLabel("Discard","Buang"),{proposal=null},enabled=allowed)
                            }
                        }
                    }
                }
            }
        }else{
            AksaraGlassSurface(Modifier.weight(1f).fillMaxWidth().clip(shape),radius=18.dp,role=LiquidGlassRole.Content){
                if(player==null){
                    Column(Modifier.align(Alignment.Center),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(10.dp)){
                        AksaraIcon("film",Modifier.size(44.dp),AksaraUnifiedGlass.secondary)
                        AksaraButton(uiLabel("Add media","Tambah media"),{pick.launch(arrayOf("video/*"))},icon="add",height=40.dp,enabled=allowed)
                    }
                }else BoxWithConstraints(Modifier.fillMaxSize().then(if(frameReady)Modifier.testTag("video-preview-ready") else Modifier),contentAlignment=Alignment.Center){
                    val viewModifier=if(maxHeight.value<=0f||maxWidth.value<=0f)Modifier.size(0.dp) else if(maxWidth.value/maxHeight.value>videoRatio)Modifier.height(maxHeight).width(maxHeight*videoRatio)
                        else Modifier.width(maxWidth).height(maxWidth/videoRatio)
                    key(player){AndroidView(factory={ctx->TextureView(ctx).also{player.setVideoTextureView(it)}},
                        modifier=viewModifier.testTag("video-preview-canvas"))}
                }
            }
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(3.dp)){
                AksaraText("${timeLabel(playhead)} / ${timeLabel(total)}",Modifier.weight(1f),size=10f,weight=600,tabularNums=true)
                VideoTool(if(playing)"pause" else "play",if(playing)uiLabel("Pause","Jeda") else uiLabel("Play","Main"),allowed&&player!=null){
                    if(playing)player?.pause() else {if(playhead>=total)seek(0);player?.play()}
                }
                Spacer(Modifier.weight(1f))
                VideoTool("undo",uiLabel("Undo","Undur"),allowed&&history.isNotEmpty()){
                    val now=catalog?.project?.copy(playhead=playhead.coerceIn(0,total))?:return@VideoTool
                    val old=history.last();history=history.dropLast(1);future=(future+now).takeLast(24);replace(old,false)
                }
                VideoTool("redo",uiLabel("Redo","Ulang"),allowed&&future.isNotEmpty()){
                    val now=catalog?.project?.copy(playhead=playhead.coerceIn(0,total))?:return@VideoTool
                    val next=future.last();future=future.dropLast(1);history=(history+now).takeLast(24);replace(next,false)
                }
            }
            VideoScrub(total,playhead,allowed){player?.pause();seek(it)}
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                AksaraText(uiLabel("Timeline","Garis masa"),Modifier.weight(1f),weight=650,size=13f)
                AksaraText("${clips.size}",size=11f,color=quiet)
                AksaraText("−",Modifier.clickable(enabled=allowed){zoom=(zoom/1.5f).coerceAtLeast(.35f)}.padding(horizontal=12.dp,vertical=7.dp).semantics{contentDescription="Zoom out"},size=18f)
                AksaraText("+",Modifier.clickable(enabled=allowed){zoom=(zoom*1.5f).coerceAtMost(4f)}.padding(horizontal=12.dp,vertical=7.dp).semantics{contentDescription="Zoom in"},size=18f)
            }
            VideoTimelineLanes(clips,options,selected,pos,zoom,allowed,
                select={i->seek(VideoTimeline.startOf(clips,i))},add={pick.launch(arrayOf("video/*"))},audio={openPanel("audio")})
            // Contextual trim controls keep the actual preview and scrubber visible.
            if(trimControls){
                AksaraGlassSurface(Modifier.fillMaxWidth(),radius=14.dp,role=LiquidGlassRole.Row){
                    Row(Modifier.fillMaxWidth().padding(horizontal=4.dp),verticalAlignment=Alignment.CenterVertically){
                        AksaraButton(uiLabel("Trim in","Potong mula"),{
                            pos?.let{edit(VideoTimeline.trim(clips,selected,clips[selected].start+it.offset,true),VideoTimeline.startOf(clips,selected))}
                        },Modifier.weight(1f),height=36.dp,size=11f,enabled=trimAllowed)
                        AksaraButton(uiLabel("Trim out","Potong akhir"),{
                            pos?.let{edit(VideoTimeline.trim(clips,selected,clips[selected].start+it.offset,false))}
                        },Modifier.weight(1f),height=36.dp,size=11f,enabled=trimAllowed)
                        VideoTool("back",uiLabel("Move left","Alih kiri"),allowed&&selected in 1..clips.lastIndex){
                            val moved=VideoTimeline.move(clips,selected,selected-1);selected--;edit(moved,VideoTimeline.startOf(moved,selected))
                        }
                        VideoTool("forward",uiLabel("Move right","Alih kanan"),allowed&&selected>=0&&selected<clips.lastIndex){
                            val moved=VideoTimeline.move(clips,selected,selected+1);selected++;edit(moved,VideoTimeline.startOf(moved,selected))
                        }
                        VideoTool("trash",uiLabel("Delete clip","Buang klip"),allowed&&selected in clips.indices){
                            val start=VideoTimeline.startOf(clips,selected);edit(VideoWorkspaceTimeline.remove(clips,start,start+clips[selected].length),start)
                        }
                    }
                }
            }
            AksaraGlassSurface(Modifier.fillMaxWidth(),radius=28.dp,role=LiquidGlassRole.Row,dashboardControlSurface=true){
                Row(Modifier.fillMaxWidth().padding(horizontal=3.dp,vertical=3.dp),verticalAlignment=Alignment.CenterVertically){
                    VideoToolbarAction("gallery",uiLabel("Media","Media"),Modifier.weight(1f),allowed){openPanel("media")}
                    VideoToolbarAction("scissors",uiLabel("Split","Pisah"),Modifier.weight(1f),trimAllowed&&clips.size<120){
                        pos?.let{edit(VideoTimeline.split(clips,selected,clips[selected].start+it.offset))}
                    }
                    VideoToolbarAction("trim",uiLabel("Trim","Potong"),Modifier.weight(1f),allowed&&clips.isNotEmpty(),trimControls){
                        player?.pause();trimControls=!trimControls
                    }
                    VideoToolbarAction("waveform",uiLabel("Audio","Audio"),Modifier.weight(1f),allowed&&p!=null){openPanel("audio")}
                }
            }

        }
    }
}

@Composable private fun VideoTextField(value:String,label:String,change:(String)->Unit){
    AksaraText(label,weight=600,size=12f)
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=12.dp,role=LiquidGlassRole.Row){
        BasicTextField(value,change,Modifier.fillMaxWidth().padding(12.dp).semantics{contentDescription=label},singleLine=true,
            textStyle=aksaraResolvedTextStyle(14f,20f,500,uiTextColor(AksaraUnifiedGlass.primary)),
            cursorBrush=SolidColor(uiTextColor(AksaraUnifiedGlass.primary)))
    }
}
@Composable private fun VideoAudioControls(options:VideoOptions,allowed:Boolean,pick:()->Unit,showTitle:Boolean=true,change:(VideoOptions)->Unit){
    val source=uiLabel("Original","Asal");val muted=uiLabel("Mute","Senyap");val replacement=uiLabel("Replace","Ganti")
    if(showTitle)AksaraText(uiLabel("Audio","Audio"),weight=600)
    AksaraGlobalSelector(listOf(source,muted,replacement),when{options.mute->muted;options.soundtrack!=null->replacement;else->source},enabled=allowed){mode->
        if(mode==replacement)pick() else change(options.copy(mute=mode==muted,soundtrack=null))
    }
}
@Composable private fun VideoToolbarAction(icon:String,label:String,modifier:Modifier,enabled:Boolean,active:Boolean=false,run:()->Unit){
    val shape=RoundedCornerShape(22.dp)
    Column(modifier.heightIn(min=52.dp).clip(shape).then(if(active)Modifier.background(AksaraThemeState.selectedSurface) else Modifier)
        .clickable(enabled=enabled,role=Role.Button,onClick=run).semantics{selected=active},
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
        AksaraIcon(icon,Modifier.size(19.dp),if(enabled)AksaraUnifiedGlass.primary else AksaraUnifiedGlass.secondary)
        Spacer(Modifier.height(3.dp))
        AksaraText(label,size=11f,weight=if(active)650 else 500,maxLines=1,color=if(enabled)AksaraUnifiedGlass.primary else AksaraUnifiedGlass.secondary)
    }
}
@Composable private fun VideoTool(icon:String,label:String,enabled:Boolean=true,run:()->Unit){
    Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).clickable(enabled=enabled,onClick=run)
        .semantics{contentDescription=label},contentAlignment=Alignment.Center){
        AksaraIcon(icon,Modifier.size(20.dp),if(enabled)AksaraUnifiedGlass.primary else AksaraUnifiedGlass.secondary.copy(alpha=.38f))
    }
}
@Composable private fun VideoScrub(total:Long,position:Long,enabled:Boolean,onSeek:(Long)->Unit){
    val ink=uiTextColor(AksaraUnifiedGlass.primary)
    val latest by rememberUpdatedState(onSeek)
    val label=uiLabel("Timeline playhead","Penanda garis masa")
    val value=if(total==0L)0f else (position.toDouble()/total).toFloat().coerceIn(0f,1f)
    Canvas(Modifier.fillMaxWidth().height(28.dp).testTag("video-playhead").semantics{
        contentDescription=label
        progressBarRangeInfo=ProgressBarRangeInfo(value,0f..1f)
        if(enabled&&total>0)setProgress{latest((it.coerceIn(0f,1f)*total).roundToLong());true}
    }.pointerInput(total,enabled){
        if(!enabled||total==0L)return@pointerInput
        awaitEachGesture{
            val down=awaitFirstDown(requireUnconsumed=false)
            fun seek(x:Float){if(size.width>0)latest((x.coerceIn(0f,size.width.toFloat()).toDouble()/size.width*total).roundToLong())}
            seek(down.position.x);down.consume()
            while(true){
                val pointer=awaitPointerEvent().changes.firstOrNull{it.id==down.id}?:break
                seek(pointer.position.x);pointer.consume()
                if(!pointer.pressed)break
            }
        }
    }){
        val middle=size.height/2
        drawLine(ink.copy(alpha=.18f),Offset(0f,middle),Offset(size.width,middle),strokeWidth=2.dp.toPx())
        repeat(11){i->val x=i*size.width/10;drawLine(ink.copy(alpha=.36f),Offset(x,middle-4.dp.toPx()),Offset(x,middle+4.dp.toPx()))}
        drawLine(ink,Offset(0f,middle),Offset(value*size.width,middle),strokeWidth=2.dp.toPx())
        drawCircle(ink,5.dp.toPx(),Offset(value*size.width,middle))
    }
}
@Composable private fun VideoTimelineLanes(clips:List<VideoSlice>,options:VideoOptions,selected:Int,
    position:VideoWorkspaceTimeline.Position?,zoom:Float,enabled:Boolean,select:(Int)->Unit,add:()->Unit,audio:()->Unit){
    val ink=uiTextColor(AksaraUnifiedGlass.primary)
    val list=rememberLazyListState()
    LaunchedEffect(selected,clips.size){
        if(selected in clips.indices&&!list.isScrollInProgress&&list.layoutInfo.visibleItemsInfo.none{it.index==selected})list.scrollToItem(selected)
    }
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(4.dp)){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
            LazyRow(Modifier.weight(1f).height(VideoWorkspaceTimeline.VIDEO_LANE_DP.dp).testTag("video-timeline-clips"),state=list,horizontalArrangement=Arrangement.spacedBy(3.dp)){
                itemsIndexed(clips){i,clip->
                    val width=(clip.length/1000f*48f*zoom).coerceIn(55f,540f).dp
                    val shape=RoundedCornerShape(8.dp)
                    val chosen=i==selected
                    Box(Modifier.width(width).fillMaxHeight().clip(shape).background(ink.copy(alpha=.10f))
                        .border(if(i==selected)2.dp else 1.dp,ink.copy(alpha=if(i==selected)1f else .2f),shape)
                        .clickable(enabled=enabled){select(i)}.semantics{
                            contentDescription="Clip ${i+1}, ${timeLabel(clip.length)}";this.selected=chosen
                        }.testTag("video-clip-$i")){
                        // Two side-by-side frame samples are visible only for sufficiently wide clips.
                        if(width>=144.dp)Row(Modifier.fillMaxSize()){
                            VideoThumb(clip,Modifier.weight(1f).fillMaxHeight())
                            VideoThumb(clip.copy(start=clip.start+(clip.length/2)),Modifier.weight(1f).fillMaxHeight())
                        }else VideoThumb(clip,Modifier.fillMaxSize())
                        if(position?.clip==i)Canvas(Modifier.fillMaxSize()){
                            val x=(position.offset.toDouble()/clip.length).toFloat().coerceIn(0f,1f)*size.width
                            drawLine(ink,Offset(x,3.dp.toPx()),Offset(x,size.height),strokeWidth=2.dp.toPx())
                            drawCircle(ink,3.dp.toPx(),Offset(x,3.dp.toPx()))
                        }
                        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(AksaraThemeState.surface.copy(alpha=.88f)).padding(horizontal=3.dp,vertical=2.dp)){
                            AksaraText("${i+1} · ${timeLabel(clip.length)}",size=9f,maxLines=1,softWrap=false)
                        }
                    }
                }
                item{Box(Modifier.size(56.dp,VideoWorkspaceTimeline.VIDEO_LANE_DP.dp).clip(RoundedCornerShape(8.dp))
                    .background(ink.copy(alpha=.08f)).clickable(enabled=enabled,onClick=add).semantics{contentDescription="Add video"},contentAlignment=Alignment.Center){AksaraIcon("add",Modifier.size(21.dp),AksaraUnifiedGlass.primary)}}
            }
        }
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
            AksaraIcon(if(options.mute)"mute" else "volume",Modifier.size(18.dp),AksaraUnifiedGlass.secondary)
            Box(Modifier.weight(1f).height(VideoWorkspaceTimeline.AUDIO_LANE_DP.dp).clip(RoundedCornerShape(8.dp)).background(ink.copy(alpha=.10f))
                .clickable(enabled=enabled,onClick=audio).padding(horizontal=10.dp),contentAlignment=Alignment.CenterStart){
                AksaraText(when{options.mute->uiLabel("Muted","Senyap");options.soundtrack!=null->uiLabel("Replacement audio","Audio gantian");else->uiLabel("Source audio","Audio sumber")},size=11f,color=AksaraUnifiedGlass.secondary)
            }
        }
    }
}

private val thumbnailSlots=Semaphore(2)
@Composable private fun VideoThumb(clip:VideoSlice,modifier:Modifier=Modifier){
    val context=LocalContext.current
    val bitmap by produceState<ImageBitmap?>(null,clip.source,clip.start,clip.end){
        value=withContext(Dispatchers.IO){thumbnailSlots.withPermit{
            val retriever=MediaMetadataRetriever()
            try{
                retriever.setDataSource(context,Uri.parse(clip.source))
                val position=clip.start*1000
                val frame=if(android.os.Build.VERSION.SDK_INT>=27)retriever.getScaledFrameAtTime(position,MediaMetadataRetriever.OPTION_CLOSEST,144,96)
                    else retriever.getFrameAtTime(position,MediaMetadataRetriever.OPTION_CLOSEST)?.let{source->
                        android.graphics.Bitmap.createScaledBitmap(source,144,96,true).also{if(it!==source)source.recycle()}
                    }
                frame?.asImageBitmap()
            }catch(e:CancellationException){throw e}
            catch(_:Exception){null}
            finally{retriever.release()}
        }}
    }
    val image=bitmap
    if(image!=null)Image(image,null,modifier,contentScale=ContentScale.Crop)
    else Box(modifier,contentAlignment=Alignment.Center){AksaraIcon("film",Modifier.size(22.dp),AksaraUnifiedGlass.secondary)}
}
