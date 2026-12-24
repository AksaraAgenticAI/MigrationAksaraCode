package my.aksara.nativeapp.feature.update

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import kotlinx.coroutines.*
import my.aksara.nativeapp.MainActivity
import my.aksara.nativeapp.R
import my.aksara.nativeapp.core.design.backgroundUiLabel
import my.aksara.nativeapp.feature.chat.UnifiedNotificationEngine

/** Keeps the process alive while [UpdateCenter] transfers, like ModelDownloadForegroundService does for models. It owns no work. */
class UpdateDownloadService:Service(){
    companion object {
        private const val CHANNEL="aksara_update"
        private const val ID=6114
        private const val CANCEL="my.aksara.nativeapp.UPDATE_CANCEL"
        internal fun start(context:Context){
            try{context.startForegroundService(Intent(context,UpdateDownloadService::class.java))}
            catch(e:Exception){android.util.Log.w("AksaraUpdate","Foreground lease unavailable",e)}
        }
    }
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var watcher:Job?=null
    override fun onBind(intent:Intent?):IBinder?=null
    private fun notification(state:UpdateState):Notification{
        val percent=(state as? UpdateState.Downloading)?.let{(it.fraction*100).toInt()}
        val label=if(percent!=null)backgroundUiLabel(this,"Downloading","Memuat turun")+" · $percent%" else backgroundUiLabel(this,"Verifying","Mengesahkan")
        val open=PendingIntent.getActivity(this,ID,Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val cancel=PendingIntent.getService(this,ID,Intent(this,UpdateDownloadService::class.java).setAction(CANCEL),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return UnifiedNotificationEngine.build(this,CHANNEL,R.drawable.aksara_runtime_status,"Update",label,identity=UnifiedNotificationEngine.Identity.AKSARA,kind=UnifiedNotificationEngine.Kind.PROGRESS,
            progress=percent?.let{UnifiedNotificationEngine.Progress(it,100)},indeterminate=percent==null,ongoing=true,open=open,
            actions=listOf(UnifiedNotificationEngine.Action(R.drawable.aksara_vector_stop,backgroundUiLabel(this,"Cancel","Batal"),cancel)),immediate=true)
    }
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        if(intent?.action==CANCEL){
            UpdateCenter.cancel()
            if(watcher==null)stopSelf()
            return START_NOT_STICKY
        }
        try{
            UnifiedNotificationEngine.ensureChannel(this,CHANNEL,"Aksara · Update",NotificationManager.IMPORTANCE_LOW)
            startForeground(ID,notification(UpdateCenter.state.value),ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            watcher?.cancel()
            watcher=scope.launch{
                var shown=""
                while(UpdateCenter.state.value.transferring){
                    val state=UpdateCenter.state.value
                    val key=if(state is UpdateState.Downloading)(state.fraction*100).toInt().toString() else "verify"
                    if(key!=shown){UnifiedNotificationEngine.notify(this@UpdateDownloadService,ID,notification(state));shown=key}
                    delay(1000L)
                }
                stopSelf()
            }
        }catch(e:Exception){android.util.Log.w("AksaraUpdate","Foreground lease failed",e);stopSelf(startId)}
        return START_NOT_STICKY
    }
    override fun onTimeout(startId:Int,fgsType:Int){UpdateCenter.cancel();stopForeground(STOP_FOREGROUND_REMOVE);stopSelf(startId)}
    override fun onDestroy(){scope.cancel();stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy()}
}
