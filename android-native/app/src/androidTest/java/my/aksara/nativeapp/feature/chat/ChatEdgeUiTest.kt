package my.aksara.nativeapp.feature.chat

import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.VisualTestActivity
import my.aksara.nativeapp.core.design.liveWallpaperIds
import my.aksara.nativeapp.core.storage.Message
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class ChatEdgeUiTest {
    @get:Rule val compose = createAndroidComposeRule<VisualTestActivity>()

    @Test fun messagesPassBehindTheHeaderAndRestBelowIt() {
        val history = (0 until 30).map { Message("m$it", if (it % 2 == 0) "user" else "assistant", "Mesej $it", 1794117600000L) }
        compose.setContent { AksaraScreen(ChatState(messages = history, loaded = true), fixedTimestamp = 1794117600000L) }
        compose.waitForIdle()
        val header = compose.onNodeWithTag("topbar").assertIsDisplayed().getUnclippedBoundsInRoot()
        val list = compose.onNodeWithTag("messages").getUnclippedBoundsInRoot()
        val conversation = compose.onNodeWithTag("conversation").getUnclippedBoundsInRoot()
        assertTrue("the list reaches above the header: $list $header", list.top <= header.top && list.top <= 1.dp)
        assertTrue("the conversation keeps its place: $conversation $header", conversation.top >= header.bottom)
        for (index in listOf(1, 12)) {
            compose.onNodeWithTag("messages").performScrollToIndex(index)
            compose.waitForIdle()
            val message = compose.onNodeWithTag("chat-message-m${index - 1}").getUnclippedBoundsInRoot()
            assertTrue("a message that is scrolled to is not under the header: $message", message.top >= header.bottom)
        }
    }

    /** The phone's own compiler and its uniform sizes, which no source check can judge. */
    @Test fun everyShaderCompilesAndTakesItsScene() {
        assumeTrue(Build.VERSION.SDK_INT >= 33)
        RuntimeShader(ChatEdge.SHADER)
        for (id in liveWallpaperIds) {
            val scene = if (id == "live:rose_in_the_mist") MistScene() else KittenScene()
            scene.advance(12.0, null)
            val programs = LiveWallpaperShaders.source(id).map { RuntimeShader(it) }
            scene.paint(1080f, 2400f, .2f, -.1f) { program, _, _, _, _, uniforms -> uniforms(programs[program]) }
        }
    }
}
