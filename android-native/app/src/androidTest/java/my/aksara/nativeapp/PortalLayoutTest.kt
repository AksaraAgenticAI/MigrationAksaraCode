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
    @Test fun sasteraOpensReadOnlyLibraryDirectly(){
        compose.setContent { AksaraScreen(ChatState(loaded=true),initialOverlay="portal") }
        compose.onNodeWithText("Sastera").performScrollTo().performClick()
        compose.onNodeWithText("AMARAN: KAWASAN SASTERA DILINDUNGI").assertDoesNotExist()
        compose.onNodeWithText("PERMANENT READ-ONLY · ACCESS DENIED").assertDoesNotExist()
        compose.onNodeWithText("Perpustakaan AKSARA · Native").assertExists()
        compose.onNodeWithText("Baca novel · Antara Cahaya dan Gelap").assertExists()
    }

    @Test fun literaryLibraryCanBeClosed(){
        compose.setContent { AksaraScreen(ChatState(loaded=true),initialOverlay="portal") }
        compose.onNodeWithText("Sastera").performScrollTo().performClick()
        compose.onNodeWithText("Perpustakaan AKSARA · Native").assertExists()
        compose.activity.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Perpustakaan AKSARA · Native").assertDoesNotExist()
    }

    @Test fun hubOnlyShowsFiveCurrentDestinations(){
        compose.setContent { AksaraScreen(ChatState(loaded=true),initialOverlay="portal") }
        listOf("Browser","Sastera","Image Generation","Music Player","Video Editor").forEach { compose.onNodeWithText(it).assertExists() }
    }

    @Test fun attachmentChoicesFitWithoutScrollingOnStandardScreen(){
        compose.setContent { AksaraScreen(ChatState(loaded=true),initialOverlay="attachments") }
        listOf("Foto","Video","Dokumen","Audio").forEach { label ->
            compose.onNodeWithText(label).assertIsDisplayed()
        }
    }

    @Test fun chatMessagesUseTextIdentityWithoutSigilAvatar(){
        compose.setContent { AksaraScreen(ChatState(loaded=true)) }
        compose.onNodeWithText("Aksara A.I.").assertExists()
        compose.onAllNodesWithContentDescription("Aksara A.I.").assertCountEquals(0)
    }

    @Test fun fiveHubDestinationsRemainReachableOnShortScreen(){
        compose.setContent { Box(Modifier.fillMaxWidth().height(360.dp)) {
            AksaraScreen(ChatState(loaded=true),initialOverlay="portal")
        }}
        for(label in listOf("Browser","Sastera","Image Generation","Music Player","Video Editor")) {
            compose.onNodeWithText(label).performScrollTo().assertIsDisplayed()
        }
    }
}
