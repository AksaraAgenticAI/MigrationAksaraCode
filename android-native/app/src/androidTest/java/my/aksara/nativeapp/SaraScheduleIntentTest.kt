package my.aksara.nativeapp

import android.content.Intent
import android.provider.CalendarContract
import androidx.test.ext.junit.runners.AndroidJUnit4
import my.aksara.nativeapp.feature.chat.saraScheduleIntent
import my.aksara.nativeapp.feature.chat.saraResearchLaunch
import my.aksara.nativeapp.feature.chat.saraTasksLaunch
import my.aksara.nativeapp.feature.chat.SARA_TASK_STATUS_COMMAND
import my.aksara.nativeapp.feature.chat.AutonomousTaskQueue
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SaraScheduleIntentTest {
    @Test fun researchShortcutStartsAContextualDraftInTheExistingChatOwner(){
        val launch=saraResearchLaunch()
        assertEquals("chat",launch.target)
        assertEquals("Deep Research about ",launch.text)
        org.junit.Assert.assertTrue(launch.focusComposer)
    }
    @Test fun tasksShortcutUsesExistingReadOnlyQueueStatusRoute(){
        val launch=saraTasksLaunch()
        assertEquals("chat",launch.target)
        assertEquals("task-status",launch.target)
        assertEquals("",launch.text)
        org.junit.Assert.assertTrue(AutonomousTaskQueue.isControl(SARA_TASK_STATUS_COMMAND))
    }
    @Test fun scheduleShortcutOpensCalendarEventEditorForUserConfirmation(){
        val intent=saraScheduleIntent()
        assertEquals(Intent.ACTION_INSERT,intent.action)
        assertEquals(CalendarContract.Events.CONTENT_URI,intent.data)
        assertEquals("Plan with Sara",intent.getStringExtra(CalendarContract.Events.TITLE))
    }
}
