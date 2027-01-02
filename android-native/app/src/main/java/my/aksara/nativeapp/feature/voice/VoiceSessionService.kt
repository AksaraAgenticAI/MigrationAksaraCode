package my.aksara.nativeapp.feature.voice

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import my.aksara.nativeapp.NativeEntry
import my.aksara.nativeapp.R
import my.aksara.nativeapp.core.design.backgroundUiLabel
import my.aksara.nativeapp.feature.chat.UnifiedNotificationEngine

/** Lets a voice conversation go on behind other apps and a locked screen. Android asks for its notification. */
class VoiceSessionService:Service() {
    companion object {
        private const val CHANNEL="aksara_voice_session"
        private const val ID=6115
        private const val STOP="my.aksara.nativeapp.VOICE_STOP"
        @Volatile var running=false
            private set
        internal fun start(context:Context){
            // Refused only when Aksara is not on the screen; the conversation then ends with its page.
            runCatching{context.startForegroundService(Intent(context,VoiceSessionService::class.java))}
        }
        /** Before Android has seen its notification the service may not be stopped from outside; it then stops itself. */
        internal fun stop(context:Context){if(running)context.stopService(Intent(context,VoiceSessionService::class.java))}
    }
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var awake:PowerManager.WakeLock?=null
    private var watching:Job?=null

    override fun onBind(intent:Intent?):IBinder?=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        if(intent?.action==STOP){
            // Showing the notification once more here could leave it behind after the service has gone.
            VoiceConversation.end()
            if(!VoiceConversation.live.value)stopSelf()
            return START_NOT_STICKY
        }
        UnifiedNotificationEngine.ensureChannel(this,CHANNEL,"Aksara · Voice Chat",NotificationManager.IMPORTANCE_LOW)
        val promoted=runCatching{startForeground(ID,notification(),ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)}.isSuccess
        if(!promoted||!VoiceConversation.live.value){stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();return START_NOT_STICKY}
        running=true
        if(awake==null)awake=getSystemService(PowerManager::class.java)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"aksara:voice")?.apply{setReferenceCounted(false);acquire()}
        if(watching==null)watching=scope.launch{
            VoiceConversation.client(this@VoiceSessionService).state.map(::voiceWorkspacePhase).distinctUntilChanged()
                .collect{if(VoiceConversation.live.value)UnifiedNotificationEngine.notify(this@VoiceSessionService,ID,notification())}
        }
        return START_NOT_STICKY
    }
    private fun notification():Notification {
        val state=VoiceConversation.client(this).state.value
        val said=when(voiceWorkspacePhase(state)){
            "listening"->backgroundUiLabel(this,"Listening","Mendengar")
            "thinking"->backgroundUiLabel(this,"Thinking","Berfikir")
            "speaking"->backgroundUiLabel(this,"Speaking","Bercakap")
            "connecting","reconnecting"->backgroundUiLabel(this,"Connecting","Menyambung")
            "muted"->backgroundUiLabel(this,"Muted","Senyap")
            "paused"->backgroundUiLabel(this,"Paused","Dijeda")
            else->backgroundUiLabel(this,"In progress","Sedang berjalan")
        }
        val open=PendingIntent.getActivity(this,ID,NativeEntry.intent(this,"voice"),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val stop=PendingIntent.getService(this,ID+1,Intent(this,VoiceSessionService::class.java).setAction(STOP),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return UnifiedNotificationEngine.build(this,CHANNEL,R.drawable.aksara_runtime_status,"Voice Chat",said,ongoing=true,autoCancel=false,open=open,
            actions=listOf(UnifiedNotificationEngine.Action(R.drawable.aksara_vector_stop,backgroundUiLabel(this,"Stop","Henti"),stop)),
            immediate=true,startedAtWallTimeMillis=state.startedAt)
    }
    /** Aksara was swiped away from the recent apps. */
    override fun onTaskRemoved(rootIntent:Intent?){VoiceConversation.end();super.onTaskRemoved(rootIntent)}
    override fun onDestroy(){
        running=false
        scope.cancel()
        // A last change of state may have been shown after Android took the notification away with the service.
        getSystemService(NotificationManager::class.java)?.cancel(ID)
        awake?.let{if(it.isHeld)it.release()};awake=null
        super.onDestroy()
    }
}
