package my.aksara.nativeapp.feature.dashboard

import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.SystemClock
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.os.BundleCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import my.aksara.nativeapp.core.design.uiLabel
import my.aksara.nativeapp.feature.chat.IslandMedia
import my.aksara.nativeapp.feature.chat.IslandMediaControls
import my.aksara.nativeapp.feature.chat.LyricLine
import my.aksara.nativeapp.feature.chat.MediaRemote
import my.aksara.nativeapp.feature.chat.SongOnStage
import my.aksara.nativeapp.feature.chat.NativeRuntimeBus
import my.aksara.nativeapp.feature.chat.RemotePlayer
import my.aksara.nativeapp.feature.chat.ThoughtState
import my.aksara.nativeapp.feature.chat.UnifiedNotificationEngine
import my.aksara.nativeapp.feature.chat.WorkspaceActivity
import my.aksara.nativeapp.feature.chat.parseLyricLines
import my.aksara.nativeapp.feature.chat.ReplyListener
import my.aksara.nativeapp.feature.library.BookListener
import my.aksara.nativeapp.feature.sara.SaraCharacter
import my.aksara.nativeapp.feature.sara.SongBeat
import my.aksara.nativeapp.feature.library.ReadAloud
import my.aksara.nativeapp.feature.update.UpdateCenter
import my.aksara.nativeapp.feature.update.UpdateState

/**
 * What the integrated apps are doing, for the Dynamic Island.
 *
 * Each app runs in its own process but under Aksara's package, so Android already lists its status
 * notifications here. They are the apps' own account of their work: nothing in the apps is changed or
 * polled, and no permission to read other packages' notifications is needed or held.
 */
internal data class IntegratedStatus(
    val channel:String,
    val title:String,
    val ongoing:Boolean,
    /** null without a media session. */
    val playing:Boolean?=null,
    val progress:Int=0,
    val progressMax:Int=0,
    val indeterminate:Boolean=false,
    val media:IslandMedia?=null
)

private enum class IntegratedWork(val status:String){MEDIA("Playing"),EXPORT("Exporting"),DOWNLOAD("Downloading"),PROTECTION("Protection on")}
private data class IntegratedChannel(val module:String,val work:IntegratedWork)

/** The channels on which these apps report work. Notices such as "new video" or "export finished" are not work. */
private val integratedChannels=mapOf(
    "mochy_playback" to IntegratedChannel("music",IntegratedWork.MEDIA),
    "mochy_download" to IntegratedChannel("music",IntegratedWork.DOWNLOAD),
    // Stream plays, downloads and refreshes feeds on one channel; a media session tells playback apart.
    "newpipe" to IntegratedChannel("streaming",IntegratedWork.DOWNLOAD),
    "exports" to IntegratedChannel("editor",IntegratedWork.EXPORT),
    "status" to IntegratedChannel("firewall",IntegratedWork.PROTECTION)
)
/** Read aloud by Aksara's own process, which draws its own row; only an island inside an app needs it from here. */
private val bookChannel="aksara_book" to IntegratedChannel("gutenberg",IntegratedWork.MEDIA)
internal val integratedChannelIds:Set<String> get()=integratedChannels.keys

/** One line per app and kind of work. Paused media is not running work; [held] keeps it a moment so it can go on. */
internal fun integratedActivity(status:IntegratedStatus,held:Boolean=false):WorkspaceActivity? {
    val channel=integratedChannels[status.channel]?:bookChannel.second.takeIf{status.channel==bookChannel.first}?:return null
    if(!status.ongoing&&status.playing!=true&&!held)return null
    val name=DashboardModules.all.first{it.id==channel.module}.primary
    val work=if(status.playing!=null)IntegratedWork.MEDIA else channel.work
    if(work==IntegratedWork.MEDIA&&status.playing!=true&&!held)return null
    val title=status.title.takeIf{work==IntegratedWork.MEDIA&&it.isNotBlank()}
    val measured=work!=IntegratedWork.MEDIA&&status.progressMax>0&&!status.indeterminate
    return WorkspaceActivity(
        // The label also keys the Stop control, so playing and downloading in one app stay apart.
        if(work==IntegratedWork.DOWNLOAD)"$name Downloads" else name,
        listOfNotNull(if(work!=IntegratedWork.MEDIA)work.status else if(status.playing!=true)"Paused" else if(status.media?.loading==true)"Loading" else work.status,title).joinToString(" · "),UnifiedNotificationEngine.Identity.AKSARA,
        progress=if(measured)UnifiedNotificationEngine.Progress(status.progress.coerceIn(0,status.progressMax),status.progressMax) else null,
        module=channel.module,
        background=work==IntegratedWork.PROTECTION,
        media=if(work==IntegratedWork.MEDIA)(status.media?:IslandMedia(status.title)).copy(playing=status.playing==true) else null)
}

/** Settings' page for the updater, whose work the island follows but never starts. */
private const val UPDATE_PAGE="settings:Update"
internal fun updateActivity(state:UpdateState):WorkspaceActivity? {
    val status=when(state){
        UpdateState.Checking->"Checking"
        is UpdateState.Downloading->"Downloading"
        is UpdateState.Verifying->"Verifying"
        is UpdateState.NeedsPermission->"Installation permission needed"
        is UpdateState.Installing->if(state.awaitingUser)"Confirm the installation" else "Installing"
        else->return null
    }
    val progress=(state as? UpdateState.Downloading)?.let{UnifiedNotificationEngine.Progress((it.fraction*100).toInt(),100)}
    return WorkspaceActivity("Update",status,UnifiedNotificationEngine.Identity.AKSARA,progress=progress,page=UPDATE_PAGE)
}

internal data class IntegratedEntry(val activity:WorkspaceActivity,val stop:(()->Unit)?,val controls:IslandMediaControls?=null,
    /** The player behind it, which says itself when it changes. */
    val session:MediaSession.Token?=null)

/** Music paused a moment ago stays in the island, so that it can be played again from there. */
internal class PausedMedia(private val holdMs:Long=20_000L) {
    private val until=HashMap<String,Long>()
    @Synchronized fun held(key:String,playing:Boolean?,now:Long):Boolean {
        if(playing==true){until[key]=now+holdMs;return false}
        return playing==false&&(until[key]?:0L)>now
    }
}
private val pausedMedia=PausedMedia()

/** Says that work ended well, once and briefly, and only when its own app reported exactly that. */
internal class WorkCompletions(private val showMs:Long=4_000L,private val waitMs:Long=4_000L) {
    private data class Seen(val startedWall:Long,val activity:WorkspaceActivity,var goneAt:Long=0L,var doneAt:Long=0L)
    private val seen=HashMap<String,Seen>()
    /** [finished]: the wall-clock time at which an app reported this work as completed. */
    @Synchronized fun apply(activities:List<WorkspaceActivity>,finished:Map<String,Long>,now:Long,nowWall:Long):List<WorkspaceActivity> {
        for(activity in activities)if(activity.label in completionStatus)
            seen[activity.label]=seen[activity.label]?.takeIf{it.goneAt==0L}?:Seen(nowWall,activity)
        val live=activities.map{it.label}.toSet()
        val messages=ArrayList<WorkspaceActivity>()
        val entries=seen.entries.iterator()
        while(entries.hasNext()){
            val (label,work)=entries.next()
            if(label in live)continue
            if(work.goneAt==0L)work.goneAt=now
            if(work.doneAt==0L&&(finished[label]?:0L)>=work.startedWall)work.doneAt=now
            if(if(work.doneAt>0L)now-work.doneAt>=showMs else now-work.goneAt>=waitMs){entries.remove();continue}
            if(work.doneAt>0L)messages+=work.activity.copy(status=completionStatus.getValue(label),progress=null,finished=true)
        }
        return messages
    }
}
private val completionStatus=mapOf("Stream Downloads" to "Download complete","Editor" to "Export complete")
private val completions=WorkCompletions()
/** NewPipe's own "downloads finished" notice. A failed download has another id. */
private const val STREAM_DOWNLOADS_DONE=0x4E500002
private const val EDITOR_EXPORT_ENDED=0x436F0002

private val artwork=HashMap<String,Pair<String,android.graphics.Bitmap?>>()
/** Android hands over a new copy on every read, so the copy of the same track is kept. */
@Synchronized private fun artworkOf(channel:String,track:String,metadata:android.media.MediaMetadata?,notification:Notification,context:Context):android.graphics.Bitmap? {
    artwork[channel]?.let{(known,image)->if(known==track&&image!=null)return image}
    val source=listOf(android.media.MediaMetadata.METADATA_KEY_DISPLAY_ICON,android.media.MediaMetadata.METADATA_KEY_ART,android.media.MediaMetadata.METADATA_KEY_ALBUM_ART).firstNotNullOfOrNull{metadata?.getBitmap(it)}
        ?:runCatching{(notification.getLargeIcon()?.loadDrawable(context) as? android.graphics.drawable.BitmapDrawable)?.bitmap}.getOrNull()
    val image=source?.let{full->
        val side=maxOf(full.width,full.height)
        if(side<=256)full else android.graphics.Bitmap.createScaledBitmap(full,(full.width*256/side).coerceAtLeast(1),(full.height*256/side).coerceAtLeast(1),true)
    }
    artwork[channel]=track to image
    return image
}

/**
 * The words of the song that is on. Mochy looks them up, as it does for its own player, and only when asked; it answers in
 * its session's extras. Asking happens while Aksara is on screen and the song plays, once for each song.
 */
internal class SongLyrics {
    private var asked:String?=null
    private var raw="";private var lines=emptyList<LyricLine>()
    /** [answeredFor] and [lrc] are what the session holds now, possibly still for the song before. */
    @Synchronized fun of(song:String?,playing:Boolean,answeredFor:String?,lrc:String?,ask:()->Unit):List<LyricLine> {
        if(song.isNullOrEmpty())return emptyList()
        if(answeredFor!=song){if(playing&&asked!=song){asked=song;ask()};return emptyList()}
        if(lrc.orEmpty()!=raw){raw=lrc.orEmpty();lines=parseLyricLines(raw)}
        return lines
    }
}
private val songLyrics=SongLyrics()

/**
 * The same for its beat and feeling. Mochy's crossmix measures them on the phone; a song it could not read has none. It
 * answers with the beginning first and with all of the song later; the number of seconds tells them apart.
 */
internal class SongBeats {
    private var asked:String?=null
    private var known:String?=null;private var heard=-1;private var beat:SongBeat?=null
    @Synchronized fun of(song:String?,playing:Boolean,answeredFor:String?,seconds:Int,read:()->SongBeat?,ask:()->Unit):SongBeat? {
        if(song.isNullOrEmpty())return null
        if(answeredFor!=song){if(playing&&asked!=song){asked=song;ask()};return null}
        if(known!=song||heard!=seconds){known=song;heard=seconds;beat=read()}
        return beat
    }
}
private val songBeats=SongBeats()
private const val BEAT_COMMAND="my.aksara.media.action.BEAT"
private const val BEAT_EXTRA="my.aksara.media.extra."
private fun songBeat(extras:android.os.Bundle?)=extras?.getFloatArray(BEAT_EXTRA+"FEEL")?.let{feel->
    SongBeat(extras.getIntArray(BEAT_EXTRA+"BEATS")?:IntArray(0),extras.getIntArray(BEAT_EXTRA+"BARS")?:IntArray(0),extras.getFloatArray(BEAT_EXTRA+"ENERGY")?:FloatArray(0),feel)}
private const val LYRICS_COMMAND="my.aksara.media.action.LYRICS"
private const val LYRICS_SONG="my.aksara.media.extra.LYRICS_SONG"
private const val LYRICS_TEXT="my.aksara.media.extra.LYRICS"

/**
 * What an island inside the app [own] shows: the work of the others, never what that app has on its own screen. A
 * firewall that is simply on is no news there.
 */
internal fun shownInside(own:String,channel:String?):Boolean =
    channel==bookChannel.first||channel==CHAT_CHANNEL||integratedChannels[channel]?.let{it.module!=own&&it.work!=IntegratedWork.PROTECTION}==true
private const val CHAT_CHANNEL="aksara_chat_runtime"

/** An answer that is being written while the person is in another app. Its notification has the time and the Stop. */
private fun answering(notification:Notification):IntegratedEntry {
    val now=SystemClock.elapsedRealtime()
    val started=(now-(System.currentTimeMillis()-notification.`when`)).takeIf{notification.`when`>0L&&it in 1..now}
    val stop=notification.actions?.lastOrNull()?.actionIntent
    return IntegratedEntry(WorkspaceActivity("Aksara",ThoughtState.WORKING.label(true),startedAtElapsedMs=started,page="chat",thought=ThoughtState.WORKING),
        stop?.let{{runCatching{it.send()};Unit}})
}

/** Asked to play, also while it still loads: what the pause button is for. Whether it is heard is [IslandMedia.loading]. */
private fun MediaController.isPlaying()=playbackState?.state in setOf(PlaybackState.STATE_PLAYING,PlaybackState.STATE_BUFFERING)
private fun Notification.player(context:Context)=
    BundleCompat.getParcelable(extras,Notification.EXTRA_MEDIA_SESSION,MediaSession.Token::class.java)?.let{MediaController(context,it)}
private fun playerControls(player:MediaController,artwork:android.graphics.Bitmap?)=IslandMediaControls(artwork,
    playPause={if(player.isPlaying())player.transportControls.pause() else player.transportControls.play()},
    previous={player.transportControls.skipToPrevious()},next={player.transportControls.skipToNext()},seek={player.transportControls.seekTo(it)})

/**
 * Stream always announces "next" and "previous", also for a single video. Its queue says whether there is one.
 * null: this player publishes no queue, and its own word counts.
 */
internal fun queueHas(ids:List<Long>?,active:Long,forward:Boolean):Boolean? {
    val at=ids?.indexOf(active)?.takeIf{it>=0}?:return null
    return if(forward)at<ids.lastIndex else at>0
}
private fun islandMedia(channel:String,player:MediaController,notification:Notification?,lyrics:List<LyricLine> = emptyList(),beat:SongBeat?=null):IslandMedia {
    val playback=player.playbackState;val metadata=player.metadata;val extras=notification?.extras
    val actions=playback?.actions?:0L
    val queue=if(channel=="newpipe")player.queue?.map{it.queueId} else null
    fun can(action:Long,forward:Boolean)=actions and action!=0L&&queueHas(queue,playback?.activeQueueItemId?:-1L,forward)!=false
    return IslandMedia(metadata?.getString(android.media.MediaMetadata.METADATA_KEY_TITLE)?.ifBlank{null}?:extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty(),
        metadata?.getString(android.media.MediaMetadata.METADATA_KEY_ARTIST)?.ifBlank{null}?:extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty(),
        player.isPlaying(),metadata?.getLong(android.media.MediaMetadata.METADATA_KEY_DURATION)?.coerceAtLeast(0L)?:0L,
        playback?.position?.coerceAtLeast(0L)?:0L,playback?.lastPositionUpdateTime?:0L,playback?.playbackSpeed?.takeIf{it>0f}?:1f,
        can(PlaybackState.ACTION_SKIP_TO_PREVIOUS,false),can(PlaybackState.ACTION_SKIP_TO_NEXT,true),lyrics,canSeek=actions and PlaybackState.ACTION_SEEK_TO!=0L,
        loading=playback?.state==PlaybackState.STATE_BUFFERING,beat=beat)
}

/** The players that are open now, also paused ones: what Chat can control. */
internal fun openPlayers(context:Context):List<RemotePlayer> {
    val posted=runCatching{context.getSystemService(NotificationManager::class.java)?.activeNotifications}.getOrNull()?:return emptyList()
    return posted.mapNotNull{row->
        val channel=row.notification.channelId?.takeIf{it=="mochy_playback"||it=="newpipe"}?:return@mapNotNull null
        val player=row.notification.player(context)?:return@mapNotNull null
        RemotePlayer(DashboardModules.all.first{it.id==integratedChannels.getValue(channel).module}.primary,playerControls(player,null)){islandMedia(channel,player,row.notification)}
    }.distinctBy{it.name}
}

private const val MOCHY_SERVICE="com.mochyy.mochymusic.playback.MusicService"
internal fun playsSongs(context:Context)=moduleResolves(context,DashboardModules.MUSIC_ACTIVITY)
/**
 * Plays what the person named, in Mochy, whether or not Mochy is open. This is Android's own way of asking a music app
 * for a song by its words: Mochy looks in its library and its source as it does for a car or an assistant.
 */
internal suspend fun startSong(context:Context,words:String,t:(String,String)->String):MediaRemote.Outcome=withContext(Dispatchers.Main) {
    val answered=CompletableDeferred<Boolean>()
    val browser=MediaBrowser(context.applicationContext,ComponentName(context,MOCHY_SERVICE),object:MediaBrowser.ConnectionCallback(){
        override fun onConnected(){answered.complete(true)}
        override fun onConnectionFailed(){answered.complete(false)}
    },null)
    var said:String?=null
    // Mochy sends its reason and takes it back at once, so it has to be heard, not read.
    val listener=object:MediaController.Callback(){
        override fun onPlaybackStateChanged(state:PlaybackState?){state?.errorMessage?.toString()?.ifBlank{null}?.let{said=it}}
    }
    var player:MediaController?=null
    try {
        browser.connect()
        if(withTimeoutOrNull(12_000L){answered.await()}!=true)return@withContext MediaRemote.Outcome(false,t("Mochy did not answer","Mochy tidak menjawab"))
        val controller=MediaController(context,browser.sessionToken).also{player=it;it.registerCallback(listener)}
        val remote=RemotePlayer("Mochy",playerControls(controller,null)){islandMedia("mochy_playback",controller,null)}
        MediaRemote.start(remote,object:MediaRemote.Refusal{override fun words()=said},t){said=null;controller.transportControls.playFromSearch(words,null)}
    } finally {
        player?.unregisterCallback(listener)
        browser.disconnect()
    }
}

/** [inside]: the app whose island this is, or null for Aksara's own. */
internal fun readIntegrated(context:Context,inside:String?=null):List<IntegratedEntry> {
    val manager=context.getSystemService(NotificationManager::class.java)?:return emptyList()
    val posted=runCatching{manager.activeNotifications}.getOrDefault(emptyArray())
    val now=SystemClock.elapsedRealtime()
    val entries=posted.mapNotNull{row->
        val notification=row.notification
        val channel=notification.channelId?.takeIf{if(inside==null)it in integratedChannels else shownInside(inside,it)}?:return@mapNotNull null
        if(channel==CHAT_CHANNEL)return@mapNotNull answering(notification)
        val extras=notification.extras
        val controller=notification.player(context)
        val playing=controller?.isPlaying()
        val held=pausedMedia.held(channel,playing,now)
        val title=extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val metadata=controller?.metadata
        val media=controller?.let{
            if(channel!="mochy_playback")return@let islandMedia(channel,it,notification)
            val song=metadata?.getString(android.media.MediaMetadata.METADATA_KEY_MEDIA_ID);val told=it.extras
            islandMedia(channel,it,notification,
                songLyrics.of(song,playing==true,told?.getString(LYRICS_SONG),told?.getString(LYRICS_TEXT)){it.transportControls.sendCustomAction(LYRICS_COMMAND,null)},
                // Only Aksara's own screens have Sara, and only when she may sing.
                if(inside!=null||!SaraCharacter.load(context).choice.sing)null
                else songBeats.of(song,playing==true,told?.getString(BEAT_EXTRA+"BEAT_SONG"),told?.getFloatArray(BEAT_EXTRA+"ENERGY")?.size?:0,{songBeat(told)}){it.transportControls.sendCustomAction(BEAT_COMMAND,null)})
        }
        val activity=integratedActivity(IntegratedStatus(channel,title,row.isOngoing,playing,
            extras.getInt(Notification.EXTRA_PROGRESS),extras.getInt(Notification.EXTRA_PROGRESS_MAX),
            extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE),media),held)?:return@mapNotNull null
        val stop:(()->Unit)?=when{
            controller!=null->{{controller.transportControls.pause()}}
            // The export's one action is the app's own Cancel.
            channel=="exports"->notification.actions?.singleOrNull()?.actionIntent?.let{cancel->{runCatching{cancel.send()};Unit}}
            else->null
        }
        val controls=controller?.let{playerControls(it,artworkOf(channel,media?.title+"\n"+media?.artist,metadata,notification,context))}
        IntegratedEntry(activity,stop,controls,controller?.sessionToken)
    }.distinctBy{it.activity.label}
    val finished=buildMap{
        for(row in posted){
            if(inside!=null&&!shownInside(inside,row.notification.channelId))continue
            if(row.notification.channelId=="newpipe"&&row.id==STREAM_DOWNLOADS_DONE)put("Stream Downloads",row.postTime)
            // This id also reports a cancelled or failed export; only its own "saved" sentence means success.
            if(row.notification.channelId=="exports"&&row.id==EDITOR_EXPORT_ENDED&&
                row.notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()==context.getString(app.concat.editor.R.string.concat_phoneExport_savedToMovies))put("Editor",row.postTime)
        }
    }
    return entries+completions.apply(entries.map{it.activity},finished,now,System.currentTimeMillis()).map{IntegratedEntry(it,null)}
}

/** A firewall runs for days. The island says so when it starts, then keeps its place for work that ends. */
internal class BackgroundAnnouncements(private val announceMs:Long=6_000L) {
    private val since=HashMap<String,Long>()
    @Synchronized fun apply(activities:List<WorkspaceActivity>,now:Long):List<WorkspaceActivity> {
        val standing=activities.filter{it.background}.map{it.label}
        since.keys.retainAll(standing.toSet())
        return activities.map{if(it.background)it.copy(background=now-since.getOrPut(it.label){now}>=announceMs) else it}
    }
}
private val announcements=BackgroundAnnouncements()

/** The buttons of the island reach the running work through this registry. */
@Composable internal fun RegisterControls(entries:List<IntegratedEntry>) {
    entries.forEach{entry->
        val stop=entry.stop
        if(stop!=null)key(entry.activity.label){
            val latest by rememberUpdatedState(stop)
            DisposableEffect(entry.activity.label){
                val owner=Any()
                NativeRuntimeBus.cancellations.register(entry.activity.label,owner){latest()}
                onDispose{NativeRuntimeBus.cancellations.unregister(entry.activity.label,owner)}
            }
        }
    }
    entries.forEach{entry->
        val controls=entry.controls
        if(controls!=null)key("media",entry.activity.label){
            DisposableEffect(controls){
                NativeRuntimeBus.media[entry.activity.label]=controls
                onDispose{if(NativeRuntimeBus.media[entry.activity.label]===controls)NativeRuntimeBus.media.remove(entry.activity.label)}
            }
        }
    }
}

/** Read only while Aksara is on screen: there is no island to update otherwise. */
@Composable internal fun rememberIntegratedActivities():List<WorkspaceActivity> {
    val context=LocalContext.current.applicationContext
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    var entries by remember{mutableStateOf<List<IntegratedEntry>>(emptyList())}
    LaunchedEffect(context,lifecycle){
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED){
            followIntegrated(context){all->
                val found=announcements.apply(all.map{it.activity},SystemClock.elapsedRealtime()).zip(all){activity,entry->entry.copy(activity=activity)}
                // A song that goes on as foretold is kept as it is, so nothing is drawn again for it.
                val now=SystemClock.elapsedRealtime()
                val kept=entries.associateBy{it.activity.label}
                val read=found.map{entry->
                    val old=kept[entry.activity.label]?.activity?.media;val new=entry.activity.media
                    if(old!=null&&new!=null&&old.foretells(new,now))entry.copy(activity=entry.activity.copy(media=old)) else entry
                }
                if(read.map{it.activity to it.controls?.artwork}!=entries.map{it.activity to it.controls?.artwork})entries=read
            }
        }
    }
    RegisterControls(entries)
    val mochy=entries.firstOrNull{it.activity.module=="music"&&it.activity.media!=null}
    DisposableEffect(mochy){SongOnStage.song=mochy?.activity?.media;SongOnStage.controls=mochy?.controls;onDispose{SongOnStage.song=null;SongOnStage.controls=null}}
    val update by UpdateCenter.state.collectAsState()
    val updating=updateActivity(update)
    if(updating!=null&&update.release!=null)DisposableEffect(Unit){
        val owner=Any()
        NativeRuntimeBus.cancellations.register(updating.label,owner){UpdateCenter.cancel()}
        onDispose{NativeRuntimeBus.cancellations.unregister(updating.label,owner)}
    }
    val reading=listOf(BookListener.LABEL to BookListener,ReplyListener.LABEL to ReplyListener).mapNotNull{(label,read)->key(label){readAloud(label,read)}}
    return remember(entries,updating,reading){listOfNotNull(updating)+reading+entries.map{it.activity}}
}

/** What waits stays a moment, as paused music does; the page and the notification go on from there. */
@Composable private fun readAloud(label:String,read:ReadAloud):WorkspaceActivity? {
    val context=LocalContext.current
    val now=read.activity(uiLabel("en","ms")=="ms")
    var held by remember{mutableStateOf(false)}
    LaunchedEffect(read.playing,now!=null){if(read.playing)held=true else{delay(20_000L);held=false}}
    if(now!=null)DisposableEffect(Unit){
        val owner=Any()
        val controls=IslandMediaControls(null,playPause={read.pauseOrResume(context)},previous={read.skip(-1)},next={read.skip(1)})
        NativeRuntimeBus.media[label]=controls
        NativeRuntimeBus.cancellations.register(label,owner){read.stop()}
        onDispose{NativeRuntimeBus.media.remove(label);NativeRuntimeBus.cancellations.unregister(label,owner)}
    }
    return now?.takeIf{held||read.playing}
}
