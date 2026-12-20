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
        compose.onNodeWithText("Generate Image").assertExists()
        compose.onNodeWithText("Empty canvas").assertExists()
        compose.onNodeWithText("Local · Tiada runtime").assertDoesNotExist()
        compose.onNodeWithText("Gallery").performClick()
        compose.onNodeWithText("Image Gallery").assertExists()
        compose.onNodeWithText("History").performClick()
        compose.onNodeWithText("Generation History").assertExists()
        compose.onNodeWithText("Settings").performClick()
        compose.onNodeWithText("Aspect ratio").assertExists()
        compose.onNodeWithText("FLUX.2 Klein").assertExists()
    }
    @Test fun templatesAndIdeasAreEditable(){
        compose.setContent{AksaraScreen(ChatState(loaded=true),initialOverlay="studio")}
        compose.onNodeWithText("Image templates").performScrollTo().performClick()
        compose.onNodeWithText("Poster").performScrollTo().performClick()
        compose.onNodeWithContentDescription("What do you want to see?").assertTextContains("editorial poster",substring=true)
        compose.onNodeWithText("Prompt ideas").performScrollTo().performClick()
        compose.onNodeWithText("Aksara in the Rain").performClick()
        compose.onNodeWithContentDescription("What do you want to see?").assertTextContains("manuscript",substring=true)
    }
}
