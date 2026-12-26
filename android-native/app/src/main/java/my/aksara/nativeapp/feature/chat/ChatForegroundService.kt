package my.aksara.nativeapp.feature.chat

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import my.aksara.nativeapp.MainActivity
import kotlinx.coroutines.*
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelProvider

/** Process-owned chat model, with a visible lease only for an active user request. */
internal object ChatRuntimeOwner {
    private val store=ViewModelStore()
    fun model(app:Application):ChatViewModel=ViewModelProvider(store,ViewModelProvider.AndroidViewModelFactory.getInstance(app))[ChatViewModel::class.java]
}
class ChatForegroundService:Service(){
    companion object{
        private const val CHANNEL="aksara_chat_runtime"
        private const val ID=6111
        private const val STOP="my.aksara.nativeapp.CHAT_STOP"
        private const val START="my.aksara.nativeapp.CHAT_START"
        @Volatile private var active:String?=null
        /** Android ends the whole app when a service that was started as foreground is stopped before it became one. */
        @Volatile private var promoted=false
        internal fun start(context:Context,id:String){
            active=id
            promoted=false
            try{context.startForegroundService(Intent(context,ChatForegroundService::class.java).setAction(START).putExtra("id",id))}
            catch(e:Exception){if(active==id)active=null}
        }
        internal fun finish(context:Context,id:String){
            if(active!=id)return
            active=null
            // A turn that ended before the service started is ended by onStartCommand, once it is in the foreground.
            if(promoted)context.stopService(Intent(context,ChatForegroundService::class.java))
        }
    }
    private var lease:String?=null
    private var wake:android.os.PowerManager.WakeLock?=null
    override fun onBind(intent:Intent?):IBinder?=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        val requested=intent?.getStringExtra("id")
        if(intent?.action==STOP){
            if(requested!=null&&active==requested){
                ChatRuntimeOwner.model(application).stop()
                stopSelf(startId)
            } else if(active==null)stopSelf(startId)
            return START_NOT_STICKY
        }
        val id=active?:requested?:run{stopSelf(startId);return START_NOT_STICKY}
        try{
            UnifiedNotificationEngine.ensureChannel(this,CHANNEL,"Aksara · Chat",NotificationManager.IMPORTANCE_LOW)
            val open=PendingIntent.getActivity(this,ID,Intent(this,MainActivity::class.java).addFlags(my.aksara.look.AksaraHome.KEEP),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val stop=PendingIntent.getService(this,id.hashCode(),Intent(this,ChatForegroundService::class.java).setAction(STOP).putExtra("id",id),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val chatState=ChatRuntimeOwner.model(application).state.value
            val startedAtWall=chatState.operationStartedElapsedMs?.let{started->
                System.currentTimeMillis()-(AksaraMonotonicClock.nowMillis()-started).coerceAtLeast(0L)
            }
            val activityStatus=(ThoughtState.of(chatState.responsePhase)?.label(true)?:ChatResponseLifecycle.label(chatState.responsePhase,english=true)).ifBlank{"Working"}
            val notification=UnifiedNotificationEngine.build(this,CHANNEL,my.aksara.nativeapp.R.drawable.aksara_runtime_status,
                "Aksara · Cortex",activityStatus,
                identity=UnifiedNotificationEngine.Identity.CORTEX,
                kind=UnifiedNotificationEngine.Kind.PROGRESS,ongoing=true,open=open,indeterminate=true,
                actions=listOf(UnifiedNotificationEngine.Action(my.aksara.nativeapp.R.drawable.aksara_vector_activity,"View Activity",open),
                    UnifiedNotificationEngine.Action(my.aksara.nativeapp.R.drawable.aksara_vector_stop,"Stop",stop)),immediate=true,
                startedAtWallTimeMillis=startedAtWall)
            startForeground(ID,notification,ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            promoted=true
            if(active==null){stopForeground(STOP_FOREGROUND_REMOVE);stopSelf(startId);return START_NOT_STICKY}
            lease=id
            if(wake?.isHeld==true)wake?.release()
            wake=(getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK,"Aksara:Chat").apply{setReferenceCounted(false);acquire(my.aksara.nativeapp.core.network.ChatTransportBudget.DIRECT_COLLECTION_TIMEOUT_MS)}
        }catch(_:Exception){stopSelf()}
        return START_NOT_STICKY
    }
    override fun onTimeout(startId:Int,fgsType:Int){if(lease==active)ChatRuntimeOwner.model(application).stop();stopForeground(STOP_FOREGROUND_REMOVE);stopSelf()}
    override fun onDestroy(){if(wake?.isHeld==true)wake?.release();wake=null;stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy()}
}
