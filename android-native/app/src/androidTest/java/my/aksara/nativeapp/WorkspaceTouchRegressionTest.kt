package my.aksara.nativeapp

import android.graphics.Bitmap
import android.graphics.drawable.VectorDrawable
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.background
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.runtime.Composable
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import my.aksara.nativeapp.core.design.AksaraThemeState
import my.aksara.nativeapp.core.design.LocalBackdrop
import my.aksara.nativeapp.feature.chat.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

class WorkspaceTouchRegressionTest {
    @get:Rule val compose=createAndroidComposeRule<VisualTestActivity>()
    @Composable private fun GlassTestHost(content: @Composable () -> Unit) {
        val haze=remember{HazeState()}
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(AksaraThemeState.background).hazeSource(haze)){
            androidx.compose.runtime.CompositionLocalProvider(LocalBackdrop provides haze) {
                content()
            }
        }
    }
    @Test fun askesisDirectoryShowsVectorAndFreshInstallControlsInBothThemes(){
        val output=File(requireNotNull(compose.activity.getExternalFilesDir(null)), "askesis-ui-evidence")
        check(output.mkdirs()||output.isDirectory)
        var expanded by mutableStateOf("")
        var chatBusy by mutableStateOf(false)
        val download=hasText("Download") or hasText("Muat turun")
        val installedControl=hasText("Manage") or hasText("Urus")
        val originalTheme=compose.runOnUiThread { AksaraThemeState.theme }
        try {
            compose.runOnUiThread { AksaraThemeState.set("light") }
            compose.setContent {
                GlassTestHost {
                    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().testTag("askesis-qa-screen")) {
                        AdaptiveAccessContent(ChatState(loaded=true,busy=chatBusy),onRefresh={},
                            expandedId=expanded,onExpandedChange={expanded=it},overviewScrollable=true)
                    }
                }
            }
            compose.onNodeWithText("Askesis",useUnmergedTree=true).performTouchInput{click()}
            compose.waitUntil(timeoutMillis=10_000){
                compose.onAllNodes(download).fetchSemanticsNodes().size==1
            }
            compose.onNodeWithText("Askesis").assertIsDisplayed()
            compose.onNodeWithText("E5-Small Retrieval").assertDoesNotExist()
            compose.onNodeWithText("Dreaming Memory").assertDoesNotExist()
            compose.onNodeWithText("135M Instruct").assertIsDisplayed()
            // Askesis is standalone, and Download alone says that it is not installed.
            compose.onAllNodesWithText("Hybrid Memory").assertCountEquals(0)
            compose.onAllNodesWithText("Not Installed").assertCountEquals(0)
            compose.onAllNodes(hasText("Qwen",substring=true)).assertCountEquals(0)
            compose.onAllNodes(installedControl).assertCountEquals(0)
            assertTrue("Askesis must use the packaged legacy VectorDrawable",
                compose.activity.getDrawable(R.drawable.adaptive_qwen) is VectorDrawable)
            for(theme in listOf("light","dark")){
                compose.runOnUiThread { AksaraThemeState.set(theme) }
                compose.onNode(download).assertIsDisplayed().assertIsEnabled()
                val image=compose.onNodeWithTag("askesis-qa-screen").captureToImage().asAndroidBitmap()
                File(output,"askesis-"+theme+".png").outputStream().use{
                    check(image.compress(Bitmap.CompressFormat.PNG,100,it))
                }
            }
            compose.runOnUiThread { chatBusy=true }
            compose.onNode(download).assertIsNotEnabled()
            compose.runOnUiThread { chatBusy=false; expanded="" }
            for(name in listOf("ILMU","YTL AI Labs","Aksara","Free Fallback","Askesis","On-Device LLM","E5-Small","Semantic Retrieval"))
                compose.onNodeWithText(name,useUnmergedTree=true).assertIsDisplayed()
            for(retired in listOf("Dreaming Memory","Agentic","E5-Small Retrieval"))
                compose.onNodeWithText(retired,useUnmergedTree=true).assertDoesNotExist()
            compose.onNodeWithText("E5-Small").performClick()
            val statusMatcher=hasText("Active") or hasText("On Demand") or hasText("Unavailable")
            compose.waitUntil(timeoutMillis=10_000){compose.onAllNodes(statusMatcher,useUnmergedTree=true).fetchSemanticsNodes().size==1}
            for(theme in listOf("light","dark")){
                compose.runOnUiThread { AksaraThemeState.set(theme) }
                val label=compose.onNodeWithText("E5-Small Retrieval",useUnmergedTree=true).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                val status=compose.onNode(statusMatcher,useUnmergedTree=true).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                assertTrue("E5 status belongs to the trailing edge",status.left>=label.right && kotlin.math.abs(status.center.y-label.center.y)<=3f)
                val image=compose.onNodeWithTag("askesis-qa-screen").captureToImage().asAndroidBitmap()
                File(output,"e5-"+theme+".png").outputStream().use{check(image.compress(Bitmap.CompressFormat.PNG,100,it))}
            }
            compose.onNodeWithText("Askesis").assertDoesNotExist()
            compose.onNode(download).assertDoesNotExist()

        }finally{
            compose.runOnUiThread { AksaraThemeState.set(originalTheme) }
        }
    }

    @Test fun byokRefreshIsOnlyInTheTrailingHeaderAndReloadsTheDirectory(){
        val byok=ByokCheck()
        val ilmu=IlmuCheck()
        val state=ChatState(loaded=true)
        val refresh=hasContentDescription("Refresh") or hasContentDescription("Muat Semula")
        compose.setContent {
            GlassTestHost {
                androidx.compose.foundation.layout.Column(Modifier.fillMaxSize()){
                    AksaraDialogHeader("BYOK",onBack={},closeModal=false,
                        onRefresh=adaptiveRefresh(AdaptiveMenuRoutes.BYOK,state,ilmu,{},byok))
                    AdaptiveAccessContent(state,onRefresh={},expandedId=AdaptiveMenuRoutes.BYOK,
                        onExpandedChange={},byok=byok)
                }
            }
        }
        compose.onAllNodes(refresh).assertCountEquals(1)
        val title=compose.onNodeWithText("BYOK").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val icon=compose.onNode(refresh).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("Refresh belongs to the right of the title",icon.left>=title.right)
        compose.onAllNodes(hasText("Refresh") or hasText("Muat Semula")).assertCountEquals(0)
        compose.onNode(refresh).performClick()
        compose.runOnIdle { assertEquals(1,byok.revision) }
        compose.waitUntil(timeoutMillis=10_000){
            compose.onAllNodesWithText("Anthropic Claude").fetchSemanticsNodes().size==1
        }
        compose.onNodeWithText("Anthropic Claude").assertIsDisplayed()
        compose.onAllNodes(refresh).assertCountEquals(1)
    }

    @Test fun leavingPageCannotInterceptBackForTheVisiblePage(){
        val leaving=my.aksara.nativeapp.core.design.FluidPages.Page("old","old",true)
        var currentBacks=0
        var leavingBacks=0
        compose.setContent {
            my.aksara.nativeapp.core.design.fluidityBackProgress(enabled=true,animated=false,pages=null){currentBacks++}
            CompositionLocalProvider(my.aksara.nativeapp.core.design.LocalFluidPage provides leaving){
                my.aksara.nativeapp.core.design.fluidityBackProgress(enabled=true,animated=false,pages=null){leavingBacks++}
            }
        }
        compose.runOnIdle{leaving.live=false}
        compose.waitForIdle()
        compose.runOnIdle{
            compose.activity.onBackPressedDispatcher.onBackPressed()
            assertEquals(1,currentBacks)
            assertEquals(0,leavingBacks)
            leaving.live=true
        }
        compose.waitForIdle()
        compose.runOnIdle{
            compose.activity.onBackPressedDispatcher.onBackPressed()
            assertEquals(1,currentBacks)
            assertEquals(1,leavingBacks)
        }
    }

    @Test fun dashboardMenuReopensTwentyTimesWithoutResettingChatSession(){
        compose.setContent { AksaraApp() }
        val device=androidx.test.uiautomator.UiDevice.getInstance(
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation())
        repeat(20){
            compose.onNodeWithContentDescription("Dashboard").performTouchInput{click()}
            compose.onNodeWithTag("dashboard-panel").assertIsDisplayed()
            compose.waitForIdle()
            device.pressBack()
            compose.waitForIdle()
            compose.onNodeWithContentDescription("Dashboard").assertIsDisplayed()
            compose.onNodeWithTag("input").assertIsDisplayed()
        }
        compose.onNodeWithContentDescription("Dashboard").performTouchInput{click()}
        compose.onNodeWithTag("dashboard-new-chat").performTouchInput{click()}
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Dashboard").performTouchInput{click()}
        compose.onNodeWithTag("dashboard-panel").assertIsDisplayed()
    }
    @Test fun dashboardBackdropDismissalDoesNotLeaveAGestureShield(){
        compose.setContent { AksaraApp() }
        compose.onNodeWithContentDescription("Dashboard").performTouchInput{click()}
        compose.onNodeWithTag("dashboard-panel").assertIsDisplayed()
        compose.onRoot().performTouchInput{click(androidx.compose.ui.geometry.Offset(right-2f,centerY))}
        compose.waitForIdle()
        compose.onNodeWithTag("input").assertIsDisplayed()
        compose.onNodeWithContentDescription("Dashboard").performTouchInput{click()}
        compose.onNodeWithTag("dashboard-panel").assertIsDisplayed()
    }
    @Test fun sharedIslandPresentationSurvivesRouteAndModalChanges(){
        var code by mutableStateOf(false)
        var modal by mutableStateOf(false)
        var ambient by mutableStateOf<String?>("Persistent ambient fixture")
        var reserved=false
        compose.setContent {
            val haze=remember{dev.chrisbanes.haze.HazeState()}
            CompositionLocalProvider(my.aksara.nativeapp.core.design.LocalBackdrop provides haze,
                LocalWorkspaceAmbient provides ambient,LocalWorkspaceInlineActivity provides false){
                androidx.compose.foundation.layout.Column{
                    WorkspaceIslandSlot(code)
                    WorkspaceLiveActivity(code,forceVisible=true,allowInteraction=!modal,onReserveSpaceChange={reserved=it})
                }
            }
        }
        val node=compose.onNodeWithText("Persistent ambient fixture")
        node.assertIsDisplayed()
        val id=node.fetchSemanticsNode().id
        compose.runOnIdle{code=true}
        node.assertIsDisplayed()
        assertEquals(id,node.fetchSemanticsNode().id)
        // Ambient is not work: a modal suppresses its frame, not its deadline.
        compose.runOnIdle{modal=true}
        node.assertDoesNotExist()
        compose.runOnIdle{assertFalse(reserved);modal=false}
        node.assertIsDisplayed()
        // Expiry while covered must not replay the retained message on dismissal.
        compose.runOnIdle{modal=true}
        node.assertDoesNotExist()
        compose.runOnIdle{ambient=null;modal=false}
        node.assertDoesNotExist()
    }
    @Test fun liveExecutionShowsFriendlyToolsAndLastDreamingRowWithoutFakeWaiting(){
        var chat by mutableStateOf(ChatState(busy=true,mode="gelap",responsePhase="streaming",
            operationStartedElapsedMs=AksaraMonotonicClock.nowMillis()-25000L,
            executionTools=linkedMapOf("mcp.scope" to "idle","mcp.public-exa.web_search_exa" to "returned"),
            executionSteps=listOf(ExecutionStep("connecting",false,1_000L,2_200L,StepOutcome.FAILED),
                ExecutionStep("mcp.public-exa.web_search_exa",true,2_200L,4_100L,StepOutcome.DONE),ExecutionStep("streaming",false,4_100L)),
            dreamingExecutionStatus="queued"))
        compose.setContent {
            GlassTestHost {
                WorkspaceLiveActivity(false,chat,onStop={},extra=listOf(WorkspaceActivity("Chat","Writing",startedAtElapsedMs=chat.operationStartedElapsedMs,thought=ThoughtState.WRITING),
                    WorkspaceActivity("Ubuntu","Installing")),forceVisible=true)
            }
        }
        // The clickable island merges descendant semantics. Inspect each rendered row.
        fun label(text: String) = compose.onNodeWithText(text, useUnmergedTree = true)
        label("Writing").assertIsDisplayed()
        compose.onNodeWithTag("thinking-orb-wave",useUnmergedTree=true).assertIsDisplayed()
        compose.onNodeWithTag("dynamic-island-second",useUnmergedTree=true).assertIsDisplayed()
        label("Generating response").assertDoesNotExist()
        val compact=compose.onNodeWithTag("dynamic-island-surface",useUnmergedTree=true).getUnclippedBoundsInRoot()
        compose.onNodeWithContentDescription("Aksara Dynamic Island").performClick()
        compose.waitForIdle()
        val grown=compose.onNodeWithTag("dynamic-island-surface",useUnmergedTree=true).getUnclippedBoundsInRoot()
        assertTrue("The same island grows in place",(grown.bottom-grown.top)>(compact.bottom-compact.top)&&(grown.right-grown.left)>(compact.right-compact.left)&&kotlin.math.abs((grown.top-compact.top).value)<1.5f)
        label("Generating response").assertIsDisplayed()
        label("Connecting to backend").assertIsDisplayed()
        label("Failed").assertIsDisplayed()
        label("1.2 s").assertIsDisplayed()
        label("Deep Reasoning").assertIsDisplayed()
        compose.onNodeWithTag("dynamic-island-timer", useUnmergedTree = true).assertIsDisplayed()
        label("Exa · Web search").assertIsDisplayed()
        label("mcp.scope").assertDoesNotExist()
        compose.onNodeWithText("Strategy:",substring=true,useUnmergedTree=true).assertDoesNotExist()
        compose.onNodeWithText("Effort:",substring=true,useUnmergedTree=true).assertDoesNotExist()
        label("Waiting").assertIsDisplayed()
        val ubuntu=label("Ubuntu").assertIsDisplayed().getUnclippedBoundsInRoot()
        val dreaming=label("Dreaming Memory").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("Dreaming must be last even with simultaneous operations",dreaming.top>=ubuntu.bottom)
        compose.runOnIdle{chat=chat.copy(responsePhase="dreaming_memory",dreamingExecutionStatus="running")}
        label("Processing").assertIsDisplayed()
        label("Waiting").assertDoesNotExist()
        compose.runOnIdle{chat=chat.copy(dreamingExecutionStatus=null)}
        label("Dreaming Memory").assertDoesNotExist()
        compose.onNodeWithContentDescription("Aksara Dynamic Island").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("dynamic-island-details",useUnmergedTree=true).assertDoesNotExist()
    }
    @Test fun dynamicIslandIsAsWideAsItsWords(){
        var status by mutableStateOf<String?>("Working")
        val longStatus="A longer operation status that needs all the available workspace width without hiding its content"
        var ambient by mutableStateOf("A longer ambient message that needs more than one line of this workspace")
        compose.setContent {
            GlassTestHost {
                androidx.compose.foundation.layout.Box(Modifier.width(320.dp)){
                    CompositionLocalProvider(LocalWorkspaceAmbient provides ambient,
                        my.aksara.nativeapp.core.design.LocalAksaraMotionBudget provides false){
                        WorkspaceLiveActivity(false,forceVisible=true,
                            extra=status?.let{listOf(WorkspaceActivity("Fixture",it))}.orEmpty())
                    }
                }
            }
        }
        val surface=compose.onNodeWithTag("dynamic-island-surface",useUnmergedTree=true)
        val compact=surface.getUnclippedBoundsInRoot()
        compose.onNodeWithText("Working",useUnmergedTree=true).assertIsDisplayed()
        compose.runOnIdle{status=longStatus}
        val long=surface.getUnclippedBoundsInRoot()
        assertTrue("Long status must be wider than short status",long.width>compact.width)
        compose.runOnIdle{status=null}
        compose.onNodeWithText(ambient,useUnmergedTree=true).assertIsDisplayed()
        val wide=surface.getUnclippedBoundsInRoot()
        assertTrue("A long ambient line takes the width there is",kotlin.math.abs(wide.width.value-296f)<1.5f)
        val longHeight=wide.bottom-wide.top
        compose.runOnIdle{ambient="Good morning"}
        compose.onNodeWithText("Good morning",useUnmergedTree=true).assertIsDisplayed()
        val short=surface.getUnclippedBoundsInRoot()
        assertTrue("A short ambient line is a short island: $short",short.width<wide.width*.6f)
        assertTrue("A short ambient line stays on one line",short.bottom-short.top<longHeight)
        assertTrue("A short ambient line is centred",kotlin.math.abs((short.left+short.right-wide.left-wide.right).value)<2f)
        assertTrue("Compact status must not fill its slot",compact.width<wide.width)
        assertTrue("Compact capsule remains centered",kotlin.math.abs((compact.left+compact.right-wide.left-wide.right).value)<2f)
    }
    @Test fun theIslandTurnsSongsAndMovesVideos(){
        val asked=mutableListOf<String>()
        var media by mutableStateOf(IslandMedia("Fixture video",playing=false,durationMs=100_000,positionMs=50_000,canNext=true,canSeek=true))
        val label="Stream"
        try{
            NativeRuntimeBus.media[label]=IslandMediaControls(null,{asked+="play"},{asked+="previous"},{asked+="next"},{asked+="$it"})
            compose.setContent{GlassTestHost{WorkspaceLiveActivity(false,forceVisible=true,
                extra=listOf(WorkspaceActivity(label,"Paused",UnifiedNotificationEngine.Identity.AKSARA,module="streaming",media=media)))}}
            val island=compose.onNodeWithContentDescription("Aksara Dynamic Island")
            island.performTouchInput{swipeLeft()}
            compose.runOnIdle{assertEquals("A swipe turns to the next one and does not open the island",listOf("next"),asked);asked.clear()}
            compose.onNodeWithTag("dynamic-island-details",useUnmergedTree=true).assertDoesNotExist()
            compose.runOnIdle{media=media.copy(canNext=false)}
            island.performTouchInput{swipeRight()}
            compose.runOnIdle{assertEquals("A single video goes ten seconds on",listOf("60000"),asked);asked.clear()}
            island.performClick()
            compose.onNodeWithContentDescription("Back 10 seconds").performClick()
            compose.runOnIdle{assertEquals(listOf("40000"),asked);asked.clear()}
            compose.onNodeWithTag("island-timeline",useUnmergedTree=true).performTouchInput{down(centerLeft);moveTo(center);moveTo(percentOffset(.8f,.5f));up()}
            compose.runOnIdle{assertEquals("The player moves once, when the finger lets go",1,asked.size)
                assertTrue("Near 80%: $asked",asked.single().toLong() in 75_000L..85_000L)}
        }finally{compose.runOnUiThread{NativeRuntimeBus.media.remove(label)}}
    }
    @Test fun theGrownIslandSaysItsOwnWorkOnce(){
        compose.setContent{GlassTestHost{WorkspaceLiveActivity(false,forceVisible=true,
            extra=listOf(WorkspaceActivity("Update","Downloading",UnifiedNotificationEngine.Identity.AKSARA,
                progress=UnifiedNotificationEngine.Progress(40,100),page="settings:Update")))}}
        compose.onNodeWithContentDescription("Aksara Dynamic Island").performClick()
        compose.onNodeWithTag("dynamic-island-details",useUnmergedTree=true).assertIsDisplayed()
        compose.onNodeWithText("Open Update",useUnmergedTree=true).assertIsDisplayed()
        compose.onAllNodesWithContentDescription("40% complete",useUnmergedTree=true).assertCountEquals(1)
    }
    @Test fun dynamicIslandWrapsStatusWithoutClippingTimerOrStop(){
        val now=36_000_001L
        var stops=0
        compose.setContent {
            GlassTestHost {
            androidx.compose.foundation.layout.Box(Modifier.width(280.dp)){
                WorkspaceLiveActivity(false,chat=ChatState(loaded=true,busy=true),onStop={stops++},
                    extra=listOf(WorkspaceActivity("Chat","Running native tools",UnifiedNotificationEngine.Identity.AKSARA,startedAtElapsedMs=1L)),
                    forceVisible=true,clockNow={now})
            }
            }
        }
        val status=compose.onNodeWithText("Running native tools",useUnmergedTree=true)
        status.assertIsDisplayed()
        val layouts = mutableListOf<TextLayoutResult>()
        status.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { getLayout ->
            assertTrue(getLayout(layouts))
        }
        val layout = layouts.single()
        assertTrue("Long status must wrap at 280dp", layout.lineCount > 1)
        assertTrue("Wrapped status must show every line", !layout.hasVisualOverflow)
        val timer=compose.onNodeWithTag("dynamic-island-timer",useUnmergedTree=true)
        timer.assertIsDisplayed()
        timer.assertTextEquals("10:00:00")
        assertTrue("Timer must stay on one line",timer.fetchSemanticsNode().size.height<with(compose.density){30.dp.roundToPx()})
        val stop = compose.onNodeWithContentDescription("Stop operation").assertIsDisplayed()
        val surface = compose.onNodeWithTag("dynamic-island-surface", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val textBounds = status.getUnclippedBoundsInRoot()
        val timerBounds = timer.getUnclippedBoundsInRoot()
        val stopBounds = stop.getUnclippedBoundsInRoot()
        assertTrue("Island must grow with the status", textBounds.top >= surface.top && textBounds.bottom <= surface.bottom)
        assertTrue("Status must clear the timer", textBounds.right <= timerBounds.left)
        assertTrue("Timer must clear Stop", timerBounds.right <= stopBounds.left)
        assertTrue("Stop must fit inside the Island", stopBounds.right <= surface.right)
        stop.performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, stops) }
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
