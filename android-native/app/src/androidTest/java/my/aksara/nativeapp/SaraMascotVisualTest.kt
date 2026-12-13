package my.aksara.nativeapp

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import my.aksara.nativeapp.core.design.AksaraText
import my.aksara.nativeapp.core.design.AksaraThemeState
import my.aksara.nativeapp.feature.chat.SaraMascot
import my.aksara.nativeapp.feature.chat.SaraMotionState
import my.aksara.nativeapp.feature.chat.SaraHomeSurface
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.assertEquals
import java.io.File

/** Captures the real production mascot composable on both native theme surfaces. */
class SaraMascotVisualTest {
    @get:Rule val compose = createAndroidComposeRule<VisualTestActivity>()

    @Test fun composerEntryTogglesSaraWithoutReplacingTheSharedChatSurface() {
        compose.setContent {
            var selected by remember { mutableStateOf(false) }
            androidx.compose.foundation.layout.Box {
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

        try {
            for (theme in listOf("light", "dark")) {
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
                states.forEach { state -> compose.onNodeWithTag("sara-mascot-${state.name.lowercase()}").assertIsDisplayed() }
                compose.waitForIdle()
                val image = compose.onNodeWithTag("sara-visual-sheet").captureToImage().asAndroidBitmap()
                File(output, "sara-$theme.png").outputStream().use { stream ->
                    check(image.compress(Bitmap.CompressFormat.PNG, 100, stream))
                }
                image.recycle()
            }
        } finally { compose.runOnUiThread { AksaraThemeState.set("default") } }
    }
}
