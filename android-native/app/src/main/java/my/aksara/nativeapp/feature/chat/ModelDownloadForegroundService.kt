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
        internal fun start(context:Context,lease:Long){
            try{context.startForegroundService(Intent(context,ModelDownloadForegroundService::class.java).putExtra("lease",lease))}
            catch(e:Exception){android.util.Log.w("AksaraModelDownload","Foreground lease unavailable",e)}
        }
    }
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var watcher:Job?=null
    private var currentLease=0L
    override fun onBind(intent:Intent?):IBinder?=null
    private fun notification(lease:Long):Notification{
        val owner=LocalModelOperationOwner
        val amount=owner.progress.value
        val progress=amount?.takeIf{it.second>0}?.let{UnifiedNotificationEngine.Progress((it.first.toDouble()/it.second*100).toInt().coerceIn(0,100),100)}
        val label=if(owner.networkWaiting)"Waiting for network" else if(progress?.percent==100)"Verifying model" else "Downloading model"
        val open=PendingIntent.getActivity(this,ID,Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val cancel=PendingIntent.getService(this,lease.hashCode(),Intent(this,ModelDownloadForegroundService::class.java).setAction(CANCEL).putExtra("lease",lease),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return UnifiedNotificationEngine.build(this,CHANNEL,R.drawable.sara_notification_status,"Sara",label+(progress?.let{" · "+it.percent+"%"}?:""),identity=UnifiedNotificationEngine.Identity.SARA,kind=UnifiedNotificationEngine.Kind.PROGRESS,progress=progress,indeterminate=progress==null,ongoing=true,open=open,actions=listOf(UnifiedNotificationEngine.Action(my.aksara.nativeapp.R.drawable.humanistic_inkmask_stop,"Cancel download",cancel)),immediate=true)
    }
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        val lease=intent?.getLongExtra("lease",0L)?:0L
        if(intent?.action==CANCEL){
            if(lease!=0L&&LocalModelOperationOwner.downloadLease==lease)LocalModelOperationOwner.cancel()
            if(LocalModelOperationOwner.downloadLease==0L)stopSelf()
            return START_NOT_STICKY
        }
        currentLease=lease
        try{
            UnifiedNotificationEngine.ensureChannel(this,CHANNEL,"Sara · Model downloads",NotificationManager.IMPORTANCE_LOW)
            if(Build.VERSION.SDK_INT>=29)startForeground(ID,notification(lease),ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)else startForeground(ID,notification(lease))
            watcher?.cancel()
            watcher=scope.launch{
                var previous=""
                while(lease!=0L&&LocalModelOperationOwner.downloadLease==lease&&LocalModelOperationOwner.operation=="Download"&&LocalModelOperationOwner.job!=null){
                    val state=LocalModelOperationOwner.progress.value.toString()+":"+LocalModelOperationOwner.networkWaiting
                    if(state!=previous){UnifiedNotificationEngine.notify(this@ModelDownloadForegroundService,ID,notification(lease));previous=state}
                    delay(1000L)
                }
                if(LocalModelOperationOwner.downloadLease==0L||LocalModelOperationOwner.downloadLease==lease)stopSelf()
            }
        }catch(e:Exception){android.util.Log.w("AksaraModelDownload","Foreground lease failed",e);stopSelf(startId)}
        return START_NOT_STICKY
    }
    override fun onTimeout(startId:Int,fgsType:Int){if(currentLease!=0L&&LocalModelOperationOwner.downloadLease==currentLease)LocalModelOperationOwner.cancel();stopForeground(STOP_FOREGROUND_REMOVE);stopSelf(startId)}
    override fun onDestroy(){scope.cancel();stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy()}
}
