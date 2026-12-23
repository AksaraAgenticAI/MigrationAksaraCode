package my.aksara.nativeapp

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.feature.chat.*
import my.aksara.nativeapp.feature.dashboard.*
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
