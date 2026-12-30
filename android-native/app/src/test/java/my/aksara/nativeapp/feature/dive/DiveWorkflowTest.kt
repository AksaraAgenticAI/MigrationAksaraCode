package my.aksara.nativeapp.feature.dive

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class DiveWorkflowTest {
    private fun screen(label: String = "Next", window: Int = 1) = DiveScreen("org.example.reader", window,
        listOf(DiveElement(0, label, "tap", identity = "$window:button")))

    private class Port(initial: DiveScreen, val controller: DiveController) : DiveDevicePort {
        var screen = initial
        var calls = 0
        var replayRejected = false
        var change = true
        override fun currentScreen() = screen
        override fun resolveLaunch(name: String): DiveLaunchTarget? =
            if (name == "Reader") DiveLaunchTarget("org.example.reader", "Reader", "Main") else null
        override fun dispatch(bound: DiveBoundAction, approval: DiveApproval?): DiveDispatch {
            val first = controller.dispatchOnce(bound, approval) {
                calls++
                if (change) screen = if (bound.launch != null) DiveScreen(bound.launch.packageName, 2)
                    else screen.copy(windowId = screen.windowId + 1)
                DiveDispatch.ACCEPTED
            }
            replayRejected = controller.dispatchOnce(bound, approval) { calls++; DiveDispatch.ACCEPTED } == DiveDispatch.BLOCKED
            return first
        }
    }
    private suspend fun awaitApproval(controller: DiveController): DivePendingApproval = withTimeout(2000) {
        var pending = controller.state.value.pendingApproval
        while (pending == null) {
            yield()
            pending = controller.state.value.pendingApproval
        }
        pending
    }

    @Test fun plansFreshActionsWaitsForOwnerAndDispatchesEachOnce() = runBlocking {
        val controller = DiveController(this) {}
        val port = Port(screen(), controller)
        controller.attach(port); controller.begin()
        var plans = 0
        val task = controller.startTask("Turn to the next page twice", DivePlanner {
            plans++
            if (plans <= 2) DivePlan.Action(DiveActionKind.TAP, 0)
            else DivePlan.Finish(true, "Two page changes observed", listOf(DiveEvidenceRef.Element(0), DiveEvidenceRef.Receipt(1), DiveEvidenceRef.Receipt(2)))
        })!!
        repeat(2) {
            val approval = awaitApproval(controller)
            assertEquals(it, port.calls)
            assertFalse(controller.respond(approval.generation, "wrong", approval.revision, true))
            assertTrue(controller.respond(approval.generation, approval.actionId, approval.revision, true))
            assertFalse(controller.respond(approval.generation, approval.actionId, approval.revision, true))
            yield()
        }
        val result = task.result.await()
        assertFalse(result.successful)
        assertTrue(result.locallyCompleted)
        assertEquals(DiveObjectiveStatus.MODEL_ASSESSED_WITH_EVIDENCE, result.objective.status)
        assertEquals(2, result.acceptedSteps); assertEquals(2, result.verifiedSteps)
        assertEquals(2, port.calls); assertTrue(port.replayRejected)
        assertEquals(DivePhase.COMPLETED, controller.state.value.session.phase)
        assertTrue(controller.state.value.session.isActive)
    }

    @Test fun staleApprovalNeverReplaysAgainstAChangedScreen() = runBlocking {
        val controller = DiveController(this) {}
        val port = Port(screen(), controller)
        controller.attach(port); val session = controller.begin()
        val task = controller.startTask("Next", DivePlanner { DivePlan.Action(DiveActionKind.TAP, 0) })!!
        val first = awaitApproval(controller)
        port.screen = screen("Delete", 3)
        controller.observe(session.session.generation, port.screen)
        assertFalse(controller.respond(first.generation, first.actionId, first.revision, true))
        val second = awaitApproval(controller)
        assertNotEquals(first.actionId, second.actionId)
        assertTrue(second.description.contains("Delete"))
        assertTrue(controller.respond(second.generation, second.actionId, second.revision, false))
        assertFalse(task.result.await().successful)
        assertEquals(0, port.calls)
    }

    @Test fun stopCancelsPlannerAndRejectsDelayedObservation() = runBlocking {
        val controller = DiveController(this) {}
        val port = Port(screen(), controller)
        controller.attach(port); val session = controller.begin()
        val admitted = CompletableDeferred<Unit>()
        val planner = DivePlanner { admitted.complete(Unit); CompletableDeferred<DivePlan>().await() }
        val task = controller.startTask("Next", planner)!!
        admitted.await(); controller.stop()
        assertTrue(task.result.await().cancelled)
        controller.observe(session.session.generation, port.screen)
        assertEquals(DivePhase.CANCELLED, controller.state.value.session.phase)
        assertTrue(controller.state.value.elements.isEmpty())
        assertEquals(0, port.calls)
    }

    @Test fun acceptedActionWithoutVisibleChangeIsNeverRetried() = runBlocking {
        val controller = DiveController(this) {}
        val port = Port(screen(), controller).apply { change = false }
        controller.attach(port); controller.begin()
        val task = controller.startTask("Next", DivePlanner { DivePlan.Action(DiveActionKind.TAP, 0) })!!
        val approval = awaitApproval(controller)
        assertTrue(controller.respond(approval.generation, approval.actionId, approval.revision, true))
        val result = task.result.await()
        assertFalse(result.successful); assertEquals(1, result.acceptedSteps); assertEquals(0, result.verifiedSteps)
        assertEquals(1, port.calls)
    }

    @Test fun emptyOwnWindowMayLaunchOnlyUniqueRequestedApp() = runBlocking {
        val controller = DiveController(this) {}
        val port = Port(DiveScreen(windowId = 9), controller)
        controller.attach(port); controller.begin()
        var plans = 0
        val task = controller.startTask("Open Reader", DivePlanner {
            if (plans++ == 0) DivePlan.Action(DiveActionKind.OPEN_APP, app = "Reader")
            else DivePlan.Finish(true, "Reader visible")
        })!!
        val result = task.result.await()
        assertTrue(result.successful)
        assertEquals(DiveObjectiveStatus.LOCALLY_PROVEN, result.objective.status)
        assertNull(controller.state.value.pendingApproval)
        assertEquals(1, port.calls)
    }

    @Test fun unrequestedOrNegatedLauncherIsNeverOpened() = runBlocking {
        val controller = DiveController(this) {}
        val port = Port(DiveScreen(windowId = 9), controller)
        controller.attach(port); controller.begin()
        for (goal in listOf("Open Camera", "Don't open Reader", "Jangan buka Reader", "Readership")) {
            val task = controller.startTask(goal, DivePlanner {
                DivePlan.Action(DiveActionKind.OPEN_APP, app = "Reader")
            })!!
            assertFalse(task.result.await().successful)
            assertNull(controller.state.value.pendingApproval)
        }
        assertEquals(0, port.calls)
    }

    @Test fun voiceArmIsGenerationScopedAndCancelRevokesOnlyVoiceTask() = runBlocking {
        val controller = DiveController(this) {}
        val port = Port(screen(), controller)
        controller.attach(port); val gen = controller.begin().session.generation
        val planner = DivePlanner { DivePlan.Action(DiveActionKind.TAP, 0) }
        assertNull(controller.runArmedVoiceTask("Next", planner, gen))
        assertFalse(controller.armVoiceTask(gen + 1))
        assertTrue(controller.armVoiceTask(gen))
        val voice = async { controller.runArmedVoiceTask("Next", planner, gen) }
        val approval = awaitApproval(controller)
        controller.cancelVoiceTask(gen + 1)
        assertNotNull(controller.state.value.pendingApproval)
        controller.cancelVoiceTask(gen)
        assertTrue(voice.await()!!.cancelled)
        assertFalse(controller.respond(approval.generation, approval.actionId, approval.revision, true))
        assertEquals(0, port.calls)
        val typed = controller.startTask("Next", planner)!!
        val typedApproval = awaitApproval(controller)
        controller.cancelVoiceTask(gen)
        assertNotNull(controller.state.value.pendingApproval)
        assertTrue(controller.respond(typedApproval.generation, typedApproval.actionId, typedApproval.revision, false))
        assertFalse(typed.result.await().successful)
    }
    @Test fun protectedGoalNeverEntersSnapshotAndObviousPaymentsRemainUserOperated() = runBlocking {
        val controller = DiveController(this) {}
        val port = Port(screen("Pay now"), controller)
        controller.attach(port); controller.begin()
        val planner = DivePlanner { DivePlan.Action(DiveActionKind.TAP, 0) }
        assertNull(controller.startTask("password: superSecret123", planner))
        assertEquals("", controller.state.value.goal)
        val task = controller.startTask("Review the cart", planner)!!
        assertFalse(task.result.await().successful)
        assertNull(controller.state.value.pendingApproval)
        assertEquals(0, port.calls)
    }

    @Test fun oldServiceCannotObserveOrStopNewSession() = runBlocking {
        val controller = DiveController(this) {}
        val old = Port(screen("Old"), controller)
        controller.attach(old); controller.begin()
        val new = Port(screen("New"), controller)
        controller.attach(new)
        val generation = controller.begin().session.generation
        controller.observeFromDevice(new, generation, new.screen)
        controller.observeFromDevice(old, generation, old.screen)
        assertFalse(controller.stopFromDevice(old))
        assertEquals("New", controller.state.value.elements.first().label)
        assertTrue(controller.state.value.session.isActive)
    }
}
