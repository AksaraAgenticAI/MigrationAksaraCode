package my.aksara.nativeapp.feature.chat

import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.media3.effect.MultipleInputVideoGraph
import androidx.media3.effect.TextOverlay
import androidx.media3.effect.StaticOverlaySettings
import androidx.media3.effect.OverlayEffect
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.TextStyle
import androidx.compose.foundation.text.BasicTextField
import android.text.style.ForegroundColorSpan
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.graphics.Typeface
import org.json.JSONArray
import org.json.JSONObject
import android.text.SpannableString
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalView
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.Slider
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.*
import android.media.MediaMetadataRetriever
import my.aksara.nativeapp.feature.chat.videoeditor.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Effect
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.DefaultGainProvider
import androidx.media3.common.audio.GainProcessor
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.media3.transformer.Composition
import androidx.media3.transformer.CompositionPlayer
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.effect.Presentation
import androidx.media3.effect.RgbFilter
import androidx.media3.effect.Brightness
import androidx.media3.effect.Contrast
import androidx.media3.effect.RgbMatrix
import androidx.media3.effect.MatrixTransformation
import androidx.media3.transformer.Effects
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.Executor

@Composable
internal fun AksaraMediaModuleScreen(route:String,onBack:()->Unit) {
    when(route) {
        "music-player" -> AksaraMusicPlayer(onBack)
        "video-editor" -> AksaraVideoEditor(onBack)
    }
}

@Composable
private fun MediaModuleFrame(title:String,onBack:()->Unit,content:@Composable ColumnScope.()->Unit) {
    Box(Modifier.fillMaxSize().background(Color.Transparent).safeDrawingPadding().padding(9.dp)) {
        AksaraGlassSurface(Modifier.fillMaxSize(),radius=22.dp,blur=7.dp,border=AksaraModalStyle.border) {
            Column(Modifier.fillMaxSize().padding(horizontal=16.dp,vertical=13.dp)) {
                AksaraDialogHeader(title,onBack=onBack,size=18f)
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

private fun openYouTubeMusic(context:Context):Boolean {
    val destination=Uri.parse("https://music.youtube.com/")
    fun open(targetPackage:String?):Boolean {
        val intent=Intent(Intent.ACTION_VIEW,destination).addCategory(Intent.CATEGORY_BROWSABLE)
        if(targetPackage!=null)intent.setPackage(targetPackage)
        return try {
            context.startActivity(intent)
            true
        } catch(_:ActivityNotFoundException) {
            false
        } catch(_:SecurityException) {
            false
        }
    }
    // Prefer the official app; fall back to the same HTTPS page, never a media stream.
    return open("com.google.android.apps.youtube.music")||open(null)
}

@Composable
private fun AksaraMusicPlayer(onBack:()->Unit) {
    val context= LocalContext.current
    val controllerState= rememberAksaraMediaController(context)
    val controller=controllerState.first
    val scope= rememberCoroutineScope()
    val restoredLocalItems=remember(context){restoreLocalMusic(context)}
    var selectedNames by remember { mutableStateOf(restoredLocalItems.mapIndexed{index,item->item.mediaMetadata.title?.toString()?:"Track ${index+1}"}) }
    var pendingItems by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    var localItems by remember { mutableStateOf(restoredLocalItems) }
    var radioPlayJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var currentMediaId by remember { mutableStateOf<String?>(null) }
    var currentMetadata by remember { mutableStateOf<MediaMetadata?>(null) }
    var playRequested by remember { mutableStateOf(false) }
    var playbackError by remember { mutableStateOf<String?>(null) }
    var youtubeMusicOpenFailed by remember { mutableStateOf(false) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var shuffle by remember { mutableStateOf(false) }
    var repeat by remember { mutableIntStateOf(Player.REPEAT_MODE_OFF) }
    var musicWorkspace by remember { mutableStateOf("Discover") }
    var discoveryQuery by remember { mutableStateOf("") }
    var submittedQuery by remember { mutableStateOf("") }
    var playlist by remember { mutableStateOf(AksaraOpenMusic.playlists.first()) }
    var musicResults by remember { mutableStateOf<List<AksaraStreamTrack>>(emptyList()) }
    var musicLoading by remember { mutableStateOf(false) }
    var musicError by remember { mutableStateOf<String?>(null) }
    var musicCursor by remember { mutableStateOf<MusicCursor?>(null) }
    var musicRefresh by remember { mutableIntStateOf(0) }
    var musicPageJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var radioCountry by remember {
        mutableStateOf(
            context.getSharedPreferences(AKSARA_MUSIC_PREFERENCES, Context.MODE_PRIVATE)
                .getString(RADIO_COUNTRY_PREFERENCE_KEY, DEFAULT_RADIO_COUNTRY)
                ?: DEFAULT_RADIO_COUNTRY
        )
    }
    var results by remember { mutableStateOf<List<AksaraStreamTrack>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(radioCountry) {
        context.getSharedPreferences(AKSARA_MUSIC_PREFERENCES, Context.MODE_PRIVATE)
            .edit()
            .putString(RADIO_COUNTRY_PREFERENCE_KEY, radioCountry.trim().ifBlank { DEFAULT_RADIO_COUNTRY })
            .apply()
    }
    val picker= rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if(uris.isNotEmpty()) {
            radioPlayJob?.cancel()
            uris.forEach { uri -> runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
            selectedNames=uris.mapIndexed { index,uri -> queryDisplayName(context,uri) ?: "Track ${index+1}" }
            pendingItems=uris.mapIndexed { index,uri ->
                MediaItem.Builder().setUri(uri).setMediaMetadata(
                    MediaMetadata.Builder().setTitle(selectedNames[index]).build()
                ).build()
            }
            localItems=pendingItems
            persistLocalMusic(context,uris,selectedNames)
        }
    }
    fun playTrack(track:AksaraStreamTrack) {
        radioPlayJob?.cancel()
        radioPlayJob=scope.launch {
            val playable=try { AksaraStreamingCatalog.resolveRadioBrowserPlayback(track) }
            catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(_:Exception){track}
            controller?.shuffleModeEnabled=false
            controller?.repeatMode=Player.REPEAT_MODE_OFF
            controller?.setMediaItem(playable.toMediaItem())
            controller?.prepare()
            controller?.play()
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
                playbackError=player.playerError?.message
                currentMediaId=player.currentMediaItem?.mediaId
                currentMetadata=player.currentMediaItem?.mediaMetadata
                playRequested=player.playWhenReady
                position=player.currentPosition.coerceAtLeast(0)
                duration=player.duration.takeIf { it>0 } ?: 0L
                shuffle=player.shuffleModeEnabled
                repeat=player.repeatMode
            }
        }
        controller?.let { player ->
            currentMediaId=player.currentMediaItem?.mediaId
            currentMetadata=player.currentMediaItem?.mediaMetadata
            playRequested=player.playWhenReady
            shuffle=player.shuffleModeEnabled
            repeat=player.repeatMode
            if(localItems.isEmpty() && player.mediaItemCount>0 && (0 until player.mediaItemCount).all{player.getMediaItemAt(it).localConfiguration?.uri?.scheme=="content"}){
                localItems=(0 until player.mediaItemCount).map{player.getMediaItemAt(it)}
                selectedNames=localItems.mapIndexed{index,item->item.mediaMetadata.title?.toString()?:"Track ${index+1}"}
            }
            player.addListener(listener)
        }
        onDispose { controller?.removeListener(listener) }
    }
    LaunchedEffect(controller,musicWorkspace,playRequested) {
        if(musicWorkspace!="Now Playing")return@LaunchedEffect
        do {
            controller?.let { position=it.currentPosition.coerceAtLeast(0);duration=it.duration.takeIf { d->d>0 }?:0L }
            if(!playRequested||controller==null)break
            delay(500)
        }while(true)
    }
    val countries=remember(radioCountry){
        (listOf(DEFAULT_RADIO_COUNTRY,radioCountry)+java.util.Locale.getISOCountries().map{java.util.Locale("",it).getDisplayCountry(java.util.Locale.ENGLISH)}).filter{it.isNotBlank()}.distinct().sorted()
    }
    val emptyRadioMessage=uiLabel("No stations found","Tiada stesen ditemui")
    val failedRadioMessage=uiLabel("Could not load radio stations","Stesen radio tidak dapat dimuatkan")
    LaunchedEffect(musicWorkspace,radioCountry,emptyRadioMessage,failedRadioMessage){
        if(musicWorkspace=="Radio"){
            searching=true;searchError=null;results=emptyList()
            try{
                results=AksaraStreamingCatalog.search(AksaraStreamProvider.RADIO_BROWSER,"",radioCountry)
                if(results.isEmpty())searchError=emptyRadioMessage
            }catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(_:Exception){searchError=failedRadioMessage}
            finally{searching=false}
        }
    }
    val activeMusicQuery=submittedQuery.ifBlank{playlist.query}
    fun loadMoreMusic(){
        val cursor=musicCursor?:return
        if(musicLoading)return
        musicPageJob?.cancel()
        musicPageJob=scope.launch{
            musicLoading=true;musicError=null
            try{
                val page=AksaraOpenMusic.page(activeMusicQuery,cursor)
                val previous=musicResults
                val combined=AksaraOpenMusic.unique(previous+page.tracks)
                // Append only when the active service queue still exactly matches this playlist.
                controller?.let{player->
                    val currentIds=(0 until player.mediaItemCount).map{player.getMediaItemAt(it).mediaId}
                    if(previous.isNotEmpty()&&currentIds==previous.map{it.provider.name+":"+it.id}){
                        player.addMediaItems(combined.drop(previous.size).map{it.toMediaItem()})
                    }
                }
                musicResults=combined
                AksaraOpenMusic.store(context,activeMusicQuery,combined)
                musicCursor=page.next?.takeUnless{it==cursor}
            }catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(_:Exception){musicError="Could not load more music"}
            finally{musicLoading=false}
        }
    }
    LaunchedEffect(activeMusicQuery,musicRefresh){
        musicPageJob?.cancelAndJoin()
        musicLoading=true;musicError=null;musicCursor=null;musicResults=AksaraOpenMusic.cached(context,activeMusicQuery)
        try{
            val page=AksaraOpenMusic.page(activeMusicQuery)
            if(page.tracks.isNotEmpty()){musicResults=page.tracks;AksaraOpenMusic.store(context,activeMusicQuery,page.tracks)}
            else if(musicResults.isNotEmpty())musicError="Showing saved catalog · Retry to refresh"
            musicCursor=page.next
            if(musicResults.isEmpty()&&musicCursor==null)musicError="No playable open-license tracks returned"
        }catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(_:Exception){musicError=if(musicResults.isEmpty())"Music catalog unavailable. Retry." else "Showing saved catalog · Retry to refresh"}
        finally{musicLoading=false}
    }
    LaunchedEffect(discoveryQuery){delay(650);submittedQuery=discoveryQuery.trim()}
    var trackInfo by remember{mutableStateOf<AksaraStreamTrack?>(null)}
    fun playOpenMusic(index:Int){
        if(index !in musicResults.indices)return
        radioPlayJob?.cancel()
        controller?.let{
            it.setMediaItems(musicResults.map{track->track.toMediaItem()},index,0L)
            it.prepare();it.play()
        }
    }
    MusicPlayerFrame(onBack,miniPlayer={
        if(musicWorkspace!="Now Playing"&&currentMediaId!=null){
            Row(Modifier.fillMaxWidth().padding(vertical=6.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                Column(Modifier.weight(1f).aksaraBouncyClick{musicWorkspace="Now Playing"}){
                    AksaraText(currentMetadata?.title?.toString().orEmpty(),size=13f,weight=600,maxLines=1)
                    AksaraText(currentMetadata?.artist?.toString().orEmpty(),size=11f,color=AksaraUnifiedGlass.secondary,maxLines=1)
                }
                AksaraButton("",{if(controller?.playWhenReady==true)controller.pause() else controller?.play()},Modifier.size(40.dp),icon=if(playRequested)"audio-pause" else "audio-play",height=40.dp)
                AksaraButton("",{controller?.seekToNextMediaItem()},Modifier.size(40.dp),icon="music-next",height=40.dp,enabled=controller?.hasNextMediaItem()==true)
            }
        }
    }) {
        AksaraGlobalSelector(listOf("Now Playing","Discover","Radio"),musicWorkspace){musicWorkspace=it}
        Spacer(Modifier.height(6.dp))
        when(musicWorkspace) {
            "Now Playing" -> {
                val metadata=currentMetadata
                AksaraGlassSurface(Modifier.fillMaxWidth().height(140.dp),radius=20.dp,blur=8.dp,border=Color.Transparent) {
                    Column(Modifier.fillMaxSize().padding(18.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                        AksaraText(metadata?.title?.toString()?.takeIf{it.isNotBlank()} ?: "No track selected",size=18f,weight=700,color=AksaraUnifiedGlass.primary)
                        Spacer(Modifier.height(5.dp))
                        AksaraText(metadata?.artist?.toString().orEmpty(),size=12f,color=AksaraUnifiedGlass.secondary)
                        metadata?.albumTitle?.toString()?.takeIf{it.isNotBlank()}?.let { AksaraText(it,size=11f,color=AksaraUnifiedGlass.secondary) }
                        metadata?.description?.toString()?.takeIf{it.isNotBlank()}?.let { AksaraText(it,size=10f,color=AksaraUnifiedGlass.secondary,maxLines=2) }
                    }
                }
                Spacer(Modifier.height(6.dp))
                playbackError?.let{AksaraText("Playback unavailable: "+it,size=11f,color=AksaraSemanticColour.error)}
                val isRadio=currentMediaId?.startsWith("RADIO_BROWSER:")==true
                Slider(value=if(duration>0)position.toFloat().coerceIn(0f,duration.toFloat()) else 0f,onValueChange={controller?.seekTo(it.toLong())},valueRange=0f..duration.coerceAtLeast(1L).toFloat(),enabled=!isRadio&&duration>0,colors=androidx.compose.material3.SliderDefaults.colors(thumbColor=AksaraUnifiedGlass.primary,activeTrackColor=AksaraUnifiedGlass.primary,inactiveTrackColor=AksaraUnifiedGlass.secondary.copy(alpha=.3f)))
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                    AksaraText(formatMediaTime(position),size=10f,color=AksaraUnifiedGlass.secondary)
                    AksaraText(if(isRadio)"Live" else formatMediaTime(duration),size=10f,color=AksaraUnifiedGlass.secondary)
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically) {
                    AksaraButton("",{controller?.shuffleModeEnabled=!shuffle},Modifier.weight(1f).semantics{contentDescription=if(shuffle)"Shuffle on" else "Shuffle off"},icon="music-shuffle",height=40.dp,enabled=controller!=null&&!isRadio)
                    AksaraButton("",{controller?.seekToPreviousMediaItem()},Modifier.weight(1f).semantics{contentDescription="Previous"},icon="music-previous",height=40.dp,enabled=controller!=null&&!isRadio)
                    AksaraButton("",{if(controller?.playWhenReady==true)controller.pause() else controller?.play()},Modifier.weight(1.2f).semantics{contentDescription=if(playRequested)"Pause" else "Play"},icon=if(playRequested)"audio-pause" else "audio-play",height=40.dp,enabled=controller?.currentMediaItem!=null)
                    AksaraButton("",{controller?.seekToNextMediaItem()},Modifier.weight(1f).semantics{contentDescription="Next"},icon="music-next",height=40.dp,enabled=controller!=null&&!isRadio)
                    AksaraButton("",{controller?.repeatMode=when(repeat){Player.REPEAT_MODE_OFF->Player.REPEAT_MODE_ALL;Player.REPEAT_MODE_ALL->Player.REPEAT_MODE_ONE;else->Player.REPEAT_MODE_OFF}},Modifier.weight(1f).semantics{contentDescription=when(repeat){Player.REPEAT_MODE_ONE->"Repeat one";Player.REPEAT_MODE_ALL->"Repeat playlist";else->"Repeat off"}},icon="repeat",height=40.dp,enabled=controller!=null&&!isRadio)
                }
            }
            "Discover" -> {
                AksaraButton(uiLabel("Open in YouTube Music","Buka dalam YouTube Music"),
                    {youtubeMusicOpenFailed=!openYouTubeMusic(context)},Modifier.fillMaxWidth(),icon="youtube-music",height=48.dp)
                if(youtubeMusicOpenFailed)AksaraText(uiLabel("Could not open YouTube Music","Tak dapat buka YouTube Music"),size=11f,color=AksaraSemanticColour.error)
                Spacer(Modifier.height(6.dp))
                AksaraGlobalSearchField(discoveryQuery,{discoveryQuery=it},contentDescription="Search music",maxLength=Int.MAX_VALUE)
                AksaraText("Featured Playlists",size=15f,weight=650)
                AksaraOpenMusic.playlists.chunked(2).forEach{pair->
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                        pair.forEach{entry->
                            AksaraButton(entry.title,{playlist=entry;discoveryQuery="";submittedQuery="";musicRefresh++},Modifier.weight(1f),icon=entry.icon,height=48.dp)
                        }
                        if(pair.size==1)Spacer(Modifier.weight(1f))
                    }
                }
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    AksaraText(if(submittedQuery.isBlank())playlist.title else "Search results",Modifier.weight(1f),size=14f,weight=650)
                    AksaraButton("",{playOpenMusic(0)},Modifier.size(40.dp).semantics{contentDescription="Play playlist"},icon="audio-play",height=40.dp,enabled=controller!=null&&musicResults.isNotEmpty())
                }
                if(musicLoading)AksaraText("Loading music…",size=12f)
                musicError?.let{message->
                    AksaraText(message,size=12f,color=AksaraUnifiedGlass.secondary)
                    MediaAction("Retry",{musicRefresh++},Modifier.fillMaxWidth())
                }
                musicResults.forEachIndexed{index,track->
                    Row(Modifier.fillMaxWidth().padding(vertical=4.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        AksaraIcon("music",Modifier.size(24.dp))
                        Column(Modifier.weight(1f)){
                            AksaraText(track.title,size=13f,weight=600,maxLines=2,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            AksaraText(track.artist,size=11f,color=AksaraUnifiedGlass.secondary,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        }
                        AksaraButton("",{playOpenMusic(index)},Modifier.size(40.dp).semantics{contentDescription="Play "+track.title},icon="audio-play",height=40.dp,enabled=controller!=null)
                        AksaraButton("",{trackInfo=if(trackInfo==track)null else track},Modifier.size(40.dp).semantics{contentDescription="Track information"},icon="info",height=40.dp)
                    }
                    if(trackInfo==track){
                        AksaraGlassSurface(Modifier.fillMaxWidth(),radius=14.dp,role=LiquidGlassRole.Row){
                            Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                                AksaraText(track.title,size=14f,weight=650)
                                AksaraText(track.artist,size=12f)
                                AksaraText(track.provider.label,size=11f)
                                AksaraText(track.attribution.orEmpty(),size=11f)
                                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                                    track.sourceUrl?.let{url->MediaAction("Source",{runCatching{context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,Uri.parse(url)))}})}
                                    track.licenseUrl?.let{url->MediaAction("License",{runCatching{context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,Uri.parse(url)))}})}
                                    MediaAction("Done",{trackInfo=null})
                                }
                            }
                        }
                    }
                }
                if(musicCursor!=null)MediaAction(if(musicResults.isEmpty())"Find more music" else "Load more",::loadMoreMusic,Modifier.fillMaxWidth(),enabled=!musicLoading)
                Spacer(Modifier.height(10.dp))
                AksaraText("Local Music",size=14f,weight=650)
                MediaAction(uiLabel("Import Local Audio","Import audio tempatan"),{picker.launch(arrayOf("audio/*"))},Modifier.fillMaxWidth())
                selectedNames.forEachIndexed { index,name ->
                    AksaraGlassSurface(Modifier.fillMaxWidth().padding(vertical=2.dp),radius=12.dp,blur=4.dp,border=Color.Transparent,role=LiquidGlassRole.Row){
                        Row(Modifier.fillMaxWidth().padding(horizontal=10.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically){
                            AksaraText(name,Modifier.weight(1f),size=13f,weight=600)
                            AksaraButton("",{radioPlayJob?.cancel();controller?.let{it.setMediaItems(localItems,index,0L);it.prepare();it.play()}},Modifier.size(40.dp).semantics{contentDescription="Play "+name},icon="audio-play",height=40.dp,enabled=controller!=null)
                        }
                    }
                }
                if(selectedNames.isEmpty())AksaraText(uiLabel("No audio imported","Tiada audio diimport"),size=12f,color=AksaraUnifiedGlass.secondary)
            }
            "Radio" -> {
                AksaraCompactSelector(uiLabel("Country","Negara"),countries,radioCountry){radioCountry=it}
                if(searching)AksaraText(uiLabel("Loading stations…","Memuatkan stesen…"),size=12f)
                searchError?.let{AksaraText(it,size=12f,color=AksaraUnifiedGlass.secondary)}
                results.forEach { track ->
                    val current=currentMediaId=="RADIO_BROWSER:"+track.id
                    AksaraGlassSurface(Modifier.fillMaxWidth().padding(vertical=2.dp),radius=12.dp,blur=4.dp,border=Color.Transparent,role=LiquidGlassRole.Row){
                        Row(Modifier.fillMaxWidth().padding(horizontal=10.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically){
                            AksaraText(track.title,Modifier.weight(1f),size=13f,weight=600)
                            AksaraButton("",{if(current){if(controller?.playWhenReady==true)controller.pause() else controller?.play()}else playTrack(track)},Modifier.size(40.dp).semantics{contentDescription=(if(current&&playRequested)"Pause " else "Play ")+track.title},icon=if(current&&playRequested)"audio-pause" else "audio-play",height=40.dp,enabled=controller!=null)
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun MusicPlayerFrame(onBack:()->Unit,miniPlayer:@Composable ColumnScope.()->Unit={},content:@Composable ColumnScope.()->Unit){
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().padding(9.dp)){
        val available=maxHeight
        Column(Modifier.fillMaxWidth()){
            WorkspaceIslandSlot(false)
            AksaraGlassSurface(Modifier.fillMaxWidth().heightIn(max=(available-LocalWorkspaceIslandHeight.current).coerceAtLeast(120.dp)),radius=22.dp,blur=7.dp,border=AksaraModalStyle.border,role=LiquidGlassRole.Modal){
                Column(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=10.dp)){
                    AksaraDialogHeader("Music Player",onBack=onBack,size=18f)
                    Spacer(Modifier.height(6.dp))
                    Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState()),content=content)
                    miniPlayer()
                }
            }
        }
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
        },androidx.core.content.ContextCompat.getMainExecutor(context))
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

@OptIn(UnstableApi::class, androidx.media3.common.util.ExperimentalApi::class)
@Composable
private fun AksaraVideoEditor(onBack:()->Unit) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val player=remember(context){CompositionPlayer.Builder(context).setVideoGraphFactory(MultipleInputVideoGraph.Factory()).build()}
    val clips=remember{mutableStateListOf<Uri>()}
    val clipNames=remember{mutableStateListOf<String>()}
    val clipTrims=remember{mutableStateListOf<Pair<Long,Long>?>()}
    val initialTimelineProject=remember {
        VideoEditorProject(tracks=listOf(
            TimelineTrack(id="video-main",name="Video 1",kind=TrackKind.VIDEO),
            TimelineTrack(id="audio-main",name="Audio 1",kind=TrackKind.AUDIO)
        ))
    }
    var timelineStore by remember { mutableStateOf(VideoEditorStore(initialTimelineProject)) }
    var timelineProject by remember { mutableStateOf(timelineStore.project) }
    var keepOriginalAudio by remember{mutableStateOf(true)}
    var importTargetTrackId by remember{mutableStateOf<String?>(null)}
    var importTargetKind by remember{mutableStateOf<TrackKind?>(null)}
    var speed by remember{mutableFloatStateOf(1f)}
    var status by remember{mutableStateOf("")}
    var renderSettingsProvider:()->VideoEditorMedia3Pipeline.RenderSettings = { VideoEditorMedia3Pipeline.RenderSettings() }
    fun refreshPreview(){
        val hasVisual=timelineProject.tracks.any{track->track.kind in setOf(TrackKind.VIDEO,TrackKind.IMAGE,TrackKind.OVERLAY,TrackKind.STICKER)&&track.segments.isNotEmpty()}
        if(!hasVisual){player.stop();return}
        val built=VideoEditorMedia3Pipeline.build(context,timelineProject,includeOriginalVideoAudio=keepOriginalAudio,playbackRate=speed,settings=renderSettingsProvider())
        val resumeAtMs=player.currentPosition.coerceAtLeast(0L)
            .coerceAtMost((timelineProject.durationUs/speed/1000f).toLong().coerceAtLeast(0L))
        player.setComposition(built.composition,resumeAtMs)
        player.prepare()
        if(built.warnings.isNotEmpty())status=built.warnings.joinToString(" ")
    }
    fun syncTimeline(refresh:Boolean=true){
        timelineProject=timelineStore.project
        if(!refresh)return
        runCatching{refreshPreview()}.onFailure{status="Preview timeline gagal: ${it.message?: "ralat komposisi"}"}
    }
    suspend fun addTimelineAsset(kind:TrackKind,uri:Uri,targetTrackId:String?=null,refresh:Boolean=true):Boolean {
        val durationUs=if(kind==TrackKind.IMAGE||kind==TrackKind.OVERLAY||kind==TrackKind.STICKER)5_000_000L
            else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){readMediaDurationUs(context,uri)}?:return false
        val observedCanvas=if(kind==TrackKind.VIDEO)kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){readVideoCanvas(context,uri)} else null
        val explicit=targetTrackId?.let{id->timelineStore.project.tracks.firstOrNull{it.id==id&&it.kind==kind&&!it.locked}}
        if(targetTrackId!=null&&explicit==null)return false
        val track=explicit?:timelineStore.project.tracks.lastOrNull{it.kind==kind && !it.locked}
        val trackId=track?.id?:timelineStore.addTrack("${kind.name.lowercase().replaceFirstChar{it.uppercase()}} ${timelineStore.project.tracks.count{it.kind==kind}+1}",kind)
        val startUs=timelineStore.project.tracks.firstOrNull{it.id==trackId}?.segments?.maxOfOrNull{it.timelineEndUs}?:0L
        val firstVisual=timelineStore.project.tracks.none{it.kind in setOf(TrackKind.VIDEO,TrackKind.IMAGE,TrackKind.OVERLAY,TrackKind.STICKER)&&it.segments.isNotEmpty()}
        val canvas=observedCanvas.takeIf{firstVisual}
        val added=timelineStore.addSegment(trackId,uri.toString(),0L,durationUs,startUs)
        if(added!=null&&canvas!=null)timelineStore.setCanvas(canvas.width,canvas.height,canvas.frameRate?:timelineStore.project.frameRate)
        syncTimeline(refresh)
        return added!=null
    }
    fun addTimelineTrack(kind:TrackKind){
        val count=timelineStore.project.tracks.count{it.kind==kind}+1
        timelineStore.addTrack("${kind.name.lowercase().replaceFirstChar{it.uppercase()}} $count",kind)
        syncTimeline()
    }
    val undoStack=remember{mutableStateListOf<VideoEditorSnapshot>()}
    val redoStack=remember{mutableStateListOf<VideoEditorSnapshot>()}
    var selectedIndex by remember{mutableIntStateOf(0)}
    var selectedTrackId by remember{mutableStateOf<String?>(null)}
    var selectedSegmentId by remember{mutableStateOf<String?>(null)}
    var editorWorkspace by remember{mutableStateOf("Edit")}
    var title by remember{mutableStateOf("Belum pilih klip")}
    var duration by remember{mutableLongStateOf(0L)}
    var startMs by remember{mutableLongStateOf(0L)}
    var endMs by remember{mutableLongStateOf(0L)}
    var audioUri by remember{mutableStateOf<Uri?>(null)}
    var audioName by remember{mutableStateOf<String?>(null)}
    var musicVolume by remember{mutableFloatStateOf(0.8f)}
    var originalVolume by remember{mutableFloatStateOf(1f)}
    var musicFadeInMs by remember{mutableFloatStateOf(500f)}
    var overlaySubtitle by remember{mutableStateOf("")}
    var overlayStyle by remember{mutableStateOf("Bold")}
    var overlayPosition by remember{mutableStateOf("Bottom")}
    var outputCodec by remember{mutableStateOf("H.264")}
    var projectName by remember{mutableStateOf("Aksara Project")}
    var aspect by remember{mutableStateOf("Original")}
    var rotation by remember{mutableIntStateOf(0)}
    var overlayText by remember{mutableStateOf("")}
    var exporting by remember{mutableStateOf(false)}
    // Rendering belongs to the editor lifecycle. A completed render is committed
    // synchronously to the media store on IO, and abandoned renders are cleaned.
    val exportOwner=remember{VideoEditorExportOwner()}
    DisposableEffect(exportOwner){onDispose{exportOwner.cancel()}}
    var filter by remember{mutableStateOf("Original")}
    var transition by remember{mutableStateOf("Cut")}
    var fadeDurationMs by remember{mutableFloatStateOf(350f)}
    var brightness by remember{mutableFloatStateOf(0f)}
    var contrast by remember{mutableFloatStateOf(0f)}
    var zoomStart by remember{mutableFloatStateOf(1f)}
    var zoomEnd by remember{mutableFloatStateOf(1f)}
    var panStartX by remember{mutableFloatStateOf(0f)}
    var panEndX by remember{mutableFloatStateOf(0f)}
    var panStartY by remember{mutableFloatStateOf(0f)}
    var panEndY by remember{mutableFloatStateOf(0f)}
    var trimBefore by remember{mutableStateOf<VideoEditorSnapshot?>(null)}
    var motionBefore by remember{mutableStateOf<VideoEditorSnapshot?>(null)}

    fun snapshot()=VideoEditorSnapshot(clips.toList(),clipNames.toList(),clipTrims.toList(),selectedIndex,aspect,rotation,overlayText,keepOriginalAudio,audioUri,audioName,speed,filter,transition,fadeDurationMs,brightness,contrast,zoomStart,zoomEnd,panStartX,panEndX,panStartY,panEndY,musicVolume,originalVolume,musicFadeInMs,overlaySubtitle,overlayStyle,overlayPosition,outputCodec,projectName,timelineProject,selectedTrackId,selectedSegmentId)
    renderSettingsProvider = { VideoEditorMedia3Pipeline.RenderSettings(
        aspect=aspect,rotationDegrees=rotation.toFloat(),filter=filter,brightness=brightness,contrast=contrast,
        zoomStart=zoomStart,zoomEnd=zoomEnd,panStartX=panStartX,panEndX=panEndX,panStartY=panStartY,panEndY=panEndY,
        transition=transition,fadeDurationUs=(fadeDurationMs*1000f).toLong(),
        title=overlayText,subtitle=overlaySubtitle,textStyle=overlayStyle,textPosition=overlayPosition,
        originalAudioVolume=originalVolume,musicVolume=musicVolume,musicFadeInUs=(musicFadeInMs*1000f).toLong()
    ) }
    fun trimHistoryForMemory(){
        val runtime=Runtime.getRuntime()
        val headroom=runtime.maxMemory()-(runtime.totalMemory()-runtime.freeMemory())
        val memory=android.app.ActivityManager.MemoryInfo().also{context.getSystemService(android.app.ActivityManager::class.java).getMemoryInfo(it)}
        if(memory.lowMemory||headroom<runtime.maxMemory()/10){
            while(undoStack.size>1)undoStack.removeAt(0)
            redoStack.clear()
        }
    }
    fun recordUndo(){
        undoStack.add(snapshot())
        trimHistoryForMemory()
        redoStack.clear()
    }
    fun beginMotionEdit(){if(motionBefore==null)motionBefore=snapshot()}
    fun finishMotionEdit(){motionBefore?.let{undoStack.add(it);trimHistoryForMemory();redoStack.clear()};motionBefore=null}
    fun finishTrimEdit(){trimBefore?.let{undoStack.add(it);trimHistoryForMemory();redoStack.clear()};trimBefore=null}
    fun restoreSnapshot(value:VideoEditorSnapshot){
        clips.clear();clips.addAll(value.clips)
        clipNames.clear();clipNames.addAll(value.names)
        clipTrims.clear();clipTrims.addAll(value.trims)
        selectedIndex=value.selected.coerceIn(0,(clips.size-1).coerceAtLeast(0))
        aspect=value.aspect;rotation=value.rotation;overlayText=value.overlayText
        keepOriginalAudio=value.keepOriginalAudio;audioUri=value.audioUri;audioName=value.audioName
        speed=value.speed;filter=value.filter;transition=value.transition;fadeDurationMs=value.fadeDurationMs;brightness=value.brightness;contrast=value.contrast;zoomStart=value.zoomStart;zoomEnd=value.zoomEnd
        panStartX=value.panStartX;panEndX=value.panEndX;panStartY=value.panStartY;panEndY=value.panEndY
        musicVolume=value.musicVolume;originalVolume=value.originalVolume;musicFadeInMs=value.musicFadeInMs
        overlaySubtitle=value.overlaySubtitle;overlayStyle=value.overlayStyle;overlayPosition=value.overlayPosition;outputCodec=value.outputCodec;projectName=value.projectName
        timelineStore=VideoEditorStore(value.timelineProject)
        timelineProject=value.timelineProject
        selectedTrackId=value.selectedTrackId;selectedSegmentId=value.selectedSegmentId
        refreshPreview()
        val restoredTrack=selectedTrackId?.let{id->timelineProject.tracks.firstOrNull{it.id==id}}
        val restoredSegment=restoredTrack?.segments?.firstOrNull{it.id==selectedSegmentId}
        if(restoredTrack!=null&&restoredSegment!=null){
            title=queryDisplayName(context,Uri.parse(restoredSegment.assetUri))?:restoredTrack.name
            startMs=restoredSegment.sourceStartUs/1000L;endMs=restoredSegment.sourceEndUs/1000L;duration=restoredSegment.assetDurationUs/1000L
            player.seekTo((restoredSegment.timelineStartUs/speed/1000L).toLong())
        }else if(clips.isNotEmpty()){
            val pair=timelineProject.tracks.filter{it.kind==TrackKind.VIDEO}.flatMap{track->track.segments.map{track.id to it}}.sortedBy{it.second.timelineStartUs}.getOrNull(selectedIndex)
            if(pair!=null){
                selectedTrackId=pair.first;selectedSegmentId=pair.second.id
                title=clipNames.getOrNull(selectedIndex)?:queryDisplayName(context,Uri.parse(pair.second.assetUri))?:"Video"
                startMs=pair.second.sourceStartUs/1000L;endMs=pair.second.sourceEndUs/1000L;duration=pair.second.assetDurationUs/1000L
                player.seekTo((pair.second.timelineStartUs/speed/1000L).toLong())
            }
        }else{
            val first=timelineProject.tracks.firstOrNull{it.segments.isNotEmpty()}
            val segment=first?.segments?.firstOrNull()
            if(first!=null&&segment!=null){
                selectedTrackId=first.id;selectedSegmentId=segment.id
                title=queryDisplayName(context,Uri.parse(segment.assetUri))?:first.name
                startMs=segment.sourceStartUs/1000L;endMs=segment.sourceEndUs/1000L;duration=segment.assetDurationUs/1000L
                player.seekTo((segment.timelineStartUs/speed/1000L).toLong())
            }else{title="Belum pilih klip";startMs=0L;endMs=0L;duration=0L}
        }
    }
    fun undo(){if(undoStack.isNotEmpty()){redoStack.add(snapshot());restoreSnapshot(undoStack.removeAt(undoStack.lastIndex));status="Undo · perubahan dipulihkan"}}
    fun redo(){if(redoStack.isNotEmpty()){undoStack.add(snapshot());restoreSnapshot(redoStack.removeAt(redoStack.lastIndex));status="Redo · perubahan digunakan"}}
    fun timelineVideoSegments()=timelineProject.tracks.filter{it.kind==TrackKind.VIDEO}.flatMap{track->track.segments.map{track.id to it}}.sortedBy{it.second.timelineStartUs}
    fun selectedTimelineSegment():Pair<String,TimelineSegment>?{
        val trackId=selectedTrackId?:return null
        val segmentId=selectedSegmentId?:return null
        val segment=timelineProject.tracks.firstOrNull{it.id==trackId}?.segments?.firstOrNull{it.id==segmentId}?:return null
        return trackId to segment
    }
    fun selectTimelineSegment(trackId:String,segmentId:String){
        val track=timelineProject.tracks.firstOrNull{it.id==trackId}?:return
        val segment=track.segments.firstOrNull{it.id==segmentId}?:return
        selectedTrackId=trackId;selectedSegmentId=segmentId
        title=queryDisplayName(context,Uri.parse(segment.assetUri))?:track.name
        startMs=segment.sourceStartUs/1000L;endMs=segment.sourceEndUs/1000L
        duration=segment.assetDurationUs/1000L
        player.seekTo((segment.timelineStartUs/speed/1000L).toLong())
        if(track.kind==TrackKind.VIDEO){
            val index=timelineVideoSegments().indexOfFirst{it.second.id==segmentId}
            if(index>=0)selectedIndex=index
        }
    }
    fun selectClip(index:Int){
        if(index !in clips.indices)return
        val pair=timelineVideoSegments().getOrNull(index)?:return
        selectedIndex=index
        selectTimelineSegment(pair.first,pair.second.id)
        title=clipNames.getOrNull(index)?:title
    }
    fun commitSelectedTrim(){
        val pair=selectedTimelineSegment()?:return
        val segment=pair.second
        val sourceStartUs=startMs.coerceAtLeast(0L)*1000L
        val sourceEndUs=endMs.coerceAtLeast(0L)*1000L
        if(sourceStartUs==segment.sourceStartUs&&sourceEndUs==segment.sourceEndUs)return
        val newStartUs=segment.timelineStartUs+((sourceStartUs-segment.sourceStartUs)/segment.speed).toLong()
        val newEndUs=segment.timelineStartUs+((sourceEndUs-segment.sourceStartUs)/segment.speed).toLong()
        if(!timelineStore.trim(pair.first,segment.id,newStartUs,newEndUs)){
            startMs=segment.sourceStartUs/1000L;endMs=segment.sourceEndUs/1000L
            if(timelineProject.tracks.firstOrNull{it.id==pair.first}?.kind==TrackKind.VIDEO){
                val vi=timelineVideoSegments().indexOfFirst{it.second.id==segment.id}
                if(vi in clipTrims.indices)clipTrims[vi]=startMs to endMs
            }
            status="Trim gagal: julat masa klip tidak sah atau track terkunci."
            return
        }
        syncTimeline()
        selectTimelineSegment(pair.first,segment.id)
    }
    fun moveSelectedSegment(deltaUs:Long){
        val pair=selectedTimelineSegment()?:return
        val track=timelineProject.tracks.firstOrNull{it.id==pair.first}?:return
        if(track.locked){status="Track terkunci; segmen tidak boleh dialihkan.";return}
        val newStart=(pair.second.timelineStartUs+deltaUs).coerceAtLeast(0L)
        recordUndo()
        if(!timelineStore.move(pair.first,pair.second.id,newStart)){status="Segmen tidak dapat dialihkan.";return}
        syncTimeline();selectTimelineSegment(pair.first,pair.second.id)
    }
    fun moveClip(index:Int,delta:Int){
        val target=index+delta
        if(target !in clips.indices)return
        val segments=timelineVideoSegments()
        val trackAndSegment=segments.getOrNull(index)?:return
        val targetSegment=segments.getOrNull(target)?:return
        val sourceLocked=timelineProject.tracks.firstOrNull{it.id==trackAndSegment.first}?.locked?:true
        val destinationLocked=timelineProject.tracks.firstOrNull{it.id==targetSegment.first}?.locked?:true
        if(sourceLocked||destinationLocked){status="Track terkunci; susunan tidak boleh diubah.";return}
        recordUndo()
        val oldStart=trackAndSegment.second.timelineStartUs
        val targetStart=targetSegment.second.timelineStartUs
        val moved=timelineStore.move(trackAndSegment.first,trackAndSegment.second.id,targetStart)
        val swapped=timelineStore.move(targetSegment.first,targetSegment.second.id,oldStart)
        if(!moved||!swapped){status="Track terkunci atau susunan tidak sah.";return}
        val uri=clips.removeAt(index);val name=clipNames.removeAt(index);val trim=clipTrims.removeAt(index)
        clips.add(target,uri);clipNames.add(target,name);clipTrims.add(target,trim)
        syncTimeline();selectClip(target);status="Susunan klip dikemas kini"
    }
    fun duplicateSelected(){
        val pair=selectedTimelineSegment()?:return
        val track=timelineProject.tracks.firstOrNull{it.id==pair.first}?:return
        if(track.locked){status="Track terkunci; segmen tidak boleh diduplikasi.";return}
        recordUndo()
        val duplicateId=timelineStore.duplicate(pair.first,pair.second.id)
        if(duplicateId==null){status="Segmen tidak dapat diduplikasi.";return}
        if(track.kind==TrackKind.VIDEO){
            val index=timelineVideoSegments().indexOfFirst{it.second.id==pair.second.id}
            if(index>=0&&index<clips.size){
                clips.add(index+1,clips[index]);clipNames.add(index+1,(clipNames.getOrNull(index)?:"Video")+" · Copy")
                clipTrims.add(index+1,clipTrims.getOrNull(index))
            }
        }
        syncTimeline();selectTimelineSegment(pair.first,duplicateId);status="Segmen diduplikasi dalam timeline"
    }
    fun splitSelected(){
        val pair=selectedTimelineSegment()?:return
        val segment=pair.second
        val cutTimelineUs=(player.currentPosition.coerceAtLeast(0L)*1000L*speed).toLong()
        if(cutTimelineUs<=segment.timelineStartUs||cutTimelineUs>=segment.timelineEndUs){
            status="Letakkan playhead di tengah segmen sebelum Split.";return
        }
        val cutSourceUs=segment.sourceStartUs+((cutTimelineUs-segment.timelineStartUs)*segment.speed).toLong()
        val track=timelineProject.tracks.firstOrNull{it.id==pair.first}?:return
        if(track.locked){status="Track terkunci; segmen tidak boleh dipisahkan.";return}
        recordUndo()
        if(!timelineStore.split(pair.first,segment.id,cutTimelineUs)){status="Split gagal pada kedudukan ini.";return}
        val right=timelineStore.project.tracks.firstOrNull{it.id==pair.first}?.segments?.firstOrNull{
            it.timelineStartUs==cutTimelineUs&&it.sourceStartUs==cutSourceUs
        }
        syncTimeline()
        if(track.kind==TrackKind.VIDEO){
            val index=timelineVideoSegments().indexOfFirst{it.second.id==segment.id}
            if(index>=0&&index<clips.size){
                val uri=clips[index];val name=clipNames[index]
                clipTrims[index]=segment.sourceStartUs/1000L to cutSourceUs/1000L
                clips.add(index+1,uri);clipNames.add(index+1,name+" · B")
                clipTrims.add(index+1,cutSourceUs/1000L to segment.sourceEndUs/1000L)
            }
        }
        if(right!=null)selectTimelineSegment(pair.first,right.id)
        status="Segmen dipisahkan pada "+formatMediaTime(cutSourceUs/1000L)
    }
    fun removeSelectedSegment(){
        val pair=selectedTimelineSegment()?:return
        val track=timelineProject.tracks.firstOrNull{it.id==pair.first}?:return
        if(track.locked){status="Track terkunci; segmen tidak boleh dibuang.";return}
        recordUndo()
        if(!timelineStore.remove(pair.first,pair.second.id,ripple=true)){status="Segmen tidak dapat dibuang.";return}
        if(track.kind==TrackKind.VIDEO){
            val index=timelineVideoSegments().indexOfFirst{it.second.id==pair.second.id}
            if(index in clips.indices){clips.removeAt(index);clipNames.removeAt(index);clipTrims.removeAt(index)}
        }
        if(track.kind==TrackKind.AUDIO&&audioUri?.toString()==pair.second.assetUri){audioUri=null;audioName=null}
        syncTimeline()
        val next=timelineProject.tracks.firstOrNull{it.segments.isNotEmpty()}
        if(next!=null)selectTimelineSegment(next.id,next.segments.first().id)
        else{selectedTrackId=null;selectedSegmentId=null;title="Belum pilih klip";duration=0L;startMs=0L;endMs=0L;player.stop()}
        status="Segmen dibuang dari timeline"
    }

    val videoPicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()){uris->
        if(uris.isNotEmpty()){
            recordUndo()
            uris.forEach{uri->
                runCatching{context.contentResolver.takePersistableUriPermission(uri,android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)}
                clips.add(uri);clipNames.add(queryDisplayName(context,uri)?:"Clip ${clips.size}");clipTrims.add(null)
            }
            val importedUris=uris.toList()
            val targetTrackId=importTargetTrackId
            importTargetTrackId=null;importTargetKind=null
            scope.launch{
                var missingDuration=false
                importedUris.forEach{uri->
                    if(!addTimelineAsset(TrackKind.VIDEO,uri,targetTrackId,refresh=false)){
                        missingDuration=true
                        val index=clips.indexOf(uri)
                        if(index>=0){clips.removeAt(index);clipNames.removeAt(index);clipTrims.removeAt(index)}
                    }
                }
                syncTimeline()
                if(clips.isNotEmpty())selectClip(clips.lastIndex)
                status=if(missingDuration)"Sebahagian klip gagal dimasukkan kerana metadata durasi tiada." else "${clips.size} klip dalam multi-track timeline"
            }
        }
    }
    val saveProjectPicker=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")){uri->
        if(uri!=null) runCatching {
            val project=JSONObject().apply {
                put("format","aksara-video-project");put("version",6);put("name",projectName)
                put("timelineV6",VideoEditorProjectJson.encode(timelineProject))
                put("clips",JSONArray().apply { clips.forEachIndexed { i,u -> put(JSONObject().put("uri",u.toString()).put("name",clipNames.getOrNull(i)?:"Clip ${i+1}").put("trimStart",clipTrims.getOrNull(i)?.first?:0L).put("trimEnd",clipTrims.getOrNull(i)?.second?:0L)) } })
                put("selected",selectedIndex);put("aspect",aspect);put("rotation",rotation);put("overlayText",overlayText);put("overlaySubtitle",overlaySubtitle);put("overlayStyle",overlayStyle);put("overlayPosition",overlayPosition)
                put("keepOriginalAudio",keepOriginalAudio);put("audioUri",audioUri?.toString()?:JSONObject.NULL);put("audioName",audioName?:JSONObject.NULL)
                put("musicVolume",musicVolume.toDouble());put("originalVolume",originalVolume.toDouble());put("musicFadeInMs",musicFadeInMs.toDouble())
                put("speed",speed.toDouble());put("filter",filter);put("transition",transition);put("fadeDurationMs",fadeDurationMs.toDouble());put("brightness",brightness.toDouble());put("contrast",contrast.toDouble())
                put("zoomStart",zoomStart.toDouble());put("zoomEnd",zoomEnd.toDouble());put("panStartX",panStartX.toDouble());put("panEndX",panEndX.toDouble());put("panStartY",panStartY.toDouble());put("panEndY",panEndY.toDouble());put("outputCodec",outputCodec)
            }
            context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(project.toString(2)) } ?: error("Tak dapat menulis fail projek.")
            status="Projek disimpan · $projectName"
        }.onFailure { status="Simpan projek gagal: ${it.message}" }
    }
    val loadProjectPicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null) runCatching {
            context.contentResolver.takePersistableUriPermission(uri,android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val raw=context.contentResolver.openInputStream(uri)?.bufferedReader()?.use{it.readText()}?:error("Fail projek kosong.")
            val project=JSONObject(raw)
            require(project.optString("format")=="aksara-video-project") { "Format projek tidak dikenali." }
            require(project.optInt("version") in 1..6) { "Versi projek tidak disokong." }
            val loaded=project.optJSONArray("clips")?:JSONArray()
            val newUris=mutableListOf<Uri>();val newNames=mutableListOf<String>();val newTrims=mutableListOf<Pair<Long,Long>?>()
            for(i in 0 until loaded.length()){
                val item=loaded.getJSONObject(i);val clipUri=Uri.parse(item.getString("uri"))
                runCatching{context.contentResolver.takePersistableUriPermission(clipUri,android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)}
                newUris.add(clipUri);newNames.add(item.optString("name","Clip ${i+1}"))
                val a=item.optLong("trimStart",0L);val b=item.optLong("trimEnd",0L);newTrims.add(if(b>a)a to b else null)
            }
            clips.clear();clips.addAll(newUris);clipNames.clear();clipNames.addAll(newNames);clipTrims.clear();clipTrims.addAll(newTrims)
            projectName=project.optString("name","Aksara Project");selectedIndex=project.optInt("selected",0).coerceIn(0,(clips.size-1).coerceAtLeast(0))
            aspect=project.optString("aspect","Original");rotation=project.optInt("rotation",0);overlayText=project.optString("overlayText","");overlaySubtitle=project.optString("overlaySubtitle","");overlayStyle=project.optString("overlayStyle","Bold");overlayPosition=project.optString("overlayPosition","Bottom")
            keepOriginalAudio=project.optBoolean("keepOriginalAudio",true);audioUri=project.optString("audioUri").takeIf{it.isNotBlank()&&it!="null"}?.let(Uri::parse);audioName=project.optString("audioName").takeIf{it.isNotBlank()&&it!="null"}
            val savedTimeline=project.optString("timelineV6")
            if(savedTimeline.isNotBlank()){
                val decoded=VideoEditorProjectJson.decode(savedTimeline)
                timelineStore=VideoEditorStore(decoded);timelineProject=decoded;refreshPreview()
            }else{
                val migrated=VideoEditorProject(name=projectName,tracks=listOf(
                    TimelineTrack(id="video-main",name="Video 1",kind=TrackKind.VIDEO),
                    TimelineTrack(id="audio-main",name="Audio 1",kind=TrackKind.AUDIO)
                ))
                val migratedStore=VideoEditorStore(migrated)
                clips.forEach{clip->readMediaDurationUs(context,clip)?.let{length->
                    val start=migratedStore.project.tracks.first{it.kind==TrackKind.VIDEO}.segments.maxOfOrNull{it.timelineEndUs}?:0L
                    migratedStore.addSegment("video-main",clip.toString(),0L,length,start)
                }}
                audioUri?.let{audio->readMediaDurationUs(context,audio)?.let{length->
                    migratedStore.addSegment("audio-main",audio.toString(),0L,length,0L)
                }}
                timelineStore=migratedStore;timelineProject=migratedStore.project;refreshPreview()
            }
            musicVolume=project.optDouble("musicVolume",0.8).toFloat().coerceIn(0f,1f);originalVolume=project.optDouble("originalVolume",1.0).toFloat().coerceIn(0f,1f);musicFadeInMs=project.optDouble("musicFadeInMs",500.0).toFloat().coerceIn(0f,5000f)
            speed=project.optDouble("speed",1.0).toFloat().coerceIn(0.25f,2f);filter=project.optString("filter","Original");transition=project.optString("transition","Cut");fadeDurationMs=project.optDouble("fadeDurationMs",350.0).toFloat().coerceIn(150f,1000f);brightness=project.optDouble("brightness",0.0).toFloat().coerceIn(-1f,1f);contrast=project.optDouble("contrast",0.0).toFloat().coerceIn(-1f,1f)
            zoomStart=project.optDouble("zoomStart",1.0).toFloat().coerceIn(1f,2.5f);zoomEnd=project.optDouble("zoomEnd",1.0).toFloat().coerceIn(1f,2.5f);panStartX=project.optDouble("panStartX",0.0).toFloat().coerceIn(-1f,1f);panEndX=project.optDouble("panEndX",0.0).toFloat().coerceIn(-1f,1f);panStartY=project.optDouble("panStartY",0.0).toFloat().coerceIn(-1f,1f);panEndY=project.optDouble("panEndY",0.0).toFloat().coerceIn(-1f,1f);outputCodec=project.optString("outputCodec","H.264")
            refreshPreview()
            undoStack.clear();redoStack.clear()
            selectedTrackId=null;selectedSegmentId=null
            if(clips.isNotEmpty()){
                val pair=timelineProject.tracks.filter{it.kind==TrackKind.VIDEO}.flatMap{track->track.segments.map{track.id to it}}.sortedBy{it.second.timelineStartUs}.getOrNull(selectedIndex)
                if(pair!=null){
                    selectedTrackId=pair.first;selectedSegmentId=pair.second.id
                    title=clipNames.getOrNull(selectedIndex)?:queryDisplayName(context,Uri.parse(pair.second.assetUri))?:"Video"
                    startMs=pair.second.sourceStartUs/1000L;endMs=pair.second.sourceEndUs/1000L;duration=pair.second.assetDurationUs/1000L
                    player.seekTo((pair.second.timelineStartUs/speed/1000L).toLong())
                }
            } else {
                val first=timelineProject.tracks.firstOrNull{it.segments.isNotEmpty()}
                val segment=first?.segments?.firstOrNull()
                if(first!=null&&segment!=null){
                    selectedTrackId=first.id;selectedSegmentId=segment.id
                    title=queryDisplayName(context,Uri.parse(segment.assetUri))?:first.name
                    startMs=segment.sourceStartUs/1000L;endMs=segment.sourceEndUs/1000L;duration=segment.assetDurationUs/1000L
                    player.seekTo((segment.timelineStartUs/speed/1000L).toLong())
                }else{player.stop();title="Belum pilih klip";duration=0L}
            }
            status="Projek dimuatkan · ${clips.size} klip"
        }.onFailure { status="Buka projek gagal: ${it.message}" }
    }
    val imagePicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()){uris->
        if(uris.isNotEmpty()){
            recordUndo()
            val targetKind=importTargetKind?:TrackKind.IMAGE
            val targetTrackId=importTargetTrackId
            importTargetTrackId=null;importTargetKind=null
            scope.launch{
                var last:Pair<String,String>?=null
                var failed=false
                for(uri in uris){
                    runCatching{context.contentResolver.takePersistableUriPermission(uri,android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)}
                    if(!addTimelineAsset(targetKind,uri,targetTrackId,refresh=false))failed=true
                    else{
                        val actualTrack=timelineStore.project.tracks.firstOrNull{it.id==targetTrackId}?:timelineStore.project.tracks.lastOrNull{it.kind==targetKind}
                        val added=actualTrack?.segments?.lastOrNull{it.assetUri==uri.toString()}
                        if(actualTrack!=null&&added!=null)last=actualTrack.id to added.id
                    }
                }
                syncTimeline()
                last?.let{selectTimelineSegment(it.first,it.second)}
                if(failed)status="Some images could not be imported."
            }
        }
    }
    val audioPicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null){
            recordUndo();runCatching{context.contentResolver.takePersistableUriPermission(uri,android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)}
            audioUri=uri;audioName=queryDisplayName(context,uri)?:"Background music"
            val targetTrackId=importTargetTrackId
            importTargetTrackId=null;importTargetKind=null
            scope.launch{
                val addedOk=addTimelineAsset(TrackKind.AUDIO,uri,targetTrackId)
                if(!addedOk){audioUri=null;audioName=null;status="Audio gagal dimasukkan: metadata durasi tidak tersedia."}
                else{
                    val actualTrack=timelineStore.project.tracks.firstOrNull{it.id==targetTrackId}?:timelineStore.project.tracks.lastOrNull{it.kind==TrackKind.AUDIO}
                    val added=actualTrack?.segments?.lastOrNull{it.assetUri==uri.toString()}
                    if(actualTrack!=null&&added!=null)selectTimelineSegment(actualTrack.id,added.id)
                    status="Background music ditambah ke multi-track timeline"
                }
            }
        }
    }
    DisposableEffect(player){
        val listener=object:Player.Listener{
            override fun onPlayerError(error:androidx.media3.common.PlaybackException){
                status="Preview media gagal: ${error.message?: "format atau codec tidak disokong"}"
            }
        }
        player.addListener(listener);onDispose{player.removeListener(listener);player.release()}
    }

    fun exportComposition(){
        if(timelineProject.durationUs<=0L||exporting)return
        exporting=true
        status="Menyediakan komposisi daripada V6 timeline…"
        val output=File(context.cacheDir,"aksara-edit-${System.currentTimeMillis()}.mp4")
        val build=runCatching {
            VideoEditorMedia3Pipeline.build(context,timelineProject,includeOriginalVideoAudio=keepOriginalAudio,playbackRate=speed,settings=renderSettingsProvider())
        }.onFailure {
            status="Render tidak dapat dimulakan: ${it.message?: "timeline tidak sah"}"
            exporting=false
            output.delete()
        }.getOrNull() ?: return
        val composition=build
        val requestedVideoMime=if(outputCodec=="H.265")MimeTypes.VIDEO_H265 else MimeTypes.VIDEO_H264
        val expectedCanvas=timelineProject.width to timelineProject.height
        val verifyOriginalCanvas=aspect=="Original"&&rotation%360==0
        status="Merender komposisi V6 yang sama seperti preview…"
        val transformer=Transformer.Builder(context)
            .setVideoMimeType(requestedVideoMime)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .addListener(object:Transformer.Listener{
                override fun onCompleted(composition:Composition,exportResult:ExportResult){
                    if(!exportOwner.complete(output))return
                    scope.launch(start=kotlinx.coroutines.CoroutineStart.UNDISPATCHED){
                        try{
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO + kotlinx.coroutines.NonCancellable) {
                            val actual=readVideoCanvas(context,Uri.fromFile(output))?:error("Exported video dimensions unavailable")
                            check(actual.mime==requestedVideoMime){"Encoder changed requested video codec; source project preserved"}
                            if(verifyOriginalCanvas&&(actual.width!=expectedCanvas.first||actual.height!=expectedCanvas.second))error("Encoder changed output resolution; source project preserved")
                            val values=ContentValues().apply{
                                put(MediaStore.MediaColumns.DISPLAY_NAME,"Aksara-${System.currentTimeMillis()}.mp4")
                                put(MediaStore.MediaColumns.MIME_TYPE,"video/mp4")
                                if(Build.VERSION.SDK_INT>=29){
                                    put(MediaStore.MediaColumns.RELATIVE_PATH,Environment.DIRECTORY_MOVIES+"/Aksara")
                                    put(MediaStore.MediaColumns.IS_PENDING,1)
                                }
                            }
                            val target=context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI,values)
                                ?:error("Tak dapat cipta fail output.")
                            try{
                                context.contentResolver.openOutputStream(target)?.use{sink->
                                    output.inputStream().use{it.copyTo(sink)}
                                }?:error("Tak dapat tulis fail output.")
                                if(Build.VERSION.SDK_INT>=29)context.contentResolver.update(
                                    target,ContentValues().apply{put(MediaStore.MediaColumns.IS_PENDING,0)},null,null
                                )
                            }catch(error:Exception){
                                context.contentResolver.delete(target,null,null)
                                throw error
                            }
                            }
                            status=if(build.warnings.isEmpty())"Export V6 selesai · Movies/Aksara"
                                else "Export selesai · Movies/Aksara · Nota: ${build.warnings.joinToString(" ")}"
                        }catch(error:Exception){
                            status="Export gagal: ${error.message?: "ralat storan"}"
                        }finally{
                            output.delete()
                            exporting=false
                        }
                    }
                }
                override fun onError(composition:Composition,exportResult:ExportResult,exportException:ExportException){
                    if(!exportOwner.complete(output))return
                    output.delete()
                    scope.launch{
                        status="Export gagal: ${exportException.message?: "ralat pemprosesan"}"
                        exporting=false
                        output.delete()
                    }
                }
            }).build()
        exportOwner.attach(transformer,output)
        runCatching{transformer.start(composition.composition,output.absolutePath)}.onFailure{
            exportOwner.cancel()
            status="Export gagal: ${it.message?: "ralat"}"
            exporting=false
            output.delete()
        }
    }

    MediaModuleFrame("Video Editor",onBack){
        var importMenu by remember{mutableStateOf(false)}
        var addTrackMenu by remember{mutableStateOf(false)}
        var scale by remember{mutableStateOf(12f)}
        var playheadMs by remember{mutableLongStateOf(0L)}
        var playing by remember{mutableStateOf(player.isPlaying)}
        val hapticView=LocalView.current
        LaunchedEffect(player){while(true){playheadMs=player.currentPosition.coerceAtLeast(0L);playing=player.isPlaying;kotlinx.coroutines.delay(if(playing)100L else 250L)}}
        AksaraGlassSurface(Modifier.fillMaxWidth().aspectRatio(16f/9f),radius=18.dp,blur=4.dp,border=Color.Transparent){
            if(timelineProject.durationUs>0L)AndroidView(factory={ctx->PlayerView(ctx).apply{this.player=player;useController=true}},update={it.player=player},modifier=Modifier.fillMaxSize())
            else Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){AksaraText("No media",size=13f,color=AksaraSemanticColour.secondary)}
        }
        Spacer(Modifier.height(9.dp))
        MediaAction("Import Media",{importMenu=!importMenu},Modifier.fillMaxWidth())
        if(importMenu)Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
            MediaAction("Video",{importMenu=false;importTargetTrackId=null;importTargetKind=TrackKind.VIDEO;videoPicker.launch(arrayOf("video/*"))},Modifier.weight(1f))
            MediaAction("Image",{importMenu=false;importTargetTrackId=null;importTargetKind=TrackKind.IMAGE;imagePicker.launch(arrayOf("image/*"))},Modifier.weight(1f))
            MediaAction("Audio",{importMenu=false;importTargetTrackId=null;importTargetKind=TrackKind.AUDIO;audioPicker.launch(arrayOf("audio/*"))},Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
            MediaAction("Undo",::undo,Modifier.weight(1f),enabled=undoStack.isNotEmpty())
            MediaAction("Redo",::redo,Modifier.weight(1f),enabled=redoStack.isNotEmpty())
            MediaAction(if(playing)"Pause" else "Play",{if(player.isPlaying)player.pause() else player.play()},Modifier.weight(1f),enabled=timelineProject.durationUs>0L)
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
            AksaraText("Timeline",Modifier.weight(1f),size=14f,weight=700,color=AksaraUnifiedGlass.primary)
            AksaraButton("",{scale=(scale/1.5f).coerceAtLeast(6f)},Modifier.width(44.dp).semantics{contentDescription="Zoom out"},icon="zoom-out",height=40.dp)
            AksaraButton("",{scale=(scale*1.5f).coerceAtMost(48f)},Modifier.width(44.dp).semantics{contentDescription="Zoom in"},icon="zoom-in",height=40.dp)
        }
        // A single horizontally scrolling coordinate system keeps ruler, tracks and playhead aligned.
        val projectSeconds=(timelineProject.durationUs/1_000_000f).coerceAtLeast(1f)
        val pixelsPerSecond=minOf(scale,12000f/projectSeconds)
        val timelineWidth=(projectSeconds*pixelsPerSecond).coerceAtLeast(220f).dp
        val timelineScroll=rememberScrollState()
        val lanesByTrack=remember(timelineProject.tracks){timelineProject.tracks.associate{it.id to timelinePresentationLanes(it.segments)}}
        fun trackHeight(id:String)=maxOf(76,(1+(lanesByTrack[id]?.values?.maxOrNull()?:0))*44+14).dp
        val cursor=(playheadMs*speed/1000f*pixelsPerSecond).coerceIn(0f,timelineWidth.value)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
            Column(Modifier.width(96.dp)){
                Box(Modifier.fillMaxWidth().height(32.dp),contentAlignment=Alignment.CenterStart){
                    AksaraText("Tracks",size=11f,color=AksaraSemanticColour.secondary)
                }
                timelineProject.tracks.forEach{track->
                    Column(Modifier.fillMaxWidth().height(trackHeight(track.id)).padding(vertical=3.dp),verticalArrangement=Arrangement.Center){
                        AksaraText(track.name,size=11f,weight=650,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        Row(horizontalArrangement=Arrangement.spacedBy(2.dp)){
                            if(track.kind==TrackKind.AUDIO||track.kind==TrackKind.VIDEO)AksaraButton("",{recordUndo();timelineStore.updateTrack(track.id,muted=!track.muted);syncTimeline()},Modifier.width(44.dp).semantics{contentDescription=if(track.muted)"Unmute track" else "Mute track"},icon=if(track.muted)"track-muted" else "speaker",height=44.dp,iconSize=18.dp)
                            AksaraButton("",{recordUndo();timelineStore.updateTrack(track.id,locked=!track.locked);syncTimeline()},Modifier.width(44.dp).semantics{contentDescription=if(track.locked)"Unlock track" else "Lock track"},icon=if(track.locked)"track-lock" else "track-unlock",height=44.dp,iconSize=18.dp)
                        }
                    }
                }
            }
            Box(Modifier.weight(1f).horizontalScroll(timelineScroll)){
                Column(Modifier.width(timelineWidth)){
                    val tickSeconds=maxOf(1,kotlin.math.ceil(52f/pixelsPerSecond).toInt(),kotlin.math.ceil(projectSeconds/250f).toInt())
                    Box(Modifier.fillMaxWidth().height(32.dp).pointerInput(timelineProject.durationUs,speed,pixelsPerSecond){
                        detectTapGestures{point->
                            val seconds=point.x/density/pixelsPerSecond
                            val target=(seconds*1000f/speed).toLong().coerceIn(0L,(timelineProject.durationUs/speed/1000L).toLong().coerceAtLeast(0L))
                            player.seekTo(target);playheadMs=target
                            AksaraHaptics.play(hapticView,AksaraHapticEvent.SELECTION)
                        }
                    }){
                        for(tick in 0..(projectSeconds/tickSeconds).toInt()){
                            AksaraText(formatMediaTime((tick.toLong()*tickSeconds*1000L/speed).toLong()),Modifier.offset(x=(tick*tickSeconds*pixelsPerSecond).dp),size=9f,color=AksaraSemanticColour.secondary,tabularNums=true)
                        }
                    }
                    timelineProject.tracks.forEach{track->
                        Box(Modifier.fillMaxWidth().height(trackHeight(track.id)).padding(vertical=7.dp).clip(RoundedCornerShape(9.dp)).background(AksaraUnifiedGlass.primary.copy(alpha=.05f))){
                            track.segments.forEach{segment->
                                val selected=selectedTrackId==track.id&&selectedSegmentId==segment.id
                                val lane=lanesByTrack[track.id]?.get(segment.id)?:0
                                val startDp=(segment.timelineStartUs/1_000_000f*pixelsPerSecond).dp
                                val lengthDp=((segment.timelineEndUs-segment.timelineStartUs)/1_000_000f*pixelsPerSecond).coerceAtLeast(1f).dp
                                val label=remember(segment.assetUri,track.kind){queryDisplayName(context,Uri.parse(segment.assetUri))?:track.kind.name}
                                var dragDp by remember(segment.id,segment.timelineStartUs){mutableFloatStateOf(0f)}
                                var snappedEdge by remember(segment.id){mutableStateOf<Long?>(null)}
                                val snapEdges=remember(timelineProject.tracks,segment.id){(listOf(0L)+timelineProject.tracks.flatMap{it.segments}.filter{it.id!=segment.id}.flatMap{listOf(it.timelineStartUs,it.timelineEndUs)}).distinct()}
                                val snapToleranceUs=(6f/pixelsPerSecond*1_000_000f).toLong().coerceIn(20_000L,250_000L)
                                val moveClip by rememberUpdatedState<(Long)->Unit>({target->
                                    val before=snapshot()
                                    if(target!=segment.timelineStartUs){
                                        val moved=runCatching{timelineStore.move(track.id,segment.id,target)}.getOrDefault(false)
                                        if(moved){
                                            undoStack.add(before);trimHistoryForMemory();redoStack.clear()
                                            syncTimeline();selectTimelineSegment(track.id,segment.id)
                                            AksaraHaptics.play(hapticView,AksaraHapticEvent.CONFIRM)
                                        }else{
                                            status="Clip could not be moved"
                                            AksaraHaptics.play(hapticView,AksaraHapticEvent.REJECT)
                                        }
                                    }
                                })
                                val dragModifier=if(track.locked)Modifier else Modifier.pointerInput(segment.id,segment.timelineStartUs,pixelsPerSecond,snapEdges,timelineWidth){
                                    detectDragGesturesAfterLongPress(
                                        onDragStart={dragDp=0f;snappedEdge=null;AksaraHaptics.play(hapticView,AksaraHapticEvent.DRAG_START)},
                                        onDragCancel={dragDp=0f;snappedEdge=null},
                                        onDragEnd={
                                            val target=snappedEdge?: (segment.timelineStartUs+dragDp/pixelsPerSecond*1_000_000.0).toLong().coerceAtLeast(0L)
                                            dragDp=0f;snappedEdge=null;moveClip(target)
                                        }
                                    ){change,amount->
                                        change.consume()
                                        dragDp=(dragDp+amount.x/density).coerceIn(-startDp.value,timelineWidth.value-startDp.value)
                                        val raw=(segment.timelineStartUs+dragDp/pixelsPerSecond*1_000_000.0).toLong().coerceAtLeast(0L)
                                        val edge=snapEdges.minByOrNull{kotlin.math.abs(it-raw)}?.takeIf{kotlin.math.abs(it-raw)<=snapToleranceUs}
                                        if(edge!=null&&edge!=snappedEdge)AksaraHaptics.play(hapticView,AksaraHapticEvent.SLIDER_TICK)
                                        snappedEdge=edge
                                    }
                                }
                                Box(Modifier.offset(x=snappedEdge?.let{(it/1_000_000f*pixelsPerSecond).dp}?: (startDp+dragDp.dp),y=(lane*44).dp).width(lengthDp).height(44.dp).padding(vertical=3.dp).clip(RoundedCornerShape(6.dp))
                                    .background(AksaraUnifiedGlass.primary.copy(alpha=if(selected||dragDp!=0f).30f else .13f))
                                    .then(dragModifier).aksaraMotionClick(selected=selected){selectTimelineSegment(track.id,segment.id)}.semantics{contentDescription=label},
                                    contentAlignment=Alignment.CenterStart){
                                    if(lengthDp>=18.dp)TimelineClipPreview(segment,track.kind,Modifier.matchParentSize())
                                    AksaraText(label,Modifier.padding(horizontal=4.dp),size=10f,maxLines=1,softWrap=false,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,readable=true)
                                }
                            }
                        }
                    }
                }
                val playheadInk=AksaraSemanticColour.information
                Canvas(Modifier.matchParentSize()){
                    val x=cursor.dp.toPx().coerceIn(0f,size.width)
                    drawLine(playheadInk,Offset(x,0f),Offset(x,size.height),strokeWidth=2.dp.toPx())
                }
            }
        }
        MediaAction("Add Track",{addTrackMenu=!addTrackMenu},Modifier.fillMaxWidth())
        if(addTrackMenu)Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)){
            MediaAction("Video",{addTrackMenu=false;recordUndo();addTimelineTrack(TrackKind.VIDEO)},Modifier.weight(1f))
            MediaAction("Audio",{addTrackMenu=false;recordUndo();addTimelineTrack(TrackKind.AUDIO)},Modifier.weight(1f))
            MediaAction("Text",{addTrackMenu=false;recordUndo();addTimelineTrack(TrackKind.TEXT)},Modifier.weight(1f))
            MediaAction("Image",{addTrackMenu=false;recordUndo();addTimelineTrack(TrackKind.IMAGE)},Modifier.weight(1f))
        }
        val actualTimelineDurationMs=(timelineProject.durationUs/speed/1000L).toLong().coerceAtLeast(0L)
        val timelineDurationMs=actualTimelineDurationMs.toFloat().coerceAtLeast(1f)
        AksaraText("${formatMediaTime(playheadMs)} / ${formatMediaTime(actualTimelineDurationMs)}",size=11f,tabularNums=true,color=AksaraSemanticColour.secondary)
        Slider(value=playheadMs.toFloat().coerceIn(0f,timelineDurationMs),onValueChange={playheadMs=it.toLong();player.seekTo(playheadMs)},valueRange=0f..timelineDurationMs,enabled=timelineProject.durationUs>0L)
        AksaraGlobalSelector(listOf("Edit","Visual","Audio","Export"),editorWorkspace){editorWorkspace=it}
        Spacer(Modifier.height(8.dp))
        val selectedSegment=selectedTimelineSegment()
        val selectedTrackLocked=selectedSegment?.let{pair->timelineProject.tracks.firstOrNull{it.id==pair.first}?.locked}?:true
        when(editorWorkspace){
            "Edit" -> if(selectedSegment!=null) {
                AksaraText(title,size=13f,weight=650,color=AksaraUnifiedGlass.primary)
                AksaraText("${formatMediaTime(startMs)} / ${formatMediaTime(endMs)}",size=10f,color=AksaraUnifiedGlass.secondary)
                Slider(value=startMs.toFloat().coerceIn(0f,duration.coerceAtLeast(1L).toFloat()),onValueChange={startMs=it.toLong().coerceAtMost((endMs-1L).coerceAtLeast(0L))},onValueChangeFinished={commitSelectedTrim()},valueRange=0f..duration.coerceAtLeast(1L).toFloat(),enabled=selectedSegment!=null&&!selectedTrackLocked&&duration>0L)
                Slider(value=endMs.toFloat().coerceIn(0f,duration.coerceAtLeast(1L).toFloat()),onValueChange={endMs=it.toLong().coerceAtLeast(startMs+1L).coerceAtMost(duration)},onValueChangeFinished={commitSelectedTrim()},valueRange=0f..duration.coerceAtLeast(1L).toFloat(),enabled=selectedSegment!=null&&!selectedTrackLocked&&duration>0L)
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)){
                    MediaAction("Split",{splitSelected()},Modifier.weight(1f),enabled=selectedSegment!=null&&!selectedTrackLocked)
                    MediaAction("Duplicate",{duplicateSelected()},Modifier.weight(1f),enabled=selectedSegment!=null&&!selectedTrackLocked)
                    MediaAction("Remove",{removeSelectedSegment()},Modifier.weight(1f),enabled=selectedSegment!=null&&!selectedTrackLocked)
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)){
                    MediaAction("Move −1s",{moveSelectedSegment(-1_000_000L)},Modifier.weight(1f),enabled=selectedSegment!=null&&!selectedTrackLocked)
                    MediaAction("Move +1s",{moveSelectedSegment(1_000_000L)},Modifier.weight(1f),enabled=selectedSegment!=null&&!selectedTrackLocked)
                }
            }
            else AksaraText("Select a clip",size=11f,color=AksaraSemanticColour.secondary)
            "Visual" -> {
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)){listOf("Original","16:9","9:16","1:1").forEach{v->MediaAction(v,{recordUndo();aspect=v;refreshPreview()},Modifier.weight(1f),enabled=aspect!=v)}}
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)){
                    MediaAction("Rotate 90°",{recordUndo();rotation=(rotation+90)%360;refreshPreview()},Modifier.weight(1f))
                    MediaAction("Reset",{recordUndo();rotation=0;refreshPreview()},Modifier.weight(1f),enabled=rotation!=0)
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)){listOf("Cut","Fade through black").forEach{v->MediaAction(v,{recordUndo();transition=v;refreshPreview()},Modifier.weight(1f),enabled=transition!=v)}}
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)){listOf("Original","B&W","Negative").forEach{v->MediaAction(v,{recordUndo();filter=v;refreshPreview()},Modifier.weight(1f),enabled=filter!=v)}}
                AksaraText("Brightness · ${"%.2f".format(brightness)}",size=10f,color=AksaraUnifiedGlass.secondary)
                Slider(value=brightness,onValueChange={brightness=it},valueRange=-1f..1f,onValueChangeFinished={recordUndo();refreshPreview()})
                AksaraText("Contrast · ${"%.2f".format(contrast)}",size=10f,color=AksaraUnifiedGlass.secondary)
                Slider(value=contrast,onValueChange={contrast=it},valueRange=-1f..1f,onValueChangeFinished={recordUndo();refreshPreview()})
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)){listOf(.5f,1f,1.5f,2f).forEach{v->MediaAction("${v}×",{recordUndo();speed=v;refreshPreview()},Modifier.weight(1f),enabled=speed!=v)}}
                AksaraGlassSurface(Modifier.fillMaxWidth(),radius=12.dp,blur=4.dp,border=Color.Transparent){
                    BasicTextField(value=overlayText,onValueChange={overlayText=it},modifier=Modifier.fillMaxWidth().padding(10.dp),textStyle=TextStyle(color=liquidGlassOrdinaryTextInk(AksaraUnifiedGlass.primary),fontSize=14.sp))
                }
                AksaraGlassSurface(Modifier.fillMaxWidth(),radius=12.dp,blur=4.dp,border=Color.Transparent){
                    BasicTextField(value=overlaySubtitle,onValueChange={overlaySubtitle=it},modifier=Modifier.fillMaxWidth().padding(10.dp),textStyle=TextStyle(color=liquidGlassOrdinaryTextInk(AksaraUnifiedGlass.primary),fontSize=13.sp))
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)){listOf("Bold","Italic","Regular").forEach{v->MediaAction(v,{recordUndo();overlayStyle=v;refreshPreview()},Modifier.weight(1f),enabled=overlayStyle!=v)}}
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)){listOf("Top","Center","Bottom").forEach{v->MediaAction(v,{recordUndo();overlayPosition=v;refreshPreview()},Modifier.weight(1f),enabled=overlayPosition!=v)}}
                MediaAction("Apply text",{refreshPreview()},Modifier.fillMaxWidth())
            }
            "Audio" -> {
                AksaraSettingsRow(audioName?: "No background music","audio",{if(audioUri==null)audioPicker.launch(arrayOf("audio/*")) else {audioUri=null;audioName=null;syncTimeline()}},iconColor=AksaraUnifiedGlass.primary)
                AksaraText("Music · ${(musicVolume*100).toInt()}%",size=10f,color=AksaraUnifiedGlass.secondary)
                Slider(value=musicVolume,onValueChange={musicVolume=it},valueRange=0f..1f,onValueChangeFinished={recordUndo();refreshPreview()},enabled=audioUri!=null)
                AksaraText("Fade in · ${musicFadeInMs.toInt()} ms",size=10f,color=AksaraUnifiedGlass.secondary)
                Slider(value=musicFadeInMs,onValueChange={musicFadeInMs=it},valueRange=0f..5000f,onValueChangeFinished={recordUndo();refreshPreview()},enabled=audioUri!=null)
                AksaraText("Original audio · ${(originalVolume*100).toInt()}%",size=10f,color=AksaraUnifiedGlass.secondary)
                Slider(value=originalVolume,onValueChange={originalVolume=it},valueRange=0f..1f,onValueChangeFinished={recordUndo();refreshPreview()},enabled=keepOriginalAudio)
                MediaAction(if(keepOriginalAudio)"Mute original audio" else "Keep original audio",{recordUndo();keepOriginalAudio=!keepOriginalAudio;refreshPreview()},Modifier.fillMaxWidth())
            }
            else -> {
                AksaraGlassSurface(Modifier.fillMaxWidth(),radius=12.dp,blur=4.dp,border=Color.Transparent){
                    BasicTextField(value=projectName,onValueChange={projectName=it},modifier=Modifier.fillMaxWidth().padding(10.dp),textStyle=TextStyle(color=liquidGlassOrdinaryTextInk(AksaraUnifiedGlass.primary),fontSize=13.sp))
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    MediaAction("Save project",{saveProjectPicker.launch("${projectName.ifBlank{"Aksara Project"}}.aksara.json")},Modifier.weight(1f))
                    MediaAction("Load project",{loadProjectPicker.launch(arrayOf("application/json","text/json","*/*"))},Modifier.weight(1f))
                }
                AksaraText("Canvas · "+timelineProject.width+" × "+timelineProject.height,size=12f,color=AksaraUnifiedGlass.primary)
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){listOf("H.264","H.265").forEach{v->MediaAction(v,{recordUndo();outputCodec=v},Modifier.weight(1f),enabled=outputCodec!=v)}}
                MediaAction(if(exporting)"Exporting…" else "Export video",::exportComposition,Modifier.fillMaxWidth(),enabled=timelineProject.durationUs>0L&&!exporting)
                if(status.isNotBlank()) AksaraText(status,size=11f,color=AksaraUnifiedGlass.secondary)
            }
        }
    }
}

private data class VideoEditorSnapshot(
    val clips:List<Uri>,val names:List<String>,val trims:List<Pair<Long,Long>?>,val selected:Int,
    val aspect:String,val rotation:Int,val overlayText:String,val keepOriginalAudio:Boolean,
    val audioUri:Uri?,val audioName:String?,val speed:Float,val filter:String,val transition:String,val fadeDurationMs:Float,
    val brightness:Float,val contrast:Float,val zoomStart:Float,val zoomEnd:Float,val panStartX:Float,val panEndX:Float,
    val panStartY:Float,val panEndY:Float,
    val musicVolume:Float,val originalVolume:Float,val musicFadeInMs:Float,val overlaySubtitle:String,val overlayStyle:String,val overlayPosition:String,val outputCodec:String,val projectName:String,val timelineProject:VideoEditorProject,
    val selectedTrackId:String?,val selectedSegmentId:String?
)

private const val LOCAL_MUSIC_KEY="local_music_selection"
private fun restoreLocalMusic(context:Context):List<MediaItem>{
    return runCatching{
        val allowed=context.contentResolver.persistedUriPermissions.filter{it.isReadPermission}.map{it.uri.toString()}.toSet()
        val raw=context.getSharedPreferences(AKSARA_MUSIC_PREFERENCES,Context.MODE_PRIVATE).getString(LOCAL_MUSIC_KEY,"[]")?:"[]"
        val rows=JSONArray(raw)
        (0 until rows.length()).mapNotNull{i->
            val row=rows.optJSONObject(i)?:return@mapNotNull null
            val uri=row.optString("uri")
            if(uri !in allowed)return@mapNotNull null
            MediaItem.Builder().setUri(Uri.parse(uri)).setMediaMetadata(MediaMetadata.Builder().setTitle(row.optString("title")).build()).build()
        }
    }.getOrDefault(emptyList())
}
private fun persistLocalMusic(context:Context,uris:List<Uri>,names:List<String>){
    val allowed=context.contentResolver.persistedUriPermissions.filter{it.isReadPermission}.map{it.uri.toString()}.toSet()
    val rows=JSONArray()
    uris.forEachIndexed{index,uri->if(uri.toString() in allowed)rows.put(JSONObject().put("uri",uri.toString()).put("title",names.getOrNull(index).orEmpty()))}
    context.getSharedPreferences(AKSARA_MUSIC_PREFERENCES,Context.MODE_PRIVATE).edit().putString(LOCAL_MUSIC_KEY,rows.toString()).apply()
}

private data class VideoCanvasInfo(val width:Int,val height:Int,val frameRate:Int?,val mime:String?)
private fun readVideoCanvas(context:Context,uri:Uri):VideoCanvasInfo? {
    val retriever=MediaMetadataRetriever()
    return try{
        retriever.setDataSource(context,uri)
        val w=retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()?:return null
        val h=retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()?:return null
        val rotated=retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() in listOf(90,270)
        val extractor=android.media.MediaExtractor()
        val format=try{
            extractor.setDataSource(context,uri,emptyMap<String,String>())
            (0 until extractor.trackCount).asSequence().map{extractor.getTrackFormat(it)}
                .firstOrNull{it.getString(android.media.MediaFormat.KEY_MIME)?.startsWith("video/")==true}
        }catch(_:Exception){null}finally{extractor.release()}
        val fps=format?.let{runCatching{it.getInteger(android.media.MediaFormat.KEY_FRAME_RATE)}.getOrNull()}?.takeIf{it>0}
        val mime=format?.getString(android.media.MediaFormat.KEY_MIME)
        if(w>0&&h>0)VideoCanvasInfo(if(rotated)h else w,if(rotated)w else h,fps,mime)else null
    }catch(_:Exception){null}finally{retriever.release()}
}
private fun readMediaDurationUs(context:Context,uri:Uri):Long? {
    val retriever=MediaMetadataRetriever()
    return try {
        retriever.setDataSource(context,uri)
        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            ?.toLongOrNull()?.takeIf{it>0L}?.times(1000L)
    }catch(_:Exception){null}
    finally{runCatching{retriever.release()}}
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

/** Main-thread owned: ignore stale callbacks and never retain an abandoned cache output. */
private class VideoEditorExportOwner {
    private var transformer:Transformer?=null
    private var output:File?=null
    fun attach(value:Transformer,file:File){cancel();transformer=value;output=file}
    fun complete(file:File):Boolean {
        if(output!==file)return false
        transformer=null;output=null
        return true
    }
    fun cancel(){
        val active=transformer;val file=output
        transformer=null;output=null
        try{runCatching{active?.cancel()}}finally{file?.delete()}
    }
}
