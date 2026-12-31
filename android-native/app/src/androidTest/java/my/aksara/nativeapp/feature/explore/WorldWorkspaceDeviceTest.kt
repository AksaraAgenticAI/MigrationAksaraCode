package my.aksara.nativeapp.feature.explore

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import my.aksara.nativeapp.VisualTestActivity
import my.aksara.nativeapp.core.design.AksaraThemeState
import my.aksara.nativeapp.core.design.LocalBackdrop
import my.aksara.nativeapp.feature.chat.ChatWallpaper
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.Instant
import java.time.ZoneOffset

/** Real Compose workspace, real packaged geography and private saved snapshots; no network or fabricated live data. */
@RunWith(AndroidJUnit4::class)
class WorldWorkspaceDeviceTest {
    @get:Rule val compose=createAndroidComposeRule<VisualTestActivity>()

    @Test fun offlineLocationZoomLayersAndShare(){
        val context=compose.activity.applicationContext
        val oldEvents=ExploreStore.read(context,"events")
        val oldThermal=ExploreStore.read(context,"thermal")
        val viewFile=File(context.noBackupFilesDir,"explore-world-view-v1.json")
        val priorView=viewFile.takeIf{it.exists()}?.readBytes()
        val theme=compose.runOnUiThread{AksaraThemeState.theme}
        var shared=""
        val showing=mutableStateOf(true)
        try{
            viewFile.delete()
            val now=System.currentTimeMillis()
            val raw="""{"features":[{"id":"qa-location","geometry":{"type":"Point","coordinates":[101.687,3.139,10]},"properties":{"type":"earthquake","time":$now,"mag":4.2,"place":"Fixture Malaysia"}}]}"""
            ExploreStore.save(context,"events",WorldSnapshot(now,1,raw).save())
            val date=Instant.ofEpochMilli(now).atZone(ZoneOffset.UTC).toLocalDate().toString()
            val data=WorldThermal.parse("latitude,longitude,acq_date,acq_time,confidence,frp\n3.1,101.2,$date,0,n,10",now)
            ExploreStore.save(context,"thermal",data.save())
            compose.setContent {
                val scene=remember{HazeState()}
                Box(Modifier.fillMaxSize()){
                    ChatWallpaper(Modifier.fillMaxSize().hazeSource(scene))
                    CompositionLocalProvider(LocalBackdrop provides scene){
                        // Production Explore owns an IME-aware viewport. Without it the
                        // launcher keyboard covers the search result touch coordinates.
                        Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding()){
                            if(showing.value)WorldWorkspace({}, {}, {shared=it})
                        }
                    }
                }
            }
            compose.onNodeWithTag("world-map-canvas").assertIsDisplayed()
            compose.onNodeWithContentDescription("Find location").assertIsDisplayed()
            compose.onNodeWithContentDescription("Layers").assertIsDisplayed()
            compose.onNodeWithContentDescription("Locate").assertIsDisplayed()
            compose.onNodeWithContentDescription("Inspect view").assertIsDisplayed()
            compose.onNodeWithText("24 hours").assertExists()
            compose.waitUntil(8_000){compose.onAllNodesWithText("USGS · 1 ·",substring=true).fetchSemanticsNodes().isNotEmpty()}
            compose.onNodeWithContentDescription("Find location").performClick()
            compose.onNodeWithTag("world-location-query").performTextInput("Kuala Lumpur")
            // The editable search field also exposes its typed text and a click action.
            // Match the actual WorldRow button, never the text input itself.
            compose.onNodeWithTag("world-location-query").assert(hasText("Kuala Lumpur"))
            val city=hasText("Kuala Lumpur") and hasClickAction() and
                SemanticsMatcher.expectValue(SemanticsProperties.Role,Role.Button)
            compose.waitUntil(5000){compose.onAllNodes(city).fetchSemanticsNodes().size==1}
            compose.onNode(city).performScrollTo().assertIsDisplayed().performClick()
            compose.onNodeWithTag("world-location-query").assertDoesNotExist()
            compose.onNodeWithTag("world-coordinates").assertExists()
            compose.onNodeWithText("Kuala Lumpur").assertExists()
            compose.onNodeWithContentDescription("Close panel").performScrollTo().assertIsDisplayed().performClick()
            compose.onNodeWithTag("world-summary").assert(hasText("Kuala Lumpur"))
            // Locate centres only the explicit saved point, never requests device GPS.
            compose.onNodeWithContentDescription("Locate").performClick()
            compose.onNodeWithTag("world-locate-coordinates").assertExists()
            compose.onNodeWithText("Centre selected point").performScrollTo().assertIsDisplayed().performClick()
            compose.onNodeWithTag("world-panel").assertDoesNotExist()
            compose.onNodeWithContentDescription("Inspect view").performClick()
            compose.onNodeWithTag("world-coordinates").assertExists()
            compose.onNodeWithContentDescription("Close panel").performScrollTo().assertIsDisplayed().performClick()
            compose.onNodeWithContentDescription("Zoom in").performClick()
            compose.onNodeWithText("145%",substring=true).assertExists()
            for(mode in listOf("dark","light","default")){
                compose.runOnUiThread{AksaraThemeState.set(mode)}
                compose.waitForIdle()
                screenshot("world-workspace-$mode")
            }
            compose.onNodeWithContentDescription("Layers").performClick()
            compose.onNodeWithText("Thermal anomalies · 5° cells").performScrollTo().assertIsDisplayed().performClick()
            compose.onNodeWithContentDescription("Close panel").performScrollTo().assertIsDisplayed().performClick()
            compose.onNodeWithText("FIRMS · 1 cells").assertExists()
            screenshot("world-layers")
            compose.onNodeWithContentDescription("World options").performClick()
            compose.onNodeWithText("Event list and share").performScrollTo().assertIsDisplayed().performClick()
            compose.onNodeWithText("M4.2 · Fixture Malaysia").performScrollTo().assertIsDisplayed().performClick()
            compose.onNodeWithText("Fixture Malaysia").assertExists()
            screenshot("world-event")
            compose.onNodeWithContentDescription("Close panel").performScrollTo().assertIsDisplayed().performClick()
            compose.onNodeWithTag("world-summary").assert(hasText("Fixture Malaysia"))
            compose.onNodeWithText("M 4.2").assertExists()
            screenshot("world-event-summary")
            // Recreate the workspace and verify the selected real snapshot ID,
            // coordinates and layers survive composition disposal.
            compose.waitUntil(5000){runCatching{viewFile.readText().contains("qa-location")}.getOrDefault(false)}
            compose.runOnUiThread{showing.value=false}
            compose.waitForIdle()
            compose.runOnUiThread{showing.value=true}
            compose.waitUntil(8000){compose.onAllNodesWithText("M 4.2").fetchSemanticsNodes().isNotEmpty()}
            compose.onNodeWithTag("world-summary").assert(hasText("Fixture Malaysia"))
            compose.onNodeWithText("FIRMS · 1 cells").assertExists()
            compose.onNodeWithContentDescription("World options").performClick()
            compose.onNodeWithText("Event list and share").performScrollTo().assertIsDisplayed().performClick()
            compose.onNodeWithText("Office").performScrollTo().assertIsDisplayed().performClick()
            compose.waitUntil(5000){compose.runOnIdle{shared.contains("Fixture Malaysia")&&shared.contains("USGS M2.5+")}}
            compose.onNodeWithContentDescription("Close panel").performScrollTo().assertIsDisplayed().performClick()
            compose.onNodeWithText("7 days").performClick()
            compose.onNodeWithText("Only 1d cached",substring=true).assertExists()
        }finally{
            compose.runOnUiThread{showing.value=false;AksaraThemeState.set(theme)}
            compose.waitForIdle()
            ExploreStore.save(context,"events",oldEvents)
            ExploreStore.save(context,"thermal",oldThermal)
            if(priorView==null)viewFile.delete() else viewFile.writeBytes(priorView)
        }
    }

    private fun screenshot(name:String){
        val directory=File(compose.activity.getExternalFilesDir(null),"evidence").apply{mkdirs()}
        val bitmap=compose.onRoot().captureToImage().asAndroidBitmap()
        File(directory,"$name.png").outputStream().use{check(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it))}
    }
}
