package my.aksara.nativeapp.feature.chat

import android.graphics.Bitmap
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import java.io.File
import my.aksara.nativeapp.VisualTestActivity
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.core.storage.*
import my.aksara.nativeapp.feature.core.WorkspaceDirectory
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** The Dreaming Memory pages in the real Settings window. Fixtures only: nothing is stored and no provider is contacted. */
class DreamingMemoryUiTest {
    @get:Rule val compose=createAndroidComposeRule<VisualTestActivity>()
    private val name="[Pengetahuan pengguna] Identiti => Zed"
    private fun dream(text:String,source:String)=DreamingKnowledge.Entry(DreamingKnowledge.Kind.DECISION,text,source,"groq",1_766_000_000_000L,"zeta",conflict=true).row()
    private val friend="[Pengetahuan pengguna] Individu Jenna => Umur 24 tahun; Kawan"
    private var notes by mutableStateOf(listOf(name,friend,"[Pilihan pengguna] Minat: kopi => Suka kopi",
        dream("Zeta kekal guna SQLite","a1"),dream("Zeta bertukar kepada Room","a2")).joinToString("\n"))

    private fun open(){
        compose.setContent {
            val haze=remember{HazeState()}
            ChatWallpaper(Modifier.fillMaxSize().hazeSource(haze))
            CompositionLocalProvider(LocalBackdrop provides haze){
                AksaraSettings(ChatState(loaded=true,memoryEnabled=true,memoryNotes=notes,learning=LearningSnapshot(pendingSources=3,dreams=listOf(DreamRecord(1_766_000_000_000L,4,3,1,listOf(MemoryBook.ref(MemoryBook.entries(friend).single())),emptyList())))),
                    "",{},{_,next->notes=next},{},{},{false},{false},{},{false},{},initialSection="memory-summary")
            }
        }
        compose.waitForIdle()
    }
    private fun keep(name:String){
        val dir=File(compose.activity.applicationContext.getExternalFilesDir(null),"evidence").apply{mkdirs()}
        val bitmap=compose.onAllNodes(isRoot()).onFirst().captureToImage().asAndroidBitmap()
        File(dir,"dreaming-$name.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
    }
    private fun tap(text:String)=compose.onNodeWithText(text).performScrollTo().performClick().also{compose.waitForIdle()}

    @Test fun homeSaysWhatIsKnownAndAboutMeSavesOnlyWhatWasTyped(){
        open()
        for(text in listOf("Resting","About Me","What Aksara Remembers","Answers That Disagree","Dream History"))compose.onNodeWithText(text).performScrollTo().assertIsDisplayed()
        // A row says its title only; what is known is read on its page.
        for(text in listOf("Zed","4 read"))compose.onAllNodesWithText(text,substring=true).assertCountEquals(0)
        keep("home")
        tap("About Me")
        compose.onNodeWithContentDescription("What Aksara calls you").performScrollTo().performTextInput("Zee")
        keep("about")
        // A dream that ends while the page is open neither clears the field nor is lost by saving.
        compose.runOnIdle{notes+="\n[Pengetahuan pengguna] Umur => 30 tahun"}
        compose.waitForIdle()
        tap("Save")
        assertTrue(notes,notes.contains("Panggilan => Zee")&&notes.contains(name)&&notes.contains("30 tahun"))
        compose.onNodeWithText("What Aksara Remembers").performScrollTo().assertIsDisplayed()
    }

    @Test fun aDreamOpensToWhatItLearnedAndBackLeadsToIt(){
        open()
        tap("Dream History");keep("history")
        compose.onAllNodesWithText("read",substring=true).assertCountEquals(0)
        compose.onNodeWithText("Dec",substring=true).performClick();compose.waitForIdle();keep("dream")
        tap("Jenna");keep("person")
        compose.onNodeWithText("Kawan").assertIsDisplayed()
        tap("Forget")
        compose.onAllNodesWithText("Forget").onLast().performClick();compose.waitForIdle()
        assertFalse(notes.contains("Jenna"))
        compose.onNodeWithText("forgotten since",substring=true).assertIsDisplayed()
    }

    @Test fun aDisputedAnswerIsSettledAndAFactIsForgotten(){
        open()
        tap("Answers That Disagree");keep("disagree")
        tap("Zeta kekal guna SQLite");keep("detail")
        tap("Keep the First")
        assertTrue(notes.contains("SQLite"));assertFalse(notes.contains("Room"))
        compose.onNodeWithContentDescription("Back").performClick();compose.waitForIdle()
        tap("Facts and Preferences")
        tap("Suka kopi")
        tap("Forget")
        compose.onAllNodesWithText("Forget").onLast().performClick();compose.waitForIdle()
        assertFalse(notes.contains("kopi"));assertTrue(notes.contains(name))
    }

    @Test fun reportIsLastAndChatSettingsRetainSessionsWithoutDuplicateMemory(){
        compose.setContent { AksaraScreen(ChatState(loaded=true,memoryEnabled=true),initialOverlay="settings") }
        fun top(text:String)=compose.onNodeWithText(text).fetchSemanticsNode().positionInRoot.y
        assertTrue(top("Report a Problem")>top("About"))
        compose.onNodeWithText("Dreaming Memory").assertDoesNotExist()
        compose.onAllNodesWithText("Chat").onLast().performScrollTo().performClick()
        for(text in listOf("Session","Export JSON","Import JSON"))compose.onNodeWithText(text).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Dreaming Memory").assertDoesNotExist()
    }

    @Test fun dreamingMemoryOpensFromCoreAndBackReturnsToCore(){
        compose.setContent {
            var page by remember{mutableIntStateOf(WorkspaceDestination.CHAT.page)}
            val navigation=remember{WorkspaceNavigation{page=it}}
            val workspace=rememberSaveableStateHolder()
            val haze=remember{HazeState()}
            Box(Modifier.fillMaxSize()){
                ChatWallpaper(Modifier.fillMaxSize().hazeSource(haze))
                CompositionLocalProvider(LocalBackdrop provides haze,LocalWorkspaceNavigation provides navigation){
                    workspace.SaveableStateProvider(page){
                        if(page==WorkspaceDestination.CORE.page)WorkspaceDirectory(WorkspaceDestination.CORE)
                        else AksaraScreen(ChatState(loaded=true,memoryEnabled=true))
                    }
                }
            }
        }
        compose.onNodeWithTag("workspace-nav-core").performClick()
        compose.onNodeWithTag("dashboard-module-persona").assertIsDisplayed()
        compose.onNodeWithTag("dashboard-module-dreaming-memory").assertIsDisplayed().performClick()
        for(text in listOf("Memory","About Me","Dream History","Clear Memory"))compose.onNodeWithText(text).performScrollTo().assertIsDisplayed()
        keep("settings-page")
        compose.onNodeWithText("About Me").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Clear Memory").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithTag("dashboard-module-persona").assertIsDisplayed()
        compose.onNodeWithTag("dashboard-module-dreaming-memory").assertIsDisplayed()
        for(text in listOf("Memory","About Me","Clear Memory","Session"))compose.onNodeWithText(text).assertDoesNotExist()
        // Re-enter the real Chat destination after the directory child and its
        // saveable state have been disposed. Opening gear must show Settings root.
        compose.onNodeWithTag("workspace-nav-chat").performClick()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Usage").assertIsDisplayed()
        compose.onNodeWithText("Customize").assertExists()
        for(text in listOf("About Me","Clear Memory","Dream History","AI Models"))compose.onNodeWithText(text).assertDoesNotExist()
    }

    @Test fun coreShowsFourStandaloneModelRowsAndE5ReturnsToCore(){
        var mode by mutableStateOf("adaptive")
        compose.setContent {
            val haze=remember{HazeState()}
            Box(Modifier.fillMaxSize()){
                ChatWallpaper(Modifier.fillMaxSize().hazeSource(haze))
                CompositionLocalProvider(LocalBackdrop provides haze){
                    WorkspaceDirectory(WorkspaceDestination.CORE,ChatState(loaded=true,mode=mode),onMode={mode=it})
                }
            }
        }
        val grid=compose.onNodeWithTag("explore-grid")
        compose.onNodeWithTag("dashboard-module-persona").assertIsDisplayed()
        compose.onNodeWithText("Persona").assertIsDisplayed()
        compose.onNodeWithTag("dashboard-module-dreaming-memory").assertIsDisplayed()
        compose.onNodeWithText("AI Models").assertDoesNotExist()
        for(label in listOf("ILMU","Aksara","Askesis","E5-Small")){
            // The card of the Journal below also says Aksara, as a whole and inside.
            val row=hasText(label) and !hasTestTag("journal-latest-change") and !hasAnyAncestor(hasTestTag("journal-latest-change"))
            grid.performScrollToNode(row)
            compose.onNode(row).assertIsDisplayed().assertHasClickAction()
        }
        compose.onNodeWithText("Thinking Mode").assertDoesNotExist()
        compose.onNodeWithText("E5-Small").performClick()
        compose.onNodeWithText("E5-Small Retrieval").assertIsDisplayed()
        compose.onNodeWithText("Askesis").assertDoesNotExist()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitForIdle()
        assertEquals("adaptive",mode)
        grid.performScrollToNode(hasText("E5-Small"))
        compose.onNodeWithText("E5-Small").assertIsDisplayed()
        compose.onNodeWithText("Thinking Mode").assertDoesNotExist()
    }
}
