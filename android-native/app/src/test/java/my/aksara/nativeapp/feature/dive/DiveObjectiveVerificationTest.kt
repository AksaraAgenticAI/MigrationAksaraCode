package my.aksara.nativeapp.feature.dive

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class DiveObjectiveVerificationTest {
    private val app = "org.example.search"
    private fun screen(label: String = "Search", index: Int = 0, identity: String = "search") =
        DiveScreen(app, 7, List(index) { i -> DiveElement(i, "Other $i", "tap", stableKey = "other$i") } +
            DiveElement(index, label, "tap", identity = identity, stableKey = identity))
    private fun accepted(step: Int = 1, kind: DiveActionKind = DiveActionKind.TAP,
        basis: Set<DiveObservationEvidence> = setOf(DiveObservationEvidence.SCREEN_CHANGED),
        role: String = "control", target: String = "Search"): DiveActionReceipt =
        DiveActionReceipt(step, "Fixture", "Observed", kind, true,
            DiveObservationEvidence.SCREEN_CHANGED in basis,
            targetLabel = target, semanticRole = role, observedEvidence = basis, targetPackage = app)

    @Test fun typedEvidenceParserRejectsUnknownDuplicateAndMalformedReferences() {
        val finish = DivePlanJson.parse("""{"kind":"finish","completed":true,"message":"Result","evidence":["element:0","receipt:1"]}""") as DivePlan.Finish
        assertEquals(listOf(DiveEvidenceRef.Element(0), DiveEvidenceRef.Receipt(1)), finish.evidence)
        for (raw in listOf(
            """{"kind":"finish","completed":true,"message":"x","evidence":["receipt:0"]}""",
            """{"kind":"finish","completed":true,"message":"x","evidence":["element:80"]}""",
            """{"kind":"finish","completed":true,"message":"x","evidence":["receipt:1","receipt:1"]}""",
            """{"kind":"finish","completed":true,"message":"x","evidence":["approved:1"]}""",
            """{"kind":"finish","completed":true,"message":"x","evidence":[1]}""",
            """{"kind":"tap","index":0,"evidence":["element:0"]}"""
        )) assertNull(raw, DivePlanJson.parse(raw))
        val legacy = DivePlanJson.parse("""{"kind":"finish","completed":true,"message":"Done"}""") as DivePlan.Finish
        assertTrue(legacy.evidence.isEmpty())
        assertEquals(DiveObjectiveStatus.UNVERIFIED,
            DiveObjectiveVerification.assess("Search for books", screen(), emptyList(), legacy).status)
    }

    @Test fun genericScreenAndVisualChangesAloneNeverProveObjective() {
        val refs = listOf(DiveEvidenceRef.Receipt(1), DiveEvidenceRef.Receipt(2))
        val receipts = listOf(accepted(), accepted(2, basis = setOf(DiveObservationEvidence.VISUAL_FRAME_CHANGED)))
        val assessed = DiveObjectiveVerification.assess("Find the book", screen(), receipts,
            DivePlan.Finish(true, "Done", refs))
        assertEquals(DiveObjectiveStatus.UNVERIFIED, assessed.status)
        assertEquals(2, assessed.evidence.size) // real per-action evidence, not objective proof
        assertTrue(assessed.summary.contains("do not establish"))
        assertEquals("Done", assessed.modelConclusion)
    }

    @Test fun exactAppOnlyLaunchProvesCurrentWindowButNotAdditionalGoal() {
        val receipt = accepted(kind = DiveActionKind.OPEN_APP, role = "app_launch", target = "Search",
            basis = setOf(DiveObservationEvidence.APP_VISIBLE))
        val finish = DivePlan.Finish(true, "Done", listOf(DiveEvidenceRef.Receipt(1)))
        assertEquals(DiveObjectiveStatus.LOCALLY_PROVEN,
            DiveObjectiveVerification.assess("Open Search", screen(), listOf(receipt), finish).status)
        assertEquals(DiveObjectiveStatus.UNVERIFIED,
            DiveObjectiveVerification.assess("Open Search and find a book", screen(), listOf(receipt), finish).status)
        assertNull(DiveObjectiveVerification.localLaunchProof("Open Search", screen().copy(packageName = "other.app"), listOf(receipt)))
    }

    @Test fun currentVisibleEvidenceSupportsModelAssessmentNotExternalDelivery() {
        val status = DiveScreen(app, 7, listOf(DiveElement(0, "Posted locally", "evidence")))
        val receipts = listOf(accepted(role = "draft_submission", target = "Post"))
        val finish = DivePlan.Finish(true, "Post delivered", listOf(DiveEvidenceRef.Element(0), DiveEvidenceRef.Receipt(1)))
        val assessed = DiveObjectiveVerification.assess("Post my draft", status, receipts, finish)
        assertEquals(DiveObjectiveStatus.MODEL_ASSESSED_WITH_EVIDENCE, assessed.status)
        assertTrue(assessed.summary.contains("External delivery was not independently verified"))
        assertEquals("Post delivered", assessed.modelConclusion)
        val stale = finish.copy(evidence = listOf(DiveEvidenceRef.Element(9), DiveEvidenceRef.Receipt(1)))
        assertEquals(DiveObjectiveStatus.UNVERIFIED, DiveObjectiveVerification.assess("Post my draft", status, receipts, stale).status)
    }

    @Test fun editorEventDoesNotProveContentOrSubmission() {
        val receipt = accepted(kind = DiveActionKind.TYPE_TEXT, role = "editor",
            basis = setOf(DiveObservationEvidence.EDITOR_CHANGE_EVENT))
        val assessment = DiveObjectiveVerification.assess("Enter a draft", screen(), listOf(receipt),
            DivePlan.Finish(true, "Text entered", listOf(DiveEvidenceRef.Receipt(1))), draftPending = true)
        assertEquals(DiveObjectiveStatus.UNVERIFIED, assessment.status)
        assertTrue(assessment.summary.contains("nothing was posted"))
    }

    @Test fun stableTargetRebindsToNewIndexOnlyWithExactIdentityLabelAndAction() {
        val old = screen()
        val next = screen(index = 1)
        assertEquals(DivePlan.Action(DiveActionKind.TAP, 1),
            DiveObjectiveVerification.rebind(DivePlan.Action(DiveActionKind.TAP, 0), old, next))
        assertNull(DiveObjectiveVerification.rebind(DivePlan.Action(DiveActionKind.TAP, 0), old, screen("Delete", 1)))
        assertNull(DiveObjectiveVerification.rebind(DivePlan.Action(DiveActionKind.TAP, 0), old, next.copy(windowId = 8)))
        assertNull(DiveObjectiveVerification.rebind(DivePlan.Action(DiveActionKind.TAP, 0), old,
            next.copy(elements = next.elements + DiveElement(2, "Search", "tap", stableKey = "search"))))
    }

    private class Port(val controller: DiveController, initial: DiveScreen) : DiveDevicePort {
        var current = initial
        var calls = 0
        var lastIndex = -1
        var change = true
        override fun currentScreen() = current
        override fun resolveLaunch(name: String): DiveLaunchTarget? = null
        override fun dispatch(bound: DiveBoundAction, approval: DiveApproval?): DiveDispatch =
            controller.dispatchOnce(bound, approval, this) {
                calls++; lastIndex = bound.command.index ?: -1
                if (change) current = current.copy(elements = listOf(DiveElement(0, "Search result", "evidence")))
                DiveDispatch.ACCEPTED
            }
    }
    private suspend fun approval(controller: DiveController): DivePendingApproval = withTimeout(2000) {
        var pending = controller.state.value.pendingApproval
        while (pending == null) { yield(); pending = controller.state.value.pendingApproval }
        pending
    }

    @Test fun controllerRebindsUnrelatedFeedMotionBeforeFreshApprovalAndAssesses() = runBlocking {
        val controller = DiveController(this) {}
        val port = Port(controller, screen())
        controller.attach(port); val generation = controller.begin().session.generation
        val planning = CompletableDeferred<Unit>()
        val afterMotion = CompletableDeferred<Unit>()
        var calls = 0
        val task = controller.startTask("Find the search result", DivePlanner {
            if (calls++ == 0) {
                planning.complete(Unit); afterMotion.await()
                DivePlan.Action(DiveActionKind.TAP, 0)
            } else DivePlan.Finish(true, "Search result visible", listOf(DiveEvidenceRef.Element(0), DiveEvidenceRef.Receipt(1)))
        })!!
        planning.await()
        port.current = screen(index = 1)
        controller.observeFromDevice(port, generation, port.current)
        afterMotion.complete(Unit)
        val pending = approval(controller)
        assertEquals(controller.state.value.revision, pending.revision)
        assertTrue(controller.respond(generation, pending.actionId, pending.revision, true))
        val result = task.result.await()
        assertEquals(1, port.lastIndex); assertEquals(1, port.calls)
        assertFalse(result.successful); assertTrue(result.locallyCompleted)
        assertEquals(DiveObjectiveStatus.MODEL_ASSESSED_WITH_EVIDENCE, result.objective.status)
    }

    @Test fun missingGroundingTriggersAssessmentOnlyAndRejectsAnotherMutation() = runBlocking {
        val controller = DiveController(this) {}
        val port = Port(controller, screen())
        controller.attach(port); val generation = controller.begin().session.generation
        var calls = 0
        val task = controller.startTask("Find a result", DivePlanner { input ->
            when (calls++) {
                0 -> DivePlan.Action(DiveActionKind.TAP, 0)
                1 -> DivePlan.Finish(true, "Done") // legacy ungrounded conclusion
                else -> {
                    assertTrue(input.assessmentOnly)
                    DivePlan.Action(DiveActionKind.TAP, 0) // must never dispatch
                }
            }
        })!!
        val pending = approval(controller)
        assertTrue(controller.respond(generation, pending.actionId, pending.revision, true))
        val result = task.result.await()
        assertEquals(1, port.calls); assertEquals(3, calls)
        assertEquals(DiveObjectiveStatus.UNVERIFIED, result.objective.status)
        assertFalse(result.successful)
    }

    @Test fun exactVoiceInterruptTokenPreservesUnknownReceiptAndBlocksUntilReview() = runBlocking {
        val verifying = CompletableDeferred<Unit>()
        val controller = DiveController(this) { verifying.complete(Unit); CompletableDeferred<Unit>().await() }
        val port = Port(controller, screen()).apply { change = false }
        controller.attach(port); val generation = controller.begin().session.generation
        assertTrue(controller.armVoiceTask(generation))
        val voice = async {
            controller.runArmedVoiceTask("Tap Search", DivePlanner { DivePlan.Action(DiveActionKind.TAP, 0) },
                generation, voiceTurnId = "old")
        }
        val pending = approval(controller)
        assertFalse(controller.interruptVoiceTask(generation, "wrong").interrupted)
        assertTrue(controller.respond(generation, pending.actionId, pending.revision, true))
        verifying.await()
        val interruption = controller.interruptVoiceTask(generation, "old")
        assertTrue(interruption.interrupted)
        assertEquals(1, interruption.acceptedActions)
        assertEquals(1, interruption.unverifiedEffects)
        assertTrue(voice.await()!!.cancelled)
        assertTrue(controller.state.value.reviewRequired)
        assertEquals(1, controller.state.value.receipts.count { it.accepted })
        assertFalse(controller.armVoiceTask(generation))
        assertNull(controller.startTask("Open something else", DivePlanner { DivePlan.Finish(false, "stop") }))
        assertFalse(controller.acknowledgeReview(generation + 1))
        assertTrue(controller.acknowledgeReview(generation))
        assertTrue(controller.armVoiceTask(generation))
        val entered = CompletableDeferred<Unit>()
        val next = async {
            controller.runArmedVoiceTask("New goal", DivePlanner {
                entered.complete(Unit); CompletableDeferred<DivePlan>().await()
            }, generation, followUp = true, voiceTurnId = "new")
        }
        entered.await()
        assertFalse(controller.interruptVoiceTask(generation, "old").interrupted)
        assertTrue(controller.interruptVoiceTask(generation, "new").interrupted)
        assertTrue(next.await()!!.cancelled)
        assertEquals(1, port.calls)
    }
}
