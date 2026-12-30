package my.aksara.nativeapp.feature.dive

import org.junit.Assert.*
import org.junit.Test

class DiveVisualSessionGrantTest {
    private val screen = DiveScreen("org.example.feed",44)
    private val request = DiveVisualTaskRequest(8,2,"first","Scroll the feed",screen,"task-A")
    private val scroll = DiveVisualTarget(DiveActionKind.SCROLL,"Feed",100,200,900,900,DiveDirection.FORWARD)
    private val back = DiveVisualTarget(DiveActionKind.TAP,"Back",100,100,160,160)
    private fun grant() = requireNotNull(DiveVisualSessionGrant.issue(request))

    @Test fun sameTaskCanUseRepeatedOrdinaryFramesWithoutRenewingGrant() {
        val permit = grant()
        assertTrue(permit.admitsRoutine(request,scroll,"",""))
        assertTrue(permit.admitsRoutine(request,scroll.copy(kind=DiveActionKind.SWIPE,horizontal=true),"",""))
        assertTrue(permit.admitsRoutine(request.copy(actionId="next",revision=9),scroll,"",""))
        assertTrue(permit.admitsRoutine(request.copy(actionId="new-window",screen=screen.copy(windowId=45)),scroll,"",""))
        assertFalse(permit.admits(request.copy(taskId="task-B")))
        assertFalse(permit.admits(request.copy(generation=9)))
        assertFalse(permit.admits(request.copy(screen=screen.copy(packageName="org.example.other"))))
    }

    @Test fun stopsAndProtectedScreensInvalidateGrant() {
        val permit=grant()
        val running=DiveSession(8,DivePhase.PLANNING)
        assertTrue(permit.active(running,screen,true,"task-A"))
        assertFalse(permit.active(running.cancel(),screen,true,"task-A"))
        assertFalse(permit.active(running.copy(phase=DivePhase.COMPLETED),screen,true,"task-A"))
        assertFalse(permit.active(running,screen,false,"task-A"))
        assertFalse(permit.active(running,screen,true,"task-B"))
        assertFalse(permit.active(running,screen,true,""))
        assertFalse(permit.active(running,screen.copy(protectedSurface=true),true,"task-A"))
        assertFalse(permit.active(running,screen.copy(elements=listOf(DiveElement(0,"Input","type_text",editable=true))),true,"task-A"))
        assertNull(DiveVisualSessionGrant.issue(request.copy(screen=screen.copy(protectedSurface=true))))
    }

    @Test fun uncertainOrSensitiveActionsAlwaysRequireExactSeparateApproval() {
        val permit=grant()
        val nav=request.copy(goal="Go back")
        assertTrue(permit.admitsRoutine(nav,back,"Back","Back"))
        assertFalse(permit.admitsRoutine(request,back,"Back","Back"))
        assertFalse(permit.admitsRoutine(nav,back,"","Back"))
        assertFalse(permit.admitsRoutine(nav,back,"Back","Back\nSend"))
        assertFalse(permit.admitsRoutine(nav,back.copy(label="Like"),"Like","Like"))
        assertFalse(permit.admitsRoutine(nav,back.copy(label="Next"),"Next","Next"))
        assertFalse(permit.admitsRoutine(nav,back.copy(kind=DiveActionKind.LONG_PRESS),"Back","Back"))
        assertFalse(permit.admitsRoutine(nav,back.copy(kind=DiveActionKind.DRAG),"Back","Back"))
    }
}
