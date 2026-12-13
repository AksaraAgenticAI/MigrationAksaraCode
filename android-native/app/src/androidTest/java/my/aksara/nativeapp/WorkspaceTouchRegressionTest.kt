package my.aksara.nativeapp

import androidx.compose.runtime.*
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import my.aksara.nativeapp.feature.chat.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
            compose.onNodeWithText("Code").assertIsDisplayed()
            compose.onNodeWithText("Code").performTouchInput { click() }
            compose.onNodeWithText("Chat").assertIsDisplayed()
            compose.onNodeWithText("Chat").performTouchInput { click() }
            compose.onNodeWithContentDescription("Tulis mesej untuk Aksara A.I.").assertIsDisplayed()
        }
    }
    @Test fun dashboardMenuReopensTwentyTimesWithoutResettingChatSession(){
        compose.setContent { AksaraApp() }
        val device=androidx.test.uiautomator.UiDevice.getInstance(
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation())
        repeat(20){
            compose.onNodeWithContentDescription("Dashboard").performTouchInput{click()}
            compose.onNodeWithText("Dashboard").assertIsDisplayed()
            compose.waitForIdle()
            device.pressBack()
            compose.waitForIdle()
            compose.onNodeWithContentDescription("Dashboard").assertIsDisplayed()
            compose.onNodeWithContentDescription("Tulis mesej untuk Aksara A.I.").assertIsDisplayed()
        }
        compose.onNodeWithContentDescription("Search").performTouchInput{click()}
        compose.onNodeWithText("New Chat").performTouchInput{click()}
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Dashboard").performTouchInput{click()}
        compose.onNodeWithText("Dashboard").assertIsDisplayed()
    }
    @Test fun dashboardBackdropDismissalDoesNotLeaveAGestureShield(){
        compose.setContent { AksaraApp() }
        compose.onNodeWithContentDescription("Dashboard").performTouchInput{click()}
        compose.onNodeWithText("Dashboard").assertIsDisplayed()
        compose.onRoot().performTouchInput{click(androidx.compose.ui.geometry.Offset(2f,2f))}
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Tulis mesej untuk Aksara A.I.").assertIsDisplayed()
        compose.onNodeWithContentDescription("Dashboard").performTouchInput{click()}
        compose.onNodeWithText("Dashboard").assertIsDisplayed()
    }
    @Test fun rootWallpaperSurvivesOneHundredWorkspaceTransitions() {
        compose.setContent { AksaraApp() }
        val wallpaper=compose.onNodeWithTag("workspace-wallpaper",useUnmergedTree=true)
        val original=wallpaper.fetchSemanticsNode().id
        repeat(50) {
            compose.onNodeWithText("Code").performTouchInput { click() }
            compose.waitForIdle()
            assertEquals(original,wallpaper.fetchSemanticsNode().id)
            compose.onNodeWithText("Chat").performTouchInput { click() }
            compose.waitForIdle()
            assertEquals(original,wallpaper.fetchSemanticsNode().id)
        }
        compose.onNodeWithContentDescription("Tulis mesej untuk Aksara A.I.").assertIsDisplayed()
    }
    @Test fun sharedIslandPresentationSurvivesRouteAndModalChanges(){
        var code by mutableStateOf(false)
        var modal by mutableStateOf(false)
        compose.setContent {
            val haze=remember{dev.chrisbanes.haze.HazeState()}
            CompositionLocalProvider(my.aksara.nativeapp.core.design.LocalBackdrop provides haze,
                LocalWorkspaceAmbient provides "Persistent ambient fixture",LocalWorkspaceInlineActivity provides false){
                androidx.compose.foundation.layout.Column{
                    WorkspaceIslandSlot(code)
                    WorkspaceLiveActivity(code,forceVisible=true,allowInteraction=!modal)
                }
            }
        }
        val node=compose.onNodeWithText("Persistent ambient fixture")
        node.assertIsDisplayed()
        val id=node.fetchSemanticsNode().id
        compose.runOnIdle{code=true}
        node.assertIsDisplayed()
        assertEquals(id,node.fetchSemanticsNode().id)
        compose.runOnIdle{modal=true}
        node.assertIsDisplayed()
        assertEquals(id,node.fetchSemanticsNode().id)
    }
    @Test fun saraShortcutRoutesRemainDistinctAndReachTheirOwners(){
        val calls=mutableListOf<String>()
        compose.setContent {
            WorkspaceLiveActivity(false,chat=ChatState(loaded=true),forceVisible=true,showSaraAnchor=true,
                onResearch={calls+="research"},onTasks={calls+="tasks"},onSchedule={calls+="schedule"},onActivity={calls+="activity"})
        }
        val anchor=compose.onNodeWithContentDescription("Sara shortcuts")
        val expected=listOf("Research" to "research","Tasks" to "tasks","Schedule" to "schedule","Activity" to "activity")
        expected.forEach{(label,route)->
            anchor.performTouchInput{click()}
            compose.onNodeWithText(label).performTouchInput{click()}
            compose.waitForIdle()
            assertEquals(route,calls.last())
        }
        assertEquals(expected.map{it.second},calls)
    }
    @Test fun dynamicIslandStatusTimerAndStopKeepSingleLineGeometry(){
        val now=android.os.SystemClock.elapsedRealtime()
        compose.setContent {
            androidx.compose.foundation.layout.Box(Modifier.width(280.dp)){
                WorkspaceLiveActivity(false,chat=ChatState(loaded=true,busy=true),onStop={},
                    extra=listOf(WorkspaceActivity("Chat","Sara Personal Assistant · Running native tools",UnifiedNotificationEngine.Identity.SARA,startedAtElapsedMs=now-36_000_000L)),
                    forceVisible=true)
            }
        }
        val status=compose.onNodeWithText("Running native tools",useUnmergedTree=true)
        status.assertIsDisplayed()
        assertTrue("Status must stay on one line",status.fetchSemanticsNode().size.height<with(compose.density){30.dp.roundToPx()})
        val timer=compose.onNodeWithTag("dynamic-island-timer",useUnmergedTree=true)
        timer.assertIsDisplayed()
        assertTrue("Timer must stay on one line",timer.fetchSemanticsNode().size.height<with(compose.density){30.dp.roundToPx()})
        compose.onNodeWithContentDescription("Stop operation").assertIsDisplayed()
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
        compose.onNodeWithText("Code").performTouchInput { click() }
        compose.runOnIdle { assertEquals(2,page) }
        compose.onNodeWithContentDescription("Dashboard").performTouchInput { click() }
        compose.runOnIdle { assertEquals(1,today) }
        compose.onNodeWithText("Who am i").performTouchInput { click() }
        compose.runOnIdle { assertEquals(1,journeys) }
        compose.onNodeWithContentDescription("Tulis mesej untuk Aksara A.I.").performTouchInput { click() }
        compose.onNodeWithContentDescription("Tulis mesej untuk Aksara A.I.").assertIsFocused()
    }
}
