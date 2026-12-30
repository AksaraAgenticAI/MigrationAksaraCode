package my.aksara.nativeapp.feature.dive

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class DiveSocialWorkflowTest {
    private val pkg = "org.example.feed"
    private fun control(index: Int, label: String, id: String, position: String = "") =
        DiveElement(index, label, "tap", identity = id, stableKey = id, locationHint = position)
    private fun feed(window: Int = 1, liked: Boolean = false) = DiveScreen(pkg, window, listOf(
        DiveElement(0, "Feed", "scroll", identity = "feed", directions = setOf(DiveDirection.FORWARD)),
        control(1, if (liked) "Unlike" else "Like", "like-first", "25% across, 30% down"),
        control(2, "Like", "like-second", "25% across, 70% down"),
        control(3, "Comment", "comments", "50% across, 30% down"),
    ))
    private fun composer(window: Int = 2) = DiveScreen(pkg, window, listOf(
        DiveElement(0, "Editable field", "type_text", identity = "editor",
            kinds = setOf(DiveActionKind.TYPE_TEXT), editable = true, uniqueEditable = true, stableKey = "editor"),
        control(1, "Post", "post", "90% across, 90% down"),
    ))

    private inner class Port(val controller: DiveController) : DiveDevicePort {
        var screen = DiveScreen(windowId = -1)
        val trace = mutableListOf<DiveActionKind>()
        val tracker = DiveInputTracker()
        var emitInputEvent = true
        var draftSeen: DiveDraft? = null
        private var tick = 10L
        override fun currentScreen() = screen
        override fun resolveLaunch(name: String) =
            if (name == "Feed") DiveLaunchTarget(pkg, "Feed", "Main") else null
        override fun dispatch(bound: DiveBoundAction, approval: DiveApproval?): DiveDispatch =
            controller.dispatchOnce(bound, approval, this) {
                if (bound.draft != null && !tracker.current(bound.draft.proof, screen)) return@dispatchOnce DiveDispatch.STALE
                trace.add(bound.command.kind)
                when (bound.command.kind) {
                    DiveActionKind.OPEN_APP -> screen = feed()
                    DiveActionKind.SCROLL -> screen = feed(window = 5)
                    DiveActionKind.TYPE_TEXT -> {
                        check(tracker.arm(bound, tick++))
                        tracker.markAccepted(bound, true)
                        if (emitInputEvent) {
                            assertEquals(DiveInputEventResult.OBSERVED, tracker.onTextChanged(
                                DiveTextChangedSignal(bound.generation, screen.packageName, screen.windowId,
                                    "editor", tick++, exactSource = true)))
                        }
                        // Intentionally no UI metadata change: existing text is never read.
                    }
                    DiveActionKind.TAP -> when (bound.element?.label) {
                        "Like" -> screen = feed(window = 5, liked = true)
                        "Comment" -> screen = composer()
                        "Post" -> {
                            draftSeen = bound.draft
                            tracker.clear()
                            screen = feed(window = 8, liked = true).let { observed ->
                                observed.copy(elements = observed.elements + DiveElement(4, "Posted locally", "evidence"))
                            }
                        }
                    }
                    else -> error("Unexpected fixture action")
                }
                DiveDispatch.ACCEPTED
            }
        override fun inputChangeObserved(bound: DiveBoundAction) = tracker.observed(bound)
        override fun sealInput(bound: DiveBoundAction) = tracker.seal(bound, screen)
        override fun isInputCurrent(proof: DiveInputProof) = tracker.current(proof, screen)
    }

    private suspend fun approval(controller: DiveController, previous: String = ""): DivePendingApproval = withTimeout(2500) {
        var pending = controller.state.value.pendingApproval
        while (pending == null || pending.actionId == previous) { yield(); pending = controller.state.value.pendingApproval }
        pending
    }

    @Test fun openScrollLikeCommentTypeAndPostUseOneControllerWithoutReadingDraft() = runBlocking {
        val controller = DiveController(this) {}
        val port = Port(controller)
        controller.attach(port); controller.begin()
        val plan = listOf(
            DivePlan.Action(DiveActionKind.OPEN_APP, app = "Feed"),
            DivePlan.Action(DiveActionKind.SCROLL, 0, direction = DiveDirection.FORWARD),
            DivePlan.Action(DiveActionKind.TAP, 1), // duplicate label disambiguated locally
            DivePlan.Action(DiveActionKind.TAP, 3),
            DivePlan.Action(DiveActionKind.TYPE_TEXT, 0, text = "Nice post"),
            DivePlan.Action(DiveActionKind.TAP, 1),
        )
        var next = 0
        val task = controller.startTask("Open Feed, scroll, like the first post and comment Nice post",
            DivePlanner { input ->
                if (next == 5) {
                    assertTrue(input.receipts.last().inputAcceptedForReview)
                    assertTrue(input.receipts.last().inputChangeObserved)
                    assertFalse(input.receipts.last().screenChanged)
                }
                if (input.assessmentOnly) {
                    assertEquals(6, next++)
                    DivePlan.Finish(true, "The approved post action changed the feed",
                        listOf(DiveEvidenceRef.Element(4), DiveEvidenceRef.Receipt(3), DiveEvidenceRef.Receipt(5), DiveEvidenceRef.Receipt(6)))
                } else plan[next++]
            })!!
        var prior = ""
        val descriptions = mutableListOf<String>()
        repeat(4) {
            val pending = approval(controller, prior)
            prior = pending.actionId
            descriptions.add(pending.description)
            assertTrue(controller.respond(pending.generation, pending.actionId, pending.revision, true))
            yield()
        }
        val result = task.result.await()
        assertEquals(plan.map { it.kind }, port.trace)
        assertEquals(6, result.acceptedSteps); assertEquals(5, result.verifiedSteps); assertEquals(1, result.inputChanges)
        assertTrue(descriptions[0].contains("30% down"))
        assertTrue(descriptions[2].contains("Nice post"))
        assertTrue(descriptions[3].contains("Nice post") && descriptions[3].contains("contents were not read"))
        assertEquals("Nice post", port.draftSeen!!.intendedText)
        assertTrue(result.message.contains("delivery was not independently verified", ignoreCase = true))
        assertFalse(result.successful)
        assertTrue(result.locallyCompleted)
        assertEquals(DiveObjectiveStatus.MODEL_ASSESSED_WITH_EVIDENCE, result.objective.status)
        assertEquals(7, next) // Exactly one read-only final assessment; no post replay or further mutation.
        assertFalse(controller.state.value.receipts.any { it.description.contains("Nice post") })
    }

    @Test fun interruptedApprovedPostWithObservedScreenStillRequiresOwnerReview() = runBlocking {
        val controller = DiveController(this) {}
        val port = Port(controller).apply { screen = composer() }
        controller.attach(port); val generation = controller.begin().session.generation
        assertTrue(controller.armVoiceTask(generation))
        val assessment = CompletableDeferred<Unit>()
        val voice = async {
            var next = 0
            controller.runArmedVoiceTask("Post Nice post", DivePlanner { input ->
                when (next++) {
                    0 -> DivePlan.Action(DiveActionKind.TYPE_TEXT, 0, text = "Nice post")
                    1 -> DivePlan.Action(DiveActionKind.TAP, 1)
                    else -> {
                        assertTrue(input.assessmentOnly)
                        assessment.complete(Unit)
                        CompletableDeferred<DivePlan>().await()
                    }
                }
            }, generation, voiceTurnId = "posting")
        }
        val type = approval(controller)
        assertTrue(controller.respond(generation, type.actionId, type.revision, true))
        val post = approval(controller, type.actionId)
        assertTrue(controller.respond(generation, post.actionId, post.revision, true))
        assessment.await()
        val result = controller.interruptVoiceTask(generation, "posting")
        assertTrue(result.interrupted)
        assertEquals(2, result.acceptedActions)
        assertTrue(result.unverifiedEffects > 0)
        assertTrue(voice.await()!!.cancelled)
        assertTrue(controller.state.value.reviewRequired)
        assertTrue(controller.state.value.receipts.last().screenChanged)
        assertEquals("draft_submission", controller.state.value.receipts.last().semanticRole)
        assertFalse(controller.armVoiceTask(generation))
        assertEquals(listOf(DiveActionKind.TYPE_TEXT, DiveActionKind.TAP), port.trace)
    }

    @Test fun acceptedWithoutEventNeedsExplicitOwnerReviewAndEditRevokesApproval() = runBlocking {
        val controller = DiveController(this) {}
        val port = Port(controller).apply { screen = composer(); emitInputEvent = false }
        controller.attach(port); val generation = controller.begin().session.generation
        var next = 0
        val task = controller.startTask("Comment Nice post", DivePlanner {
            if (next++ == 0) DivePlan.Action(DiveActionKind.TYPE_TEXT, 0, text = "Nice post")
            else DivePlan.Action(DiveActionKind.TAP, 1)
        })!!
        val typing = approval(controller)
        assertTrue(controller.respond(generation, typing.actionId, typing.revision, true))
        val posting = approval(controller, typing.actionId)
        assertTrue(posting.description.contains("no text-change event"))
        assertTrue(posting.description.contains("Verify the exact visible draft"))
        val invalid = port.tracker.onTextChanged(DiveTextChangedSignal(generation, pkg, 2, "editor",
            Long.MAX_VALUE - 1, exactSource = true))
        assertEquals(DiveInputEventResult.INVALIDATED, invalid)
        controller.invalidateInputObservation(port, generation)
        assertFalse(controller.respond(generation, posting.actionId, posting.revision, true))
        assertFalse(task.result.await().successful)
        assertEquals(listOf(DiveActionKind.TYPE_TEXT), port.trace)
    }

    @Test fun wrongWindowAndSourceDoNotVerifyInputAndUnownedPostIsBlocked() = runBlocking {
        val controller = DiveController(this) {}
        val port = Port(controller).apply { screen = composer() }
        controller.attach(port); val generation = controller.begin().session.generation
        assertNull(DiveActionBinder.bind(generation, 1, port.screen,
            DivePlan.Action(DiveActionKind.TAP, 1), port, "post", "Post already typed comment"))
        val bound = DiveActionBinder.bind(generation, 1, port.screen,
            DivePlan.Action(DiveActionKind.TYPE_TEXT, 0, text = "Hello"), port, "typed", "Comment Hello")!!
        val tracker = DiveInputTracker()
        assertTrue(tracker.arm(bound, 100))
        tracker.markAccepted(bound, true)
        assertEquals(DiveInputEventResult.IGNORED, tracker.onTextChanged(
            DiveTextChangedSignal(generation, pkg, 99, "editor", 120, true)))
        assertFalse(tracker.observed(bound))
        assertEquals(DiveInputEventResult.INVALIDATED, tracker.onTextChanged(
            DiveTextChangedSignal(generation, pkg, 2, null, 121, false)))
        assertNull(tracker.seal(bound, port.screen))
        assertEquals("like button", DiveObservationPolicy.resourceLabel("${pkg}:id/like_button"))
        assertNull(DiveObservationPolicy.resourceLabel("${pkg}:id/password_field"))
    }

    @Test fun pauseCancelsReadOnlyProposalResumeReplansAndStopRevokes() = runBlocking {
        val controller = DiveController(this) {}
        val port = Port(controller).apply { screen = feed() }
        controller.attach(port); val generation = controller.begin().session.generation
        val entered = CompletableDeferred<Unit>()
        var planning = 0
        val task = controller.startTask("Like first post", DivePlanner {
            if (++planning == 1) {
                entered.complete(Unit)
                CompletableDeferred<DivePlan>().await()
            } else DivePlan.Action(DiveActionKind.TAP, 1)
        })!!
        entered.await()
        assertTrue(controller.pause(generation))
        yield()
        assertEquals(DivePhase.PAUSED, controller.state.value.session.phase)
        assertEquals(0, port.trace.size)
        assertTrue(controller.resume(generation))
        val pending = approval(controller)
        assertEquals(2, planning)
        assertTrue(controller.pause(generation))
        assertFalse(controller.respond(generation, pending.actionId, pending.revision, true))
        controller.stop()
        assertTrue(task.result.await().cancelled)
        assertEquals(0, port.trace.size)
    }

    @Test fun visualFallbackUsesSameOneShotControllerGrantAndReplans() = runBlocking {
        val controller = DiveController(this) {}
        val port = object : DiveDevicePort {
            var current = feed()
            var accepted = 0
            override fun currentScreen() = current
            override fun resolveLaunch(name: String): DiveLaunchTarget? = null
            override fun dispatch(bound: DiveBoundAction, approval: DiveApproval?) = DiveDispatch.BLOCKED
            override suspend fun visualStep(request: DiveVisualTaskRequest): DiveVisualStepResult {
                val ok = controller.dispatchVisualOnce(this, request) {
                    accepted++; current = feed(window = 20); true
                }
                assertFalse(controller.dispatchVisualOnce(this, request) { accepted++; true })
                return DiveVisualStepResult(ok, ok, "Fixture visual gesture observed", DiveActionKind.DRAG)
            }
        }
        controller.attach(port); controller.begin()
        var calls = 0
        val task = controller.startTask("Move visible control", DivePlanner {
            if (calls++ == 0) DivePlan.RequestVisual("semantic target not exposed")
            else DivePlan.Finish(true, "Observed change", listOf(DiveEvidenceRef.Element(0), DiveEvidenceRef.Receipt(1)))
        })!!
        val result = task.result.await()
        assertFalse(result.successful)
        assertTrue(result.locallyCompleted)
        assertEquals(DiveObjectiveStatus.MODEL_ASSESSED_WITH_EVIDENCE, result.objective.status)
        assertEquals(1, port.accepted)
        assertEquals(DiveActionKind.DRAG, controller.state.value.receipts.single().kind)
    }
    @Test fun visualReactionCannotBeToggledBySemanticFallbackWithoutNavigation() = runBlocking {
        val controller = DiveController(this) {}
        val port = object : DiveDevicePort {
            var current = feed()
            var visualCalls = 0
            var semanticCalls = 0
            override fun currentScreen() = current
            override fun resolveLaunch(name: String): DiveLaunchTarget? = null
            override fun dispatch(bound: DiveBoundAction, approval: DiveApproval?): DiveDispatch {
                semanticCalls++
                return DiveDispatch.REJECTED
            }
            override suspend fun visualStep(request: DiveVisualTaskRequest): DiveVisualStepResult {
                assertFalse(request.reactionAlreadyAccepted)
                val ok = controller.dispatchVisualOnce(this, request) {
                    visualCalls++; current = feed(window = 2, liked = true); true
                }
                return DiveVisualStepResult(ok, ok, "Reaction gesture observed", DiveActionKind.TAP, reaction = true)
            }
        }
        controller.attach(port); controller.begin()
        var calls = 0
        val task = controller.startTask("Like this post", DivePlanner {
            if (calls++ == 0) DivePlan.RequestVisual("semantic target unavailable")
            else DivePlan.Action(DiveActionKind.TAP, 1)
        })!!
        assertFalse(task.result.await().successful)
        assertEquals(1, port.visualCalls)
        assertEquals(0, port.semanticCalls)
        assertEquals("reaction", controller.state.value.receipts.single().semanticRole)
    }
    @Test fun unboundProposalReplansDifferentActionWithoutDispatchingIt() = runBlocking {
        val controller = DiveController(this) {}
        val port = Port(controller).apply { screen = feed() }
        controller.attach(port); controller.begin()
        var calls = 0
        val task = controller.startTask("Scroll Feed", DivePlanner { input ->
            when (calls++) {
                0 -> DivePlan.Action(DiveActionKind.TAP, 79) // not in the live screen
                1 -> {
                    assertFalse(input.receipts.last().accepted)
                    DivePlan.Action(DiveActionKind.SCROLL, 0, direction = DiveDirection.FORWARD)
                }
                else -> DivePlan.Finish(true, "Observed feed navigation", listOf(DiveEvidenceRef.Element(0), DiveEvidenceRef.Receipt(1)))
            }
        })!!
        assertTrue(task.result.await().locallyCompleted)
        assertEquals(listOf(DiveActionKind.SCROLL), port.trace)
        assertEquals(3, calls)
    }

    @Test fun pausedFollowUpReplacesReadOnlyPlanAndPreservesContextNotApproval() = runBlocking {
        val controller = DiveController(this) {}
        val port = Port(controller).apply { screen = feed() }
        controller.attach(port); val generation = controller.begin().session.generation
        val entered = CompletableDeferred<Unit>()
        val first = controller.startTask("Read Feed", DivePlanner {
            entered.complete(Unit); CompletableDeferred<DivePlan>().await()
        })!!
        entered.await()
        assertTrue(controller.pause(generation))
        val followUp = controller.startFollowUp("Scroll Feed", DivePlanner { input ->
            assertEquals("Scroll Feed", input.goal)
            assertEquals("Read Feed", input.prior?.priorGoal)
            if (input.receipts.isEmpty()) DivePlan.Action(DiveActionKind.SCROLL, 0, direction = DiveDirection.FORWARD)
            else DivePlan.Finish(true, "Observed scroll", listOf(DiveEvidenceRef.Element(0), DiveEvidenceRef.Receipt(1)))
        })!!
        assertTrue(first.result.await().cancelled)
        assertTrue(followUp.result.await().locallyCompleted)
        assertEquals(listOf(DiveActionKind.SCROLL), port.trace)
    }

    @Test fun draftOnlyFinishRecognizesLocalInputEventWithoutClaimingPostOrContents() = runBlocking {
        val controller = DiveController(this) {}
        val port = Port(controller).apply { screen = composer() }
        controller.attach(port); controller.begin()
        var calls = 0
        val task = controller.startTask("Type Hello as a draft only", DivePlanner {
            if (calls++ == 0) DivePlan.Action(DiveActionKind.TYPE_TEXT, 0, text = "Hello")
            else DivePlan.Finish(true, "Draft entered", listOf(DiveEvidenceRef.Receipt(1)))
        })!!
        val pending = approval(controller)
        assertTrue(controller.respond(pending.generation, pending.actionId, pending.revision, true))
        val result = task.result.await()
        assertFalse(result.successful)
        assertTrue(result.locallyCompleted)
        assertEquals(1, result.inputChanges)
        assertEquals(0, result.verifiedSteps)
        assertTrue(result.message.contains("nothing was posted"))
        assertEquals(DivePhase.COMPLETED, controller.state.value.session.phase)
        assertEquals(listOf(DiveActionKind.TYPE_TEXT), port.trace)
    }
}
