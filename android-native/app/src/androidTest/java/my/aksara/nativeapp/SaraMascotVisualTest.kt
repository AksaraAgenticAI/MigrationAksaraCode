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
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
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
import my.aksara.nativeapp.feature.chat.SaraMotionState
import my.aksara.nativeapp.feature.chat.SaraHomeSurface
import my.aksara.nativeapp.feature.chat.ChatState
import my.aksara.nativeapp.feature.chat.LocalWorkspaceActivity
import my.aksara.nativeapp.feature.chat.UnifiedNotificationEngine
import my.aksara.nativeapp.feature.chat.WorkspaceActivity
import my.aksara.nativeapp.feature.chat.WorkspaceLiveActivity
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.assertEquals
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/** Captures the real production mascot composable on both native theme surfaces. */
class SaraMascotVisualTest {
    @get:Rule val compose = createAndroidComposeRule<VisualTestActivity>()

    // Mirror VisualHostLifecycleTest with an actual scene source for Liquid Glass.
    @Composable
    private fun SaraVisualHost(content: @Composable () -> Unit) {
        val haze = remember { HazeState() }
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.matchParentSize().background(AksaraThemeState.background).hazeSource(haze))
            CompositionLocalProvider(LocalBackdrop provides haze, LocalFluidityEnabled provides true) {
                content()
            }
        }
    }

    @Test fun composerEntryTogglesSaraWithoutReplacingTheSharedChatSurface() {
        compose.setContent {
            var selected by remember { mutableStateOf(false) }
            SaraVisualHost {
                my.aksara.nativeapp.feature.chat.SaraAssistantToggle(selected,
                    SaraMotionState.IDLE, attention = false, audioLevel = 0f) { selected = !selected }
            }
        }
        compose.onNodeWithTag("sara-assistant-toggle").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("Sara personal assistant selected").assertExists()
    }

    @Test fun saraHomeShortcutsCallExistingOwners() {
        val calls = mutableListOf<String>()
        compose.setContent {
            SaraVisualHost {
                SaraHomeSurface(
                    state = SaraMotionState.IDLE,
                    audioLevel = 0f,
                    onResearch = { calls += "research" },
                    onTasks = { calls += "tasks" },
                    onSchedule = { calls += "schedule" },
                    onActivity = { calls += "activity" },
                    activityAvailable = true
                )
            }
        }
        listOf("Research", "Tasks", "Schedule", "Activity").forEach { label ->
            compose.onNodeWithContentDescription(label).assertIsDisplayed().performClick()
        }
        assertEquals(listOf("research", "tasks", "schedule", "activity"),calls)
    }

    @Test fun capturesAllSaraExpressionsInLightAndDark() {
        val states = listOf(
            SaraMotionState.IDLE, SaraMotionState.LISTENING, SaraMotionState.THINKING,
            SaraMotionState.WORKING, SaraMotionState.SPEAKING, SaraMotionState.COMPLETED,
            SaraMotionState.ERROR, SaraMotionState.SLEEPING, SaraMotionState.GREETING
        )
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
                                        Modifier.weight(1f).height(108.dp)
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
        var islandVisible by mutableStateOf(false)
        val started = my.aksara.nativeapp.feature.chat.AksaraMonotonicClock.nowMillis() - 8_000L
        try {
            compose.runOnUiThread { AksaraThemeState.set("light") }
            compose.setContent {
                SaraVisualHost {
                    if (!islandVisible) {
                        Column(Modifier.fillMaxSize()
                            .padding(horizontal = 16.dp, vertical = 12.dp).testTag("sara-home-sheet"),
                            verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            AksaraText("Sara", Modifier.fillMaxWidth(), size = 18f, weight = 600,
                                color = AksaraThemeState.foreground)
                            SaraHomeSurface(state = SaraMotionState.IDLE, audioLevel = 0f,
                                onResearch = {}, onTasks = {}, onSchedule = {}, onActivity = {},
                                activityAvailable = false)
                        }
                    } else {
                        CompositionLocalProvider(LocalWorkspaceActivity provides listOf(
                            WorkspaceActivity("Chat", "Generating response", UnifiedNotificationEngine.Identity.SARA,
                                startedAtElapsedMs = started)
                        )) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                                WorkspaceLiveActivity(false, ChatState(busy = true, responsePhase = "streaming"),
                                    onStop = {}, forceVisible = true)
                            }
                        }
                    }
                }
            }
            for (theme in listOf("light", "dark")) {
                compose.runOnIdle { AksaraThemeState.set(theme); islandVisible = false }
                compose.onNodeWithTag("sara-home-sheet").assertIsDisplayed()
                val home = compose.onNodeWithTag("sara-home-sheet").captureToImage().asAndroidBitmap()
                File(output, "sara-home-$theme.png").outputStream().use { check(home.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                home.recycle()

                compose.runOnIdle { islandVisible = true }
                compose.onNodeWithContentDescription("Aksara Dynamic Island").assertIsDisplayed()
                val island = compose.onNodeWithContentDescription("Aksara Dynamic Island").captureToImage().asAndroidBitmap()
                File(output, "sara-island-$theme.png").outputStream().use { check(island.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                island.recycle()
            }
        } finally { compose.runOnUiThread { AksaraThemeState.set("default") } }
    }

    @Test fun capturesTwoNativeIdleMotionFramesWhenMotionIsAllowed() {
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
            val first = compose.onNodeWithContentDescription("Sara idle motion").captureToImage().asAndroidBitmap()
            compose.mainClock.advanceTimeBy(700L)
            val second = compose.onNodeWithContentDescription("Sara idle motion").captureToImage().asAndroidBitmap()
            check(!first.sameAs(second)) { "Idle breathing produced identical Android frames" }
            File(output, "sara-motion-start.png").outputStream().use { check(first.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            File(output, "sara-motion-after-700ms.png").outputStream().use { check(second.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            first.recycle(); second.recycle()
        } finally { compose.mainClock.autoAdvance = true }
    }
}
