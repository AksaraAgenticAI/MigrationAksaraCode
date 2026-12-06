package my.aksara.nativeapp.feature.chat

import android.content.ContentValues
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.media3.effect.TextOverlay
import androidx.media3.effect.OverlayEffect
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.TextStyle
import androidx.compose.foundation.text.BasicTextField
import android.text.style.ForegroundColorSpan
import android.text.Spanned
import android.text.SpannableString
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Effects
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.Executor

@Composable
internal fun AksaraMediaModuleScreen(route:String,onBack:()->Unit) {
    when(route) {
        "music-player" -> AksaraMusicPlayer(onBack)
        "video-player" -> AksaraVideoPlayer(onBack)
        "video-editor" -> AksaraVideoEditor(onBack)
    }
}

@Composable
private fun MediaModuleFrame(title:String,subtitle:String,onBack:()->Unit,content:@Composable ColumnScope.()->Unit) {
    Box(Modifier.fillMaxSize().background(Color.Transparent).safeDrawingPadding().padding(9.dp)) {
        AksaraGlassSurface(Modifier.fillMaxSize(),radius=22.dp,blur=7.dp,border=AksaraModalStyle.border) {
            Column(Modifier.fillMaxSize().padding(horizontal=16.dp,vertical=13.dp)) {
                AksaraDialogHeader(title,onBack=onBack,size=18f)
                AksaraText(subtitle,size=11f,line=16f,color=AksaraUnifiedGlass.secondary)
                Spacer(Modifier.height(12.dp))
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),content=content)
            }
        }
    }
}

@Composable
private fun MediaAction(label:String,onClick:()->Unit,modifier:Modifier=Modifier,enabled:Boolean=true) {
    AksaraButton(label,onClick,modifier,height=40.dp,enabled=enabled)
}

@Composable
private fun AksaraMusicPlayer(onBack:()->Unit) {
    val context= LocalContext.current
    val controllerState= rememberAksaraMediaController(context)
    val controller=controllerState.first
    val playing=controllerState.second
    val scope= rememberCoroutineScope()
    var selectedNames by remember { mutableStateOf<List<String>>(emptyList()) }
    var pendingItems by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var shuffle by remember { mutableStateOf(false) }
    var repeat by remember { mutableIntStateOf(Player.REPEAT_MODE_OFF) }
    var provider by remember { mutableStateOf(AksaraStreamProvider.AUDIUS) }
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<AksaraStreamTrack>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }
    val picker= rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if(uris.isNotEmpty()) {
            uris.forEach { uri -> runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
            selectedNames=uris.mapIndexed { index,uri -> queryDisplayName(context,uri) ?: "Track ${index+1}" }
            pendingItems=uris.mapIndexed { index,uri ->
                MediaItem.Builder().setUri(uri).setMediaMetadata(
                    MediaMetadata.Builder().setTitle(selectedNames[index]).build()
                ).build()
            }
        }
    }
    fun playTrack(track:AksaraStreamTrack) {
        scope.launch {
            val playable=runCatching {
                AksaraStreamingCatalog.resolveRadioBrowserPlayback(track)
            }.getOrElse { track }
            controller?.setMediaItem(playable.toMediaItem())
            controller?.prepare()
            controller?.play()
            selectedNames=listOf(track.queueLabel())
        }
    }
    fun addTrack(track:AksaraStreamTrack) {
        controller?.let { player ->
            player.addMediaItem(track.toMediaItem())
            if(player.mediaItemCount==1) {
                player.prepare()
                player.play()
            }
        }
        selectedNames=selectedNames+track.queueLabel()
    }
    LaunchedEffect(controller,pendingItems) {
        if(controller!=null && pendingItems.isNotEmpty()) {
            controller.setMediaItems(pendingItems)
            controller.prepare()
            controller.play()
            pendingItems=emptyList()
        }
    }
    DisposableEffect(controller) {
        val listener=object:Player.Listener {
            override fun onEvents(player:Player,events:Player.Events) {
                position=player.currentPosition.coerceAtLeast(0)
                duration=player.duration.takeIf { it>0 } ?: 0L
                shuffle=player.shuffleModeEnabled
                repeat=player.repeatMode
            }
        }
        controller?.addListener(listener)
        onDispose { controller?.removeListener(listener) }
    }
    LaunchedEffect(controller) {
        while(true) {
            controller?.let { position=it.currentPosition.coerceAtLeast(0);duration=it.duration.takeIf { d->d>0 }?:0L }
            delay(500)
        }
    }
    MediaModuleFrame("Music Player","Streaming catalog · Local files · Background playback",onBack) {
        AksaraGlassSurface(Modifier.fillMaxWidth().height(164.dp),radius=20.dp,blur=9.dp,border=Color.Transparent) {
            Column(Modifier.fillMaxSize(),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                AksaraText("♫",size=48f,color=AksaraUnifiedGlass.primary)
                AksaraText(controller?.currentMediaItem?.mediaMetadata?.title?.toString() ?: "Cari muzik untuk mula streaming",size=15f,weight=650,color=AksaraUnifiedGlass.primary)
                AksaraText(if(playing)"Now playing" else "Aksara Music",size=10f,color=AksaraUnifiedGlass.secondary)
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(7.dp)) {
            AksaraStreamProvider.entries.forEach { item ->
                MediaAction(if(provider==item) "${item.label} ✓" else item.label,{provider=item;results=emptyList();searchError=null},Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(8.dp))
        AksaraGlassSurface(Modifier.fillMaxWidth().height(44.dp),radius=14.dp,blur=5.dp,border=AksaraModalStyle.border) {
            Box(Modifier.fillMaxSize().padding(horizontal=12.dp),contentAlignment=Alignment.CenterStart) {
                if(query.isBlank()) AksaraText("Cari lagu, artis atau stesen radio",size=12f,color=AksaraUnifiedGlass.secondary)
                BasicTextField(
                    value=query,
                    onValueChange={query=it},
                    singleLine=true,
                    textStyle=TextStyle(color=AksaraUnifiedGlass.primary,fontSize=14.sp),
                    modifier=Modifier.fillMaxWidth()
                )
            }
        }
        Spacer(Modifier.height(7.dp))
        MediaAction(if(searching)"Searching…" else "Search streaming catalog",{
            if(query.isNotBlank()&&!searching) scope.launch {
                searching=true
                searchError=null
                results=emptyList()
                try {
                    results=AksaraStreamingCatalog.search(provider,query)
                    if(results.isEmpty()) searchError="Tiada hasil ditemui daripada ${provider.label}."
                } catch(error:Exception) {
                    searchError=error.message ?: "Provider tidak dapat dicapai."
                } finally {
                    searching=false
                }
            }
        },Modifier.fillMaxWidth(),enabled=!searching&&query.isNotBlank())
        searchError?.let { AksaraText(it,size=11f,line=16f,color=AksaraUnifiedGlass.secondary) }
        results.forEach { track ->
            AksaraGlassSurface(Modifier.fillMaxWidth().padding(vertical=3.dp),radius=14.dp,blur=4.dp,border=AksaraModalStyle.border) {
                Column(Modifier.fillMaxWidth().padding(10.dp)) {
                    AksaraText(track.title,size=13f,weight=650,color=AksaraUnifiedGlass.primary)
                    AksaraText("${track.artist} · ${track.provider.label}",size=10f,color=AksaraUnifiedGlass.secondary)
                    AksaraText(track.capability,size=9f,color=AksaraUnifiedGlass.secondary)
                    track.attribution?.let { AksaraText("Attribution: $it",size=9f,color=AksaraUnifiedGlass.secondary) }
                    track.licenseUrl?.let { AksaraText("License: $it",size=9f,color=AksaraUnifiedGlass.secondary) }
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        MediaAction("Play",{playTrack(track)},Modifier.weight(1f),enabled=controller!=null)
                        MediaAction("Add to queue",{addTrack(track)},Modifier.weight(1f),enabled=controller!=null)
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        MediaAction("Add local music",{picker.launch(arrayOf("audio/*"))},Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        Slider(value=if(duration>0)position.toFloat().coerceIn(0f,duration.toFloat()) else 0f,onValueChange={controller?.seekTo(it.toLong())},valueRange=0f..(duration.coerceAtLeast(1L).toFloat()))
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            AksaraText(formatMediaTime(position),size=10f,color=AksaraUnifiedGlass.secondary)
            AksaraText(formatMediaTime(duration),size=10f,color=AksaraUnifiedGlass.secondary)
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically) {
            MediaAction(if(shuffle)"Shuffle on" else "Shuffle",{controller?.shuffleModeEnabled=!shuffle},Modifier.weight(1f))
            MediaAction("Previous",{controller?.seekToPreviousMediaItem()},Modifier.weight(1f),enabled=controller!=null)
            MediaAction(if(playing)"Pause" else "Play",{if(playing)controller?.pause() else controller?.play()},Modifier.weight(1f),enabled=controller!=null)
            MediaAction("Next",{controller?.seekToNextMediaItem()},Modifier.weight(1f),enabled=controller!=null)
            MediaAction(if(repeat==Player.REPEAT_MODE_ONE)"Repeat 1" else "Repeat",{controller?.repeatMode=if(repeat==Player.REPEAT_MODE_ONE)Player.REPEAT_MODE_OFF else Player.REPEAT_MODE_ONE},Modifier.weight(1f))
        }
        Spacer(Modifier.height(12.dp))
        AksaraText("PLAY QUEUE · ${selectedNames.size}",size=10f,weight=700,color=AksaraUnifiedGlass.secondary)
        selectedNames.forEachIndexed { index,name ->
            AksaraSettingsRow(name,"audio",{controller?.seekTo(index,0L);controller?.play()},iconColor=AksaraUnifiedGlass.primary)
        }
        if(selectedNames.isEmpty()) AksaraText("Pilih provider untuk mencari katalog streaming, atau mainkan fail audio daripada peranti.",size=12f,line=18f,color=AksaraUnifiedGlass.secondary)
    }
}

@Composable
private fun rememberAksaraMediaController(context:Context):Pair<MediaController?,Boolean> {
    var controller by remember { mutableStateOf<MediaController?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    val future= remember(context) {
        val token=SessionToken(context,ComponentName(context,AksaraMediaSessionService::class.java))
        MediaController.Builder(context,token).buildAsync()
    }
    DisposableEffect(future) {
        onDispose { MediaController.releaseFuture(future) }
    }
    LaunchedEffect(future) {
        future.addListener({
            runCatching { controller=future.get() }
        },Executor { command -> command.run() })
    }
    DisposableEffect(controller) {
        val listener=object:Player.Listener {
            override fun onIsPlayingChanged(value:Boolean) { isPlaying=value }
            override fun onPlaybackStateChanged(state:Int) { isPlaying=controller?.isPlaying==true }
        }
        controller?.addListener(listener)
        isPlaying=controller?.isPlaying==true
        onDispose { controller?.removeListener(listener) }
    }
    return controller to isPlaying
}

@OptIn(UnstableApi::class)
@Composable
private fun AksaraVideoPlayer(onBack:()->Unit) {
    val context=LocalContext.current
    val player= remember(context) { ExoPlayer.Builder(context).build() }
    var title by remember { mutableStateOf("Pilih video atau masukkan URL stream") }
    var streamUrl by remember { mutableStateOf("") }
    var speed by remember { mutableFloatStateOf(1f) }
    var playing by remember { mutableStateOf(false) }
    var streamError by remember { mutableStateOf<String?>(null) }
    val picker= rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri!=null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri,android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            title=queryDisplayName(context,uri) ?: "Video"
            streamError=null
            player.setMediaItem(MediaItem.fromUri(uri))
            player.prepare()
            player.play()
        }
    }
    DisposableEffect(player) {
        val listener=object:Player.Listener {
            override fun onIsPlayingChanged(isPlaying:Boolean) { playing=isPlaying }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener);player.release() }
    }
    MediaModuleFrame("Video Player","Local video · Direct streaming URL · HLS / DASH / MP4",onBack) {
        AksaraGlassSurface(Modifier.fillMaxWidth().height(245.dp),radius=18.dp,blur=3.dp,border=Color.Transparent) {
            AndroidView(factory={ctx->PlayerView(ctx).apply { this.player=player;useController=true }},update={it.player=player},modifier=Modifier.fillMaxSize())
        }
        Spacer(Modifier.height(12.dp))
        AksaraText(title,size=14f,weight=650,color=AksaraUnifiedGlass.primary)
        MediaAction("Choose local video",{picker.launch(arrayOf("video/*"))},Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        AksaraGlassSurface(Modifier.fillMaxWidth().height(44.dp),radius=14.dp,blur=5.dp,border=AksaraModalStyle.border) {
            Box(Modifier.fillMaxSize().padding(horizontal=12.dp),contentAlignment=Alignment.CenterStart) {
                if(streamUrl.isBlank()) AksaraText("https://…  direct video / HLS / DASH",size=11f,color=AksaraUnifiedGlass.secondary)
                BasicTextField(
                    value=streamUrl,
                    onValueChange={streamUrl=it;streamError=null},
                    singleLine=true,
                    textStyle=TextStyle(color=AksaraUnifiedGlass.primary,fontSize=12.sp),
                    modifier=Modifier.fillMaxWidth()
                )
            }
        }
        Spacer(Modifier.height(7.dp))
        MediaAction("Play streaming URL",{
            val value=streamUrl.trim()
            if(value.startsWith("https://",true)) {
                streamError=null
                title="Streaming video"
                player.setMediaItem(MediaItem.fromUri(Uri.parse(value)))
                player.prepare()
                player.play()
            } else {
                streamError="Masukkan URL HTTPS yang boleh diakses terus."
            }
        },Modifier.fillMaxWidth(),enabled=streamUrl.isNotBlank())
        streamError?.let { AksaraText(it,size=10f,color=AksaraUnifiedGlass.secondary) }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            MediaAction("−10s",{player.seekTo((player.currentPosition-10_000).coerceAtLeast(0))},Modifier.weight(1f))
            MediaAction(if(playing)"Pause" else "Play",{if(playing)player.pause() else player.play()},Modifier.weight(1f))
            MediaAction("+10s",{player.seekTo(player.currentPosition+10_000)},Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            listOf(0.75f,1f,1.25f,1.5f,2f).forEach { value ->
                MediaAction("${value}×",{speed=value;player.setPlaybackSpeed(value)},Modifier.weight(1f))
            }
        }
        AksaraText("URL perlu menunjuk kepada stream atau fail video yang boleh diakses. Aksara tidak memintas login, DRM atau sekatan provider.",size=11f,line=16f,color=AksaraUnifiedGlass.secondary)
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun AksaraVideoEditor(onBack:()->Unit) {
    val context=LocalContext.current
    val scope= rememberCoroutineScope()
    val player= remember(context) { ExoPlayer.Builder(context).build() }
    val clips= remember { mutableStateListOf<Uri>() }
    val clipNames= remember { mutableStateListOf<String>() }
    val clipTrims= remember { mutableStateMapOf<Uri,Pair<Long,Long>>() }
    var selectedIndex by remember { mutableIntStateOf(0) }
    var title by remember { mutableStateOf("Belum pilih klip") }
    var duration by remember { mutableLongStateOf(0L) }
    var startMs by remember { mutableLongStateOf(0L) }
    var endMs by remember { mutableLongStateOf(0L) }
    var audioUri by remember { mutableStateOf<Uri?>(null) }
    var audioName by remember { mutableStateOf<String?>(null) }
    var aspect by remember { mutableStateOf("Original") }
    var rotation by remember { mutableIntStateOf(0) }
    var overlayText by remember { mutableStateOf("") }
    var keepOriginalAudio by remember { mutableStateOf(true) }
    var exporting by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Import beberapa klip untuk mula membina video.") }

    val videoPicker= rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if(uris.isNotEmpty()) {
            val wasEmpty=clips.isEmpty()
            uris.forEach { uri ->
                runCatching { context.contentResolver.takePersistableUriPermission(uri,android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                clips.add(uri)
                clipNames.add(queryDisplayName(context,uri) ?: "Clip ${clips.size}")
            }
            if(wasEmpty) {
                selectedIndex=0
                title=clipNames.firstOrNull() ?: "Video clip"
                player.setMediaItem(MediaItem.fromUri(clips.first()))
                player.prepare()
            }
            status="${clips.size} klip dalam timeline"
        }
    }
    val audioPicker= rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri!=null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri,android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            audioUri=uri
            audioName=queryDisplayName(context,uri) ?: "Background music"
            status="Background music ditambah ke timeline"
        }
    }
    DisposableEffect(player) {
        val listener=object:Player.Listener {
            override fun onPlaybackStateChanged(state:Int) {
                if(state==Player.STATE_READY) {
                    duration=player.duration.coerceAtLeast(0L)
                    if(endMs==0L || endMs>duration)endMs=duration
                    clips.getOrNull(selectedIndex)?.let { clipTrims[it]=startMs to endMs }
                }
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener);player.release() }
    }

    fun selectClip(index:Int) {
        if(index !in clips.indices)return
        selectedIndex=index
        title=clipNames.getOrNull(index) ?: "Clip ${index+1}"
        val trim=clipTrims[clips[index]]
        startMs=trim?.first ?: 0L
        endMs=trim?.second ?: 0L
        duration=0L
        player.setMediaItem(MediaItem.fromUri(clips[index]))
        player.prepare()
    }
    fun moveClip(index:Int,delta:Int) {
        val target=index+delta
        if(target !in clips.indices)return
        val uri=clips.removeAt(index)
        val name=clipNames.removeAt(index)
        clips.add(target,uri)
        clipNames.add(target,name)
        selectedIndex=target
        selectClip(target)
        status="Susunan klip dikemas kini"
    }
    fun exportComposition() {
        if(clips.isEmpty() || exporting)return
        if(selectedIndex in clips.indices && duration>0L && endMs>0L && endMs<=startMs) {
            status="Semak semula titik mula dan akhir klip."
            return
        }
        exporting=true
        status="Menyediakan timeline untuk export…"
        val output=File(context.cacheDir,"aksara-edit-${System.currentTimeMillis()}.mp4")
        val videoItems=clips.mapIndexed { index,uri ->
            val mediaBuilder=MediaItem.Builder().setUri(uri)
            val trim=clipTrims[uri]
            if(trim!=null && trim.second>trim.first) {
                mediaBuilder.setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(trim.first)
                        .setEndPositionMs(trim.second)
                        .build()
                )
            }
            val effects=mutableListOf<Effect>()
            if(rotation!=0) effects.add(ScaleAndRotateTransformation.Builder().setRotationDegrees(rotation.toFloat()).build())
            when(aspect) {
                "9:16" -> effects.add(Presentation.createForAspectRatio(9f/16f,Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP))
                "16:9" -> effects.add(Presentation.createForAspectRatio(16f/9f,Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP))
                "1:1" -> effects.add(Presentation.createForAspectRatio(1f,Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP))
            }
            if(overlayText.isNotBlank()) {
                val styled=SpannableString(overlayText).apply {
                    setSpan(ForegroundColorSpan(android.graphics.Color.WHITE),0,length,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                effects.add(OverlayEffect(listOf(TextOverlay.createStaticTextOverlay(styled))))
            }
            EditedMediaItem.Builder(mediaBuilder.build())
                .setEffects(Effects(emptyList(),effects))
                .build()
        }
        val videoSequence=if(keepOriginalAudio) {
            EditedMediaItemSequence.withAudioAndVideoFrom(videoItems)
        } else {
            EditedMediaItemSequence.withVideoFrom(videoItems)
        }
        val audio=audioUri
        val composition=if(audio!=null) {
            val music=EditedMediaItem.Builder(MediaItem.fromUri(audio)).build()
            val musicSequence=EditedMediaItemSequence.withAudioFrom(listOf(music))
                .buildUpon().setIsLooping(true).build()
            Composition.Builder(videoSequence,musicSequence).build()
        } else {
            Composition.Builder(videoSequence).build()
        }
        val transformer=Transformer.Builder(context).addListener(object:Transformer.Listener {
            override fun onCompleted(composition:Composition,exportResult:ExportResult) {
                scope.launch {
                    try {
                        val values=ContentValues().apply {
                            put(MediaStore.MediaColumns.DISPLAY_NAME,"Aksara-${System.currentTimeMillis()}.mp4")
                            put(MediaStore.MediaColumns.MIME_TYPE,"video/mp4")
                            if(Build.VERSION.SDK_INT>=29) {
                                put(MediaStore.MediaColumns.RELATIVE_PATH,Environment.DIRECTORY_MOVIES+"/Aksara")
                                put(MediaStore.MediaColumns.IS_PENDING,1)
                            }
                        }
                        val target=context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI,values)
                            ?: error("Tak dapat cipta fail output.")
                        context.contentResolver.openOutputStream(target)?.use { sink -> output.inputStream().use { it.copyTo(sink) } }
                            ?: error("Tak dapat tulis fail output.")
                        if(Build.VERSION.SDK_INT>=29) context.contentResolver.update(target,ContentValues().apply{put(MediaStore.MediaColumns.IS_PENDING,0)},null,null)
                        status="Export selesai · Movies/Aksara"
                    } catch(e:Exception) { status="Export gagal: ${e.message ?: "ralat storan"}" }
                    finally { output.delete();exporting=false }
                }
            }
            override fun onError(composition:Composition,exportResult:ExportResult,exportException:ExportException) {
                scope.launch { status="Export gagal: ${exportException.message ?: "ralat pemprosesan"}";exporting=false;output.delete() }
            }
        }).build()
        runCatching { transformer.start(composition,output.absolutePath) }.onFailure {
            status="Export gagal: ${it.message ?: "ralat"}"
            exporting=false
            output.delete()
        }
    }

    MediaModuleFrame("Video Editor","Multi-clip timeline · Background audio · Crop & export",onBack) {
        AksaraGlassSurface(Modifier.fillMaxWidth().height(205.dp),radius=18.dp,blur=3.dp,border=Color.Transparent) {
            AndroidView(factory={ctx->PlayerView(ctx).apply { this.player=player;useController=true }},update={it.player=player},modifier=Modifier.fillMaxSize())
        }
        Spacer(Modifier.height(10.dp))
        AksaraText(title,size=14f,weight=650,color=AksaraUnifiedGlass.primary)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            MediaAction("Import clips",{videoPicker.launch(arrayOf("video/*"))},Modifier.weight(1f))
            MediaAction("Add music",{audioPicker.launch(arrayOf("audio/*"))},Modifier.weight(1f))
        }
        Spacer(Modifier.height(12.dp))
        AksaraText("VIDEO TIMELINE · ${clips.size} CLIPS",size=10f,weight=700,color=AksaraUnifiedGlass.secondary)
        clips.indices.forEach { index ->
            val selected=index==selectedIndex
            AksaraGlassSurface(Modifier.fillMaxWidth().padding(vertical=3.dp),radius=12.dp,blur=4.dp,border=if(selected)AksaraModalStyle.border else Color.Transparent) {
                Column(Modifier.fillMaxWidth().padding(8.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        AksaraText("${index+1}. ${clipNames.getOrNull(index) ?: "Video clip"}",size=11f,weight=if(selected)700 else 500,color=AksaraUnifiedGlass.primary,modifier=Modifier.weight(1f))
                        MediaAction("Select",{selectClip(index)},Modifier.width(74.dp))
                    }
                    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        MediaAction("↑",{moveClip(index,-1)},Modifier.weight(1f),enabled=index>0)
                        MediaAction("↓",{moveClip(index,1)},Modifier.weight(1f),enabled=index<clips.lastIndex)
                        MediaAction("Remove",{
                            val removed=clips.removeAt(index);clipNames.removeAt(index);clipTrims.remove(removed)
                            if(clips.isNotEmpty())selectClip((index.coerceAtMost(clips.lastIndex)))
                            else {selectedIndex=0;title="Belum pilih klip";duration=0L;startMs=0L;endMs=0L;player.clearMediaItems()}
                            status="${clips.size} klip dalam timeline"
                        },Modifier.weight(1f))
                    }
                }
            }
        }
        if(clips.isEmpty()) AksaraText("Import beberapa video. Susun semula klip dengan butang naik/turun.",size=11f,line=16f,color=AksaraUnifiedGlass.secondary)
        Spacer(Modifier.height(10.dp))
        AksaraText("TRIM KLIP DIPILIH · ${formatMediaTime(startMs)} — ${formatMediaTime(endMs)}",size=10f,weight=700,color=AksaraUnifiedGlass.secondary)
        Slider(value=startMs.toFloat().coerceIn(0f,duration.coerceAtLeast(1L).toFloat()),onValueChange={startMs=it.toLong().coerceAtMost((endMs-500).coerceAtLeast(0L));clips.getOrNull(selectedIndex)?.let { uri->clipTrims[uri]=startMs to endMs }},valueRange=0f..duration.coerceAtLeast(1L).toFloat(),enabled=clips.isNotEmpty()&&duration>0L)
        Slider(value=endMs.toFloat().coerceIn(0f,duration.coerceAtLeast(1L).toFloat()),onValueChange={endMs=it.toLong().coerceAtLeast(startMs+500).coerceAtMost(duration);clips.getOrNull(selectedIndex)?.let { uri->clipTrims[uri]=startMs to endMs }},valueRange=0f..duration.coerceAtLeast(1L).toFloat(),enabled=clips.isNotEmpty()&&duration>0L)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            MediaAction("Preview",{player.seekTo(startMs);player.play()},Modifier.weight(1f),enabled=clips.isNotEmpty())
            MediaAction("Set end",{endMs=player.currentPosition.coerceAtLeast(startMs+500).coerceAtMost(duration);clips.getOrNull(selectedIndex)?.let { uri->clipTrims[uri]=startMs to endMs }},Modifier.weight(1f),enabled=clips.isNotEmpty()&&duration>0L)
        }
        Spacer(Modifier.height(12.dp))
        AksaraText("CANVAS RATIO",size=10f,weight=700,color=AksaraUnifiedGlass.secondary)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            listOf("Original","16:9","9:16","1:1").forEach { value ->
                MediaAction(value,{aspect=value},Modifier.weight(1f),enabled=aspect!=value)
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            MediaAction("Rotate 90°",{rotation=(rotation+90)%360},Modifier.weight(1f))
            MediaAction("Reset rotation",{rotation=0},Modifier.weight(1f),enabled=rotation!=0)
        }
        Spacer(Modifier.height(12.dp))
        AksaraText("TEXT OVERLAY",size=10f,weight=700,color=AksaraUnifiedGlass.secondary)
        AksaraGlassSurface(Modifier.fillMaxWidth(),radius=12.dp,blur=4.dp,border=Color.Transparent) {
            BasicTextField(value=overlayText,onValueChange={overlayText=it},modifier=Modifier.fillMaxWidth().padding(12.dp),textStyle=TextStyle(color=AksaraUnifiedGlass.primary,fontSize=14.sp),decorationBox={inner->
                Box { if(overlayText.isBlank()) AksaraText("Tambah tajuk atau caption pada video…",size=12f,color=AksaraUnifiedGlass.secondary);inner() }
            })
        }
        Spacer(Modifier.height(12.dp))
        AksaraText("AUDIO TRACK",size=10f,weight=700,color=AksaraUnifiedGlass.secondary)
        AksaraSettingsRow(audioName ?: "No background music","audio",{
            if(audioUri!=null){audioUri=null;audioName=null;status="Background music dibuang"}
            else audioPicker.launch(arrayOf("audio/*"))
        },iconColor=AksaraUnifiedGlass.primary)
        AksaraSettingsRow(if(keepOriginalAudio)"Keep clip audio" else "Mute clip audio","audio",{
            keepOriginalAudio=!keepOriginalAudio
        },iconColor=AksaraUnifiedGlass.primary)
        Spacer(Modifier.height(10.dp))
        MediaAction(if(exporting)"Exporting…" else "Export video",::exportComposition,Modifier.fillMaxWidth(),enabled=clips.isNotEmpty()&&!exporting)
        AksaraText(status,size=11f,line=16f,color=AksaraUnifiedGlass.secondary)
        AksaraText("Export disimpan ke Movies/Aksara. Susunan klip, trim, ratio dan trek muzik diproses secara setempat dengan Media3 Transformer.",size=10f,line=15f,color=AksaraUnifiedGlass.secondary)
    }
}

private fun queryDisplayName(context:Context,uri:Uri):String? {
    return runCatching {
        context.contentResolver.query(uri,arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),null,null,null)?.use { cursor ->
            if(cursor.moveToFirst())cursor.getString(0) else null
        }
    }.getOrNull()
}

private fun formatMediaTime(ms:Long):String {
    val seconds=(ms.coerceAtLeast(0L)/1000L)
    return "%d:%02d".format(seconds/60,seconds%60)
}
