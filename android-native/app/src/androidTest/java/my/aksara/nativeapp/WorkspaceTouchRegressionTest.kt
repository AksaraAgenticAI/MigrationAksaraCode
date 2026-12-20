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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

class WorkspaceTouchRegressionTest {
    @get:Rule val compose=createAndroidComposeRule<VisualTestActivity>()
    @Composable private fun GlassTestHost(saraVisible:Boolean=false,content: @Composable () -> Unit) {
        val haze=remember{HazeState()}
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(AksaraThemeState.background).hazeSource(haze)){
            androidx.compose.runtime.CompositionLocalProvider(LocalBackdrop provides haze) {
                if(saraVisible)SaraVisibleTestAppearance(content=content) else content()
            }
        }
    }
    @Test fun askesisDirectoryShowsVectorAndFreshInstallControlsInBothThemes(){
        val output=File(requireNotNull(compose.activity.getExternalFilesDir(null)), "askesis-ui-evidence")
        check(output.mkdirs()||output.isDirectory)
        var expanded by mutableStateOf("")
        var chatBusy by mutableStateOf(false)
        val download=hasText("Download") or hasText("Muat turun")
        val installedControl=hasText("Active") or hasText("Disable") or hasText("Aktif") or hasText("Nyahaktif")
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
            compose.onNodeWithText("On-Device LLM",useUnmergedTree=true).performTouchInput{click()}
            compose.waitUntil(timeoutMillis=10_000){
                compose.onAllNodes(download).fetchSemanticsNodes().size==1
            }
            compose.onNodeWithText("Askesis").assertIsDisplayed()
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
            compose.onNodeWithText("On-Device LLM",useUnmergedTree=true).assertIsDisplayed()
            compose.onNodeWithText("Askesis").assertDoesNotExist()
        }finally{
            compose.runOnUiThread { AksaraThemeState.set(originalTheme) }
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
        var clock=1_000L
        compose.setContent {
            GlassTestHost(saraVisible=true) {
                WorkspaceLiveActivity(false,chat=ChatState(loaded=true),forceVisible=true,showSaraAnchor=true,clockNow={clock},
                    onTasks={calls+="tasks"},onSchedule={calls+="schedule"},onActivity={calls+="activity"})
            }
        }
        val anchor=compose.onNodeWithTag("sara-shortcuts-anchor")
        val expected=listOf("file-text" to "tasks","clock" to "schedule","activity" to "activity")
        expected.forEach{(icon,route)->
            compose.runOnIdle{clock+=1_000L}
            anchor.performTouchInput{click()}
            compose.waitForIdle()
            compose.onNodeWithTag("sara-home-your_day",useUnmergedTree=true).performTouchInput{click()}
            compose.waitForIdle()
            compose.onNodeWithTag("sara-shortcut-$icon",useUnmergedTree=true).performTouchInput{click()}
            compose.waitForIdle()
            assertEquals(route,calls.last())
        }
        assertEquals(expected.map{it.second},calls)
    }
    @Test fun saraRapidRepeatedActionsAndTwentyHomeCyclesKeepOneMascot(){
        var clock=1_000L
        val visibility=mutableListOf<Boolean>()
        compose.setContent {
            GlassTestHost(saraVisible=true) {
                val owner=remember{SaraCharacterOwner()}
                CompositionLocalProvider(LocalSaraCharacterOwner provides owner){
                    WorkspaceLiveActivity(false,chat=ChatState(loaded=true),forceVisible=true,showSaraAnchor=true,
                        clockNow={clock},onShortcutsVisibilityChange={visibility.add(it)})
                    SaraCharacterLayer(owner,Modifier.fillMaxSize())
                }
            }
        }
        val device=androidx.test.uiautomator.UiDevice.getInstance(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation())
        val anchor=compose.onNodeWithTag("sara-shortcuts-anchor")
        val home=compose.onNodeWithTag("sara-home-your_day",useUnmergedTree=true)
        repeat(20){cycle->
            compose.runOnIdle{clock+=1_000L}
            if(cycle==0){
                val action=anchor.fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsActions.OnClick].action!!
                // Simulate a burst admitted before recomposition; the same handler must open only once.
                compose.runOnIdle{repeat(100){action.invoke()}}
            }else anchor.performTouchInput{click()}
            compose.waitUntil(5_000L){compose.onAllNodesWithTag("sara-home-your_day",useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty()}
            home.assertIsDisplayed()
            compose.onAllNodesWithContentDescription("Sara",useUnmergedTree=true).assertCountEquals(1)
            device.pressBack()
            compose.waitUntil(5_000L){compose.onAllNodesWithTag("sara-shortcuts-anchor").fetchSemanticsNodes().isNotEmpty()}
            anchor.assertIsDisplayed()
            compose.onAllNodesWithContentDescription("Sara",useUnmergedTree=true).assertCountEquals(1)
        }
        compose.runOnIdle{assertEquals(20,visibility.count{it})}
    }
    @Test fun saraManualHoldDragSurvivesIdleBlockAndCodeAndDocksDuringOperation(){
        var character:SaraCharacterOwner?=null
        var code by mutableStateOf(false)
        var active by mutableStateOf(false)
        compose.setContent {
            GlassTestHost(saraVisible=true) {
                val owner=remember{SaraCharacterOwner()}
                SideEffect{character=owner;owner.idleBlocked=true}
                CompositionLocalProvider(LocalSaraCharacterOwner provides owner,
                    my.aksara.nativeapp.core.design.LocalAksaraMotionBudget provides false){
                    WorkspaceLiveActivity(code,chat=ChatState(loaded=true),forceVisible=true,showSaraAnchor=true,
                        extra=if(active)listOf(WorkspaceActivity("Chat","Running native tools")) else emptyList())
                    SaraCharacterLayer(owner,Modifier.fillMaxSize())
                }
            }
        }
        compose.waitUntil(5_000L){character?.anchorInteractionEnabled==true}
        val sara=compose.onNodeWithContentDescription("Sara",useUnmergedTree=true)
        sara.assertIsDisplayed()
        val distance=with(compose.density){96.dp.toPx()}
        sara.performTouchInput{
            down(center)
            advanceEventTime(650)
            moveBy(androidx.compose.ui.geometry.Offset(0f,distance/2))
            advanceEventTime(80)
            moveBy(androidx.compose.ui.geometry.Offset(0f,distance/2))
            advanceEventTime(120)
            up()
        }
        compose.waitUntil(5_000L){character?.anchorDetached==true}
        compose.runOnIdle{code=true}
        compose.waitUntil(5_000L){character?.anchorInteractionEnabled==true}
        sara.assertIsDisplayed()
        compose.runOnIdle{active=true}
        compose.waitUntil(5_000L){character?.targetSurface()==SaraCharacterSurface.ISLAND&&character?.anchorInteractionEnabled==false}
        compose.onNodeWithContentDescription("Sara activity",useUnmergedTree=true).assertIsDisplayed()
        compose.runOnIdle{active=false}
        compose.waitUntil(5_000L){character?.targetSurface()==SaraCharacterSurface.ANCHOR&&character?.anchorInteractionEnabled==true}
        sara.assertIsDisplayed()
        compose.runOnIdle{assertTrue(character?.anchorDetached==true)}
    }
    @Test fun liveExecutionShowsFriendlyToolsAndLastDreamingRowWithoutFakeWaiting(){
        var chat by mutableStateOf(ChatState(busy=true,mode="gelap",responsePhase="streaming",
            operationStartedElapsedMs=AksaraMonotonicClock.nowMillis()-25000L,
            executionTools=linkedMapOf("mcp.scope" to "idle","mcp.public-exa.web_search_exa" to "returned"),
            dreamingExecutionStatus="queued"))
        compose.setContent {
            GlassTestHost {
                WorkspaceExecutionDialog(listOf(WorkspaceActivity("Ubuntu","Installing")),chat,onStop={},onClose={})
            }
        }
        // The clickable glass modal merges descendant semantics. Inspect each rendered row.
        fun label(text: String) = compose.onNodeWithText(text, useUnmergedTree = true)
        label("Generating response").assertIsDisplayed()
        label("Deep Reasoning").assertIsDisplayed()
        compose.onNodeWithTag("live-execution-timer", useUnmergedTree = true).assertIsDisplayed()
        label("Exa").assertIsDisplayed()
        label("Web search").assertIsDisplayed()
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
    }
    @Test fun dynamicIslandFitsShortStatusAndRetainsLongAmbientWidth(){
        var status by mutableStateOf<String?>("Working")
        val longStatus="A longer operation status that needs all the available workspace width without hiding its content"
        val ambient="A longer ambient message that retains the existing workspace width"
        compose.setContent {
            GlassTestHost {
                androidx.compose.foundation.layout.Box(Modifier.width(320.dp)){
                    CompositionLocalProvider(LocalWorkspaceAmbient provides ambient,
                        my.aksara.nativeapp.core.design.LocalAksaraMotionBudget provides false){
                        WorkspaceLiveActivity(false,forceVisible=true,showCharacter=false,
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
        assertTrue("Ambient keeps original full width",kotlin.math.abs(wide.width.value-296f)<1.5f)
        assertTrue("Compact status must not fill its slot",compact.width<wide.width)
        assertTrue("Compact capsule remains centered",kotlin.math.abs((compact.left+compact.right-wide.left-wide.right).value)<2f)
    }
    @Test fun dynamicIslandWrapsStatusWithoutClippingTimerOrStop(){
        val now=36_000_001L
        var stops=0
        compose.setContent {
            GlassTestHost {
            androidx.compose.foundation.layout.Box(Modifier.width(280.dp)){
                WorkspaceLiveActivity(false,chat=ChatState(loaded=true,busy=true),onStop={stops++},
                    extra=listOf(WorkspaceActivity("Chat","Sara Personal Assistant · Running native tools",UnifiedNotificationEngine.Identity.SARA,startedAtElapsedMs=1L)),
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
