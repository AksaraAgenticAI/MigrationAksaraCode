package my.aksara.nativeapp

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import my.aksara.nativeapp.feature.selection.SelectedTextSheet
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class SelectedTextTest {
    @get:Rule val compose=createAndroidComposeRule<VisualTestActivity>()

    /** The shared sheet is one node of the merged tree: its buttons stay separate there, its plain texts do not. */
    private fun text(tag:String)=compose.onNodeWithTag(tag,useUnmergedTree=true)
    private fun waitForResult()=compose.waitUntil(5_000L){compose.onAllNodesWithTag("selected-result",useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty()}

    /** Nothing is asked before a choice; the answer of that choice replaces the selection only where that is possible. */
    @Test fun aChoiceIsAskedOnceAndCanReplaceTheSelection() {
        var asked=0;var replaced="";var draft=""
        compose.setContent {
            SelectedTextSheet("Selamat pagi",editable=true,locked=false,onUnlock={_,_->fail("not locked")},onClose={},onReplace={replaced=it},onChat={draft=it}){_,_,_->asked++;"Good morning"}
        }
        text("selected-text").assertIsDisplayed()
        compose.onNodeWithTag("selected-replace").assertDoesNotExist()
        assertEquals(0,asked)
        compose.onNodeWithTag("selected-translate").performClick()
        waitForResult()
        compose.onNodeWithTag("selected-replace").performScrollTo().performClick()
        compose.onNodeWithTag("selected-chat").performScrollTo().performClick()
        compose.runOnIdle{assertEquals(1,asked);assertEquals("Good morning",replaced);assertTrue(draft.startsWith("Selamat pagi\n\n")&&draft.endsWith("Good morning"))}
        // An explanation is not a replacement.
        compose.onNodeWithTag("selected-explain").performScrollTo().performClick()
        waitForResult()
        compose.onNodeWithTag("selected-replace").assertDoesNotExist()
    }

    /** With the Vault on, the text is sent only after the identity check succeeds. */
    @Test fun theVaultIsAskedFirst() {
        var asked=0
        val allow=mutableStateOf(false)
        compose.setContent {
            SelectedTextSheet("Selamat pagi",editable=false,locked=true,onUnlock={success,failure->if(allow.value)success() else failure("Cancelled")},onClose={},onReplace={},onChat={}){_,_,_->asked++;"Good morning"}
        }
        compose.onNodeWithTag("selected-translate").performClick()
        text("selected-error").assertIsDisplayed()
        compose.runOnIdle{assertEquals(0,asked);allow.value=true}
        compose.onNodeWithTag("selected-translate").performClick()
        waitForResult()
        compose.runOnIdle{assertEquals(1,asked)}
        compose.onNodeWithTag("selected-replace").assertDoesNotExist()
    }
}
