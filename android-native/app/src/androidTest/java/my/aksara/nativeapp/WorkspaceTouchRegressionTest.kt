package my.aksara.nativeapp

import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import my.aksara.nativeapp.feature.chat.*
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class WorkspaceTouchRegressionTest {
    @get:Rule val compose=createAndroidComposeRule<VisualTestActivity>()
    @Test fun actualWorkspaceHostCanRoundTripThroughTodayAndLinux() {
        compose.setContent { AksaraApp() }
        val device=androidx.test.uiautomator.UiDevice.getInstance(
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation())
        repeat(2) {
            compose.onNodeWithContentDescription("Dashboard").performTouchInput { click() }
            compose.onNodeWithContentDescription("Aksara AI Tutorial").assertIsDisplayed()
            compose.onNodeWithText("Dashboard").assertIsDisplayed()
            device.pressBack()
            compose.onNodeWithText("Linux").assertIsDisplayed()
            compose.onNodeWithText("Linux").performTouchInput { click() }
            compose.onNodeWithText("Chat").assertIsDisplayed()
            compose.onNodeWithText("Chat").performTouchInput { click() }
            compose.onNodeWithContentDescription("Tulis mesej untuk Aksara A.I.").assertIsDisplayed()
        }
    }
    @Test fun rootWallpaperSurvivesOneHundredWorkspaceTransitions() {
        compose.setContent { AksaraApp() }
        val wallpaper=compose.onNodeWithTag("workspace-wallpaper",useUnmergedTree=true)
        val original=wallpaper.fetchSemanticsNode().id
        repeat(50) {
            compose.onNodeWithText("Linux").performTouchInput { click() }
            compose.waitForIdle()
            assertEquals(original,wallpaper.fetchSemanticsNode().id)
            compose.onNodeWithText("Chat").performTouchInput { click() }
            compose.waitForIdle()
            assertEquals(original,wallpaper.fetchSemanticsNode().id)
        }
        compose.onNodeWithContentDescription("Tulis mesej untuk Aksara A.I.").assertIsDisplayed()
    }
    @Test fun composerGrowsWithTypingAndShrinksWhenCleared() {
        compose.setContent { AksaraScreen(ChatState(loaded=true)) }
        val form=compose.onNodeWithTag("composer-form")
        val input=compose.onNodeWithTag("input")
        val initial=form.getUnclippedBoundsInRoot().let { it.bottom - it.top }
        input.performClick()
        input.performTextInput("A sentence that wraps on a narrow viewport. ".repeat(8))
        compose.waitForIdle()
        val expanded=form.getUnclippedBoundsInRoot().let { it.bottom - it.top }
        org.junit.Assert.assertTrue("Composer must grow for typed text",expanded>initial)
        org.junit.Assert.assertTrue("Composer must respect 164dp cap",expanded.value<=164.5f)
        input.performTextClearance()
        compose.waitForIdle()
        org.junit.Assert.assertTrue("Composer must shrink after clearing",form.getUnclippedBoundsInRoot().let { it.bottom - it.top }<expanded)
    }
    @Test fun workspaceHeaderAndComposerReceivePhysicalTaps() {
        var page by mutableIntStateOf(1)
        var journeys=0
        var today=0
        compose.setContent {
            val nav=remember { WorkspaceNavigation { page=it } }
            CompositionLocalProvider(LocalWorkspaceNavigation provides nav) {
                AksaraScreen(ChatState(loaded=true),onJourney={journeys++},onOpenToday={today++})
            }
        }
        compose.onNodeWithText("Linux").performTouchInput { click() }
        compose.runOnIdle { assertEquals(2,page) }
        compose.onNodeWithContentDescription("Dashboard").performTouchInput { click() }
        compose.runOnIdle { assertEquals(1,today) }
        compose.onNodeWithText("Who am i").performTouchInput { click() }
        compose.runOnIdle { assertEquals(1,journeys) }
        compose.onNodeWithContentDescription("Tulis mesej untuk Aksara A.I.").performTouchInput { click() }
        compose.onNodeWithContentDescription("Tulis mesej untuk Aksara A.I.").assertIsFocused()
    }
}
