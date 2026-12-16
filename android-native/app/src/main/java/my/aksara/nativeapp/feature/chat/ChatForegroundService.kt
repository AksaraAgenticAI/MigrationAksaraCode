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
        internal fun start(context:Context,id:String){
            active=id
            try{context.startForegroundService(Intent(context,ChatForegroundService::class.java).setAction(START).putExtra("id",id))}
            catch(e:Exception){if(active==id)active=null}
        }
        internal fun finish(context:Context,id:String){
            if(active==id){active=null;context.stopService(Intent(context,ChatForegroundService::class.java))}
        }
    }
    private var lease:String?=null
    private var wake:android.os.PowerManager.WakeLock?=null
    override fun onBind(intent:Intent?):IBinder?=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        val id=intent?.getStringExtra("id")
        if(intent?.action==STOP){
            if(id!=null&&active==id){
                ChatRuntimeOwner.model(application).stop()
                stopSelf(startId)
            } else if(active==null)stopSelf(startId)
            return START_NOT_STICKY
        }
        if(id==null||id!=active){if(active==null)stopSelf(startId);return START_NOT_STICKY}
        try{
            UnifiedNotificationEngine.ensureChannel(this,CHANNEL,"Aksara AI · Chat",NotificationManager.IMPORTANCE_LOW)
            val open=PendingIntent.getActivity(this,ID,Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val stop=PendingIntent.getService(this,id.hashCode(),Intent(this,ChatForegroundService::class.java).setAction(STOP).putExtra("id",id),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val chatState=ChatRuntimeOwner.model(application).state.value
            val sara=chatState.saraTurn
            val startedAtWall=chatState.operationStartedElapsedMs?.let{started->
                System.currentTimeMillis()-(AksaraMonotonicClock.nowMillis()-started).coerceAtLeast(0L)
            }
            val cortex=my.aksara.nativeapp.BuildConfig.CORTEX_PREVIEW
            val activityStatus=ChatResponseLifecycle.label(chatState.responsePhase,english=true).ifBlank{"Working"}
            val notification=UnifiedNotificationEngine.build(this,CHANNEL,my.aksara.nativeapp.R.drawable.sara_notification_status,
                if(sara)"Sara" else if(cortex)"Sara · Cortex" else "Sara · Aksara",activityStatus,
                identity=if(sara)UnifiedNotificationEngine.Identity.SARA else if(cortex)UnifiedNotificationEngine.Identity.CORTEX else UnifiedNotificationEngine.Identity.AKSARA,
                kind=UnifiedNotificationEngine.Kind.PROGRESS,ongoing=true,open=open,indeterminate=true,
                actions=listOf(UnifiedNotificationEngine.Action(my.aksara.nativeapp.R.drawable.humanistic_activity,"View Activity",open),
                    UnifiedNotificationEngine.Action(my.aksara.nativeapp.R.drawable.humanistic_inkmask_stop,"Stop",stop)),immediate=true,
                startedAtWallTimeMillis=startedAtWall)
            startForeground(ID,notification,ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            lease=id
            if(wake?.isHeld==true)wake?.release()
            wake=(getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK,"Aksara:Chat").apply{setReferenceCounted(false);acquire(my.aksara.nativeapp.core.network.ChatTransportBudget.DIRECT_COLLECTION_TIMEOUT_MS)}
        }catch(_:Exception){stopSelf()}
        return START_NOT_STICKY
    }
    override fun onTimeout(startId:Int,fgsType:Int){if(lease==active)ChatRuntimeOwner.model(application).stop();stopForeground(STOP_FOREGROUND_REMOVE);stopSelf()}
    override fun onDestroy(){if(wake?.isHeld==true)wake?.release();wake=null;stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy()}
}
