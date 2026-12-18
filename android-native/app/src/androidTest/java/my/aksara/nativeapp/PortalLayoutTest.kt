package my.aksara.nativeapp

import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import my.aksara.nativeapp.feature.chat.*
import org.junit.Rule
import org.junit.Test

class PortalLayoutTest {
    @get:Rule val compose=createAndroidComposeRule<VisualTestActivity>()
    @Test fun literatureOpensDirectoryAndOriginalLibrary(){
        compose.setContent { AksaraScreen(ChatState(loaded=true),initialOverlay="portal") }
        compose.onNodeWithText("Literature").performScrollTo().performClick()
        listOf("Puisi Gaya Bebas","Words of Wisdom","Beyond the Code","Project Gutenberg").forEach{compose.onNodeWithText(it).assertExists()}
        compose.onNodeWithText("Puisi Gaya Bebas").performClick()
        compose.onNodeWithText("AMARAN: KAWASAN SASTERA DILINDUNGI").assertDoesNotExist()
        compose.onNodeWithText("PERMANENT READ-ONLY · ACCESS DENIED").assertDoesNotExist()
        compose.onNodeWithText("Library").assertExists()
        compose.waitUntil(5_000L){compose.onAllNodesWithText("TRAGEDI SESEORANG MENCINTAIMU").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithText("TRAGEDI SESEORANG MENCINTAIMU").assertExists()
    }

    @Test fun literaryLibraryCanBeClosed(){
        compose.setContent { AksaraScreen(ChatState(loaded=true),initialOverlay="portal") }
        compose.onNodeWithText("Literature").performScrollTo().performClick()
        listOf("Puisi Gaya Bebas","Words of Wisdom","Beyond the Code","Project Gutenberg").forEach{compose.onNodeWithText(it).assertExists()}
        compose.onNodeWithText("Puisi Gaya Bebas").performClick()
        compose.onNodeWithText("Library").assertExists()
        compose.activity.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Library").assertDoesNotExist()
        compose.onNodeWithText("Project Gutenberg").assertExists()
    }

    @Test fun gutenbergHasDiscoverAndDownloadedWithoutNetwork(){
        compose.setContent { AksaraScreen(ChatState(loaded=true),initialOverlay="portal") }
        compose.onNodeWithText("Literature").performScrollTo().performClick()
        compose.onNodeWithText("Project Gutenberg").performClick()
        compose.onNodeWithText("Discover").assertExists()
        compose.onNodeWithText("Downloaded").performClick()
        compose.onNodeWithText("Project Gutenberg").assertExists()
    }

    @Test fun hubOnlyShowsFiveCurrentDestinations(){
        compose.setContent { AksaraScreen(ChatState(loaded=true),initialOverlay="portal") }
        listOf("Browser","Literature","Image Generation","Music Player","Video Editor").forEach { compose.onNodeWithText(it).assertExists() }
    }

    @Test fun attachmentChoicesFitWithoutScrollingOnStandardScreen(){
        compose.setContent { AksaraScreen(ChatState(loaded=true),initialOverlay="attachments") }
        listOf("Foto","Video","Dokumen","Audio").forEach { label ->
            compose.onNodeWithText(label).assertIsDisplayed()
        }
    }

    @Test fun chatMessagesUseTextIdentityWithoutSigilAvatar(){
        compose.setContent { AksaraScreen(ChatState(loaded=true)) }
        compose.onNodeWithText("Aksara").assertExists()
        compose.onAllNodesWithContentDescription("Aksara").assertCountEquals(0)
    }

    @Test fun fiveHubDestinationsRemainReachableOnShortScreen(){
        compose.setContent { Box(Modifier.fillMaxWidth().height(360.dp)) {
            AksaraScreen(ChatState(loaded=true),initialOverlay="portal")
        }}
        for(label in listOf("Browser","Literature","Image Generation","Music Player","Video Editor")) {
            compose.onNodeWithText(label).performScrollTo().assertIsDisplayed()
        }
    }
}
