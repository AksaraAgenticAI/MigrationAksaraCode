package my.aksara.nativeapp

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.chat.WorkspacePointerOrigin
import my.aksara.nativeapp.feature.chat.workspacePointerOrigin
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class InteractiveMotionTest {
    @get:Rule val compose=createAndroidComposeRule<VisualTestActivity>()

    @Test fun passiveLayerLetsTapAndScrollKeepTheirOwners() {
        var opens=0
        lateinit var scroll:androidx.compose.foundation.ScrollState
        compose.setContent {
            scroll=rememberScrollState()
            val scope=rememberCoroutineScope()
            // Exercise the actual observer even on runners with disabled animations.
            val touch=remember { TouchMotion(scope) }
            Column(Modifier.size(180.dp,200.dp).verticalScroll(scroll)) {
                Box(Modifier.size(160.dp).testTag("card").then(touch.observer)
                    .clickable { opens++ }.then(touch.tilt)) {
                    Box(Modifier.matchParentSize().then(touch.spotlight))
                }
                Spacer(Modifier.height(500.dp))
            }
        }
        val card=compose.onNodeWithTag("card")
        card.performTouchInput { click(center) }
        compose.runOnIdle { assertEquals(1,opens) }
        card.performTouchInput { down(center); cancel() }
        card.performTouchInput { swipeUp() }
        compose.runOnIdle {
            assertEquals(1,opens)
            assertTrue(scroll.value>0)
        }
    }

    @Test fun workspacePointerOriginDoesNotConsumeFluidityGesture() {
        var opens=0
        compose.setContent {
            Box(Modifier.size(220.dp,280.dp).workspacePointerOrigin()) {
                Box(Modifier.padding(16.dp).size(140.dp,90.dp)
                    .testTag("owned-card").clickable { opens++ })
            }
        }
        compose.onNodeWithTag("owned-card").performTouchInput { click(center) }
        compose.runOnIdle {
            assertEquals(1,opens)
            assertNotNull(WorkspacePointerOrigin.recent())
            assertNull(WorkspacePointerOrigin.at)
        }
    }

    @Test fun motionLockRemovesObserverAndReveal() {
        compose.setContent {
            CompositionLocalProvider(LocalAksaraMotionLocked provides true) {
                assertNull(rememberTouchMotion())
                assertSame(Modifier,Modifier.reflectionReveal("quote"))
            }
        }
        compose.waitForIdle()
    }
}
