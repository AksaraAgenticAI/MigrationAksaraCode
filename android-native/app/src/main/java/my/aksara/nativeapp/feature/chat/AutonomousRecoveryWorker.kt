package my.aksara.nativeapp.feature.chat

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.work.*
import java.util.UUID
import java.util.concurrent.TimeUnit
import my.aksara.nativeapp.MainActivity
import my.aksara.nativeapp.core.design.appText

/** Durable watchdog only. Android decides when this runs; it never launches agent work. */
class AutonomousRecoveryWorker(context:Context,params:WorkerParameters):CoroutineWorker(context,params){
    companion object {
        private const val CHANNEL="aksara_autonomous_recovery"
        private fun name(id:String)="aksara-autonomous-watch-"+id
        internal fun schedule(context:Context,id:String){
            require(UUID.fromString(id).toString()==id)
            val request=OneTimeWorkRequestBuilder<AutonomousRecoveryWorker>()
                .setInputData(workDataOf("id" to id))
                .setInitialDelay(15,TimeUnit.MINUTES)
                .setBackoffCriteria(BackoffPolicy.LINEAR,5,TimeUnit.MINUTES).build()
            WorkManager.getInstance(context).enqueueUniqueWork(name(id),ExistingWorkPolicy.KEEP,request)
        }
        internal fun cancel(context:Context,id:String){WorkManager.getInstance(context).cancelUniqueWork(name(id))}
    }
    override suspend fun doWork():Result{
        val id=inputData.getString("id")?:return Result.success()
        if(!runCatching{UUID.fromString(id).toString()==id}.getOrDefault(false))return Result.success()
        val context=applicationContext
        if(AutonomousMediaService.activeId()==id)return Result.retry()
        val state=AutonomousMediaService.receipt(context,id)
        if(state !in setOf("interrupted","recoverable","unknown","recovered"))return Result.success()
        val manager=context.getSystemService(NotificationManager::class.java)
        if(!manager.areNotificationsEnabled())return Result.success()
        UnifiedNotificationEngine.ensureChannel(context,CHANNEL,"Aksara Autonomous · Recovery",NotificationManager.IMPORTANCE_DEFAULT)
        val open=PendingIntent.getActivity(context,id.hashCode(),Intent(context,MainActivity::class.java).putExtra("autonomous_open_id",id).addFlags(my.aksara.look.AksaraHome.KEEP),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val resumable=AutonomousMediaService.continuation(context,id)!=null
        val text=if(state=="recovered")appText("The recovered result is ready. Open Aksara to see it.","Hasil pemulihan tersedia. Buka Aksara untuk akses artifak.") else if(resumable)"Task interrupted. Open Aksara to continue from the checkpoint." else "Task interrupted. Check the result or status before repeating it."
        UnifiedNotificationEngine.notify(context,id.hashCode(),UnifiedNotificationEngine.build(context,CHANNEL,my.aksara.nativeapp.R.drawable.aksara_runtime_status,
            "Aksara Autonomous · Recovery",text,identity=UnifiedNotificationEngine.Identity.CORTEX,
            kind=UnifiedNotificationEngine.Kind.RECOVERY,open=open))
        return Result.success()
    }
}
