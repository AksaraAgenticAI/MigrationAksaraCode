package my.aksara.nativeapp

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.*
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Composable
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import my.aksara.nativeapp.core.design.LocalBackdrop
import my.aksara.nativeapp.core.design.LocalFluidityEnabled
import my.aksara.nativeapp.core.design.AksaraText
import my.aksara.nativeapp.core.design.AksaraThemeState
import my.aksara.nativeapp.core.design.aksaraMotionAllowed
import my.aksara.nativeapp.feature.chat.SaraMascot
import my.aksara.nativeapp.feature.chat.LocalSaraCharacterOwner
import my.aksara.nativeapp.feature.chat.SaraCharacterOwner
import my.aksara.nativeapp.feature.chat.SaraCharacterLayer
import my.aksara.nativeapp.feature.chat.SaraMotionSpec
import my.aksara.nativeapp.feature.chat.SaraMotionState
import my.aksara.nativeapp.feature.chat.ChatState
import my.aksara.nativeapp.feature.chat.LocalWorkspaceActivity
import my.aksara.nativeapp.feature.chat.UnifiedNotificationEngine
import my.aksara.nativeapp.feature.chat.WorkspaceActivity
import my.aksara.nativeapp.feature.chat.WorkspaceLiveActivity
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/** Captures the real production mascot composable on both native theme surfaces. */
class SaraMascotVisualTest {
    @get:Rule val compose = createAndroidComposeRule<VisualTestActivity>()

    // Mirror VisualHostLifecycleTest with an actual scene source for Liquid Glass.
    @Composable
    private fun SaraVisualHost(theme: String? = null, content: @Composable () -> Unit) {
        val haze = remember { HazeState() }
        val owner=remember { SaraCharacterOwner() }
        Box(Modifier.fillMaxSize().testTag("sara-production-host")) {
            Box(Modifier.matchParentSize().background(AksaraThemeState.background).hazeSource(haze))
            CompositionLocalProvider(LocalBackdrop provides haze, LocalFluidityEnabled provides true, LocalSaraCharacterOwner provides owner) {
                SaraVisibleTestAppearance(theme) {
                    content()
                    SaraCharacterLayer(owner,Modifier.matchParentSize())
                }
            }
        }
    }

    @Test fun sharedWorkspaceHostKeepsSaraAtTheCenteredIdleAnchor() {
        compose.setContent {
            SaraVisualHost {
                my.aksara.nativeapp.feature.chat.WorkspaceLiveActivity(
                    linux = false, forceVisible = true, showSaraAnchor = true
                )
            }
        }
        compose.onNodeWithTag("sara-mascot-idle",useUnmergedTree=true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Sara").assertIsDisplayed()
    }

    @Test fun capturesAllSaraExpressionsInLightAndDark() {
        val states = SaraMotionState.values().toList()
        check(states.size==17)
        val output = File(compose.activity.getExternalFilesDir(null), "sara-visual-evidence")
        check(output.mkdirs() || output.isDirectory)

        var theme by mutableStateOf("light")
        try {
            compose.runOnUiThread { AksaraThemeState.set(theme) }
            compose.setContent {
                    Column(
                        Modifier.fillMaxSize().background(AksaraThemeState.background)
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .testTag("sara-visual-sheet"),
                        verticalArrangement = Arrangement.SpaceEvenly
                    ) {
                        AksaraText("Sara · ${theme.replaceFirstChar { it.uppercase() }}",
                            Modifier.fillMaxWidth(), size = 17f, weight = 600,
                            color = AksaraThemeState.foreground)
                        states.chunked(3).forEach { rowStates ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                rowStates.forEach { state ->
                                    Column(
                                        Modifier.weight(1f).height(96.dp)
                                            .background(AksaraThemeState.secondarySurface, RoundedCornerShape(17.dp))
                                            .padding(vertical = 6.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            SaraMascot(state, engaged = true, width = 70.dp, height = 62.dp,
                                                motionEnabled = false, description = "Sara ${state.name.lowercase()}")
                                        }
                                        AksaraText(state.name.lowercase().replaceFirstChar { it.uppercase() },
                                            color = AksaraThemeState.foreground, size = 10f, weight = 550)
                                    }
                                }
                            }
                        }
                    }
                }
            for (captureTheme in listOf("light", "dark")) {
                compose.runOnIdle { theme = captureTheme; AksaraThemeState.set(captureTheme) }
                states.forEach { state -> compose.onNodeWithTag("sara-mascot-${state.name.lowercase()}").assertIsDisplayed() }
                compose.waitForIdle()
                val image = compose.onNodeWithTag("sara-visual-sheet").captureToImage().asAndroidBitmap()
                File(output, "sara-$captureTheme.png").outputStream().use { stream ->
                    check(image.compress(Bitmap.CompressFormat.PNG, 100, stream))
                }
                image.recycle()
            }
        } finally { compose.runOnUiThread { AksaraThemeState.set("default") } }
    }

    @Test fun capturesSaraHomeAndSharedIslandInLightAndDark() {
        val output = File(compose.activity.getExternalFilesDir(null), "sara-visual-evidence")
        check(output.mkdirs() || output.isDirectory)
        var visibleTheme by mutableStateOf("light")
        var islandVisible by mutableStateOf(false)
        var completedRequests by mutableStateOf(0)
        val started = my.aksara.nativeapp.feature.chat.AksaraMonotonicClock.nowMillis() - 8_000L
        try {
            compose.runOnUiThread { AksaraThemeState.set("light") }
            compose.setContent {
                SaraVisualHost(visibleTheme) {
                    CompositionLocalProvider(LocalWorkspaceActivity provides if(islandVisible) listOf(
                        WorkspaceActivity("Chat", "Generating response", UnifiedNotificationEngine.Identity.AKSARA,
                            startedAtElapsedMs = started)
                    ) else emptyList()) {
                        Box(Modifier.fillMaxSize().testTag("sara-home-sheet"),contentAlignment=Alignment.TopCenter) {
                            WorkspaceLiveActivity(false,
                                ChatState(busy=islandVisible,responsePhase=if(islandVisible)"streaming" else "idle",completedRequests=completedRequests),
                                onStop = {}, forceVisible = true, showSaraAnchor = true)
                        }
                    }
                }
            }
            for (theme in listOf("light", "dark")) {
                compose.runOnIdle { visibleTheme = theme; islandVisible = false }
                compose.onNodeWithTag("sara-home-sheet").assertIsDisplayed()
                val home = compose.onNodeWithTag("sara-production-host").captureToImage().asAndroidBitmap()
                File(output, "sara-home-$theme.png").outputStream().use { check(home.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                home.recycle()

                compose.runOnIdle { islandVisible = true }
                compose.onNodeWithContentDescription("Aksara Dynamic Island").assertIsDisplayed()
                compose.onNodeWithContentDescription("Sara activity").assertIsDisplayed()
                compose.onNodeWithTag("sara-mascot-idle",useUnmergedTree=true).assertDoesNotExist()
                compose.onAllNodesWithContentDescription("Sara activity",useUnmergedTree=true).assertCountEquals(1)
                compose.onAllNodesWithContentDescription("Sara",useUnmergedTree=true).assertCountEquals(0)
                val island = compose.onNodeWithTag("sara-production-host").captureToImage().asAndroidBitmap()
                File(output, "sara-island-$theme.png").outputStream().use { check(island.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                island.recycle()
                // Automatic idling can finish the bounce while the Island is shrinking.
                // Sample the shared character after undocking, before the completion pulse expires.
                val clock = compose.mainClock
                val autoAdvance = clock.autoAdvance
                clock.autoAdvance = false
                try {
                    compose.runOnUiThread { islandVisible = false; completedRequests += 1 }
                    val pulseMs = SaraMotionSpec.COMPLETION_BOUNCE_MS.toLong()
                    clock.advanceTimeBy(pulseMs * 3 / 4)
                    compose.waitForIdle()
                    val completed = compose.onNodeWithTag("sara-mascot-completed", useUnmergedTree = true)
                    completed.assertIsDisplayed()
                    val completion = completed.captureToImage().asAndroidBitmap()
                    File(output, "sara-completion-$theme.png").outputStream().use { check(completion.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                    completion.recycle()
                    clock.advanceTimeBy(pulseMs)
                } finally {
                    clock.autoAdvance = autoAdvance
                }
                compose.waitForIdle()
                compose.onNodeWithTag("sara-mascot-idle",useUnmergedTree=true).assertIsDisplayed()
                compose.onNodeWithContentDescription("Sara activity").assertDoesNotExist()
                val returned = compose.onNodeWithTag("sara-mascot-idle",useUnmergedTree=true).captureToImage().asAndroidBitmap()
                File(output, "sara-return-$theme.png").outputStream().use { check(returned.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                returned.recycle()
            }
        } finally { compose.runOnUiThread { AksaraThemeState.set("default") } }
    }

    @Test fun capturesSaraIdleSpatialMotionSequenceWhenMotionIsAllowed() {
        val motionAllowed = AtomicBoolean(false)
        var showMascot by mutableStateOf(false)
        compose.setContent {
            val allowed = aksaraMotionAllowed()
            SideEffect { motionAllowed.set(allowed) }
            if (showMascot) {
                Box(Modifier.fillMaxSize().background(AksaraThemeState.background), contentAlignment = Alignment.Center) {
                    SaraMascot(SaraMotionState.IDLE, engaged = false, width = 120.dp, height = 108.dp,
                        motionEnabled = true, description = "Sara idle motion")
                }
            }
        }
        compose.waitForIdle()
        org.junit.Assume.assumeTrue("Device accessibility or system policy disabled motion", motionAllowed.get())
        val output = File(compose.activity.getExternalFilesDir(null), "sara-visual-evidence")
        check(output.mkdirs() || output.isDirectory)
        compose.mainClock.autoAdvance = false
        try {
            compose.runOnUiThread { showMascot = true }
            compose.mainClock.advanceTimeByFrame()
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            val frames = mutableListOf<Bitmap>()
            frames += compose.onNodeWithContentDescription("Sara idle motion").captureToImage().asAndroidBitmap()
            listOf(900L, 1100L, 1400L, 1800L, 2200L).forEach { interval ->
                compose.mainClock.advanceTimeBy(interval)
                compose.waitForIdle()
                frames += compose.onNodeWithContentDescription("Sara idle motion").captureToImage().asAndroidBitmap()
            }
            check(frames.drop(1).any { !frames.first().sameAs(it) }) { "Sara's native idle sequence produced identical Android frames" }
            frames.forEachIndexed { index, frame ->
                File(output, "sara-motion-$index.png").outputStream().use { check(frame.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            }
            frames.forEach(Bitmap::recycle)
        } finally { compose.mainClock.autoAdvance = true }
    }
}
