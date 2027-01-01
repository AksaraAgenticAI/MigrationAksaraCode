package my.aksara.nativeapp

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import my.aksara.nativeapp.feature.chat.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class P3P4SettingsUiTest {
    @get:Rule val compose=createAndroidComposeRule<VisualTestActivity>()
    @Test fun settingsHoldsOnlySettings(){
        compose.setContent { AksaraScreen(ChatState(loaded=true),initialOverlay="settings") }
        compose.onNodeWithTag("aksara-glass-modal").assertExists()
        // These open from the Code selector, Attachment, Cortex, a message's Details and the Dashboard.
        listOf("Cortex","Shared Workspace","Intelligence Inspector","Today","Browser","Literature").forEach { compose.onNodeWithText(it).assertDoesNotExist() }
        compose.onNodeWithText("Keyboard").assertExists()
        compose.onNodeWithText("System Monitor").assertExists()
        compose.onNodeWithText("Media Engine").assertDoesNotExist()
    }

    @Test fun intelligenceInspectorHoldsInspectionEvaluationAndBenchmark() {
        compose.setContent { AksaraScreen(ChatState(loaded=true,memoryEnabled=true),initialOverlay="response-details") }
        compose.onNodeWithText("No message selected.",substring=true).assertExists()
        compose.onNodeWithText("Evaluation").performClick()
        listOf("Whole app","Latest request","Memory retrieval","Document intelligence","Owner feedback").forEach { compose.onNodeWithText(it).assertExists() }
        compose.onNodeWithText("Benchmark").performClick()
        listOf("Whole app","Benchmark history","On-Device LLM","Device").forEach { compose.onNodeWithText(it).assertExists() }
        compose.onNodeWithText("Inspector").performClick()
        compose.onNodeWithText("No message selected.",substring=true).assertExists()
    }
    @Test fun directoryUsesTheCurrentNamesWithoutStatusLabels(){
        compose.setContent { AksaraScreen(ChatState(loaded=true,memoryEnabled=true),initialOverlay="settings") }
        listOf("Usage","Notification","Customize","Audio","Privacy","Update","Report a Problem","About").forEach { compose.onNodeWithText(it).assertExists() }
        listOf("AI Models","Voice & Audio","Chat & Attachments","Unverified","Prayer Times").forEach { compose.onNodeWithText(it).assertDoesNotExist() }
        // The name of an account that nobody has named, at the top; never a status of a row.
        compose.onAllNodesWithText("Developer",useUnmergedTree=true).assertCountEquals(1)
        compose.onNodeWithText("Audio").performScrollTo().performClick()
        compose.onNodeWithText("Microphone Mode").assertExists()
    }
    /** The names of AI Models once stood at the top of their rows, above the icons. */
    @Test fun aiModelNamesStandInTheMiddleOfTheirRows(){
        compose.setContent { AdaptiveMenuContent(ChatState(loaded=true),showThinking=true){} }
        for(name in listOf("Aksara","Askesis")){
            val row=compose.onNodeWithText(name).fetchSemanticsNode().boundsInRoot
            val text=compose.onNodeWithText(name,useUnmergedTree=true).fetchSemanticsNode().boundsInRoot
            assertTrue("$name is a line inside its row",text.height<row.height)
            assertEquals(name,row.center.y,text.center.y,3f)
        }
    }
}
