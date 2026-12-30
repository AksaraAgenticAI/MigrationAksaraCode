package my.aksara.nativeapp

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import my.aksara.nativeapp.core.design.LocalBackdrop
import my.aksara.nativeapp.core.linux.*
import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.feature.chat.*
import my.aksara.nativeapp.feature.dashboard.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PortalLayoutTest {
    @get:Rule val compose=createAndroidComposeRule<VisualTestActivity>()
    @Test fun literatureOpensTheOriginalLibraryAndCloses(){
        compose.setContent { AksaraScreen(ChatState(loaded=true),initialOverlay="library") }
        compose.waitUntil(5_000L){compose.onAllNodesWithText("Tragedi Seseorang Mencintaimu").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithText("Tragedi Seseorang Mencintaimu").performClick()
        compose.waitUntil(5_000L){compose.onAllNodesWithText("TRAGEDI SESEORANG MENCINTAIMU").fetchSemanticsNodes().isNotEmpty()}
        // Back leaves the poem first, then the shelf.
        compose.activity.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitUntil(5_000L){compose.onAllNodesWithText("Explore Poems").fetchSemanticsNodes().isNotEmpty()}
        compose.activity.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitUntil(5_000L){compose.onAllNodesWithText("Puisi Gaya Bebas").fetchSemanticsNodes().isEmpty()}
    }

    /** A page that closes keeps its picture for a moment, but it is no longer there for a finger or a screen reader. */
    @Test fun settingsLeaveWithTheirMotionAndLetGoOfTheChat(){
        compose.setContent { AksaraScreen(ChatState(loaded=true)) }
        repeat(2){
            compose.onNodeWithContentDescription("Settings").performClick()
            compose.onNodeWithTag("aksara-glass-modal").assertIsDisplayed()
            compose.mainClock.autoAdvance=false
            compose.activity.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
            compose.mainClock.advanceTimeBy(64)
            compose.onNodeWithTag("aksara-glass-modal").assertDoesNotExist()
            compose.mainClock.autoAdvance=true
            compose.waitForIdle()
        }
        compose.onNodeWithContentDescription("Dashboard").performClick()
        compose.onNodeWithTag("dashboard-panel").assertIsDisplayed()
    }

    /** Glass asks where the scene lies in it. After the page has grown out of the gear, every answer is the same: life size. */
    @Test fun theGlassOfSettingsShowsTheSceneInItsOwnSize(){
        compose.setContent { AksaraScreen(ChatState(loaded=true)) }
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.waitForIdle()
        val card=compose.onNodeWithTag("aksara-glass-modal").fetchSemanticsNode().layoutInfo.coordinates
        repeat(3){
            val scene=Matrix();compose.runOnIdle{card.transformFrom(card.findRootCoordinates(),scene)}
            assertEquals(1f,scene[0,0],0f);assertEquals(1f,scene[1,1],0f)
        }
    }

    @Test fun gutenbergHasDiscoverAndDownloadedWithoutNetwork(){
        compose.setContent { AksaraScreen(ChatState(loaded=true),initialOverlay="gutenberg") }
        compose.onNodeWithText("Discover").assertExists()
        compose.onNodeWithText("Downloaded").performClick()
        compose.onNodeWithText("Project Gutenberg").assertExists()
    }

    @Test fun dashboardShowsOnlyModulesThatCanOpen(){
        compose.setContent { AksaraScreen(ChatState(loaded=true),initialOverlay="dashboard") }
        compose.onNodeWithText("Explore AKSARA").assertIsDisplayed()
        val available=availableModules(DashboardModules.all){moduleResolves(compose.activity,it)}.map{it.id}
        for(module in DashboardModules.all) {
            val card=compose.onNodeWithTag("dashboard-module-${module.id}")
            if(module.id !in available)card.assertDoesNotExist()
            else {
                compose.onNodeWithTag("dashboard-grid").performScrollToNode(hasTestTag("dashboard-module-${module.id}"))
                card.assertIsDisplayed().assertHasClickAction()
            }
        }
        compose.onNodeWithTag("dashboard-new-chat").assertIsDisplayed()
    }

    /** The list goes on behind the composer to the end of the screen, but its last message rests above the composer. */
    @Test fun messagesPassBehindTheComposerAndRestAboveIt() {
        val history = (0 until 30).map { Message("m$it", if (it % 2 == 0) "user" else "assistant", "Mesej $it", 1794117600000L) }
        compose.setContent { AksaraScreen(ChatState(messages = history, loaded = true), fixedTimestamp = 1794117600000L) }
        compose.waitForIdle()
        compose.onNodeWithTag("messages").performScrollToIndex(30)
        compose.waitForIdle()
        shot("edge-chat-end")
        val composer = compose.onNodeWithTag("composer-form").assertIsDisplayed().getUnclippedBoundsInRoot()
        val root = compose.onRoot().getUnclippedBoundsInRoot()
        val list = compose.onNodeWithTag("messages").getUnclippedBoundsInRoot()
        val conversation = compose.onNodeWithTag("conversation").getUnclippedBoundsInRoot()
        val last = compose.onNodeWithTag("chat-message-m29").getUnclippedBoundsInRoot()
        assertTrue("the list ends at the end of the screen: $list $root", list.bottom >= root.bottom - 2.dp)
        assertTrue("the conversation keeps its place: $conversation $composer", conversation.bottom <= composer.top)
        assertTrue("the last message rests above the composer: $last $composer", last.bottom <= composer.top)
        // By a finger: a list moved by a program goes back to the newest message, which it follows.
        compose.onNodeWithTag("messages").performTouchInput { swipeDown(startY = height * .4f, endY = height * .63f, durationMillis = 600) }
        compose.waitForIdle()
        shot("edge-chat-middle")
        val jump = compose.onNodeWithTag("chat-jump-latest").getUnclippedBoundsInRoot()
        val middle = compose.onRoot().getUnclippedBoundsInRoot().let { (it.left + it.right) / 2 }
        assertTrue("in the middle: $jump", ((jump.left + jump.right) / 2 - middle).value in -1f..1f && jump.bottom <= composer.top)
        compose.onNodeWithTag("chat-jump-latest").performClick()
        compose.waitUntil(5_000L) { compose.onAllNodesWithTag("chat-jump-latest").fetchSemanticsNodes().isEmpty() }
    }

    /** Market is a page of Crypto: its card opens it, Back returns to Crypto, and a pull at the top asks for new prices. */
    @Test fun marketOpensFromItsCardAndReturnsToCrypto() {
        compose.setContent { AksaraScreen(ChatState(loaded = true), initialOverlay = "crypto") }
        compose.onNodeWithTag("crypto-market-card").performScrollTo().performClick()
        compose.waitUntil(5_000L) { compose.onAllNodesWithText("Worldcoin").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("GRT · Not verified").assertExists()
        compose.onNodeWithTag("crypto-market-card").assertDoesNotExist()
        compose.onNodeWithTag("page-scroll").performTouchInput { swipeUp(startY = height * .7f, endY = height * .45f, durationMillis = 600) }
        compose.waitForIdle()
        shot("edge-market")
        NativeRuntimeBus.reset()
        // The gesture that brings the page back to its top does not refresh it; the next one does.
        compose.onNodeWithTag("page-scroll").performTouchInput { swipeDown(startY = height * .3f, endY = height * .8f, durationMillis = 600) }
        compose.waitForIdle()
        assertTrue(PageRefresh.MODULE !in NativeRuntimeBus.state.value.latest)
        compose.onNodeWithTag("page-scroll").performTouchInput { swipeDown(startY = height * .3f, endY = height * .8f, durationMillis = 600) }
        compose.waitUntil(5_000L) { PageRefresh.MODULE in NativeRuntimeBus.state.value.latest }
        compose.activity.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitUntil(5_000L) { compose.onAllNodesWithTag("crypto-market-card").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Worldcoin").assertDoesNotExist()
    }

    /** The cards go on behind the search pill and New Chat, and rest clear of both. */
    @Test fun dashboardCardsPassBehindSearchAndNewChat() {
        compose.setContent { AksaraScreen(ChatState(loaded = true), initialOverlay = "dashboard") }
        compose.waitForIdle()
        val root = compose.onRoot().getUnclippedBoundsInRoot()
        val grid = compose.onNodeWithTag("dashboard-grid").getUnclippedBoundsInRoot()
        val search = compose.onNodeWithTag("dashboard-search").getUnclippedBoundsInRoot()
        assertTrue("$grid $root", grid.top <= 1.dp && grid.bottom >= root.bottom - 1.dp)
        assertTrue(compose.onNodeWithText("Explore AKSARA").getUnclippedBoundsInRoot().top >= search.bottom)
        compose.onNodeWithTag("dashboard-grid").performTouchInput { swipeUp(startY = height * .7f, endY = height * .5f, durationMillis = 600) }
        compose.waitForIdle()
        shot("edge-dashboard")
        compose.onNodeWithTag("dashboard-new-chat").assertIsDisplayed()
    }

    private fun shot(name: String) {
        val folder = java.io.File(compose.activity.getExternalFilesDir(null), "evidence").apply { mkdirs() }
        androidx.test.uiautomator.UiDevice.getInstance(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()).takeScreenshot(java.io.File(folder, "$name.png"))
    }

    /** Search Chats replaces the cards with the conversation, and a tap closes the Dashboard at that message. */
    @Test fun searchChatsOpensTheConversationAtTheMessage(){
        val old=listOf(Message("a1","user","Resipi rendang"),Message("a2","assistant","Rendang perlukan kerisik."))
        val current=listOf(Message("b1","user","Cuaca esok"),Message("b2","assistant","Hujan petang."))
        val state=mutableStateOf(ChatState(loaded=true,messages=current,archive=old+current,sessionStarts=listOf("a1","b1")))
        compose.setContent { AksaraScreen(state.value,initialOverlay="dashboard",onRestoreSession={state.value=state.value.copy(messages=old)}) }
        compose.onNodeWithTag("dashboard-search").performClick()
        compose.onNodeWithTag("dashboard-search-field").performTextInput("kerisik")
        compose.waitUntil(5_000L){compose.onAllNodesWithTag("chat-search-hit").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithTag("dashboard-grid").assertDoesNotExist()
        compose.onNodeWithTag("chat-search-hit").performClick()
        compose.waitUntil(5_000L){compose.onAllNodesWithTag("chat-found").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithText("Rendang perlukan kerisik.").assertIsDisplayed()
    }

    @Test fun literatureOpenedFromTheDashboardReturnsThere(){
        compose.setContent { AksaraScreen(ChatState(loaded=true),initialOverlay="dashboard") }
        compose.onNodeWithTag("dashboard-grid").performScrollToNode(hasTestTag("dashboard-module-literature"))
        // Exercise the actual card's accessibility action after scrolling.
        // The overlapping fixed New Chat/search chrome is not the intended
        // touch target if the lazy-grid card is only partly exposed.
        compose.onNodeWithTag("dashboard-module-literature").assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.OnClick){assertTrue(it())}
        awaitExploreOption("literature")
        compose.onNodeWithText("Puisi Gaya Bebas").assertIsDisplayed()
        compose.onNodeWithTag("explore-option-literature").assertIsDisplayed().performClick()
        compose.waitUntil(5_000L){compose.onAllNodesWithText("Explore Poems").fetchSemanticsNodes().isNotEmpty()}
        compose.activity.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitUntil(5_000L){compose.onAllNodesWithTag("dashboard-panel").fetchSemanticsNodes().isNotEmpty()}
    }

    /** Every Hub card and tutorial subject opens its page, and closing that page returns to the Cortex Dashboard. */
    @Test fun cortexDashboardOpensTheHubAndTutorials(){
        val dialogs=CortexDialogState(compose.activity.getSharedPreferences("dashboard_fixture",0),mutableStateOf(""))
        dialogs.openFromHeader(CortexDialogState.DASHBOARD)
        compose.setContent {
            val scene=remember{HazeState()}
            Box(Modifier.fillMaxSize()) {
                ChatWallpaper(Modifier.fillMaxSize().hazeSource(scene))
                CompositionLocalProvider(LocalBackdrop provides scene) {
                    CortexDashboard(rememberLazyGridState(),dialogs.tutorialSearch,{dialogs.tutorialSearch=it},onClose={dialogs.closeDialog()},onOpen={dialogs.openFromDashboard(it)},
                        onTutorials={dialogs.openFromDashboard("Tutorial Library",it)})
                }
            }
        }
        fun opens(target:String){
            compose.runOnIdle{assertEquals(target,dialogs.dialog);dialogs.closeDialog();assertEquals(CortexDialogState.DASHBOARD,dialogs.dialog)}
        }
        val grid=compose.onNodeWithTag("cortex-dashboard-grid")
        for((id,target) in listOf("projects" to "Projects","backup" to "Backup","ssh" to "SSH","github" to "GitHub","ubuntu" to "Settings:Ubuntu","opencode" to "Settings:OpenCode","packages" to "Packages","doctor" to "Doctor","keyboard" to "Settings:Keyboard","storage" to "Storage")){
            grid.performScrollToNode(hasTestTag("dashboard-module-cortex-$id"))
            compose.onNodeWithTag("dashboard-module-cortex-$id").assertIsDisplayed().performClick()
            compose.waitUntil(8_000L){compose.onNodeWithTag("explore-option-cortex-$id").isDisplayed()}
            compose.onNodeWithTag("explore-option-cortex-$id").assertIsDisplayed().performClick()
            opens(target)
        }
        compose.waitUntil(5_000L){runCatching{grid.performScrollToNode(hasText("Terminal"))}.isSuccess}
        compose.onNodeWithText("Terminal").performClick()
        compose.runOnIdle{assertEquals("Terminal",dialogs.tutorialSubject)}
        opens("Tutorial Library")
        compose.onNodeWithTag("cortex-dashboard-search").performClick()
        compose.onNodeWithTag("cortex-dashboard-search-field").performTextInput("nano")
        compose.onNodeWithTag("tutorial-edit-file").performClick()
        compose.runOnIdle{assertEquals("edit-file",dialogs.tutorialSubject)}
        // The place a tutorial opens returns to that tutorial, and the Dashboard keeps the search.
        compose.runOnIdle{dialogs.openFromTutorial(CortexTutorialPlace.KEYBOARD);assertEquals("Settings:Keyboard",dialogs.dialog);dialogs.closeDialog()}
        opens("Tutorial Library")
        compose.onNodeWithTag("tutorial-edit-file").assertIsDisplayed()
        compose.onNodeWithTag("cortex-dashboard-search-close").performClick()
        compose.onNodeWithTag("cortex-dashboard-grid").assertIsDisplayed()
        // The same Keyboard page opened from Settings returns to Settings.
        compose.runOnIdle{dialogs.openFromHeader("Settings");dialogs.dialog="Settings:Keyboard";dialogs.closeDialog();assertEquals("Settings",dialogs.dialog)}
    }

    @Test fun attachmentChoicesFitWithoutScrollingOnStandardScreen(){
        compose.setContent { AksaraScreen(ChatState(loaded=true),initialOverlay="attachments") }
        listOf("Camera","Photos","Documents","Connector","Web Search","Smart Clipboard").forEach { label ->
            compose.onNodeWithText(label).assertIsDisplayed()
        }
    }

    /** Bubbles say who is speaking by their side and shape; an answer carries no name and no picture. */
    @Test fun chatMessagesHaveNoSigilAvatarOrSenderName(){
        val messages=listOf(Message("q","user","Soalan contoh"),Message("a","assistant","Jawapan contoh"))
        compose.setContent { AksaraScreen(ChatState(loaded=true,messages=messages)) }
        compose.onNodeWithText("Soalan contoh").assertIsDisplayed()
        compose.onNodeWithText("Jawapan contoh").assertIsDisplayed()
        compose.onAllNodesWithText("Aksara").assertCountEquals(0)
        compose.onAllNodesWithContentDescription("Aksara").assertCountEquals(0)
    }

    private fun awaitExploreOption(id:String){
        try {
            compose.waitUntil(8_000L){compose.onNodeWithTag("explore-option-$id").isDisplayed()}
            compose.onNodeWithTag("explore-option-$id").assertIsDisplayed().assertHasClickAction()
        }catch(e:AssertionError){
            shot("missing-explore-$id")
            throw AssertionError("Explore $id did not show its foreground row; "+compose.onRoot(useUnmergedTree=true).printToString(),e)
        }catch(e:ComposeTimeoutException){
            shot("missing-explore-$id")
            throw AssertionError("Explore $id did not show its foreground row; "+compose.onRoot(useUnmergedTree=true).printToString(),e)
        }
    }

    /** Every shortcut stays reachable and New Chat stays fixed in a short or enlarged window. */
    private fun reachable(height:Int,fontScale:Float){
        compose.setContent { CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density,fontScale)) {
            Box(Modifier.fillMaxWidth().height(height.dp)) { AksaraScreen(ChatState(loaded=true),initialOverlay="dashboard") }
        }}
        for(id in listOf("philosophy","literature")) {
            val card=compose.onNodeWithTag("dashboard-module-$id")
            compose.onNodeWithTag("dashboard-grid").performScrollToNode(hasTestTag("dashboard-module-$id"))
            card.assertIsDisplayed().performSemanticsAction(SemanticsActions.OnClick){assertTrue(it())}
            awaitExploreOption(id)
            compose.onNodeWithContentDescription("Back").performClick()
            compose.waitUntil(8_000L){compose.onAllNodesWithTag("explore-option-$id").fetchSemanticsNodes().isEmpty()}
            card.assertIsDisplayed()
        }
        compose.onNodeWithTag("dashboard-new-chat").assertIsDisplayed()
    }
    @Test fun dashboardRemainsReachableOnShortScreen()=reachable(480,1f)
    @Test fun dashboardRemainsReachableInLandscapeWithLargeText()=reachable(360,1.3f)
}
