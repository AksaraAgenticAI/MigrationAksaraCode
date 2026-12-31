package my.aksara.nativeapp.feature.explore

import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import my.aksara.nativeapp.feature.chat.ChatWallpaper
import my.aksara.nativeapp.VisualTestActivity
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.chat.ExploreContent
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

class LearningWorkspaceDeviceTest{
    @get:Rule val compose=createAndroidComposeRule<VisualTestActivity>()

    @Test fun selectedLessonRealStoreAndBrainRead(){
        val base=InstrumentationRegistry.getInstrumentation().targetContext
        val folder=File(base.cacheDir,"learning-device-"+System.nanoTime()).apply{mkdirs()}
        val context=object:ContextWrapper(base){override fun getNoBackupFilesDir()=folder}
        try{
            val a=LearningLibrary().import("Gravity\nBoth masses accelerate equally")
            val lesson=a.active!!
            val saved=a.update(lesson.completePage().copy(
                classroom=Classroom("Gravity").save(),inquiry=Inquiry("10","9.81").predict("Same").save(),
                personalNotes="Private lesson note",
                board=listOf(listOf(LessonPoint(.2f,.3f),LessonPoint(.8f,.7f)))))
            LearningLibraryStore.save(context,saved)
            assertEquals(saved,LearningLibraryStore.read(context))
            assertEquals(saved.active!!.material,ExploreStore.read(context,"learning"))
            assertFalse(ExploreStore.read(context,"learning").contains("Private lesson note"))
            assertEquals("Gravity",Classroom.restore(ExploreStore.read(context,"classroom")).topic)
            assertEquals("Same",Inquiry.restore(ExploreStore.read(context,"inquiry")).prediction)
            val next=saved.import("Another lesson\nA different subject")
            LearningLibraryStore.save(context,next)
            assertTrue(ExploreStore.read(context,"classroom").isBlank())
            assertEquals(saved.active,LearningLibraryStore.read(context).select(lesson.id).active)
        }finally{folder.deleteRecursively()}
    }
    @Test fun reopenMigratesOnceThenRepairsOnlyProjection(){
        val base=InstrumentationRegistry.getInstrumentation().targetContext
        val folder=File(base.cacheDir,"learning-reopen-"+System.nanoTime()).apply{mkdirs()}
        val context=object:ContextWrapper(base){override fun getNoBackupFilesDir()=folder}
        val canonical=File(folder,"explore-learning-library.json")
        val legacy="Gravity\nBoth bodies accelerate equally"
        try{
            ExploreStore.save(context,"learning",legacy)
            ExploreStore.save(context,"lesson","1\n"+legacy)
            assertEquals(legacy,LearningLibraryStore.read(context).active!!.material)
            assertFalse("Brain read must not migrate",canonical.exists())

            val blocker=File(folder,canonical.name+".new").apply{mkdir();File(this,"blocker").writeText("test")}
            try{
                assertThrows(java.io.IOException::class.java){LearningLibraryStore.openForWorkspace(context)}
                assertFalse(canonical.exists())
                assertEquals(legacy,ExploreStore.read(context,"learning"))
            }finally{blocker.deleteRecursively()}

            val first=LearningLibraryStore.openForWorkspace(context)
            assertTrue(first.projectionReady)
            assertEquals(1,first.library.active!!.page)
            assertEquals(first.library,LearningLibraryStore.read(context))
            val bytes=canonical.readBytes()
            assertTrue(canonical.setLastModified(1_650_000_000_000L))
            val originalTimestamp=canonical.lastModified()
            ExploreStore.save(context,"learning","Stale selected copy")
            assertEquals(first.library,LearningLibraryStore.read(context))
            assertEquals("Stale selected copy",ExploreStore.read(context,"learning"))
            assertTrue(LearningLibraryStore.openForWorkspace(context).projectionReady)
            assertEquals(legacy,ExploreStore.read(context,"learning"))
            assertArrayEquals(bytes,canonical.readBytes())
            assertEquals(originalTimestamp,canonical.lastModified())

            // A failed derived write cannot erase the successful canonical update.
            val badProjection=File(folder,"explore-learning.txt.new").apply{mkdir();File(this,"blocker").writeText("test")}
            val next=first.library.import("Another lesson\nNew material")
            try{
                assertFalse(LearningLibraryStore.save(context,next))
                assertEquals(next,LearningLibraryStore.read(context))
                assertEquals(legacy,ExploreStore.read(context,"learning"))
            }finally{badProjection.deleteRecursively()}
            assertTrue(LearningLibraryStore.openForWorkspace(context).projectionReady)
            assertEquals("Another lesson\nNew material",ExploreStore.read(context,"learning"))

            // Do not treat corrupt authoritative content as missing or overwrite it from projection.
            canonical.writeText("not json")
            assertThrows(org.json.JSONException::class.java){LearningLibraryStore.openForWorkspace(context)}
            assertEquals("not json",canonical.readText())
            assertEquals("Another lesson\nNew material",ExploreStore.read(context,"learning"))
        }finally{folder.deleteRecursively()}
    }
    @Test fun nativeLessonQuizAndBoardWorkspace(){
        // A test course is user-authored fixture input, not a simulated live provider answer.
        val context=compose.activity
        val dir=context.noBackupFilesDir
        val files=listOf("explore-learning-library.json","explore-learning.txt","explore-lesson.txt","explore-attempt.txt","explore-classroom.txt","explore-inquiry.txt")
        val backup=files.associateWith{File(dir,it).takeIf(File::exists)?.readBytes()}
        try{
            val unique="Fixture learning "+System.nanoTime()
            val material="$unique\nGravity accelerates masses equally.\nWhich falls first? :: Both\nWhat causes it? :: Gravity"
            var drafted=""
            var officeReport=""
            compose.setContent{
                val scope=rememberCoroutineScope()
                val work=remember{Work(scope,"Error","Done")}
                // Mirror the production Explore modal: an actual wallpaper backdrop and IME-safe
                // viewport are required for the same native glass controls under every theme.
                val scene=remember{HazeState()}
                Box(Modifier.fillMaxSize()){
                    ChatWallpaper(Modifier.fillMaxSize().hazeSource(scene))
                    CompositionLocalProvider(LocalBackdrop provides scene){
                        Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding()){
                            LearningWorkspace(work,material,{}, {drafted=it}, {}, {""},{false},{""},false,{officeReport=it})
                        }
                    }
                }
            }
            compose.waitUntil(10_000){compose.onAllNodesWithTag("learning-lesson-canvas").fetchSemanticsNodes().isNotEmpty()}
            val originalTheme=compose.runOnUiThread{AksaraThemeState.theme}
            try{
                for(theme in listOf("light","dark","default")){
                    compose.runOnUiThread{AksaraThemeState.set(theme)}
                    compose.onNodeWithTag("learning-lesson-canvas").assertIsDisplayed()
                    for(tab in listOf("lesson","classroom","quiz","board","lab"))
                        compose.onNodeWithTag("learning-tab-"+tab).assertIsDisplayed()
                    compose.onNodeWithTag("learning-tab-lesson").assertIsSelected()
                    for(action in listOf("Library","Notes","Ask AI","Office"))
                        compose.onNodeWithText(action).assertIsDisplayed()
                    shot("learning-lesson-$theme")
                }
                compose.onNodeWithText("Notes").performClick()
                compose.onNodeWithContentDescription("Personal notes").performTextInput("My private note")
                compose.onNodeWithText("Save").performClick()
                compose.waitUntil(10_000){LearningLibraryStore.read(context).active?.personalNotes=="My private note"}
                compose.onNodeWithTag("learning-lesson-canvas").assertIsDisplayed()
                compose.onNodeWithText("Ask AI").performClick()
                compose.runOnIdle{
                    assertTrue(drafted.contains(unique))
                    assertFalse(drafted.contains("My private note"))
                }
                compose.onNodeWithText("Office").performClick()
                compose.runOnIdle{
                    assertTrue(officeReport.contains(unique))
                    assertFalse(officeReport.contains("My private note"))
                }
                compose.onNodeWithText("Next").performClick()
                compose.waitUntil(10_000){LearningLibraryStore.read(context).active?.visited?.isNotEmpty()==true}
                compose.onNodeWithTag("learning-tab-quiz").assertIsDisplayed().performClick().assertIsSelected()
                compose.onNodeWithText("Start quiz").performClick()
                compose.waitUntil(10_000){compose.onAllNodesWithTag("learning-quiz-choice-A").fetchSemanticsNodes().isNotEmpty()}
                compose.onNodeWithTag("learning-quiz-choice-A").performClick()
                compose.onNodeWithText("Submit").performClick()
                compose.waitUntil(10_000){
                    val quiz=LearningLibraryStore.read(context).active?.quiz.orEmpty()
                    quiz.isNotBlank()&&StudyAttempt.restore(quiz).second.answers.size==1
                }
                shot("learning-quiz")
                compose.onNodeWithTag("learning-tab-board").assertIsDisplayed().performClick().assertIsSelected()
                compose.onNodeWithTag("learning-board-canvas").performTouchInput{swipe(Offset(10f,10f),Offset(90f,60f))}
                compose.waitUntil(10_000){LearningLibraryStore.read(context).active?.board?.isNotEmpty()==true}
                shot("learning-board")
                compose.onNodeWithTag("learning-tab-classroom").assertIsDisplayed().performClick().assertIsSelected()
                compose.onNodeWithText("Open classroom").performClick()
                compose.waitUntil(10_000){compose.onAllNodesWithText("Teacher").fetchSemanticsNodes().isNotEmpty()}
                shot("learning-classroom-ready")
                compose.onNodeWithTag("learning-tab-lab").assertIsDisplayed().performClick().assertIsSelected()
                compose.onNodeWithTag("learning-lab-canvas").assertIsDisplayed()
                shot("learning-lab-initial")
                compose.onNodeWithText("Run experiment").performClick()
                compose.onNodeWithTag("learning-lab-predict-scroll").performScrollToNode(hasContentDescription("Which ball lands first? Why?"))
                compose.onNodeWithContentDescription("Which ball lands first? Why?").performTextInput("Both have equal acceleration")
                compose.onNodeWithText("Save prediction").performClick()
                compose.waitUntil(10_000){compose.onAllNodesWithTag("learning-lab-canvas").fetchSemanticsNodes().isNotEmpty()}
                compose.onNodeWithText("Run experiment").performClick()
                compose.onNodeWithTag("learning-lab-scroll").performScrollToNode(hasContentDescription("Record an observation"))
                compose.onNodeWithContentDescription("Record an observation").performTextInput("Both reached the ground together.")
                compose.waitUntil(10_000){compose.onAllNodes(hasText("Save observation") and isEnabled()).fetchSemanticsNodes().isNotEmpty()}
                compose.onNodeWithTag("learning-lab-scroll").performScrollToNode(hasText("Save observation"))
                compose.onNodeWithText("Save observation").assertIsDisplayed().performClick()
                compose.waitUntil(10_000){LearningLibraryStore.read(context).active?.inquiry?.takeIf{it.isNotBlank()}?.let{Inquiry.restore(it).observed.isNotBlank()}==true}
                shot("learning-lab-observed")
            }finally{compose.runOnUiThread{AksaraThemeState.set(originalTheme)}}
        }finally{
            compose.runOnIdle{
                for((name,bytes) in backup){val file=File(dir,name);if(bytes==null)file.delete() else file.writeBytes(bytes)}
            }
        }
    }
    private fun shot(name:String){
        compose.waitForIdle()
        val folder=File(compose.activity.getExternalFilesDir(null),"evidence").apply{mkdirs()}
        assertTrue(UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).takeScreenshot(File(folder,"$name.png")))
    }
}
