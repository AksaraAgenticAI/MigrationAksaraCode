package my.aksara.nativeapp

import androidx.compose.runtime.*
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.matchParentSize
import androidx.compose.foundation.background
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.runtime.Composable
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import my.aksara.nativeapp.core.design.AksaraThemeState
import my.aksara.nativeapp.core.design.LocalBackdrop
import my.aksara.nativeapp.feature.chat.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class WorkspaceTouchRegressionTest {
    @get:Rule val compose=createAndroidComposeRule<VisualTestActivity>()
    @Composable private fun GlassTestHost(content:@Composable()->Unit){
        val haze=remember{HazeState()}
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()){
            androidx.compose.foundation.layout.Box(Modifier.matchParentSize().background(AksaraThemeState.background).hazeSource(haze))
            androidx.compose.runtime.CompositionLocalProvider(LocalBackdrop provides haze){content()}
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
            compose.onNodeWithTag("input").assertIsDisplayed()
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
        compose.onNodeWithTag("input").assertIsDisplayed()
        compose.onNodeWithContentDescription("Dashboard").performTouchInput{click()}
        compose.onNodeWithText("Dashboard").assertIsDisplayed()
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
            GlassTestHost {
                WorkspaceLiveActivity(false,chat=ChatState(loaded=true),forceVisible=true,showSaraAnchor=true,
                    onResearch={calls+="research"},onTasks={calls+="tasks"},onSchedule={calls+="schedule"},onActivity={calls+="activity"})
            }
        }
        val anchor=compose.onNodeWithTag("sara-shortcuts-anchor")
        val expected=listOf("research" to "research","file-text" to "tasks","clock" to "schedule","activity" to "activity")
        expected.forEach{(icon,route)->
            anchor.performTouchInput{click()}
            compose.waitForIdle()
            compose.onNodeWithTag("sara-shortcut-$icon").performTouchInput{click()}
            compose.waitForIdle()
            assertEquals(route,calls.last())
        }
        assertEquals(expected.map{it.second},calls)
    }
    @Test fun dynamicIslandStatusTimerAndStopKeepSingleLineGeometry(){
        val now=android.os.SystemClock.elapsedRealtime()
        compose.setContent {
            GlassTestHost {
            androidx.compose.foundation.layout.Box(Modifier.width(280.dp)){
                WorkspaceLiveActivity(false,chat=ChatState(loaded=true,busy=true),onStop={},
                    extra=listOf(WorkspaceActivity("Chat","Sara Personal Assistant · Running native tools",UnifiedNotificationEngine.Identity.SARA,startedAtElapsedMs=now-36_000_000L)),
                    forceVisible=true)
            }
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
}
