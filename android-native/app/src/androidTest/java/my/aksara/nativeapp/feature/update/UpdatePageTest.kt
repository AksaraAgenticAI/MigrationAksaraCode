package my.aksara.nativeapp.feature.update

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import my.aksara.nativeapp.VisualTestActivity
import my.aksara.nativeapp.core.design.LocalBackdrop
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class UpdatePageTest {
    @get:Rule val compose=createAndroidComposeRule<VisualTestActivity>()
    @Test fun everyFixtureShowsItsOwnAction(){
        var name by mutableStateOf("update-current")
        val taps=mutableListOf<String>()
        val actions=UpdateActions(check={taps+="check"},downloadAndInstall={taps+="download"},cancel={taps+="cancel"})
        compose.setContent{
            val scene=remember{HazeState()}
            Box(Modifier.fillMaxSize().hazeSource(scene))
            CompositionLocalProvider(LocalBackdrop provides scene){key(name){UpdateScreen(UpdatePageFixtures.states.getValue(name),actions,current=UpdatePageFixtures.states.getValue("update-up-to-date").release){}}}
        }
        for((next,label) in listOf("update-current" to "Check for Updates","update-available" to "Download & Install","update-downloading" to "Cancel","update-up-to-date" to "Check for Updates")){
            compose.runOnIdle{name=next}
            compose.waitForIdle()
            compose.onNodeWithText("Update").assertIsDisplayed()
            // The page is about the release that is offered, then about what is happening to it, and otherwise about the version in use.
            compose.onNodeWithText(when(next){"update-available"->"Fixture Release";"update-downloading"->"Downloading";else->ReleaseIdentity.name},substring=true).assertExists()
            if(next=="update-available")compose.onNodeWithText("Available release · Build 899",substring=true).assertExists()
            if(next!="update-downloading")compose.onNodeWithText("Fixture note: first example line.").assertExists()
            compose.onNodeWithTag("update-action").performScrollTo().assert(hasText(label) or hasAnyDescendant(hasText(label))).performClick()
        }
        compose.runOnIdle{assertEquals(listOf("check","download","cancel","check"),taps)}
    }
}
