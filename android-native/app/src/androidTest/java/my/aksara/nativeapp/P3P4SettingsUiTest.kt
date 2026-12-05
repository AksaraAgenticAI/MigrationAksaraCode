package my.aksara.nativeapp

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import my.aksara.nativeapp.feature.chat.*
import org.junit.Rule
import org.junit.Test

class P3P4SettingsUiTest {
    @get:Rule val compose=createAndroidComposeRule<VisualTestActivity>()
    @Test fun compactHubUsesSharedModalAndOnlyFourDestinations(){
        compose.setContent { AksaraScreen(ChatState(loaded=true),initialOverlay="portal") }
        compose.onNodeWithTag("aksara-glass-modal").assertExists()
        listOf("Laman Utama","Sastera","Image Generation","Play Station").forEach {
            compose.onNodeWithText(it).assertExists()
        }
        compose.onNodeWithText("Media Engine").assertDoesNotExist()
        compose.onNodeWithText("Play Station").performClick()
        compose.onNodeWithText("Chess").assertExists()
    }

    @Test fun evaluationBenchmarkIsAvailableBelowMemoryPrivacy() {
        compose.setContent { AksaraScreen(ChatState(loaded=true,memoryEnabled=true),initialOverlay="settings") }
        compose.onNodeWithText("Memory & Privacy").assertExists()
        compose.onNodeWithText("Evaluation & Benchmark").performClick()
        compose.onNodeWithText("Latest request").assertExists()
        compose.onNodeWithText("Retrieval benchmark").assertExists()
        compose.onNodeWithText("No measured E5-Small retrieval benchmark is available yet.").assertExists()
    }
    @Test fun advancedSettingsShowsEnvironmentWithoutTechnicalNavigation(){
        compose.setContent { AksaraScreen(ChatState(loaded=true),initialOverlay="settings") }
        compose.onNodeWithText("Advanced Settings").performClick()
        compose.onNodeWithText("NETLIFY · ENVIRONMENT").assertExists()
        listOf("System Architecture","Capabilities & Integrations","Diagnostics & Runtime","Refresh").forEach {
            compose.onNodeWithText(it).assertDoesNotExist()
        }
    }
    @Test fun compactDirectoryAndProgressiveDetails(){
        compose.setContent { AksaraScreen(ChatState(loaded=true,memoryEnabled=true),initialOverlay="settings") }
        val groups=listOf("Chat & Attachments","Voice & Audio","Memory & Privacy","Aksara Skill","Aksara Memory","About Aksara","Advanced Settings")
        groups.forEach { compose.onNodeWithText(it).assertExists() }
        compose.onNodeWithText("Kecerdasan & Model").assertDoesNotExist()
        compose.onNodeWithText("Aksara Intelligence").assertDoesNotExist()
        compose.onNodeWithText("Model Capability Registry").assertDoesNotExist()
        compose.onNodeWithText("Voice & Audio").performClick()
        compose.onNodeWithText("Buka Voice & pilih peranti").assertExists()
        compose.onNodeWithText("‹").performClick()
        compose.onNodeWithText("Aksara Skill").performClick()
        compose.onNodeWithText("Learning activity").assertExists()
        compose.onNodeWithText("Learning audit · 8 peristiwa terakhir").assertExists()
    }
}
