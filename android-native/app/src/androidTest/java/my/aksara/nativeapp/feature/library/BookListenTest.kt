package my.aksara.nativeapp.feature.library

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import dev.chrisbanes.haze.HazeState
import my.aksara.nativeapp.VisualTestActivity
import my.aksara.nativeapp.core.design.LocalBackdrop
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** The controls and the remembered place. Whether a voice is installed differs between emulators, so sound is not judged here. */
class BookListenTest {
    @get:Rule val compose=createAndroidComposeRule<VisualTestActivity>()
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs get()=context.getSharedPreferences("gutenberg_reader",Context.MODE_PRIVATE)
    private val id=999_999
    @After fun end(){compose.runOnUiThread{BookListener.stop()};prefs.edit().remove("listen-$id").remove("position-$id").commit()}

    @Test fun theHeadphonesStartTheBookAndItsPlaceIsKept() {
        val text=(1..60).joinToString("\n\n"){"Paragraph $it begins here. It ends with this sentence."}
        val blocks=readingBlocks(text)
        compose.setContent{
            CompositionLocalProvider(LocalBackdrop provides remember{HazeState()}){GutenbergReader(id,"Test book","Author",text,blocks,prefs,0){}}
        }
        compose.onNodeWithContentDescription("Listen to this book").performClick()
        compose.waitUntil(15_000){BookListener.book?.id==id}
        compose.onNodeWithTag("book-listen-bar").assertIsDisplayed()
        assertEquals("gutenberg",compose.runOnUiThread{BookListener.activity(false)}?.module)
        // Paused, so that a voice reading on cannot move the place that is checked.
        compose.runOnUiThread{BookListener.pause();BookListener.moveTo(5)}
        val place=bookPosition(blocks,BookListener.book!!.pieces[5])
        compose.waitUntil(10_000){prefs.getInt("listen-$id",-1)==place}
        assertTrue(BookListener.paused)
        compose.runOnUiThread{BookListener.stop()}
        compose.waitForIdle()
        compose.onNodeWithTag("book-listen-bar").assertDoesNotExist()
        compose.onNodeWithContentDescription("Listen to this book").assertIsDisplayed()
    }
}
