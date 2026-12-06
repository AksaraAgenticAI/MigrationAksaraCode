package my.aksara.nativeapp.feature.chat

import android.content.ContentValues
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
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
    var selectedNames by remember { mutableStateOf<List<String>>(emptyList()) }
    var pendingItems by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var shuffle by remember { mutableStateOf(false) }
    var repeat by remember { mutableIntStateOf(Player.REPEAT_MODE_OFF) }
    val picker= rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if(uris.isNotEmpty()) {
            uris.forEach { uri -> runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
            selectedNames=uris.mapIndexed { index,uri -> queryDisplayName(context,uri) ?: "Track ${index+1}" }
            val items=uris.mapIndexed { index,uri ->
                MediaItem.Builder().setUri(uri).setMediaMetadata(
                    MediaMetadata.Builder().setTitle(selectedNames[index]).build()
                ).build()
            }
            pendingItems=items
        }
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
    MediaModuleFrame("Music Player","Local audio · Offline playback · Queue & playlists",onBack) {
        AksaraGlassSurface(Modifier.fillMaxWidth().height(190.dp),radius=20.dp,blur=9.dp,border=Color.Transparent) {
            Column(Modifier.fillMaxSize(),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                AksaraText("♫",size=54f,color=AksaraUnifiedGlass.primary)
                AksaraText(controller?.currentMediaItem?.mediaMetadata?.title?.toString() ?: "Pilih muzik daripada peranti",size=15f,weight=650,color=AksaraUnifiedGlass.primary)
                AksaraText(if(playing)"Now playing" else "Aksara Music",size=10f,color=AksaraUnifiedGlass.secondary)
            }
        }
        Spacer(Modifier.height(12.dp))
        MediaAction("Add music", { picker.launch(arrayOf("audio/*")) },Modifier.fillMaxWidth())
        Spacer(Modifier.height(10.dp))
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
        Spacer(Modifier.height(14.dp))
        AksaraText("PLAY QUEUE · ${selectedNames.size}",size=10f,weight=700,color=AksaraUnifiedGlass.secondary)
        selectedNames.forEachIndexed { index,name ->
            AksaraSettingsRow(name,"audio",{controller?.seekTo(index,0L);controller?.play()},iconColor=AksaraUnifiedGlass.primary)
        }
        if(selectedNames.isEmpty()) AksaraText("Fail audio yang dipilih akan muncul dalam queue. Main balik berjalan secara setempat tanpa sambungan internet.",size=12f,line=18f,color=AksaraUnifiedGlass.secondary)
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
    var title by remember { mutableStateOf("Pilih video daripada peranti") }
    var speed by remember { mutableFloatStateOf(1f) }
    var playing by remember { mutableStateOf(false) }
    val picker= rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri!=null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri,android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            title=queryDisplayName(context,uri) ?: "Video"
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
    MediaModuleFrame("Video Player","Local video · Subtitles & tracks · Playback controls",onBack) {
        AksaraGlassSurface(Modifier.fillMaxWidth().height(245.dp),radius=18.dp,blur=3.dp,border=Color.Transparent) {
            AndroidView(factory={ctx->PlayerView(ctx).apply { this.player=player;useController=true }},update={it.player=player},modifier=Modifier.fillMaxSize())
        }
        Spacer(Modifier.height(12.dp))
        AksaraText(title,size=14f,weight=650,color=AksaraUnifiedGlass.primary)
        MediaAction("Choose video",{picker.launch(arrayOf("video/*"))},Modifier.fillMaxWidth())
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
        AksaraText("Format dan subtitle yang tersedia bergantung pada fail dan decoder peranti. Playback setempat tidak memerlukan internet.",size=11f,line=16f,color=AksaraUnifiedGlass.secondary)
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun AksaraVideoEditor(onBack:()->Unit) {
    val context=LocalContext.current
    val scope= rememberCoroutineScope()
    val player= remember(context) { ExoPlayer.Builder(context).build() }
    var source by remember { mutableStateOf<Uri?>(null) }
    var title by remember { mutableStateOf("Belum pilih klip") }
    var duration by remember { mutableLongStateOf(0L) }
    var startMs by remember { mutableLongStateOf(0L) }
    var endMs by remember { mutableLongStateOf(0L) }
    var exporting by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Pilih video untuk mula mengedit.") }
    val picker= rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri!=null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri,android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            source=uri
            title=queryDisplayName(context,uri) ?: "Video clip"
            player.setMediaItem(MediaItem.fromUri(uri))
            player.prepare()
        }
    }
    DisposableEffect(player) {
        val listener=object:Player.Listener {
            override fun onPlaybackStateChanged(state:Int) {
                if(state==Player.STATE_READY) {
                    duration=player.duration.coerceAtLeast(0L)
                    if(endMs==0L || endMs>duration)endMs=duration
                }
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener);player.release() }
    }
    fun exportClip() {
        val uri=source ?: return
        if(exporting || endMs<=startMs)return
        exporting=true
        status="Rendering clip…"
        val output=File(context.cacheDir,"aksara-edit-${System.currentTimeMillis()}.mp4")
        val mediaItem=MediaItem.Builder().setUri(uri).setClippingConfiguration(
            MediaItem.ClippingConfiguration.Builder().setStartPositionMs(startMs).setEndPositionMs(endMs).build()
        ).build()
        val edited=EditedMediaItem.Builder(mediaItem).build()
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
        runCatching { transformer.start(edited,output.absolutePath) }.onFailure {
            status="Export gagal: ${it.message ?: "ralat"}"
            exporting=false
            output.delete()
        }
    }
    MediaModuleFrame("Video Editor","Local editing · Trim & export · Offline workspace",onBack) {
        AksaraGlassSurface(Modifier.fillMaxWidth().height(220.dp),radius=18.dp,blur=3.dp,border=Color.Transparent) {
            AndroidView(factory={ctx->PlayerView(ctx).apply { this.player=player;useController=true }},update={it.player=player},modifier=Modifier.fillMaxSize())
        }
        Spacer(Modifier.height(10.dp))
        AksaraText(title,size=14f,weight=650,color=AksaraUnifiedGlass.primary)
        MediaAction("Import video",{picker.launch(arrayOf("video/*"))},Modifier.fillMaxWidth())
        Spacer(Modifier.height(12.dp))
        AksaraText("TIMELINE · ${formatMediaTime(startMs)} — ${formatMediaTime(endMs)}",size=10f,weight=700,color=AksaraUnifiedGlass.secondary)
        Slider(value=startMs.toFloat().coerceIn(0f,duration.coerceAtLeast(1L).toFloat()),onValueChange={startMs=it.toLong().coerceAtMost((endMs-500).coerceAtLeast(0L))},valueRange=0f..duration.coerceAtLeast(1L).toFloat(),enabled=source!=null)
        Slider(value=endMs.toFloat().coerceIn(0f,duration.coerceAtLeast(1L).toFloat()),onValueChange={endMs=it.toLong().coerceAtLeast(startMs+500).coerceAtMost(duration)},valueRange=0f..duration.coerceAtLeast(1L).toFloat(),enabled=source!=null)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            MediaAction("Preview",{player.seekTo(startMs);player.play()},Modifier.weight(1f),enabled=source!=null)
            MediaAction("Set end",{endMs=player.currentPosition.coerceAtLeast(startMs+500).coerceAtMost(duration)},Modifier.weight(1f),enabled=source!=null)
        }
        Spacer(Modifier.height(8.dp))
        MediaAction(if(exporting)"Exporting…" else "Export trimmed video",{exportClip()},Modifier.fillMaxWidth(),enabled=source!=null&&!exporting&&endMs>startMs)
        AksaraText(status,size=11f,line=16f,color=AksaraUnifiedGlass.secondary)
        AksaraText("Editor ini menyimpan hasil ke Movies/Aksara. Operasi trim menggunakan Media3 Transformer; sumber asal tidak diubah.",size=10f,line=15f,color=AksaraUnifiedGlass.secondary)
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
