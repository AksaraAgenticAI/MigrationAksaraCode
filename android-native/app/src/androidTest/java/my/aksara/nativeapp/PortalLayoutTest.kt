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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PortalLayoutTest {
    @get:Rule val compose=createAndroidComposeRule<VisualTestActivity>()
    /** The empty conversation behind a dialog offers some of the same destinations. */
    private fun inDialog(text:String)=compose.onNode(hasText(text) and hasAnyAncestor(hasTestTag("aksara-glass-modal")))

    @Test fun literatureOpensDirectoryAndOriginalLibrary(){
        compose.setContent { AksaraScreen(ChatState(loaded=true),initialOverlay="portal") }
        compose.onNodeWithText("Literature").performClick()
        listOf("Puisi Gaya Bebas","Words of Wisdom","Project Gutenberg").forEach{inDialog(it).assertIsDisplayed()}
        inDialog("Puisi Gaya Bebas").performClick()
        compose.onNodeWithText("AMARAN: KAWASAN SASTERA DILINDUNGI").assertDoesNotExist()
        compose.onNodeWithText("PERMANENT READ-ONLY · ACCESS DENIED").assertDoesNotExist()
        compose.onNodeWithText("Library").assertExists()
        compose.waitUntil(5_000L){compose.onAllNodesWithText("TRAGEDI SESEORANG MENCINTAIMU").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithText("TRAGEDI SESEORANG MENCINTAIMU").assertExists()
    }

    @Test fun literaryLibraryCanBeClosed(){
        compose.setContent { AksaraScreen(ChatState(loaded=true),initialOverlay="portal") }
        compose.onNodeWithText("Literature").performClick()
        listOf("Puisi Gaya Bebas","Words of Wisdom","Project Gutenberg").forEach{inDialog(it).assertIsDisplayed()}
        inDialog("Puisi Gaya Bebas").performClick()
        compose.onNodeWithText("Library").assertExists()
        compose.activity.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Library").assertDoesNotExist()
        inDialog("Project Gutenberg").assertIsDisplayed()
    }

    @Test fun gutenbergHasDiscoverAndDownloadedWithoutNetwork(){
        compose.setContent { AksaraScreen(ChatState(loaded=true),initialOverlay="portal") }
        compose.onNodeWithText("Literature").performClick()
        compose.onNodeWithText("Project Gutenberg").performClick()
        compose.onNodeWithText("Discover").assertExists()
        compose.onNodeWithText("Downloaded").performClick()
        compose.onNodeWithText("Project Gutenberg").assertExists()
    }

    private val hub=listOf("Browser","Literature","Generate Image","Generate Video")

    @Test fun hubOnlyShowsFourCurrentDestinations(){
        compose.setContent { AksaraScreen(ChatState(loaded=true),initialOverlay="portal") }
        hub.forEach { compose.onNodeWithText(it).assertIsDisplayed().assertHasClickAction() }
        listOf("Music Player","Video Editor","Radio").forEach { compose.onNodeWithText(it).assertDoesNotExist() }
    }

    @Test fun attachmentChoicesFitWithoutScrollingOnStandardScreen(){
        compose.setContent { AksaraScreen(ChatState(loaded=true),initialOverlay="attachments") }
        listOf("Camera Vision","Photos","Documents","Connector","Web Search","Smart Clipboard").forEach { label ->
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

    /** A row counts as reachable only when all of it lies inside the dialog, at once or after scrolling to it. */
    private fun reachable(overlay:String,labels:List<String>,height:Int,fontScale:Float){
        compose.setContent { CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density,fontScale)) {
            Box(Modifier.fillMaxWidth().height(height.dp)) { AksaraScreen(ChatState(loaded=true),initialOverlay=overlay) }
        }}
        val dialog=compose.onNodeWithTag("aksara-glass-modal").fetchSemanticsNode().boundsInRoot
        for(label in labels) {
            val row=compose.onNodeWithText(label)
            if(compose.onAllNodes(hasScrollAction() and hasAnyDescendant(hasText(label))).fetchSemanticsNodes().isNotEmpty()) row.performScrollTo()
            row.assertIsDisplayed()
            // Unclipped size and position: a row cut by the edge of the dialog would otherwise still count as shown.
            val node=row.fetchSemanticsNode()
            val bottom=node.positionInRoot.y+node.size.height
            assertTrue("$label ends at $bottom, the dialog at ${dialog.bottom} ($height dp, font $fontScale)",bottom<=dialog.bottom+1f)
        }
    }
    @Test fun fourHubDestinationsRemainReachableOnShortScreen()=reachable("portal",hub,360,1f)
    @Test fun fourHubDestinationsRemainReachableInLandscapeWithLargeText()=reachable("portal",hub,320,1.3f)
}
