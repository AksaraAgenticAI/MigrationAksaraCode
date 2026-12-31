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
                board=listOf(listOf(LessonPoint(.2f,.3f),LessonPoint(.8f,.7f)))))
            LearningLibraryStore.save(context,saved)
            assertEquals(saved,LearningLibraryStore.read(context))
            assertEquals(saved.active!!.material,ExploreStore.read(context,"learning"))
            assertEquals("Gravity",Classroom.restore(ExploreStore.read(context,"classroom")).topic)
            assertEquals("Same",Inquiry.restore(ExploreStore.read(context,"inquiry")).prediction)
            val next=saved.import("Another lesson\nA different subject")
            LearningLibraryStore.save(context,next)
            assertTrue(ExploreStore.read(context,"classroom").isBlank())
            assertEquals(saved.active,LearningLibraryStore.read(context).select(lesson.id).active)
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
                            LearningWorkspace(work,material,{}, {}, {}, {""},{false},{""},false,{})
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
                    shot("learning-lesson-$theme")
                }
                compose.onNodeWithText("Next").performClick()
                compose.waitUntil(10_000){LearningLibraryStore.read(context).active?.visited?.isNotEmpty()==true}
                compose.onNodeWithText("Quiz").performScrollTo().performClick()
                compose.onNodeWithText("Start quiz").performClick()
                compose.waitUntil(10_000){compose.onAllNodesWithTag("learning-quiz-choice-A").fetchSemanticsNodes().isNotEmpty()}
                compose.onNodeWithTag("learning-quiz-choice-A").performClick()
                compose.onNodeWithText("Submit").performClick()
                compose.waitUntil(10_000){
                    val quiz=LearningLibraryStore.read(context).active?.quiz.orEmpty()
                    quiz.isNotBlank()&&StudyAttempt.restore(quiz).second.answers.size==1
                }
                shot("learning-quiz")
                compose.onNodeWithText("Board").performScrollTo().performClick()
                compose.onNodeWithTag("learning-board-canvas").performTouchInput{swipe(Offset(10f,10f),Offset(90f,60f))}
                compose.waitUntil(10_000){LearningLibraryStore.read(context).active?.board?.isNotEmpty()==true}
                shot("learning-board")
                compose.onNodeWithText("Classroom").performScrollTo().performClick()
                compose.onNodeWithText("Open classroom").performClick()
                compose.waitUntil(10_000){compose.onAllNodesWithText("Teacher").fetchSemanticsNodes().isNotEmpty()}
                shot("learning-classroom-ready")
                compose.onNodeWithText("Lab").performScrollTo().performClick()
                compose.onNodeWithTag("learning-lab-predict-scroll").performScrollToNode(hasContentDescription("Which ball lands first? Why?"))
                compose.onNodeWithContentDescription("Which ball lands first? Why?").performTextInput("Both have equal acceleration")
                compose.onNodeWithText("Save prediction").performClick()
                compose.waitUntil(10_000){compose.onAllNodesWithTag("learning-lab-canvas").fetchSemanticsNodes().isNotEmpty()}
                compose.onNodeWithText("Run").performClick()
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
