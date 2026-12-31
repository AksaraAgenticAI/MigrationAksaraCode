package my.aksara.nativeapp.feature.explore

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import my.aksara.nativeapp.VisualTestActivity
import my.aksara.nativeapp.core.design.LocalAksaraMotionBudget
import my.aksara.nativeapp.core.design.LocalBackdrop
import my.aksara.nativeapp.feature.chat.ChatWallpaper
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Exercises the production editor composable with real editing, mode switching and preview. */
class OfficeWorkspaceUiTest {
    @get:Rule val compose=createAndroidComposeRule<VisualTestActivity>()
    @Test fun documentSheetAndSlideWorkspacesKeepTheirActualEdits(){
        val state=mutableStateOf(OfficeDraft())
        compose.setContent{
            val scope=rememberCoroutineScope()
            val work=remember{Work(scope,"Failed","Done")}
            val scene=remember{HazeState()}
            Box(Modifier.fillMaxSize()){
                ChatWallpaper(Modifier.fillMaxSize().hazeSource(scene))
                CompositionLocalProvider(LocalAksaraMotionBudget provides false,LocalBackdrop provides scene){
                    OfficeWorkspace(work,state.value,{state.value=it},{},{""},{})
                }
            }
        }
        compose.onNodeWithTag("office-workspace").assertExists()
        compose.onNodeWithTag("office-document-canvas").assertIsDisplayed()
        compose.onNodeWithTag("office-paragraph-0").performClick().performTextInput("Native Office")
        compose.onNodeWithText("Heading").performScrollTo().performClick()
        compose.runOnIdle{assertEquals("Native Office",state.value.body);assertEquals(OfficeParagraphKind.HEADING,state.value.style(0).kind)}
        shot("office-document-workflow")
        compose.onNodeWithText("Spreadsheet").performScrollTo().performClick()
        compose.waitUntil(5_000){compose.onAllNodesWithTag("office-sheet-grid").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithTag("office-cell-A1").performClick()
        compose.onNodeWithContentDescription("Formula or value").performClick().performTextInput("2")
        compose.onNodeWithText("Apply").performClick()
        compose.runOnIdle{assertEquals("2",state.value.rows()[0][0])}
        compose.onNodeWithText("+ Sheet").performScrollTo().performClick()
        compose.runOnIdle{assertEquals(2,state.value.sheets().size)}
        compose.onNodeWithText("Aksara").performScrollTo().performClick()
        compose.runOnIdle{assertEquals("2",state.value.rows()[0][0])}
        shot("office-workbook-workflow")
        compose.onNodeWithText("Presentation").performScrollTo().performClick()
        compose.waitUntil(5_000){compose.onAllNodesWithTag("office-presentation").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithText("+ Slide").performScrollTo().performClick()
        compose.onNodeWithTag("office-slide-canvas").assertIsDisplayed()
        compose.onNodeWithContentDescription("Selected text box").performClick().performTextInput("Aksara deck")
        compose.runOnIdle{assertEquals("Aksara deck",state.value.slides()[0][0].text)}
        compose.onNodeWithText("Preview").performScrollTo().performClick()
        compose.onNodeWithTag("office-slide-canvas").assertIsDisplayed()
        compose.onNodeWithTag("office-slide-thumbnails").assertIsDisplayed()
        shot("office-presentation-workflow")
        compose.onNodeWithText("Document").performScrollTo().performClick()
        compose.waitUntil(5_000){compose.onAllNodesWithTag("office-document-canvas").fetchSemanticsNodes().isNotEmpty()}
        compose.runOnIdle{assertEquals("Native Office",state.value.body);assertEquals(OfficeParagraphKind.HEADING,state.value.style(0).kind)}
    }
    private fun shot(name:String){
        compose.runOnUiThread{androidx.core.view.WindowCompat.getInsetsController(compose.activity.window,compose.activity.window.decorView).hide(androidx.core.view.WindowInsetsCompat.Type.ime())}
        compose.waitForIdle()
        val folder=java.io.File(compose.activity.getExternalFilesDir(null),"evidence").apply{mkdirs()}
        androidx.test.uiautomator.UiDevice.getInstance(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()).takeScreenshot(java.io.File(folder,"$name.png"))
    }

}
