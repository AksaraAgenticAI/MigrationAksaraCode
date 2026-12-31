package my.aksara.nativeapp.feature.explore

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import my.aksara.nativeapp.VisualTestActivity
import my.aksara.nativeapp.core.design.AksaraThemeState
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
        val context=compose.activity.applicationContext
        val prior=ExploreStore.read(context,"office")
        val theme=compose.runOnUiThread{AksaraThemeState.theme}
        val state=mutableStateOf(OfficeDraft())
        var study=""
        try{
        compose.setContent{
            val scope=rememberCoroutineScope()
            val work=remember{Work(scope,"Failed","Done")}
            val scene=remember{HazeState()}
            Box(Modifier.fillMaxSize()){
                ChatWallpaper(Modifier.fillMaxSize().hazeSource(scene))
                CompositionLocalProvider(LocalAksaraMotionBudget provides false,LocalBackdrop provides scene){
                    Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding()){OfficeWorkspace(work,state.value,{state.value=it},{},{""},{study=it})}
                }
            }
        }
        compose.onNodeWithTag("office-workspace").assertExists()
        compose.onNodeWithTag("office-document-canvas").assertIsDisplayed()
        compose.onNodeWithText("Document").assertIsSelected()
        compose.onNodeWithText("Heading").assertDoesNotExist()
        compose.onNodeWithTag("office-paragraph-0").performClick().performTextInput("Native Office")
        compose.onNodeWithTag("office-action-format").performClick()
        compose.onNodeWithTag("office-bottom-sheet").assertIsDisplayed()
        compose.onNodeWithText("Heading").performScrollTo().performClick()
        compose.runOnIdle{assertEquals("Native Office",state.value.body);assertEquals(OfficeParagraphKind.HEADING,state.value.style(0).kind)}
        shot("office-format-workflow")
        compose.onNodeWithContentDescription("Close panel").performClick()
        compose.onNodeWithTag("office-bottom-sheet").assertDoesNotExist()
        compose.waitUntil(5_000){compose.onAllNodes(hasTestTag("office-word-count") and hasText("2 words")).fetchSemanticsNodes().size==1}
        for(mode in listOf("dark","light","default")){
            compose.runOnUiThread{AksaraThemeState.set(mode)}
            compose.waitForIdle()
            compose.onNodeWithTag("office-document-canvas").assertIsDisplayed()
            shot("office-document-$mode")
        }
        compose.runOnUiThread{AksaraThemeState.set(theme)}
        compose.onNodeWithContentDescription("Save local copy").performClick()
        compose.waitUntil(5_000){compose.onAllNodesWithText("Saved copy").fetchSemanticsNodes().size==1}
        compose.waitUntil(5_000){ExploreStore.read(context,"office")==state.value.saved()}
        compose.onNodeWithTag("office-action-study").performClick()
        compose.runOnIdle{assertEquals("Native Office",study)}
        // Restore through the real Files panel, not a mock of the save button.
        compose.runOnIdle{state.value=OfficeDraft(body="Unsaved")}
        compose.onNodeWithTag("office-action-files").performClick()
        compose.onNodeWithText("Open saved copy").performScrollTo().performClick()
        compose.waitUntil(5_000){compose.onAllNodes(hasTestTag("office-paragraph-0") and hasText("Native Office")).fetchSemanticsNodes().size==1}
        compose.runOnIdle{assertEquals(OfficeParagraphKind.HEADING,state.value.style(0).kind)}
        shot("office-document-workflow")
        compose.onNodeWithText("Sheet").performClick().assertIsSelected()
        compose.waitUntil(5_000){compose.onAllNodesWithTag("office-sheet-grid").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithTag("office-cell-A1").performClick()
        compose.onNodeWithContentDescription("Formula or value").performClick().performTextInput("2")
        compose.onNodeWithText("Apply").performClick()
        compose.runOnIdle{assertEquals("2",state.value.rows()[0][0])}
        compose.onNodeWithTag("office-action-format").performClick()
        compose.onNodeWithText("Bold").performScrollTo().performClick()
        compose.runOnIdle{assertTrue(state.value.sheets()[0].formats.getValue("A1").bold)}
        compose.onNodeWithContentDescription("Close panel").performClick()
        compose.onNodeWithText("+ Sheet").performScrollTo().performClick()
        compose.runOnIdle{assertEquals(2,state.value.sheets().size)}
        compose.onNodeWithText("Aksara").performScrollTo().performClick()
        compose.runOnIdle{assertEquals("2",state.value.rows()[0][0])}
        shot("office-workbook-workflow")
        compose.onNodeWithText("Slides").performClick().assertIsSelected()
        compose.waitUntil(5_000){compose.onAllNodesWithTag("office-presentation").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithText("+ Slide").performScrollTo().performClick()
        compose.onNodeWithTag("office-slide-canvas").assertIsDisplayed()
        compose.onNodeWithContentDescription("Selected text box").performClick().performTextInput("Aksara deck")
        compose.runOnIdle{assertEquals("Aksara deck",state.value.slides()[0][0].text)}
        compose.onNodeWithTag("office-action-format").performClick()
        compose.onNodeWithText("+ Text box").performScrollTo().performClick()
        compose.runOnIdle{assertEquals(3,state.value.slides()[0].size)}
        compose.onNodeWithContentDescription("Close panel").performClick()
        compose.onNodeWithText("Preview").performScrollTo().performClick()
        compose.onNodeWithTag("office-slide-canvas").assertIsDisplayed()
        compose.onNodeWithTag("office-slide-thumbnails").assertIsDisplayed()
        shot("office-presentation-workflow")
        compose.onNodeWithText("Document").performClick().assertIsSelected()
        compose.waitUntil(5_000){compose.onAllNodesWithTag("office-document-canvas").fetchSemanticsNodes().isNotEmpty()}
        compose.runOnIdle{assertEquals("Native Office",state.value.body);assertEquals(OfficeParagraphKind.HEADING,state.value.style(0).kind)}
        }finally{
            compose.runOnUiThread{AksaraThemeState.set(theme)}
            ExploreStore.save(context,"office",prior)
        }
    }
    private fun shot(name:String){
        compose.runOnUiThread{androidx.core.view.WindowCompat.getInsetsController(compose.activity.window,compose.activity.window.decorView).hide(androidx.core.view.WindowInsetsCompat.Type.ime())}
        compose.waitForIdle()
        val folder=java.io.File(compose.activity.getExternalFilesDir(null),"evidence").apply{mkdirs()}
        val bitmap=compose.onRoot().captureToImage().asAndroidBitmap()
        java.io.File(folder,"$name.png").outputStream().use{assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it))}
    }

}
