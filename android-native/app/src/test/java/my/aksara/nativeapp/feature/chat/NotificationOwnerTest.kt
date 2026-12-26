package my.aksara.nativeapp.feature.chat

import org.junit.Assert.assertEquals
import org.junit.Test

class NotificationOwnerTest {
    @Test fun everyChannelStandsUnderTheAppThatRegisteredIt() {
        assertEquals("Aksara",notificationOwner("aksara_book_listening"))
        assertEquals("Stream",notificationOwner("newpipe"))
        assertEquals("Mochy",notificationOwner("mochy_playback"))
        assertEquals(OTHER_NOTIFICATIONS,notificationOwner("leakcanary"))
    }
}
