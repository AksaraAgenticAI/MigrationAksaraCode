package my.aksara.nativeapp.feature.update

import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import my.aksara.nativeapp.VisualTestActivity
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class UpdatePageTest {
    @get:Rule val compose=createAndroidComposeRule<VisualTestActivity>()
    @Test fun everyFixtureShowsItsOwnAction(){
        var name by mutableStateOf("update-current")
        val taps=mutableListOf<String>()
        val actions=UpdateActions(check={taps+="check"},downloadAndInstall={taps+="download"},cancel={taps+="cancel"})
        compose.setContent{key(name){UpdateScreen(UpdatePageFixtures.states.getValue(name),actions){}}}
        for((next,label) in listOf("update-current" to "Check for Updates","update-available" to "Download & Install","update-downloading" to "Cancel","update-up-to-date" to "Check for Updates")){
            compose.runOnIdle{name=next}
            compose.waitForIdle()
            compose.onNodeWithText("Update").assertIsDisplayed()
            // While it is being fetched the card says so; otherwise it carries the release's name.
            if(next=="update-downloading")compose.onNodeWithText("Downloading",substring=true).assertExists() else compose.onNodeWithText(ReleaseIdentity.name).assertExists()
            if(next=="update-available")compose.onNodeWithText("Available release · Build 899",substring=true).assertExists()
            compose.onNodeWithTag("update-action").performScrollTo().assert(hasText(label) or hasAnyDescendant(hasText(label))).performClick()
        }
        compose.runOnIdle{assertEquals(listOf("check","download","cancel","check"),taps)}
    }
}
