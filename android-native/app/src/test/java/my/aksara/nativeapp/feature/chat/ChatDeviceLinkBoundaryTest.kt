package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test

class ChatDeviceLinkBoundaryTest {
    @Test fun commandClassificationIsNarrowAndCaseInsensitive() {
        for (command in listOf("/link", "/unlink", "/shared", "/remember", "/forget", "/remote")) {
            assertTrue(ChatDeviceLinkCommands.recognizes(command))
            assertTrue(ChatDeviceLinkCommands.recognizes("  " + command.uppercase(java.util.Locale.ROOT) + " argument"))
        }
        for (text in listOf("", "/remoteish", "/linker", "explain /link", "/umum", "hello")) {
            assertFalse(ChatDeviceLinkCommands.recognizes(text))
        }
    }
}
