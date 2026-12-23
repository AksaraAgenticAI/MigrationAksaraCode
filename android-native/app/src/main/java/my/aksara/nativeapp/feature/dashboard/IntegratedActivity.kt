package my.aksara.nativeapp.feature.dashboard

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.feature.chat.NativeRuntimeBus
import my.aksara.nativeapp.feature.chat.UnifiedNotificationEngine
import my.aksara.nativeapp.feature.chat.WorkspaceActivity
import my.aksara.nativeapp.feature.hikes.HikeFormat
import my.aksara.nativeapp.feature.hikes.HikeSession
import my.aksara.nativeapp.feature.hikes.HikeSessionState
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
    val indeterminate:Boolean=false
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
    "tts_playback" to IntegratedChannel("reader",IntegratedWork.MEDIA),
    "media_overlay_playback" to IntegratedChannel("reader",IntegratedWork.MEDIA),
    "audiobook_playback" to IntegratedChannel("reader",IntegratedWork.MEDIA),
    "status" to IntegratedChannel("firewall",IntegratedWork.PROTECTION)
)
internal val integratedChannelIds:Set<String> get()=integratedChannels.keys

/** One line per app and kind of work. Paused media is not running work. */
internal fun integratedActivity(status:IntegratedStatus):WorkspaceActivity? {
    val channel=integratedChannels[status.channel]?:return null
    if(!status.ongoing&&status.playing!=true)return null
    val name=DashboardModules.all.first{it.id==channel.module}.primary
    val work=if(status.playing!=null)IntegratedWork.MEDIA else channel.work
    if(work==IntegratedWork.MEDIA&&status.playing!=true)return null
    val title=status.title.takeIf{work==IntegratedWork.MEDIA&&it.isNotBlank()}
    val measured=work!=IntegratedWork.MEDIA&&status.progressMax>0&&!status.indeterminate
    return WorkspaceActivity(
        // The label also keys the Stop control, so playing and downloading in one app stay apart.
        if(work==IntegratedWork.DOWNLOAD)"$name Downloads" else name,
        listOfNotNull(work.status,title).joinToString(" · "),UnifiedNotificationEngine.Identity.AKSARA,
        progress=if(measured)UnifiedNotificationEngine.Progress(status.progress.coerceIn(0,status.progressMax),status.progressMax) else null,
        module=channel.module,
        background=work==IntegratedWork.PROTECTION)
}

internal fun hikeActivity(state:HikeSessionState):WorkspaceActivity? {
    val following=state.following
    if(!state.recording&&following==null)return null
    val status=when{
        state.recording->(if(state.paused)"Hike paused" else "Recording hike")+" · "+HikeFormat.distance(state.distance)
        else->"Following trail · "+HikeFormat.distance((following!!.length-following.along).coerceAtLeast(0.0))
    }
    val progress=following?.takeIf{it.length>0}?.let{UnifiedNotificationEngine.Progress((it.along/it.length*100).toInt().coerceIn(0,100),100)}
    return WorkspaceActivity("Open Hikes",status,UnifiedNotificationEngine.Identity.AKSARA,progress=progress,module="maps")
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

private data class IntegratedEntry(val activity:WorkspaceActivity,val stop:(()->Unit)?)

private fun readIntegrated(context:Context):List<IntegratedEntry> {
    val manager=context.getSystemService(NotificationManager::class.java)?:return emptyList()
    return runCatching{manager.activeNotifications}.getOrDefault(emptyArray()).mapNotNull{posted->
        val notification=posted.notification
        val channel=notification.channelId?.takeIf{it in integratedChannels}?:return@mapNotNull null
        val extras=notification.extras
        val controller=BundleCompat.getParcelable(extras,Notification.EXTRA_MEDIA_SESSION,MediaSession.Token::class.java)?.let{MediaController(context,it)}
        val activity=integratedActivity(IntegratedStatus(channel,
            extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty(),posted.isOngoing,
            controller?.let{it.playbackState?.state in setOf(PlaybackState.STATE_PLAYING,PlaybackState.STATE_BUFFERING)},
            extras.getInt(Notification.EXTRA_PROGRESS),extras.getInt(Notification.EXTRA_PROGRESS_MAX),
            extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE)))?:return@mapNotNull null
        val stop:(()->Unit)?=when{
            controller!=null->{{controller.transportControls.pause()}}
            // The export's one action is the app's own Cancel.
            channel=="exports"->notification.actions?.singleOrNull()?.actionIntent?.let{cancel->{{runCatching{cancel.send()};Unit}}}
            else->null
        }
        IntegratedEntry(activity,stop)
    }.distinctBy{it.activity.label}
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

/** Read only while Aksara is on screen: there is no island to update otherwise. */
@Composable internal fun rememberIntegratedActivities():List<WorkspaceActivity> {
    val context=LocalContext.current.applicationContext
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    var entries by remember{mutableStateOf<List<IntegratedEntry>>(emptyList())}
    LaunchedEffect(context,lifecycle){
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED){
            while(true){
                val read=withContext(Dispatchers.Default){
                    val found=readIntegrated(context)
                    announcements.apply(found.map{it.activity},SystemClock.elapsedRealtime()).zip(found){activity,entry->entry.copy(activity=activity)}
                }
                if(read.map{it.activity}!=entries.map{it.activity})entries=read
                delay(if(read.isEmpty())2_000L else 1_000L)
            }
        }
    }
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
    val hike by HikeSession.state.collectAsState()
    val hiking=hikeActivity(hike)
    val update by UpdateCenter.state.collectAsState()
    val updating=updateActivity(update)
    if(updating!=null&&update.release!=null)DisposableEffect(Unit){
        val owner=Any()
        NativeRuntimeBus.cancellations.register(updating.label,owner){UpdateCenter.cancel()}
        onDispose{NativeRuntimeBus.cancellations.unregister(updating.label,owner)}
    }
    return remember(entries,hiking,updating){listOfNotNull(updating,hiking)+entries.map{it.activity}}
}
