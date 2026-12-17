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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import my.aksara.nativeapp.core.design.LocalBackdrop
import my.aksara.nativeapp.core.design.LocalFluidityEnabled
import my.aksara.nativeapp.feature.chat.AksaraChatBubble
import my.aksara.nativeapp.feature.chat.AksaraLocalAccount
import my.aksara.nativeapp.feature.chat.LocalAksaraAccount
import my.aksara.nativeapp.core.storage.Message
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

    @Test fun chatProfileNameFitsShortMessagesWithActualTypography(){
        val account=AksaraLocalAccount(compose.activity)
        val original=account.name
        try {
            compose.setContent {
                val haze=remember { HazeState() }
                Box(Modifier.size(300.dp,180.dp)) {
                    Box(Modifier.matchParentSize().hazeSource(haze))
                    CompositionLocalProvider(LocalBackdrop provides haze,LocalFluidityEnabled provides true,
                        LocalAksaraAccount provides account) {
                        AksaraChatBubble(Message("profile-width","user","franz kafka",0L))
                    }
                }
            }
            for(theme in listOf("default","light","dark")){
                for(name in listOf("Developer","Shaiful Ridhwan","Muhammad Shaiful Ridhwan")){
                    compose.runOnIdle { AksaraThemeState.set(theme);account.changeName(name) }
                    compose.waitForIdle()
                    val layouts=mutableListOf<TextLayoutResult>()
                    compose.onNodeWithTag("chat-profile-name",useUnmergedTree=true)
                        .performSemanticsAction(SemanticsActions.GetTextLayoutResult){action->assertTrue(action(layouts))}
                    val layout=layouts.single()
                    assertEquals(name,layout.layoutInput.text.text)
                    assertEquals(1,layout.lineCount)
                    assertFalse("$theme: $name size=${layout.size} constraints=${layout.layoutInput.constraints} paragraph=${layout.multiParagraph.width}x${layout.multiParagraph.height} widthOverflow=${layout.didOverflowWidth} heightOverflow=${layout.didOverflowHeight}",layout.hasVisualOverflow)
                    assertFalse("$theme: $name",layout.isLineEllipsized(0))
                }
            }
        } finally {compose.runOnIdle {account.changeName(original);AksaraThemeState.set("default")}}
    }

    @Test fun nativeMarkdownLongPressUsesMessageOwnerAndSelectionRemainsExplicit(){
        compose.activityRule.scenario.onActivity { activity->
            val view=android.widget.TextView(activity)
            view.text="Selectable Markdown text"
            var calls=0
            my.aksara.nativeapp.core.design.configureMarkdownMessageGesture(view){calls++}
            assertFalse(view.isTextSelectable)
            assertTrue(view.performLongClick())
            assertEquals(1,calls)
            my.aksara.nativeapp.core.design.configureMarkdownMessageGesture(view,null)
            assertTrue(view.isTextSelectable)
            assertEquals(1,calls)
            assertSame(android.text.method.LinkMovementMethod.getInstance(),view.movementMethod)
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
