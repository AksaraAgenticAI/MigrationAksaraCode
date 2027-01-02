package my.aksara.nativeapp.feature.chat

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import java.io.File
import my.aksara.nativeapp.VisualTestActivity
import my.aksara.nativeapp.core.design.AksaraAppearanceController
import my.aksara.nativeapp.core.design.AksaraThemeState
import my.aksara.nativeapp.core.design.LocalAksaraAppearance
import my.aksara.nativeapp.core.design.LocalBackdrop
import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.core.storage.SessionMarks
import my.aksara.nativeapp.feature.core.WorkspaceDirectory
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
        if (overlay != "dashboard") {
            for (gone in listOf("Attachment", "Audio")) compose.onNodeWithText(gone).assertDoesNotExist()
            val menu = compose.onNodeWithTag("aksara-glass-modal").getUnclippedBoundsInRoot()
            val composer = compose.onNodeWithTag("composer-form", useUnmergedTree = true).getUnclippedBoundsInRoot()
            assertTrue("$overlay $look $menu stands on $composer", menu.bottom <= composer.top && composer.top - menu.bottom < 24.dp && menu.right - menu.left < 220.dp)
            assertTrue("$overlay $look $menu $composer", if (overlay == "attachments") menu.left - composer.left < 2.dp else composer.right - menu.right < 2.dp)
        }
        labels.map { compose.onNodeWithText(it).assertIsDisplayed().getUnclippedBoundsInRoot() }
    }

    @Test fun theSameRowsInTheApprovedOrderInEveryAppearance() {
        for (look in listOf("light", "dark", "default")) {
            val dashboard = rows("dashboard", look, listOf("Web Search", "Connector", "Pinned", "Chats")).map { it.top }
            assertEquals(dashboard.sorted(), dashboard)
            val attachment = rows("attachments", look, listOf("Camera", "Photos", "Documents", "Smart Clipboard"))
            val audio = rows("voice-menu", look, listOf("Voice Chat", "Voice Notes", "Listening Mode", "Live Translation"))
            val pitch = attachment.zipWithNext { a, b -> b.top - a.top } + audio.zipWithNext { a, b -> b.top - a.top }
            assertTrue("$look $pitch", pitch.all { it >= 48.dp && it - pitch.first() < 1.dp && pitch.first() - it < 1.dp })
            for ((a, b) in attachment.zip(audio)) assertTrue("$look $a $b", a.left < b.left && kotlin.math.abs((a.top - b.top).value) < 1f)
        }
    }

    /** The hardest edge between neighbouring pixels above the menu, where the directory's first cards stand. */
    private fun sharpness(): Int {
        val seen = checkNotNull(phone.uiAutomation.takeScreenshot()) { "no screenshot" }.copy(Bitmap.Config.ARGB_8888, false)
        val line = IntArray(seen.width)
        return (seen.height * 12 / 100 until seen.height * 30 / 100).maxOf { y ->
            seen.getPixels(line, 0, seen.width, 0, y, seen.width, 1)
            (1 until line.size).maxOf { kotlin.math.abs(android.graphics.Color.green(line[it]) - android.graphics.Color.green(line[it - 1])) }
        }
    }

    /** Owner, 2 January: the menu of an Explore card is in focus and everything behind it is blurred. */
    @Test fun theMenuOfAnExploreCardStandsOverABlurredPage() {
        for (look in listOf("light", "dark", "default")) {
            lateinit var appearance: AksaraAppearanceController
            phone.runOnMainSync { appearance = AksaraAppearanceController(phone.targetContext).apply { theme(look) } }
            ActivityScenario.launch(VisualTestActivity::class.java).use { screen ->
                screen.onActivity { it.setContent { CompositionLocalProvider(LocalAksaraAppearance provides appearance) {
                    val scene = remember { HazeState() }
                    Box(Modifier.fillMaxSize()) {
                        ChatWallpaper(Modifier.fillMaxSize().hazeSource(scene))
                        CompositionLocalProvider(LocalBackdrop provides scene) { WorkspaceDirectory(WorkspaceDestination.EXPLORE) }
                    }
                } } }
                fun there(tag: String) = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
                compose.waitUntil(20_000L) { there("dashboard-module-today") }
                SystemClock.sleep(3000)
                val before = sharpness()
                compose.onNodeWithTag("dashboard-module-today").performClick()
                compose.waitUntil(10_000L) { there("explore-option-today") }
                SystemClock.sleep(3000)
                keep("explore-menu-$look")
                val behind = sharpness()
                assertTrue("$look: $before, then $behind behind the menu", behind * 3 < before)
                compose.onNodeWithContentDescription("Back").performClick()
                compose.waitUntil(10_000L) { !there("explore-option-today") }
                SystemClock.sleep(3000)
                assertTrue("$look: the page is sharp again", sharpness() * 2 > before)
            }
        }
    }
}
