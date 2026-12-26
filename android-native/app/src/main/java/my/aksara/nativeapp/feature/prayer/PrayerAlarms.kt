package my.aksara.nativeapp.feature.prayer

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.io.File
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.AksaraWidgetSnapshot
import my.aksara.nativeapp.NativeEntry
import my.aksara.nativeapp.WidgetPrayer
import my.aksara.nativeapp.core.design.backgroundUiLabel
import my.aksara.nativeapp.feature.chat.UnifiedNotificationEngine
import my.aksara.nativeapp.feature.today.TodayRepository

/** How one prayer is announced. [AZAN] plays the recording the person chose. */
internal enum class PrayerMode { AZAN, SOUND, SILENT, OFF }

internal data class PrayerChoice(val enabled:Boolean=false,val modes:List<PrayerMode> = List(WidgetPrayer.names.size){PrayerMode.SOUND},val early:Boolean=false) {
    fun with(index:Int,mode:PrayerMode)=copy(modes=modes.mapIndexed{i,old->if(i==index)mode else old})
}

/** One thing to announce: a prayer that begins, or the reminder [EARLY_MINUTES] before it. */
internal data class PrayerEvent(val index:Int,val at:ZonedDateTime,val early:Boolean)

/** The first event after [now]. Only days that JAKIM itself dated are used; no time is ever worked out here. */
internal fun nextPrayerEvent(timetable:WidgetPrayer,choice:PrayerChoice,now:ZonedDateTime):PrayerEvent? {
    if(!choice.enabled)return null
    val today=now.withZoneSameInstant(WidgetPrayer.malaysia).toLocalDate()
    return timetable.days.entries.filter{it.key>=today}.flatMap{(day,times)->
        times.flatMapIndexed{index,time->
            if(choice.modes[index]==PrayerMode.OFF)emptyList() else {
                val at=day.atTime(LocalTime.parse(time)).atZone(WidgetPrayer.malaysia)
                listOfNotNull(PrayerEvent(index,at,false),PrayerEvent(index,at.minusMinutes(EARLY_MINUTES),true).takeIf{choice.early})
            }
        }
    }.filter{it.at.isAfter(now)}.minByOrNull{it.at.toInstant()}
}
internal const val EARLY_MINUTES=10L

/**
 * Exactly one alarm waits at a time: the next event. It sets the one after it. JAKIM's timetable is kept for the days
 * it covers, so this works without a network, and it is fetched again before it runs out.
 */
internal object PrayerAlarms {
    private const val PREF="aksara_prayer_alarms"
    const val FIRE="my.aksara.nativeapp.PRAYER"
    private const val INDEX="index"
    private const val EARLY="early"
    private const val AT="at"
    private const val SOUND_CHANNEL="aksara_prayer_sound"
    private const val SILENT_CHANNEL="aksara_prayer_silent"
    private const val AZAN_CHANNEL="aksara_prayer_azan"
    const val NOTIFICATION=7420
    /** A phone that slept through a prayer says nothing about it long afterwards. */
    private const val LATE_MINUTES=20L
    private const val DAYS_LEFT=2L

    private fun prefs(context:Context)=context.getSharedPreferences(PREF,Context.MODE_PRIVATE)
    fun choice(context:Context):PrayerChoice {
        val p=prefs(context);val saved=p.getString("modes",null)?.split(",").orEmpty()
        return PrayerChoice(p.getBoolean("enabled",false),WidgetPrayer.names.indices.map{i->PrayerMode.entries.firstOrNull{it.name==saved.getOrNull(i)}?:PrayerMode.SOUND},p.getBoolean("early",false))
    }
    fun save(context:Context,choice:PrayerChoice) {
        prefs(context).edit().putBoolean("enabled",choice.enabled).putString("modes",choice.modes.joinToString(",")).putBoolean("early",choice.early).apply()
        schedule(context)
    }

    /** The recordings live in Aksara's own storage. Subuh has words of its own, so it has a recording of its own. */
    fun azan(context:Context,subuh:Boolean)=File(File(context.filesDir,"prayer"),if(subuh)"azan-subuh" else "azan")
    fun azanFor(context:Context,index:Int):File?=azan(context,index==0).takeIf{it.isFile}
    /** Copies the chosen file; true when Android can play it. */
    suspend fun importAzan(context:Context,uri:Uri,subuh:Boolean):Boolean=withContext(Dispatchers.IO){
        val target=azan(context,subuh);val part=File(target.path+".part")
        try{
            target.parentFile?.mkdirs()
            val copied=context.contentResolver.openInputStream(uri)?.use{input->part.outputStream().use{output->
                val buffer=ByteArray(64*1024);var total=0L
                while(true){val read=input.read(buffer);if(read<0)break;total+=read;if(total>MAX_AZAN)return@use false;output.write(buffer,0,read)}
                total>0
            }}==true
            copied&&playable(part)&&part.renameTo(target)
        }catch(e:CancellationException){throw e}
        catch(_:Exception){false}
        finally{part.delete()}
    }
    private const val MAX_AZAN=40L*1024*1024
    private fun playable(file:File):Boolean {
        val reader=android.media.MediaMetadataRetriever()
        return try{reader.setDataSource(file.path);reader.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)=="yes"}catch(_:RuntimeException){false}finally{reader.release()}
    }

    fun schedule(context:Context) {
        val app=context.applicationContext
        val alarms=app.getSystemService(AlarmManager::class.java)?:return
        val timetable=AksaraWidgetSnapshot.prayer(app);val choice=choice(app);val now=ZonedDateTime.now()
        val next=timetable?.let{nextPrayerEvent(it,choice,now)}
        if(next==null)alarms.cancel(pending(app,null))
        else{
            val at=next.at.toInstant().toEpochMilli();val fire=pending(app,next)
            // The permission is the app's own from Android 13; on 12 the person can take it back, and then it may be some minutes late.
            if(Build.VERSION.SDK_INT>=33||alarms.canScheduleExactAlarms())alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,fire)
            else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,fire)
        }
        val until=now.withZoneSameInstant(WidgetPrayer.malaysia).toLocalDate().plusDays(DAYS_LEFT)
        if(choice.enabled&&timetable?.days?.keys?.any{it>=until}!=true)PrayerRefreshWorker.start(app)
    }
    private fun pending(context:Context,event:PrayerEvent?):PendingIntent=PendingIntent.getBroadcast(context,71,Intent(context,PrayerReceiver::class.java).setAction(FIRE).apply{
        if(event!=null)putExtra(INDEX,event.index).putExtra(EARLY,event.early).putExtra(AT,event.at.toInstant().toEpochMilli())
    },PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    fun fired(context:Context,intent:Intent) {
        val index=intent.getIntExtra(INDEX,-1);val at=intent.getLongExtra(AT,0L)
        if(index !in WidgetPrayer.names.indices||Duration.ofMillis(System.currentTimeMillis()-at).toMinutes()>LATE_MINUTES)return
        val choice=choice(context)
        if(choice.enabled)announce(context,index,intent.getBooleanExtra(EARLY,false),choice.modes[index],java.time.Instant.ofEpochMilli(at).atZone(WidgetPrayer.malaysia))
    }
    /** What the person hears and sees at a prayer time. The test button uses this very same way. */
    fun announce(context:Context,index:Int,early:Boolean,mode:PrayerMode,at:ZonedDateTime) {
        if(mode==PrayerMode.OFF)return
        context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION)
        if(!early&&mode==PrayerMode.AZAN&&azanFor(context,index)!=null&&mayRing(context)&&AzanService.start(context,index,at.toInstant().toEpochMilli()))return
        val silent=mode==PrayerMode.SILENT
        UnifiedNotificationEngine.notify(context,NOTIFICATION,notification(context,index,early,at,if(silent)SILENT_CHANNEL else SOUND_CHANNEL,ringing=false))
    }
    /** The phone's own quiet comes first: silent, vibrate, Do Not Disturb or a call leaves only the notification. */
    private fun mayRing(context:Context):Boolean {
        val audio=context.getSystemService(AudioManager::class.java)?:return false
        val filter=context.getSystemService(NotificationManager::class.java)?.currentInterruptionFilter
        return audio.ringerMode==AudioManager.RINGER_MODE_NORMAL&&audio.mode==AudioManager.MODE_NORMAL&&(filter==NotificationManager.INTERRUPTION_FILTER_ALL||filter==NotificationManager.INTERRUPTION_FILTER_UNKNOWN)
    }
    fun azanNotification(context:Context,index:Int,at:ZonedDateTime,ringing:Boolean)=notification(context,index,false,at,AZAN_CHANNEL,ringing)
    private fun notification(context:Context,index:Int,early:Boolean,at:ZonedDateTime,channel:String,ringing:Boolean)=run{
        fun say(english:String,malay:String)=backgroundUiLabel(context,english,malay)
        UnifiedNotificationEngine.ensureChannel(context,channel,when(channel){
            SOUND_CHANNEL->say("Prayer time · sound","Waktu solat · bunyi");SILENT_CHANNEL->say("Prayer time · silent","Waktu solat · senyap")
            else->say("Prayer time · azan","Waktu solat · azan")
        },if(channel==SILENT_CHANNEL)NotificationManager.IMPORTANCE_LOW else NotificationManager.IMPORTANCE_HIGH,privateContent=false,sound=channel==SOUND_CHANNEL)
        val name=WidgetPrayer.names[index];val time="%d:%02d".format((at.hour+11)%12+1,at.minute)
        val zone=AksaraWidgetSnapshot.prayer(context)?.zone
        fun open(target:String,code:Int)=PendingIntent.getActivity(context,code,NativeEntry.intent(context,target),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        UnifiedNotificationEngine.build(context,channel,0,
            if(early)say("$name in $EARLY_MINUTES minutes","$name dalam $EARLY_MINUTES minit") else say("Time for $name","Masuk waktu $name"),
            listOfNotNull(if(early)time(at.plusMinutes(EARLY_MINUTES)) else time,zone?.let{say("zone ","zon ")+it}).joinToString(" · "),
            kind=UnifiedNotificationEngine.Kind.REMINDER,ongoing=ringing,open=open("prayer",72),privateContent=false,timeoutMs=if(ringing)null else 3*60*60_000L,
            actions=listOfNotNull(UnifiedNotificationEngine.Action(my.aksara.nativeapp.R.drawable.aksara_runtime_status,say("Qibla","Kiblat"),open("qibla",73)),
                if(ringing)UnifiedNotificationEngine.Action(my.aksara.nativeapp.R.drawable.aksara_vector_stop,say("Stop","Henti"),AzanService.stopIntent(context)) else null))
    }
    private fun time(at:ZonedDateTime)="%d:%02d".format((at.hour+11)%12+1,at.minute)
}

class PrayerReceiver:BroadcastReceiver(){
    override fun onReceive(context:Context,intent:Intent){
        if(intent.action==PrayerAlarms.FIRE)PrayerAlarms.fired(context,intent)
        // Also after a restart, an update or a changed clock: those are the times Android forgets or misplaces an alarm.
        PrayerAlarms.schedule(context)
    }
}

/** Fetches the next timetable once, when the stored one is about to end. Nothing repeats and no position is taken. */
class PrayerRefreshWorker(context:Context,params:WorkerParameters):CoroutineWorker(context,params){
    override suspend fun doWork():Result{
        val zone=AksaraWidgetSnapshot.manualZone(applicationContext)?:AksaraWidgetSnapshot.prayer(applicationContext)?.zone?:return Result.success()
        return try{
            val fetched=TodayRepository(applicationContext).prayerByZone(zone,force=true).value?:return Result.retry()
            AksaraWidgetSnapshot.publishPrayer(applicationContext,fetched)
            Result.success()
        }catch(e:CancellationException){throw e}
        catch(_:Exception){Result.retry()}
    }
    companion object{
        internal fun start(context:Context){
            val request=OneTimeWorkRequestBuilder<PrayerRefreshWorker>().setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
            runCatching{WorkManager.getInstance(context).enqueueUniqueWork("aksara-prayer-timetable",ExistingWorkPolicy.KEEP,request)}
        }
    }
}
