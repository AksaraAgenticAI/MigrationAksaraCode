package my.aksara.nativeapp

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.core.linux.*
import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.feature.chat.*
import my.aksara.nativeapp.feature.dashboard.*
import my.aksara.nativeapp.feature.core.WorkspaceDirectory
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

    @Composable private fun exploreDirectory(){
        val scene=remember{HazeState()}
        Box(Modifier.fillMaxSize()){
            ChatWallpaper(Modifier.fillMaxSize().hazeSource(scene))
            CompositionLocalProvider(LocalBackdrop provides scene){WorkspaceDirectory(WorkspaceDestination.EXPLORE)}
        }
    }

    @Test fun exploreShowsOnlyModulesThatCanOpen(){
        compose.setContent { exploreDirectory() }
        compose.onNodeWithText("Aksara Playground").assertIsDisplayed()
        val available=availableModules(DashboardModules.all){moduleResolves(compose.activity,it)}.distinctBy{it.category}
        for(module in available) {
            val card=compose.onNodeWithTag("dashboard-module-${module.id}")
            compose.onNodeWithTag("explore-grid").performScrollToNode(hasTestTag("dashboard-module-${module.id}"))
            card.assertIsDisplayed().assertHasClickAction()
        }
        compose.onNodeWithTag("dashboard-new-chat").assertDoesNotExist()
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
        val nav = compose.onNodeWithTag("workspace-nav-chat").getUnclippedBoundsInRoot()
        val list = compose.onNodeWithTag("messages").getUnclippedBoundsInRoot()
        val conversation = compose.onNodeWithTag("conversation").getUnclippedBoundsInRoot()
        val last = compose.onNodeWithTag("chat-message-m29").getUnclippedBoundsInRoot()
        assertTrue("the list reaches the bottom navigation: $list $nav", list.bottom >= nav.top - 2.dp)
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

    /** The chat list stays behind its fixed search and New Chat, without Explore cards. */
    @Test fun dashboardChatsPassBehindSearchAndNewChat() {
        compose.setContent { AksaraScreen(ChatState(loaded = true), initialOverlay = "dashboard") }
        compose.waitForIdle()
        val root = compose.onRoot().getUnclippedBoundsInRoot()
        val grid = compose.onNodeWithTag("dashboard-grid").getUnclippedBoundsInRoot()
        val search = compose.onNodeWithTag("dashboard-search").getUnclippedBoundsInRoot()
        assertTrue("$grid $root", grid.top <= 1.dp && grid.bottom >= root.bottom - 1.dp)
        val newChat=compose.onNodeWithTag("dashboard-new-chat").getUnclippedBoundsInRoot()
        assertTrue(compose.onNodeWithText("Chats").getUnclippedBoundsInRoot().bottom <= search.top)
        assertTrue(kotlin.math.abs((search.top-newChat.top).value)<1f)
        assertTrue(search.right <= newChat.left)
        compose.onNodeWithTag("dashboard-module-literature").assertDoesNotExist()
        compose.onNodeWithTag("dashboard-grid").performTouchInput { swipeUp(startY = height * .7f, endY = height * .5f, durationMillis = 600) }
        compose.waitForIdle()
        shot("edge-dashboard")
        compose.onNodeWithTag("dashboard-new-chat").assertIsDisplayed()
    }

    private fun shot(name: String) {
        val folder = java.io.File(compose.activity.getExternalFilesDir(null), "evidence").apply { mkdirs() }
        androidx.test.uiautomator.UiDevice.getInstance(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()).takeScreenshot(java.io.File(folder, "$name.png"))
    }

    /** Search Messages replaces the cards with the conversation, and a tap closes the Dashboard at that message. */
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

    @Test fun literatureRouteReturnsToExplore(){
        val navigation=WorkspaceNavigation{}
        compose.setContent { CompositionLocalProvider(LocalWorkspaceNavigation provides navigation) {
            exploreDirectory()
        }}
        val cards=availableModules(DashboardModules.all){moduleResolves(compose.activity,it)}.distinctBy{it.category}
        openExploreCard("literature",cards.indexOfFirst{it.id=="literature"})
        awaitExploreOption("literature")
        compose.onNodeWithText("Puisi Gaya Bebas").assertIsDisplayed()
        compose.onNodeWithTag("explore-option-literature").assertIsDisplayed().performClick()
        compose.runOnIdle{
            assertEquals(DashboardModules.LITERATURE_ROUTE,navigation.requestedPage)
            assertTrue(navigation.returnFromDirectory())
        }
    }

    @Test fun cortexExploreOpensExistingRoutes(){
        var page=0
        val navigation=WorkspaceNavigation{page=it}
        compose.setContent { CompositionLocalProvider(LocalWorkspaceNavigation provides navigation) {
            exploreDirectory()
        }}
        compose.onNodeWithText("Cortex Ubuntu LTS").performClick()
        for((index,module) in cortexDestinations.withIndex()){
            openExploreCard(module.id,index)
            awaitExploreOption(module.id)
            compose.onNodeWithTag("explore-option-${module.id}").performClick()
            compose.runOnIdle{
                assertEquals("route:"+module.route,navigation.requestedSlot)
                assertEquals(WorkspaceDestination.CODE.page,page)
                assertTrue(navigation.returnFromDirectory())
                assertEquals(WorkspaceDestination.EXPLORE.page,page)
            }
        }
    }

    /** Tutorial subjects remain in the Cortex Dashboard and retain their existing back stack. */
    @Test fun cortexDashboardOpensTutorials(){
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
        compose.onNodeWithTag("dashboard-module-cortex-projects").assertDoesNotExist()
        compose.waitUntil(5_000L){runCatching{grid.performScrollToNode(hasText("Getting Started"))}.isSuccess}
        // Plain documentation index; every topic survives grouping and has a clickable route.
        for(label in listOf("Getting Started","Introduction","Terminal","Development","GitHub","SSH","OpenCode","Projects","System","Packages","Storage","Troubleshooting")){
            grid.performScrollToNode(hasText(label))
            compose.onNodeWithText(label).assertIsDisplayed()
        }
        grid.performScrollToNode(hasText("Introduction"))
        compose.onNodeWithText("Introduction").performClick()
        compose.runOnIdle{assertEquals("Getting Started",dialogs.tutorialSubject)}
        opens("Tutorial Library")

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
        // Legacy direct Keyboard page closes without reopening a duplicate Settings root.
        compose.runOnIdle{dialogs.openFromHeader("Settings");dialogs.dialog="Settings:Keyboard";dialogs.closeDialog();assertEquals("",dialogs.dialog)}
    }

    @Test fun attachmentChoicesFitWithoutScrollingOnStandardScreen(){
        compose.setContent { AksaraScreen(ChatState(loaded=true),initialOverlay="attachments") }
        listOf("Camera","Photos","Documents","Smart Clipboard").forEach { label ->
            compose.onNodeWithText(label).assertIsDisplayed()
        }
        listOf("Connector","Web Search").forEach { compose.onNodeWithText(it).assertDoesNotExist() }
    }

    /** Web Search and Connector stand above the chats, and back from either leads to the Dashboard and its open chat. */
    @Test fun dashboardOpensConnectorAndWebSearchAndComesBack(){
        val chat=listOf(Message("a1","user","Resipi rendang"),Message("a2","assistant","Rendang perlukan kerisik."))
        val marks=my.aksara.nativeapp.core.storage.SessionMarks().withPinned("a1",true)
        compose.setContent { AksaraScreen(ChatState(loaded=true,messages=chat,sessionStarts=listOf("a1"),sessionMarks=marks),initialOverlay="dashboard") }
        fun top(text:String)=compose.onNodeWithText(text).assertIsDisplayed().getUnclippedBoundsInRoot().top
        val order=listOf("Web Search","Connector","Pinned","Chats").map(::top)
        assertEquals(order.sorted(),order)
        for(route in listOf("connectors","web-search-info")){
            compose.onNodeWithTag("dashboard-tool-$route").assertHasClickAction().performClick()
            compose.waitForIdle()
            if(route=="web-search-info")compose.onNodeWithText("Always available").assertIsDisplayed()
            compose.onNodeWithTag("dashboard-grid").assertDoesNotExist()
            compose.runOnUiThread{compose.activity.onBackPressedDispatcher.onBackPressed()}
            compose.waitUntil(5_000L){compose.onAllNodesWithTag("dashboard-grid").fetchSemanticsNodes().isNotEmpty()}
            compose.waitForIdle()
            compose.onNodeWithTag("dashboard-tool-$route").assertIsDisplayed()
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

    /** The edge-effect grid reaches behind fixed chrome. A semantic node being
     * "displayed" therefore does not mean its touch target is unobstructed.
     * Position the real item, verify it clears both fixed bars, then tap it. */
    private fun openExploreCard(id:String,index:Int){
        assertTrue("Missing Explore card $id",index>=0)
        val grid=compose.onNodeWithTag("explore-grid")
        val card=compose.onNodeWithTag("dashboard-module-$id")
        grid.performScrollToIndex(index)
        compose.waitForIdle()
        val selectors=compose.onNodeWithTag("dashboard-module-category-aksara").getUnclippedBoundsInRoot()
        val nav=compose.onNodeWithTag("workspace-nav-explore").getUnclippedBoundsInRoot()
        val bounds=card.assertIsDisplayed().assertHasClickAction().getUnclippedBoundsInRoot()
        assertTrue("$id must be below the fixed selector: $bounds / $selectors",bounds.top>=selectors.bottom)
        assertTrue("$id must be above the fixed navigation: $bounds / $nav",bounds.bottom<=nav.top)
        card.performTouchInput{click()}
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

    @Test fun cardHidesAmbientWithoutHidingWorkOrReplayingExpiredText(){
        val covered=mutableStateOf(false)
        val text=mutableStateOf<String?>("Ambient card test")
        val busy=mutableStateOf(false)
        var reserved=false
        compose.setContent {
            val scene=remember{HazeState()}
            Box(Modifier.fillMaxSize()){
                ChatWallpaper(Modifier.fillMaxSize().hazeSource(scene))
                CompositionLocalProvider(LocalBackdrop provides scene,LocalAksaraMotionBudget provides false,
                    LocalWorkspaceAmbient provides text.value){
                    WorkspaceLiveActivity(false,chat=ChatState(loaded=true,busy=busy.value,responsePhase="streaming",
                        operationStartedElapsedMs=100L),forceVisible=true,allowInteraction=!covered.value,
                        clockNow={1100L},onReserveSpaceChange={reserved=it})
                }
            }
        }
        val island=compose.onNodeWithTag("dynamic-island-surface")
        island.assertIsDisplayed()
        compose.runOnIdle{covered.value=true}
        island.assertDoesNotExist()
        compose.runOnIdle{assertTrue(!reserved);covered.value=false}
        island.assertIsDisplayed()
        compose.runOnIdle{covered.value=true;busy.value=true}
        island.assertIsDisplayed()
        compose.runOnIdle{assertTrue(reserved);text.value=null;busy.value=false}
        island.assertDoesNotExist()
        compose.runOnIdle{covered.value=false}
        island.assertDoesNotExist()
    }

    /** Same real header and activity presentation, before/during/after a request.
     * Reduced motion is used only for the geometry assertion, not to bypass any route or control. */
    @Test fun bisikHeaderKeepsTheWholeScreenCentreAndIslandIndependent(){
        val mascot=mutableStateOf<String?>(null)
        val busy=mutableStateOf(false)
        var reserved=false
        compose.setContent {
            val scene=remember{HazeState()}
            Box(Modifier.fillMaxSize()){
                ChatWallpaper(Modifier.fillMaxSize().hazeSource(scene))
                CompositionLocalProvider(LocalBackdrop provides scene,LocalAksaraMotionBudget provides false,
                    LocalWorkspaceBisik provides mascot){
                    Column(Modifier.fillMaxSize().padding(horizontal=12.dp)){
                        WorkspaceHeaderRow(Modifier.testTag("header-qa")){
                            WorkspaceHeaderIcon("menu","Dashboard",{})
                            Spacer(Modifier.weight(1f))
                            WorkspaceHeaderIcon("settings","Settings",{})
                        }
                        WorkspaceLiveActivity(false,chat=ChatState(loaded=true,busy=busy.value,responsePhase="streaming",
                            operationStartedElapsedMs=100L),onStop={busy.value=false},forceVisible=true,
                            clockNow={1100L},expandedByHost=false,onReserveSpaceChange={reserved=it},onBisikChange={mascot.value=it})
                    }
                }
            }
        }
        fun aligned(){
            val root=compose.onRoot().getUnclippedBoundsInRoot()
            val header=compose.onNodeWithTag("header-qa").getUnclippedBoundsInRoot()
            val bisik=compose.onNodeWithTag("bisik-header",useUnmergedTree=true).assertIsDisplayed().getUnclippedBoundsInRoot()
            val left=compose.onNodeWithContentDescription("Dashboard").assertHasClickAction().getUnclippedBoundsInRoot()
            val right=compose.onNodeWithContentDescription("Settings").assertHasClickAction().getUnclippedBoundsInRoot()
            val axis=(header.top+header.bottom)/2
            assertEquals(72f,(header.bottom-header.top).value,1f)
            assertEquals(64f,(bisik.right-bisik.left).value,1f);assertEquals(64f,(bisik.bottom-bisik.top).value,1f)
            assertEquals(((root.left+root.right)/2).value,((bisik.left+bisik.right)/2).value,1f)
            for(b in listOf(bisik,left,right))assertEquals(axis.value,((b.top+b.bottom)/2).value,1f)
            assertEquals(40f,(left.right-left.left).value,1f);assertEquals(40f,(right.right-right.left).value,1f)
            assertTrue(left.right<bisik.left&&right.left>bisik.right)
        }
        aligned()
        compose.onNodeWithTag("dynamic-island-surface").assertDoesNotExist()
        compose.runOnIdle{assertEquals("Idle",mascot.value);assertTrue(!reserved);busy.value=true}
        val island=compose.onNodeWithTag("dynamic-island-surface").assertIsDisplayed().getUnclippedBoundsInRoot()
        val header=compose.onNodeWithTag("header-qa").getUnclippedBoundsInRoot()
        assertTrue("island directly below the header: $header $island",island.top>=header.bottom-1.dp && island.top<=header.bottom+4.dp)
        aligned()
        compose.onNodeWithTag("dynamic-island-timer",useUnmergedTree=true).assertIsDisplayed()
        compose.runOnIdle{assertTrue(reserved);assertTrue(mascot.value!=null&&mascot.value!="Idle")}
        shot("bisik-header-active")
        compose.onNodeWithContentDescription("Stop operation").performClick()
        compose.onNodeWithTag("dynamic-island-surface").assertDoesNotExist()
        aligned()
        compose.runOnIdle{assertEquals("Idle",mascot.value);assertTrue(!reserved)}
        shot("bisik-header-idle")
    }

    /** The actual nested controls retain a visible pill distinct from the panel.
     * The owner-approved composer/nav tone must be unaffected. */
    @Test fun dashboardControlPillsAreDistinctFromTheirPanelInAllThemes(){
        val original=compose.runOnUiThread{AksaraThemeState.theme}
        try{
            compose.setContent {
                val scene=remember{HazeState()}
                Box(Modifier.fillMaxSize()){
                    ChatWallpaper(Modifier.fillMaxSize().hazeSource(scene))
                    CompositionLocalProvider(LocalBackdrop provides scene,LocalAksaraMotionBudget provides false){
                        Column(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                            AksaraGlassSurface(Modifier.fillMaxWidth().height(46.dp).testTag("composer-tone"),
                                radius=24.dp,role=LiquidGlassRole.Floating,border=Color.Transparent){}
                            WorkspaceBottomNavigation(WorkspaceDestination.CHAT,Modifier.testTag("nav-tone"))
                            AksaraGlassSurface(Modifier.fillMaxWidth().testTag("dashboard-panel-tone"),radius=24.dp,role=LiquidGlassRole.Modal,border=Color.Transparent){
                                Column(Modifier.padding(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                                    DashboardSearchPill("Search Messages",null,{},"chat-tone")
                                    DashboardSearchPill("Search Tutorials",null,{},"tutorial-tone")
                                    AksaraButton("New Chat",{},Modifier.fillMaxWidth().testTag("new-chat-tone"),icon="new-message",
                                        height=46.dp,radius=999.dp,dashboardControlSurface=true)
                                }
                            }
                        }
                    }
                }
            }
            fun pixel(tag:String):Int {
                val bitmap=compose.onNodeWithTag(tag).assertIsDisplayed().captureToImage().asAndroidBitmap()
                return bitmap.getPixel(if(tag=="nav-tone")bitmap.width/2 else bitmap.width/5,bitmap.height/2)
            }
            for(theme in listOf("light","dark","default")){
                compose.runOnUiThread{AksaraThemeState.set(theme)}
                compose.waitForIdle()
                fun distance(a:Int,b:Int)=listOf(0,8,16).maxOf{shift->
                    kotlin.math.abs(((a shr shift) and 255)-((b shr shift) and 255))
                }
                val panel=compose.onNodeWithTag("dashboard-panel-tone").captureToImage().asAndroidBitmap()
                val emptyPanel=panel.getPixel(panel.width/5,3)
                val controls=listOf("chat-tone","tutorial-tone","new-chat-tone")
                val reference=pixel("composer-tone")
                if(theme!="default"){
                    assertTrue("$theme composer/nav tone changed",distance(reference,pixel("nav-tone"))<=6)
                    for(tag in controls){
                        val actual=pixel(tag)
                        assertTrue("$theme $tag is invisible on panel: $emptyPanel / $actual",distance(emptyPanel,actual)>=10)
                        assertTrue("$theme $tag does not share the inset tone",distance(pixel("chat-tone"),actual)<=6)
                    }
                }else{
                    compose.runOnIdle{
                        assertEquals(AksaraGlassTokens.wallpaperOpticalTint,AksaraGlassTokens.floatingSurfaceTone)
                        assertTrue(AksaraGlassTokens.dashboardControlTone.alpha>0f)
                    }
                    for(tag in controls)assertTrue("Glass $tag has no distinct surface",distance(emptyPanel,pixel(tag))>=6)
                }
                compose.onNodeWithTag("nav-tone").assertIsDisplayed()
                shot("bisik-global-surface-$theme")
            }
        }finally{compose.runOnUiThread{AksaraThemeState.set(original)}}
    }

    /** Real category state controls the grid and each card exposes selected semantics.
     * The bottom pill follows WorkspaceNavigation without changing any target dimensions. */
    @Test fun navigationSelectionSurfacesInEveryAppearance(){
        val original=compose.runOnUiThread{AksaraThemeState.theme}
        try{
            val destination=mutableStateOf(WorkspaceDestination.EXPLORE)
            compose.setContent{
                val scene=remember{HazeState()}
                val navigation=remember{WorkspaceNavigation{page->destination.value=WorkspaceDestination.entries.first{it.page==page}}}
                Box(Modifier.fillMaxSize()){
                    ChatWallpaper(Modifier.fillMaxSize().hazeSource(scene))
                    CompositionLocalProvider(LocalBackdrop provides scene,LocalWorkspaceNavigation provides navigation,
                        LocalAksaraMotionBudget provides false){
                        if(destination.value==WorkspaceDestination.EXPLORE||destination.value==WorkspaceDestination.CORE)
                            WorkspaceDirectory(destination.value)
                        else Column(Modifier.fillMaxSize()){
                            Spacer(Modifier.weight(1f))
                            WorkspaceBottomNavigation(destination.value)
                        }
                    }
                }
            }
            fun card(id:String)=compose.onNodeWithTag("dashboard-module-category-$id")
            fun nav(id:WorkspaceDestination)=compose.onNodeWithTag("workspace-nav-"+id.label.lowercase())
            fun pixel(tag:String,x:Float,y:Float,unmerged:Boolean=false):Int {
                val bitmap=compose.onNodeWithTag(tag,useUnmergedTree=unmerged).captureToImage().asAndroidBitmap()
                return bitmap.getPixel((bitmap.width*x).toInt().coerceIn(0,bitmap.width-1),(bitmap.height*y).toInt().coerceIn(0,bitmap.height-1))
            }
            fun delta(a:Int,b:Int)=listOf(0,8,16).maxOf{shift->kotlin.math.abs(((a shr shift) and 255)-((b shr shift) and 255))}
            for(theme in listOf("light","dark","default")){
                compose.runOnUiThread{AksaraThemeState.set(theme);destination.value=WorkspaceDestination.EXPLORE}
                card("aksara").assertIsSelected();card("cortex").assertIsNotSelected()
                val before=pixel("dashboard-module-category-aksara",.83f,.53f)
                compose.onNodeWithTag("dashboard-module-music").assertExists()
                shot("navigation-$theme-playground")
                card("cortex").performClick().assertIsSelected();card("aksara").assertIsNotSelected()
                assertTrue("$theme category has no visible selection",delta(before,pixel("dashboard-module-category-aksara",.83f,.53f))>=6)
                compose.onNodeWithTag("dashboard-module-${cortexDestinations.first().id}").assertExists()
                shot("navigation-$theme-cortex")
                card("aksara").performClick().assertIsSelected()
                // Tap the actual navigation callback; the indicator is drawn inside the fixed nav surface.
                var chatPillPixel:Int?=null
                for(item in listOf(WorkspaceDestination.CHAT,WorkspaceDestination.CODE,WorkspaceDestination.CORE,WorkspaceDestination.EXPLORE)){
                    nav(item).performClick()
                    for(other in WorkspaceDestination.entries)
                        if(other==item)nav(other).assertIsSelected() else nav(other).assertIsNotSelected()
                    compose.onNodeWithTag("workspace-selected-pill",useUnmergedTree=true).assertExists()
                    if(item==WorkspaceDestination.CHAT)
                        chatPillPixel=pixel("workspace-selected-pill",.06f,.5f,true)
                    if(item==WorkspaceDestination.CODE)
                        assertTrue("$theme bottom pill not visually distinct after navigation",delta(checkNotNull(chatPillPixel),pixel("workspace-selected-pill",.06f,.5f,true))>=6)
                    val bounds=WorkspaceDestination.entries.map{nav(it).getUnclippedBoundsInRoot()}
                    assertTrue(bounds.all{(it.bottom-it.top).value>=56f})
                    // Every destination has equal-sized hit targets. Insets/parent page layout are preserved.
                    assertTrue(bounds.all{kotlin.math.abs(((it.right-it.left)-(bounds.first().right-bounds.first().left)).value)<=1f})
                    shot("navigation-$theme-${item.label.lowercase()}")
                }
            }
        }finally{compose.runOnUiThread{AksaraThemeState.set(original)}}
    }

    /** Every shortcut stays reachable and New Chat stays fixed in a short or enlarged window. */
    private fun reachable(height:Int,fontScale:Float){
        compose.setContent { CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density,fontScale)) {
            Box(Modifier.fillMaxWidth().height(height.dp)) { exploreDirectory() }
        }}
        for(id in listOf("philosophy","literature")) {
            val card=compose.onNodeWithTag("dashboard-module-$id")
            compose.onNodeWithTag("explore-grid").performScrollToNode(hasTestTag("dashboard-module-$id"))
            card.assertIsDisplayed().performSemanticsAction(SemanticsActions.OnClick){assertTrue(it())}
            awaitExploreOption(id)
            compose.onNodeWithContentDescription("Back").performClick()
            compose.waitUntil(8_000L){compose.onAllNodesWithTag("explore-option-$id").fetchSemanticsNodes().isEmpty()}
            card.assertIsDisplayed()
        }
        compose.onNodeWithTag("workspace-nav-explore").assertIsDisplayed()
    }
    @Test fun exploreRemainsReachableOnShortScreen()=reachable(480,1f)
    @Test fun exploreRemainsReachableInLandscapeWithLargeText()=reachable(360,1.3f)
}
