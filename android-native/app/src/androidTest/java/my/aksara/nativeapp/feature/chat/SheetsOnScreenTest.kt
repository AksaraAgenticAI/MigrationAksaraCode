package my.aksara.nativeapp.feature.chat

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import my.aksara.nativeapp.VisualTestActivity
import my.aksara.nativeapp.core.design.AksaraThemeState
import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.core.storage.SessionMarks
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** The Dashboard, Attachment and Audio in the real chat, on a screen as large as a phone's and in every appearance. */
class SheetsOnScreenTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val phone = InstrumentationRegistry.getInstrumentation()
    private val before = AksaraThemeState.theme
    private fun shell(line: String) = phone.uiAutomation.executeShellCommand(line).use { android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes() }

    @Before fun large() { shell("wm size 720x1560"); shell("wm density 320"); SystemClock.sleep(1500) }
    @After fun back() { phone.runOnMainSync { AksaraThemeState.set(before) }; shell("wm size reset"); shell("wm density reset"); SystemClock.sleep(1500) }

    private fun keep(name: String) = File(File(phone.targetContext.getExternalFilesDir(null), "evidence").apply { mkdirs() }, "sheet-$name.png").outputStream().use {
        checkNotNull(phone.uiAutomation.takeScreenshot()) { "no screenshot" }.compress(Bitmap.CompressFormat.PNG, 100, it)
    }

    /** Opens [overlay], keeps its picture and answers where each of [labels] stands. */
    private fun rows(overlay: String, look: String, labels: List<String>) = ActivityScenario.launch(VisualTestActivity::class.java).use { screen ->
        val first = listOf(Message("a1", "user", "Resipi rendang"), Message("a2", "assistant", "Rendang perlukan kerisik."))
        val second = listOf(Message("b1", "user", "Cuaca esok"), Message("b2", "assistant", "Hujan petang."))
        val state = ChatState(loaded = true, messages = second, archive = first + second, sessionStarts = listOf("a1", "b1"), sessionMarks = SessionMarks().withPinned("a1", true))
        screen.onActivity { AksaraThemeState.set(look); it.setContent { AksaraScreen(state, initialOverlay = overlay) } }
        compose.waitUntil(20_000L) { compose.onAllNodesWithText(labels.first()).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        SystemClock.sleep(1500)
        keep("$overlay-$look")
        for (gone in if (overlay == "dashboard") listOf("Camera", "Tools") else listOf("Connector", "Web Search", "Microphone", "Voice & Audio")) compose.onNodeWithText(gone).assertDoesNotExist()
        if (overlay == "voice-menu") compose.onNodeWithText("Audio").assertIsDisplayed()
        labels.map { compose.onNodeWithText(it).assertIsDisplayed().getUnclippedBoundsInRoot() }
    }

    @Test fun theSameRowsInTheApprovedOrderInEveryAppearance() {
        for (look in listOf("light", "dark", "default")) {
            val dashboard = rows("dashboard", look, listOf("Connector", "Web Search", "Pinned", "Chats")).map { it.top }
            assertEquals(dashboard.sorted(), dashboard)
            val attachment = rows("attachments", look, listOf("Camera", "Photos", "Documents", "Smart Clipboard"))
            val audio = rows("voice-menu", look, listOf("Voice Chat", "Voice Notes", "Listening Mode", "Live Translation"))
            val pitch = attachment.zipWithNext { a, b -> b.top - a.top } + audio.zipWithNext { a, b -> b.top - a.top }
            assertTrue("$look $pitch", pitch.all { it >= 48.dp && it - pitch.first() < 1.dp && pitch.first() - it < 1.dp })
            for ((a, b) in attachment.zip(audio)) assertTrue("$look $a $b", kotlin.math.abs((a.left - b.left).value) < 1f && kotlin.math.abs((a.top - b.top).value) < 1f)
        }
    }
}
