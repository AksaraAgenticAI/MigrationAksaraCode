package my.aksara.nativeapp.feature.graph

import android.graphics.Bitmap
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import java.io.File
import my.aksara.nativeapp.VisualTestActivity
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.core.storage.*
import my.aksara.nativeapp.feature.chat.*
import my.aksara.nativeapp.feature.core.WorkspaceDirectory
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** The Graph in Core, with fixtures: nothing is stored and no provider is contacted. */
class GraphUiTest {
    @get:Rule val compose=createAndroidComposeRule<VisualTestActivity>()
    private val theme=AksaraThemeState.theme
    @After fun restore(){compose.runOnUiThread{AksaraThemeState.set(theme)}}

    private val day=86_400_000L;private val start=System.currentTimeMillis()-120*day
    private fun told(topic:String,text:String)="[Pengetahuan pengguna] $topic => $text"
    private val facts=listOf("Minuman" to "Kopi tanpa gula","Gitar" to "Belajar fingerpicking","Projek Pokok" to "Kebun di balkoni","Tidur" to "Tidur sebelum 11",
        "Membaca" to "Satu muka sehari","Kucing" to "Dua ekor kucing","Basikal" to "Berbasikal hujung minggu","Masak" to "Kurang manis")
    private fun dream(at:Int,kind:DreamingKnowledge.Kind,text:String,conflict:Boolean=false)=
        DreamingKnowledge.Entry(kind,text,"a$at","groq",start+at*9*day,if(conflict)"nota" else "",conflict=conflict).row()
    private val notes=(facts.map{told(it.first,it.second)}+told("Individu Jenna","Kawan; Umur 24 tahun")+(0 until 10).map{
        dream(it,if(it==4)DreamingKnowledge.Kind.IDEA else DreamingKnowledge.Kind.KNOWLEDGE,if(it==4)"Buat jurnal hujan untuk kebun" else "Nota pengetahuan nombor $it tentang tanaman",it>7)}).joinToString("\n")
    private val stamps=facts.mapIndexed{at,it->FactStamp(it.first,1,start+at*12*day,sourceMessageId="u${at%4}")}
    private val refs=MemoryBook.entries(notes,stamps).map{MemoryBook.subjectRef(it)}
    private val archive=(0 until 10).flatMap{listOf(Message("u$it","user","Perbualan nombor $it",at=start+it*9*day),Message("a$it","assistant","Jawapan",at=start+it*9*day+1,provider="groq"))}
    private val state=ChatState(loaded=true,memoryEnabled=true,memoryNotes=notes,archive=archive,sessionStarts=(0 until 10).map{"u$it"},
        learning=LearningSnapshot(factStamps=stamps,topics=refs.withIndex().filter{it.index%4!=3}.associate{it.value to MemoryMeaning.SUBJECTS[it.index%3].id}))

    private fun open(theme:String="light"){
        compose.runOnUiThread{AksaraThemeState.set(theme)}
        compose.setContent{
            val haze=remember{HazeState()}
            Box(Modifier.fillMaxSize()){
                ChatWallpaper(Modifier.fillMaxSize().hazeSource(haze))
                CompositionLocalProvider(LocalBackdrop provides haze){
                    WorkspaceDirectory(WorkspaceDestination.CORE,state,closeNotes={refs.zipWithNext().map{(a,b)->Triple(a,b,.5f)}})
                }
            }
        }
        compose.waitForIdle()
    }
    private fun graph(tab:String="Memory"){
        compose.onNodeWithTag("dashboard-module-graph").assertIsDisplayed().performClick()
        // "Explore" is also a page of the bar below, which carries a tag.
        compose.onNode(hasText(tab) and hasClickAction() and hasTestTag("workspace-nav-explore").not()).performClick()
        compose.waitUntil(20_000){compose.onAllNodesWithTag("graph-canvas").fetchSemanticsNodes().isNotEmpty()}
        compose.waitForIdle()
    }
    private fun nodes()=compose.onNodeWithTag("graph-canvas").fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.ContentDescription].single().filter{it.isDigit()}.toInt()
    private fun find(word:String){
        compose.onNode(hasSetTextAction()).performTextInput(word);compose.waitForIdle()
        compose.onAllNodes(hasText(word,substring=true) and hasClickAction() and hasSetTextAction().not()).onFirst().performClick();compose.waitForIdle()
    }
    private fun keep(name:String){
        compose.waitForIdle()
        val dir=File(compose.activity.applicationContext.getExternalFilesDir(null),"evidence").apply{mkdirs()}
        val bitmap=compose.onAllNodes(isRoot()).onFirst().captureToImage().asAndroidBitmap()
        File(dir,"graph-$name.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
    }

    /** A name is first cut out of the web and then written: the cut must leave the letters as thin as they were. */
    @Test fun aNameStaysReadableAfterItWasCutOutOfTheWeb(){
        var alike:Boolean?=null
        compose.setContent{
            val measurer=rememberTextMeasurer(0)
            SideEffect{
                fun drawn(cut:Boolean):IntArray{
                    val line=measurer.measure("Aksara",TextStyle(fontSize=12.sp));val picture=ImageBitmap(160,60)
                    CanvasDrawScope().draw(Density(1f),LayoutDirection.Ltr,androidx.compose.ui.graphics.Canvas(picture),Size(160f,60f)){
                        if(cut)cutWord(line,Offset(8f,8f),Stroke(6f));writeWord(line,Color.Black,Offset(8f,8f))}
                    return picture.toPixelMap().buffer
                }
                val plain=drawn(false);alike=plain.any{it!=0}&&plain.contentEquals(drawn(true))
            }
        }
        compose.waitForIdle();assertEquals(true,alike)
    }
    @Test fun coreOpensTheMemoryGraphAndBackReturns(){
        open();keep("core");graph();keep("memory")
        compose.onNodeWithTag("graph-timeline").assertIsDisplayed()
        compose.onAllNodesWithText("Sample",substring=true).assertCountEquals(0)
        compose.onNodeWithContentDescription("Back").performClick();compose.waitForIdle()
        compose.onNodeWithTag("dashboard-module-graph").assertIsDisplayed()
    }
    @Test fun coreSaysWhatTheGraphHoldsAndTheJournalOpensInAWindow(){
        open();val counted=MemoryBook.entries(notes).size.toString()
        compose.waitUntil(20_000){compose.onAllNodesWithText(counted,useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithTag("graph-totals",useUnmergedTree=true).assertIsDisplayed()
        compose.onNodeWithTag("explore-grid").performScrollToNode(hasTestTag("journal-more"))
        // The grid runs on behind the bar below: pull the button clear of it before pressing.
        compose.onNodeWithTag("explore-grid").performTouchInput{swipeUp()};compose.waitForIdle()
        compose.onNodeWithTag("journal-more").performClick()
        compose.waitUntil(20_000){compose.onAllNodesWithText("Integrated Apps").fetchSemanticsNodes().isNotEmpty()};keep("journal")
        compose.onNode(hasSetTextAction()).performTextInput("Silero");compose.waitForIdle()
        compose.onNodeWithText("Silero VAD").assertIsDisplayed();compose.onAllNodesWithText("Integrated Apps").assertCountEquals(0)
    }
    @Test fun aMemoryOpensAndShowsHowItConnects(){
        open();graph();find("fingerpicking")
        compose.onNodeWithTag("graph-sheet").assertIsDisplayed();compose.onNodeWithText("Came from").assertIsDisplayed();keep("selected")
        compose.onNodeWithText("Connect").performClick();compose.waitForIdle()
        compose.onNodeWithText("Tap another memory").assertIsDisplayed()
        // Another node is drawn, not laid out: tap about the picture until one is met.
        val canvas=compose.onNodeWithTag("graph-canvas")
        run{for(y in 1..9)for(x in 1..9){canvas.performTouchInput{click(androidx.compose.ui.geometry.Offset(width*x/10f,height*.55f*y/10f))};compose.mainClock.advanceTimeBy(400)
            if(compose.onAllNodesWithText("How they connect").fetchSemanticsNodes().isNotEmpty())return@run}}
        compose.onNodeWithText("How they connect").assertIsDisplayed();keep("path")
        compose.onNodeWithContentDescription("Close").performClick();compose.waitForIdle()
        compose.onNodeWithTag("graph-filters").assertIsDisplayed()
    }
    @Test fun filtersChangeWhatIsShown(){
        open();graph()
        val all=nodes()
        compose.onNodeWithTag("graph-filters").performClick();compose.waitForIdle();keep("filters")
        compose.onNodeWithText("Facts").performClick();compose.waitForIdle()
        assertTrue(nodes()<all)
        compose.onNodeWithText("Facts").performClick();compose.waitForIdle()
        assertEquals(all,nodes())
    }
    @Test fun openSourceShowsAWorkWithItsLicence(){
        open();graph("Open Source");keep("source")
        find("Mochy");compose.onNodeWithText("GPL-3.0-only").assertIsDisplayed();compose.onNodeWithText("View Repo").assertIsDisplayed()
        // The pressed work becomes the middle of a web of its own, with its parts round it.
        compose.waitUntil(20_000){nodes()<60};keep("source-selected")
        compose.onNodeWithTag("graph-sheet-pull").performClick();compose.waitForIdle();compose.onNodeWithTag("graph-sheet-list").performScrollToNode(hasText("Metrolist"));keep("source-list")
    }
    @Test fun bisikAndSaraSayWhatWasMadeOfThem(){
        open();graph("Open Source")
        for((name,about) in listOf("Bisik" to "The mascot of Aksara.","Sara" to "Original model")){
            val whole=nodes();find(name);compose.onAllNodesWithTag("bisik-header").assertCountEquals(0);compose.onNodeWithText(about).assertIsDisplayed();compose.waitUntil(20_000){nodes()<whole};keep("source-"+name.lowercase())
            compose.onNodeWithContentDescription("Close").performClick();compose.waitUntil(20_000){nodes()==whole}
        }
    }
    @Test fun exploreInDarkSaysHowVoiceChatWorks(){
        open("dark");graph("Explore");keep("dark-explore")
        find("Voice Chat");compose.onNodeWithText("Direct").assertIsDisplayed();compose.onNodeWithText("Open Voice Chat").assertIsDisplayed();keep("dark-voice-chat")
    }
    @Test fun liquidGlassKeepsTheGraphReadable(){open("default");keep("glass-core");graph("Explore");keep("glass-explore")}
    @Test fun memoryInDark(){open("dark");graph();keep("dark-memory")}
}
