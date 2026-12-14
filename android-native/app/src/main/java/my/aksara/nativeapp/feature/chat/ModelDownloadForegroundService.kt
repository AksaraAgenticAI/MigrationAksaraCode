package my.aksara.nativeapp.feature.chat

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import kotlinx.coroutines.*
import my.aksara.nativeapp.MainActivity
import my.aksara.nativeapp.R

/** A bounded Android lease for the existing model operation, never a second download owner. */
class ModelDownloadForegroundService:Service(){
    companion object {
        private const val CHANNEL="aksara_model_download"
        private const val ID=6113
        private const val CANCEL="my.aksara.nativeapp.MODEL_DOWNLOAD_CANCEL"
        internal fun start(context:Context){
            try{context.startForegroundService(Intent(context,ModelDownloadForegroundService::class.java))}
            catch(e:Exception){android.util.Log.w("AksaraModelDownload","Foreground lease unavailable",e)}
        }
        internal fun finish(context:Context){context.stopService(Intent(context,ModelDownloadForegroundService::class.java))}
    }
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var watcher:Job?=null
    override fun onBind(intent:Intent?):IBinder?=null
    private fun notification():Notification{
        val owner=LocalModelOperationOwner
        val amount=owner.progress.value
        val progress=amount?.takeIf{it.second>0}?.let{UnifiedNotificationEngine.Progress((it.first.toDouble()/it.second*100).toInt().coerceIn(0,100),100)}
        val label=if(owner.networkWaiting)"Waiting for network" else if(progress?.percent==100)"Verifying model" else "Downloading model"
        val open=PendingIntent.getActivity(this,ID,Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val cancel=PendingIntent.getService(this,ID+1,Intent(this,ModelDownloadForegroundService::class.java).setAction(CANCEL),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return UnifiedNotificationEngine.build(this,CHANNEL,R.drawable.sara_notification_status,"Sara",label+(progress?.let{" · "+it.percent+"%"}?:""),identity=UnifiedNotificationEngine.Identity.SARA,kind=UnifiedNotificationEngine.Kind.PROGRESS,progress=progress,indeterminate=progress==null,ongoing=true,open=open,actions=listOf(UnifiedNotificationEngine.Action(android.R.drawable.ic_menu_close_clear_cancel,"Cancel download",cancel)),immediate=true)
    }
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        if(intent?.action==CANCEL){LocalModelOperationOwner.cancel();stopSelf(startId);return START_NOT_STICKY}
        try{
            UnifiedNotificationEngine.ensureChannel(this,CHANNEL,"Sara · Model downloads",NotificationManager.IMPORTANCE_LOW)
            if(Build.VERSION.SDK_INT>=29)startForeground(ID,notification(),ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)else startForeground(ID,notification())
            watcher?.cancel()
            watcher=scope.launch{
                var previous=""
                while(LocalModelOperationOwner.operation=="Download"&&LocalModelOperationOwner.job!=null){
                    val state=LocalModelOperationOwner.progress.value.toString()+":"+LocalModelOperationOwner.networkWaiting
                    if(state!=previous){UnifiedNotificationEngine.notify(this@ModelDownloadForegroundService,ID,notification());previous=state}
                    delay(1000L)
                }
                stopSelf(startId)
            }
        }catch(e:Exception){android.util.Log.w("AksaraModelDownload","Foreground lease failed",e);stopSelf(startId)}
        return START_NOT_STICKY
    }
    override fun onTimeout(startId:Int,fgsType:Int){LocalModelOperationOwner.cancel();stopForeground(STOP_FOREGROUND_REMOVE);stopSelf(startId)}
    override fun onDestroy(){scope.cancel();stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy()}
}
