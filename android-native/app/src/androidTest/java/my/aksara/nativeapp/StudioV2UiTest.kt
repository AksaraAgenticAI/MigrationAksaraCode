package my.aksara.nativeapp

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import my.aksara.nativeapp.feature.chat.*
import org.junit.Rule
import org.junit.Test

class StudioV2UiTest {
    @get:Rule val compose=createAndroidComposeRule<VisualTestActivity>()
    @Test fun cloudOnlyCanvasAndPages(){
        compose.setContent{AksaraScreen(ChatState(loaded=true),initialOverlay="studio")}
        compose.onNodeWithText("STUDIO ANTARA  V3").assertExists()
        compose.onNodeWithText("Kanvas kosong").assertExists()
        compose.onNodeWithText("Local · Tiada runtime").assertDoesNotExist()
        compose.onNodeWithText("Galeri").performClick()
        compose.onNodeWithText("Galeri Studio").assertExists()
        compose.onNodeWithText("Sejarah").performClick()
        compose.onNodeWithText("Sejarah penjanaan").assertExists()
        compose.onNodeWithText("Kawalan").performClick()
        compose.onNodeWithText("Kawalan kreatif").assertExists()
        compose.onNodeWithText("FLUX.2 Klein").assertExists()
    }
    @Test fun templatesAndIdeasAreEditable(){
        compose.setContent{AksaraScreen(ChatState(loaded=true),initialOverlay="studio")}
        compose.onNodeWithText("Template Imej").performScrollTo().performClick()
        compose.onNodeWithText("Poster").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Apa yang kau nak lihat?").assertTextContains("editorial poster",substring=true)
        compose.onNodeWithText("Idea Prompt").performScrollTo().performClick()
        compose.onNodeWithText("Aksara dalam hujan").performClick()
        compose.onNodeWithContentDescription("Apa yang kau nak lihat?").assertTextContains("manuscript",substring=true)
    }
}
