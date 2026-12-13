package my.aksara.nativeapp.feature.chat

import android.content.Intent
import android.provider.CalendarContract
import my.aksara.nativeapp.NativeLaunch

internal const val SARA_TASK_STATUS_COMMAND="/agent queue status"

internal fun saraResearchLaunch()=NativeLaunch(target="chat",text="Deep Research about ",focusComposer=true)

/** Queue status is a read-only query handled by ChatViewModel's existing task queue route. */
internal fun saraTasksLaunch()=NativeLaunch(target="task-status")

/** An editable handoff, not a submitted message or memory write. */
internal fun saraTopicDraft(label:String,english:Boolean):String = if(english)"I’d like to talk about: $label." else "Saya mahu bercerita tentang: $label."

/** Opens Android's event editor so the user chooses the calendar and confirms the event. */
internal fun saraScheduleIntent():Intent = Intent(Intent.ACTION_INSERT)
    .setData(CalendarContract.Events.CONTENT_URI)
    .putExtra(CalendarContract.Events.TITLE,"Plan with Sara")
