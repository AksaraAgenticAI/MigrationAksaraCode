package my.aksara.nativeapp

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.AksaraThemeState
import my.aksara.nativeapp.core.design.AksaraVisualPolicy
import my.aksara.nativeapp.feature.chat.ChatWallpaper
import org.junit.Assert.assertEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test

/** Regression for a test-supplied composition lost to late Activity recreation. */
class VisualHostLifecycleTest {
    @get:Rule val compose = createAndroidComposeRule<VisualTestActivity>()

    @Test fun fixtureSurvivesLandscapeToPortraitConfigurationChanges() {
        compose.setContent { BasicText("fixture-ready") }
        val original = compose.activity
        for ((requested, expected) in listOf(
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE to Configuration.ORIENTATION_LANDSCAPE,
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT to Configuration.ORIENTATION_PORTRAIT
        )) {
            compose.activityRule.scenario.onActivity { it.requestedOrientation = requested }
            compose.waitUntil(15_000) { compose.activity.resources.configuration.orientation == expected }
            compose.waitForIdle()
            compose.activityRule.scenario.onActivity { assertSame(original, it) }
            compose.onNodeWithText("fixture-ready").assertIsDisplayed()
        }
    }

    @Test fun actualFlatWorkspaceBackgroundUsesSoftLightAndPreservesDark(){
        compose.activityRule.scenario.onActivity { AksaraThemeState.set("light") }
        try {
            compose.setContent { Box { ChatWallpaper(Modifier.size(64.dp).testTag("flat-wallpaper")) } }
            for((theme,expected) in listOf("light" to AksaraVisualPolicy.lightBackground,"dark" to Color.Black)){
                compose.runOnIdle { AksaraThemeState.set(theme) }
                compose.waitForIdle()
                val bitmap=compose.onNodeWithTag("flat-wallpaper").captureToImage().asAndroidBitmap()
                assertEquals(theme,expected.toArgb(),bitmap.getPixel(bitmap.width/2,bitmap.height/2))
            }
        } finally { compose.runOnIdle { AksaraThemeState.set("default") } }
    }
}
