package my.aksara.nativeapp.core.media

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaButtonRouterTest {
    @Test fun `the play button returns to the service that last played`() =
        MediaButtonRouter.services.forEach { assertEquals(it, MediaButtonRouter.target(it, KeyEvent.KEYCODE_MEDIA_PLAY)) }

    @Test fun `nothing else is started`() {
        val mochy = MediaButtonRouter.services.first()
        assertNull(MediaButtonRouter.target(null, KeyEvent.KEYCODE_MEDIA_PLAY))
        assertNull(MediaButtonRouter.target("my.aksara.nativeapp.MainActivity", KeyEvent.KEYCODE_MEDIA_PLAY))
        assertNull(MediaButtonRouter.target(mochy, KeyEvent.KEYCODE_MEDIA_NEXT))
        assertNull(MediaButtonRouter.target(mochy, KeyEvent.KEYCODE_MEDIA_PAUSE))
    }
}
