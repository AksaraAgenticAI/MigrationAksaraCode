package my.aksara.nativeapp

import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.os.SystemClock
import androidx.core.content.FileProvider
import androidx.test.uiautomator.By
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.sin
import my.aksara.nativeapp.feature.dashboard.DashboardModules
import my.aksara.nativeapp.feature.dashboard.moduleIntent
import org.junit.Assert.assertEquals
import org.junit.Test

/** What stays outside Mochy while it plays. */
class MusicNotificationTest {
    /**
     * A song goes into Mochy as a shared file, plays, and Mochy is left for the home screen. Its notification has to stay:
     * it is the only control outside Mochy, and the Dynamic Island reads what is playing from it.
     */
    @Test fun musicStaysOnTheNotificationAndTheIslandAfterMochyIsLeft()=AppOnScreen().use{app->
        val song=File(app.app.cacheDir,"writing-share/ujian.wav").apply{parentFile!!.mkdirs();writeBytes(tone(120))}
        val uri=FileProvider.getUriForFile(app.app,"${app.app.packageName}.autonomous.files",song)
        app.app.startActivity(moduleIntent(app.app,DashboardModules.MUSIC_ACTIVITY).setAction(Intent.ACTION_SEND).setType("audio/wav")
            .putExtra(Intent.EXTRA_STREAM,uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION))
        val notices=app.app.getSystemService(NotificationManager::class.java)
        fun notice()=notices.activeNotifications.firstOrNull{it.notification.channelId=="mochy_playback"}?.notification
        fun state()=notices.activeNotifications.joinToString("\n"){"${it.id} ${it.notification.channelId} ongoing=${it.isOngoing} ${it.notification.extras}"}+
            "\nenabled=${notices.areNotificationsEnabled()}\n"+app.shell("dumpsys activity services com.mochyy").take(6_000)+
            "\n"+app.shell("dumpsys media_session").take(4_000)+"\n"+app.shell("logcat -d -v brief *:W").takeLast(8_000)
        val answered=CountDownLatch(1)
        lateinit var browser:MediaBrowser
        app.main{
            browser=MediaBrowser(app.app,ComponentName(app.app,"com.mochyy.mochymusic.playback.MusicService"),object:MediaBrowser.ConnectionCallback(){
                override fun onConnected()=answered.countDown()
                override fun onConnectionFailed()=answered.countDown()
            },null)
            browser.connect()
        }
        val inTime=answered.await(60,TimeUnit.SECONDS)
        if(!inTime||!browser.isConnected)throw AssertionError("Mochy's service ${if(inTime)"refused the connection" else "does not answer"}\n${state()}")
        var found:String?=null
        app.until("the shared song is in Mochy's library",60_000,::state){
            val answer=CountDownLatch(1)
            app.main{
                browser.unsubscribe("song")
                browser.subscribe("song",object:MediaBrowser.SubscriptionCallback(){
                    override fun onChildrenLoaded(parent:String,children:MutableList<MediaBrowser.MediaItem>){found=children.firstOrNull{it.isPlayable}?.mediaId;answer.countDown()}
                    override fun onError(parent:String){answer.countDown()}
                })
            }
            answer.await(5,TimeUnit.SECONDS)
            found!=null
        }
        val player=app.main{MediaController(app.app,browser.sessionToken)}
        app.main{player.transportControls.playFromMediaId(found,null)}
        app.until("Mochy plays",60_000,::state){player.playbackState?.state==PlaybackState.STATE_PLAYING}
        app.main{browser.disconnect()}
        app.shell("input keyevent KEYCODE_HOME")
        SystemClock.sleep(8_000)
        assertEquals("Mochy still plays\n${state()}",PlaybackState.STATE_PLAYING,player.playbackState?.state)
        app.until("the playback notification with its media session",20_000,::state){
            notice()?.extras?.containsKey(Notification.EXTRA_MEDIA_SESSION)==true
        }
        app.device.openNotification()
        SystemClock.sleep(2_000)
        app.shot("mochy-notification")
        app.shell("cmd statusbar collapse")
        app.open()
        app.until("the island shows what Mochy plays",30_000,::state){app.find(By.textContains("Playing"))!=null}
        app.shot("mochy-island")
        app.main{player.transportControls.pause()}
    }

    /** A quiet tone as a WAV file. */
    private fun tone(seconds:Int,rate:Int=8_000):ByteArray{
        val size=seconds*rate*2
        val out=ByteBuffer.allocate(44+size).order(ByteOrder.LITTLE_ENDIAN)
        out.put("RIFF".toByteArray()).putInt(36+size).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
            .putInt(rate).putInt(rate*2).putShort(2).putShort(16).put("data".toByteArray()).putInt(size)
        repeat(seconds*rate){out.putShort((sin(it*2*PI*440/rate)*3_000).toInt().toShort())}
        return out.array()
    }
}
