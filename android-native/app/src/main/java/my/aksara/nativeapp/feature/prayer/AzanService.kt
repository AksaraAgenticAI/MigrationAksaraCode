package my.aksara.nativeapp.feature.prayer

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.IBinder
import android.os.PowerManager
import androidx.core.content.ContextCompat
import java.time.Instant
import java.time.ZonedDateTime
import my.aksara.nativeapp.WidgetPrayer

/** Plays the chosen azan once, also with the screen off, and leaves an ordinary notification behind. */
class AzanService:Service(){
    private var player:MediaPlayer?=null
    private var focus:AudioFocusRequest?=null
    private var index=0
    private var at:ZonedDateTime=ZonedDateTime.now()
    override fun onBind(intent:Intent?):IBinder?=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        if(intent?.action!=STOP){
            index=intent?.getIntExtra(INDEX,0)?.coerceIn(WidgetPrayer.names.indices)?:0
            at=Instant.ofEpochMilli(intent?.getLongExtra(AT,0L)?.takeIf{it>0}?:System.currentTimeMillis()).atZone(WidgetPrayer.malaysia)
        }
        // Android asks for this at every start, also at one that only stops.
        val shown=runCatching{startForeground(PrayerAlarms.NOTIFICATION,PrayerAlarms.azanNotification(this,index,at,ringing=true),ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)}.isSuccess
        if(!shown||intent?.action==STOP)finish() else play()
        return START_NOT_STICKY
    }
    private fun play(){
        release()
        val file=PrayerAlarms.azanFor(this,index)?:return finish()
        val audio=getSystemService(AudioManager::class.java)?:return finish()
        val sound=AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        // Mochy and videos pause for the azan and go on after it. A call takes the sound away for good.
        val request=AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(sound)
            .setOnAudioFocusChangeListener{change->if(change==AudioManager.AUDIOFOCUS_LOSS||change==AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)finish()}.build()
        if(audio.requestAudioFocus(request)!=AudioManager.AUDIOFOCUS_REQUEST_GRANTED)return finish()
        focus=request
        player=try{
            MediaPlayer().apply{
                setAudioAttributes(sound);setWakeMode(this@AzanService,PowerManager.PARTIAL_WAKE_LOCK)
                setOnCompletionListener{finish()};setOnErrorListener{_,_,_->finish();true};setOnPreparedListener{it.start()}
                setDataSource(file.path);prepareAsync()
            }
        }catch(_:Exception){null}
        if(player==null)finish()
    }
    private fun release(){
        player?.let{runCatching{it.stop()};it.release()};player=null
        focus?.let{getSystemService(AudioManager::class.java)?.abandonAudioFocusRequest(it)};focus=null
    }
    private fun finish(){
        release()
        stopForeground(STOP_FOREGROUND_REMOVE)
        my.aksara.nativeapp.feature.chat.UnifiedNotificationEngine.notify(this,PrayerAlarms.NOTIFICATION,PrayerAlarms.azanNotification(this,index,at,ringing=false))
        stopSelf()
    }
    override fun onDestroy(){release();super.onDestroy()}
    internal companion object{
        private const val STOP="stop"
        private const val INDEX="index"
        private const val AT="at"
        /** False when Android refuses a start now; the caller then shows the ordinary notification. */
        fun start(context:Context,index:Int,at:Long)=runCatching{ContextCompat.startForegroundService(context,Intent(context,AzanService::class.java).putExtra(INDEX,index).putExtra(AT,at))}.isSuccess
        fun stopIntent(context:Context):PendingIntent=PendingIntent.getService(context,74,Intent(context,AzanService::class.java).setAction(STOP),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
}
