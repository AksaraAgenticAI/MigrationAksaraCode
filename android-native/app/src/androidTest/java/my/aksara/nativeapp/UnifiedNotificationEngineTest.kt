package my.aksara.nativeapp

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import my.aksara.nativeapp.feature.chat.UnifiedNotificationEngine
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UnifiedNotificationEngineTest {
    @Test fun appAndCortexShareNativeProgressPresentationAndKeepDistinctIdentity() {
        val context=ApplicationProvider.getApplicationContext<Context>()
        val channel="aksara_test_unified_notification"
        UnifiedNotificationEngine.ensureChannel(context,channel,"Test status",NotificationManager.IMPORTANCE_LOW)

        val app=UnifiedNotificationEngine.build(context,channel,R.drawable.aksara_icon_transparent,
            "Aksara","Planning the next step",identity=UnifiedNotificationEngine.Identity.AKSARA,
            kind=UnifiedNotificationEngine.Kind.PROGRESS,progress=UnifiedNotificationEngine.Progress(64,100),ongoing=true)
        assertEquals("Aksara",app.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals(64,app.extras.getInt(Notification.EXTRA_PROGRESS))
        assertEquals(100,app.extras.getInt(Notification.EXTRA_PROGRESS_MAX))
        assertEquals(Notification.COLOR_DEFAULT,app.color)
        assertEquals(R.drawable.aksara_runtime_status,app.smallIcon.resId)

        val timed=UnifiedNotificationEngine.build(context,channel,R.drawable.aksara_icon_transparent,
            "Aksara","Thinking",identity=UnifiedNotificationEngine.Identity.AKSARA,ongoing=true,
            startedAtWallTimeMillis=System.currentTimeMillis()-8_000L)
        assertTrue(timed.extras.getBoolean(Notification.EXTRA_SHOW_WHEN))
        assertTrue(timed.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))

        val cortex=UnifiedNotificationEngine.build(context,channel,R.drawable.aksara_runtime_status,
            "Cortex Runtime","Session active",identity=UnifiedNotificationEngine.Identity.CORTEX,
            kind=UnifiedNotificationEngine.Kind.PROGRESS,indeterminate=true,ongoing=true)
        assertTrue(cortex.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE))
        assertEquals(R.drawable.aksara_runtime_status,cortex.smallIcon.resId)
        assertEquals(Notification.COLOR_DEFAULT,cortex.color)
        assertNotNull(context.getSystemService(NotificationManager::class.java).getNotificationChannel(channel))
    }
}
