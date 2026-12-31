package my.aksara.nativeapp.feature.explore

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import my.aksara.nativeapp.core.design.LocalBackdrop
import my.aksara.nativeapp.feature.chat.ChatWallpaper
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.content.FileProvider
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import my.aksara.nativeapp.VisualTestActivity
import my.aksara.nativeapp.core.design.AksaraThemeState
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

/** Actual decoded fixture; no fake renderer or debug route. The same production
 * VideoWorkspace is injected with a clip list solely to avoid automating the system picker. */
class VideoWorkspaceDeviceTest {
    @get:Rule val compose=createAndroidComposeRule<VisualTestActivity>()
    @Test fun realCanvasScrubSplitUndoAndAppearance(){
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val context=instrumentation.targetContext
        val folder=File(context.cacheDir,"studio-editor").apply{mkdirs()}
        val source=File.createTempFile("video-workspace-fixture-",".mp4",folder)
        val original=compose.runOnUiThread{AksaraThemeState.theme}
        try{
            instrumentation.context.assets.open("explore-video-fixture.mp4").use{input->source.outputStream().use{input.copyTo(it)}}
            val uri=FileProvider.getUriForFile(context,context.packageName+".autonomous.files",source).toString()
            val project=VideoProject(name="Editing session",clips=listOf(VideoSlice(uri,0,1000),VideoSlice(uri,1000,2000)),
                media=listOf(VideoMedia(uri,"Fixture",2000)))
            compose.setContent{
                val scene=remember{HazeState()}
                Box(Modifier.fillMaxSize()){
                    ChatWallpaper(Modifier.fillMaxSize().hazeSource(scene))
                    CompositionLocalProvider(LocalBackdrop provides scene){
                        VideoWorkspace({}, {""},initialCatalog=VideoCatalog(project.id,listOf(project))){}
                    }
                }
            }
            compose.waitUntil(15_000){compose.onAllNodesWithTag("video-preview-ready",useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty()}
            compose.onNodeWithTag("video-preview-canvas",useUnmergedTree=true).assertIsDisplayed()
            compose.onNodeWithTag("video-clip-0",useUnmergedTree=true).assertIsDisplayed()
            compose.onNodeWithTag("video-playhead").performSemanticsAction(SemanticsActions.SetProgress){assertTrue(it(.25f))}
            compose.onNodeWithText("Split").performClick()
            compose.onNodeWithTag("video-clip-2",useUnmergedTree=true).assertExists()
            compose.onNodeWithContentDescription("Undo").performClick()
            compose.onNodeWithTag("video-clip-2",useUnmergedTree=true).assertDoesNotExist()
            compose.onNodeWithContentDescription("Redo").performClick()
            compose.onNodeWithTag("video-clip-2",useUnmergedTree=true).assertExists()
            compose.onNodeWithContentDescription("Undo").performClick()
            compose.onNodeWithTag("video-clip-2",useUnmergedTree=true).assertDoesNotExist()
            compose.onNodeWithTag("video-playhead").performSemanticsAction(SemanticsActions.SetProgress){assertTrue(it(.125f))}
            // Compact action opens contextual tools while the preview/timeline stay available.
            compose.onNodeWithText("Trim",substring=false).assertIsDisplayed().performClick()
            compose.onNodeWithTag("video-preview-canvas",useUnmergedTree=true).assertIsDisplayed()
            compose.onNodeWithText("Trim",substring=false).assertIsSelected()
            compose.onNodeWithText("Trim in").performClick()
            compose.onNodeWithText("00:01.750",substring=true).assertExists()
            compose.onNodeWithText("Trim",substring=false).performClick()
            compose.onNodeWithText("Trim in",substring=false).assertDoesNotExist()
            compose.onNodeWithText("Audio",substring=false).assertIsDisplayed().performClick()
            compose.onNodeWithText("Mute",substring=false).assertIsDisplayed().performClick()
            compose.onNodeWithContentDescription("Close").performClick()
            compose.onNodeWithText("Muted",substring=false).assertIsDisplayed()
            compose.onNodeWithContentDescription("Project options").performClick()
            compose.onNodeWithText("AI edit",substring=false).assertIsDisplayed()
            compose.onNodeWithText("Projects",substring=false).assertIsDisplayed()
            compose.onNodeWithContentDescription("Close").performClick()
            for(theme in listOf("dark","light","default")){
                compose.runOnUiThread{AksaraThemeState.set(theme)}
                compose.waitUntil(15_000){compose.onAllNodesWithTag("video-preview-ready",useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty()}
                compose.waitForIdle()
                val evidence=File(compose.activity.getExternalFilesDir(null),"evidence").apply{mkdirs()}
                assertTrue(UiDevice.getInstance(instrumentation).takeScreenshot(File(evidence,"video-workspace-$theme.png")))
            }
        }finally{compose.runOnUiThread{AksaraThemeState.set(original)};source.delete()}
    }
}
