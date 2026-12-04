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
    @Test fun literaryNoticeAppearsBeforeLibraryAndKeepsReadingAccessible(){
        compose.setContent { AksaraScreen(ChatState(loaded=true),initialOverlay="portal") }
        compose.onNodeWithText("Sastera").performScrollTo().performClick()
        compose.onNodeWithText("AMARAN: KAWASAN SASTERA DILINDUNGI").assertExists()
        compose.onNodeWithText("PERMANENT READ-ONLY · ACCESS DENIED").assertExists()
        compose.onNodeWithText("Saya Faham · Masuk Perpustakaan").performScrollTo().performClick()
        compose.onNodeWithText("Perpustakaan AKSARA · Native").assertExists()
        compose.onNodeWithText("Baca novel · Antara Cahaya dan Gelap").assertExists()
    }

    @Test fun literaryNoticeCanBeClosedWithoutEnteringLibrary(){
        compose.setContent { AksaraScreen(ChatState(loaded=true),initialOverlay="portal") }
        compose.onNodeWithText("Sastera").performScrollTo().performClick()
        compose.onNodeWithText("Kembali").performScrollTo().performClick()
        compose.onNodeWithText("Perpustakaan AKSARA · Native").assertDoesNotExist()
    }

    @Test fun exploreHasDescriptionsForAllFourEntries(){
        compose.setContent { AksaraScreen(ChatState(loaded=true),initialOverlay="portal") }
        listOf(
            "Laman web rasmi Shaiful Ridhwan",
            "Prosa, klasik dan sastera falsafah",
            "FLUX · Cloudflare Workers AI",
            "Stockfish Engine",
            "Chess & Cahaya vs Gelap"
        ).forEach { subtitle -> compose.onNodeWithText(subtitle).assertExists() }
    }

    @Test fun exploreEcosystemIntroductionIsBelowHeading(){
        compose.setContent { AksaraScreen(ChatState(loaded=true),initialOverlay="portal") }
        compose.onNodeWithText("Explore").assertIsDisplayed()
        compose.onNodeWithText("Teroka ekosistem Aksara: sastera, kreativiti, kecerdasan A.I. dan dunia permainan.").assertExists()
    }

    
    @Test fun playStationShowsOnlyGameNames(){
        compose.setContent { AksaraScreen(ChatState(loaded=true),initialOverlay="portal") }
        compose.onNodeWithText("Play Station").performScrollTo().performClick()
        compose.onNodeWithText("Chess").assertExists()
        compose.onNodeWithText("Cahaya vs Gelap").assertExists()
        compose.onNodeWithText("Game • Chess").assertDoesNotExist()
        compose.onNodeWithText("Game • Cahaya vs Gelap").assertDoesNotExist()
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

    @Test fun fourExploreDestinationsRemainReachableOnShortScreen(){
        compose.setContent { Box(Modifier.fillMaxWidth().height(360.dp)) {
            AksaraScreen(ChatState(loaded=true),initialOverlay="portal")
        }}
        for(label in listOf("Laman Utama","Sastera","Image Generation","Play Station")) {
            compose.onNodeWithText(label).performScrollTo().assertIsDisplayed()
        }
    }
}
