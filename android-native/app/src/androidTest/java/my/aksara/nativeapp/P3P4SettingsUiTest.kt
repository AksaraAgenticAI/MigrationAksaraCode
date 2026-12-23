package my.aksara.nativeapp

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import my.aksara.nativeapp.feature.chat.*
import org.junit.Rule
import org.junit.Test

class P3P4SettingsUiTest {
    @get:Rule val compose=createAndroidComposeRule<VisualTestActivity>()
    @Test fun settingsKeepsTheEntriesThatLeftMainChat(){
        compose.setContent { AksaraScreen(ChatState(loaded=true),initialOverlay="settings") }
        compose.onNodeWithTag("aksara-glass-modal").assertExists()
        listOf("Cortex","Shared Workspace","System Monitor").forEach {
            compose.onNodeWithText(it).assertExists()
        }
        // These open from their Dashboard cards.
        listOf("Today","Browser","Literature").forEach { compose.onNodeWithText(it).assertDoesNotExist() }
        compose.onNodeWithText("Media Engine").assertDoesNotExist()
    }

    @Test fun intelligenceInspectorHoldsInspectionEvaluationAndBenchmark() {
        compose.setContent { AksaraScreen(ChatState(loaded=true,memoryEnabled=true),initialOverlay="settings") }
        compose.onNodeWithText("Evaluation & Benchmark").assertDoesNotExist()
        compose.onNodeWithText("Intelligence Inspector").performScrollTo().performClick()
        compose.onNodeWithText("No message selected.",substring=true).assertExists()
        compose.onNodeWithText("Evaluation").performClick()
        listOf("Whole app","Latest request","Memory retrieval","Document intelligence","Owner feedback").forEach { compose.onNodeWithText(it).assertExists() }
        compose.onNodeWithText("Benchmark").performClick()
        listOf("Whole app","Benchmark history","On-Device LLM","Device").forEach { compose.onNodeWithText(it).assertExists() }
        compose.onNodeWithText("Inspector").performClick()
        compose.onNodeWithText("No message selected.",substring=true).assertExists()
    }
    @Test fun advancedSettingsShowsEnvironmentWithoutTechnicalNavigation(){
        compose.setContent { AksaraScreen(ChatState(loaded=true),initialOverlay="settings") }
        compose.onNodeWithText("Advanced Settings").performClick()
        compose.onNodeWithText("NETLIFY · ENVIRONMENT").assertExists()
        listOf("System Architecture","Capabilities & Integrations","Diagnostics & Runtime","Refresh").forEach {
            compose.onNodeWithText(it).assertDoesNotExist()
        }
    }
    @Test fun directoryUsesTheCurrentNamesWithoutStatusLabels(){
        compose.setContent { AksaraScreen(ChatState(loaded=true,memoryEnabled=true),initialOverlay="settings") }
        listOf("Account","AI Models","Audio","Chat","Intelligence Inspector","Privacy","About").forEach { compose.onNodeWithText(it).assertExists() }
        listOf("Voice & Audio","Chat & Attachments","Developer","Unverified").forEach { compose.onNodeWithText(it).assertDoesNotExist() }
        compose.onNodeWithText("Audio").performScrollTo().performClick()
        compose.onNodeWithText("Microphone Mode").assertExists()
    }
}
