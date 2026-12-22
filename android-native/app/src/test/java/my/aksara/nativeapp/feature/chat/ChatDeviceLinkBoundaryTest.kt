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

    @Test fun deviceLinkIsReportedAsUnavailableOnAGatewayWithoutIt() {
        assertFalse(DeviceLinkOrigin.supported("https://aksara-native-gateway.netlify.app"))
        assertFalse(DeviceLinkOrigin.supported("http://native-gateway--shaifulridhwan-penulispuisigayabebas.netlify.app"))
        assertTrue(DeviceLinkOrigin.supported("https://native-gateway--shaifulridhwan-penulispuisigayabebas.netlify.app"))
    }
}
