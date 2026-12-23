package my.aksara.nativeapp

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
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
import org.junit.Rule
import org.junit.Test

class PortalLayoutTest {
    @get:Rule val compose=createAndroidComposeRule<VisualTestActivity>()
    /** The empty conversation behind a dialog offers some of the same destinations. */
    private fun inDialog(text:String)=compose.onNode(hasText(text) and hasAnyAncestor(hasTestTag("aksara-glass-modal")))

    @Test fun literatureOpensDirectoryAndOriginalLibrary(){
        compose.setContent { AksaraScreen(ChatState(loaded=true),initialOverlay="literature") }
        listOf("Puisi Gaya Bebas","Words of Wisdom","Project Gutenberg").forEach{inDialog(it).assertIsDisplayed()}
        inDialog("Puisi Gaya Bebas").performClick()
        compose.onNodeWithText("AMARAN: KAWASAN SASTERA DILINDUNGI").assertDoesNotExist()
        compose.onNodeWithText("PERMANENT READ-ONLY · ACCESS DENIED").assertDoesNotExist()
        compose.onNodeWithText("Library").assertExists()
        compose.waitUntil(5_000L){compose.onAllNodesWithText("TRAGEDI SESEORANG MENCINTAIMU").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithText("TRAGEDI SESEORANG MENCINTAIMU").assertExists()
    }

    @Test fun literaryLibraryCanBeClosed(){
        compose.setContent { AksaraScreen(ChatState(loaded=true),initialOverlay="literature") }
        listOf("Puisi Gaya Bebas","Words of Wisdom","Project Gutenberg").forEach{inDialog(it).assertIsDisplayed()}
        inDialog("Puisi Gaya Bebas").performClick()
        compose.onNodeWithText("Library").assertExists()
        compose.activity.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Library").assertDoesNotExist()
        inDialog("Project Gutenberg").assertIsDisplayed()
    }

    @Test fun gutenbergHasDiscoverAndDownloadedWithoutNetwork(){
        compose.setContent { AksaraScreen(ChatState(loaded=true),initialOverlay="literature") }
        compose.onNodeWithText("Project Gutenberg").performClick()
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

    @Test fun literatureOpenedFromTheDashboardReturnsThere(){
        compose.setContent { AksaraScreen(ChatState(loaded=true),initialOverlay="dashboard") }
        compose.onNodeWithTag("dashboard-grid").performScrollToNode(hasTestTag("dashboard-module-literature"))
        compose.onNodeWithTag("dashboard-module-literature").performClick()
        inDialog("Project Gutenberg").assertIsDisplayed()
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
                ChatWallpaper(Modifier.fillMaxSize().hazeSource(scene),ocean=true)
                CompositionLocalProvider(LocalBackdrop provides scene) {
                    CortexDashboard(rememberLazyGridState(),onClose={dialogs.closeDialog()},onOpen={dialogs.openFromDashboard(it)},
                        onTutorials={dialogs.openFromDashboard("Tutorial Library",it)})
                }
            }
        }
        fun opens(target:String){
            compose.runOnIdle{assertEquals(target,dialogs.dialog);dialogs.closeDialog();assertEquals(CortexDialogState.DASHBOARD,dialogs.dialog)}
        }
        val grid=compose.onNodeWithTag("cortex-dashboard-grid")
        for((id,target) in listOf("ssh" to "SSH","github" to "GitHub","packages" to "Packages","doctor" to "Doctor","keyboard" to "Settings:Keyboard","storage" to "Storage")){
            grid.performScrollToNode(hasTestTag("dashboard-module-cortex-$id"))
            compose.onNodeWithTag("dashboard-module-cortex-$id").assertIsDisplayed().performClick()
            opens(target)
        }
        for((label,_,page) in cortexHubShortcuts){
            grid.performScrollToNode(hasAnyDescendant(hasText(label)) or hasText(label))
            compose.onNodeWithText(label).performScrollTo().performClick()
            opens(page)
        }
        compose.waitUntil(5_000L){runCatching{grid.performScrollToNode(hasText("Linux Fundamentals"))}.isSuccess}
        compose.onNodeWithText("Linux Fundamentals").performClick()
        compose.runOnIdle{assertEquals("Linux Fundamentals",dialogs.tutorialSubject)}
        opens("Tutorial Library")
        compose.onNodeWithTag("cortex-dashboard-search").performClick()
        compose.runOnIdle{assertEquals("",dialogs.tutorialSubject)}
        opens("Tutorial Library")
        // The same Keyboard page opened from Settings returns to Settings.
        compose.runOnIdle{dialogs.openFromHeader("Settings");dialogs.dialog="Settings:Keyboard";dialogs.closeDialog();assertEquals("Settings",dialogs.dialog)}
    }

    @Test fun attachmentChoicesFitWithoutScrollingOnStandardScreen(){
        compose.setContent { AksaraScreen(ChatState(loaded=true),initialOverlay="attachments") }
        listOf("Camera Vision","Photos","Documents","Connector","Web Search","Shared Workspace","Smart Clipboard").forEach { label ->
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

    /** Every shortcut stays reachable and New Chat stays fixed in a short or enlarged window. */
    private fun reachable(height:Int,fontScale:Float){
        compose.setContent { CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density,fontScale)) {
            Box(Modifier.fillMaxWidth().height(height.dp)) { AksaraScreen(ChatState(loaded=true),initialOverlay="dashboard") }
        }}
        for(label in listOf("Words of Wisdom","Puisi Gaya Bebas","Beyond the Code")) {
            compose.onNodeWithTag("dashboard-grid").performScrollToNode(hasAnyDescendant(hasText(label)) or hasText(label))
            compose.onNode(hasText(label) and hasAnyAncestor(hasTestTag("dashboard-grid"))).performScrollTo().assertIsDisplayed()
        }
        compose.onNodeWithTag("dashboard-new-chat").assertIsDisplayed()
    }
    @Test fun dashboardRemainsReachableOnShortScreen()=reachable(480,1f)
    @Test fun dashboardRemainsReachableInLandscapeWithLargeText()=reachable(360,1.3f)
}
