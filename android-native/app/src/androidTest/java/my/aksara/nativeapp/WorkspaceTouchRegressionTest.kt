package my.aksara.nativeapp

import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import my.aksara.nativeapp.feature.chat.*
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class WorkspaceTouchRegressionTest {
    @get:Rule val compose=createAndroidComposeRule<VisualTestActivity>()
    @Test fun workspaceHeaderAndComposerReceivePhysicalTaps() {
        var page by mutableIntStateOf(1)
        var journeys=0
        var today=0
        compose.setContent {
            val nav=remember { WorkspaceNavigation { page=it } }
            CompositionLocalProvider(LocalWorkspaceNavigation provides nav) {
                AksaraScreen(ChatState(loaded=true),onJourney={journeys++},onOpenToday={today++})
            }
        }
        compose.onNodeWithText("Linux").performTouchInput { click() }
        compose.runOnIdle { assertEquals(2,page) }
        compose.onNodeWithContentDescription("Aksara Today").performTouchInput { click() }
        compose.runOnIdle { assertEquals(1,today) }
        compose.onNodeWithText("whoami").performTouchInput { click() }
        compose.runOnIdle { assertEquals(1,journeys) }
        compose.onNodeWithContentDescription("Tulis mesej untuk Aksara A.I.").performTouchInput { click() }
        compose.onNodeWithContentDescription("Tulis mesej untuk Aksara A.I.").assertIsFocused()
    }
}
