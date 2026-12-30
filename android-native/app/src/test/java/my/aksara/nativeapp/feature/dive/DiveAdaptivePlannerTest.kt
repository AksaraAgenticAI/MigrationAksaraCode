package my.aksara.nativeapp.feature.dive

import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import my.aksara.nativeapp.core.network.ChatEvent
import my.aksara.nativeapp.core.network.NativeActionDirective
import my.aksara.nativeapp.core.network.NativeActionTurn
import my.aksara.nativeapp.core.network.NativeRequestPolicy
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

/** Exercises the production planner, prompt, request builder and typed parser.
 * Only the model completion stream is replaced; no simulated app behavior is
 * placed in the production planner. This does not prove real-model decisions. */
class DiveAdaptivePlannerTest {
    private val controls = listOf(
        DiveElement(0, "Find", "tap", "node-search"),
        DiveElement(1, "Product list", "scroll", "node-list", directions = setOf(DiveDirection.FORWARD)),
        DiveElement(2, "Editable field", "", "node-editor", kinds = setOf(DiveActionKind.TYPE_TEXT),
            editable = true, uniqueEditable = true),
        DiveElement(3, "Details", "tap", "node-details"),
    )
    private val screen = DiveScreen("com.example.harmless", 7, controls)

    private fun done(reply: String, partial: Boolean = false, nativeAction: NativeActionDirective? = null,
                     actionTurn: NativeActionTurn? = null) =
        ChatEvent.Done(reply, "ilmu", emptyList(), model = "fixture-only",
            partial = partial, nativeAction = nativeAction, actionTurn = actionTurn)

    @Test fun varyingGoalsAndSameControlsFollowTheReturnedModelActionOnce() = runBlocking {
        data class Scenario(val goal: String, val answer: String, val expect: DivePlan.Action)
        val scenarios = listOf(
            Scenario("Find available headphones", """{"kind":"tap","index":0}""",
                DivePlan.Action(DiveActionKind.TAP, 0)),
            Scenario("Enter the non-sensitive product name in this form", """{"kind":"type_text","index":2,"text":"Notebook"}""",
                DivePlan.Action(DiveActionKind.TYPE_TEXT, 2, text = "Notebook")),
            Scenario("Browse further down the list", """{"kind":"scroll","index":1,"direction":"forward"}""",
                DivePlan.Action(DiveActionKind.SCROLL, 1, direction = DiveDirection.FORWARD)),
            Scenario("Write a draft: Nice work", """{"kind":"type_text","index":2,"text":"Nice work"}""",
                DivePlan.Action(DiveActionKind.TYPE_TEXT, 2, text = "Nice work")),
            Scenario("Open the details of this result", """{"kind":"tap","index":3}""",
                DivePlan.Action(DiveActionKind.TAP, 3)),
        )
        for (scenario in scenarios) {
            var requests = 0
            var recalledGoal: String? = null
            val planner = DiveAdaptivePlanner(
                thinkingMode = { "gelap" },
                recall = { recalledGoal = it; "" },
                transport = { payload ->
                    requests++
                    assertTrue(payload.getString("question").contains(scenario.goal))
                    assertTrue(payload.getString("question").contains("com.example.harmless"))
                    assertTrue(payload.getString("question").contains("Product list"))
                    assertFalse(payload.getString("question").contains("node-search"))
                    val plan = NativeRequestPolicy.prepare(payload).getJSONObject("nativePlan")
                    assertEquals("high", plan.getString("effort"))
                    assertEquals("provider", plan.getString("outputBudgetMode"))
                    assertTrue(plan.getJSONArray("providers").toString().contains("ilmu"))
                    assertTrue(plan.getBoolean("equalProviderPool"))
                    assertFalse(payload.optBoolean("contextFallback"))
                    assertFalse(payload.optBoolean("nativeSynthesis"))
                    assertFalse(payload.optBoolean("nativeIntentRouting"))
                    assertFalse(payload.optBoolean("webSearchEnabled"))
                    assertEquals(0, payload.getJSONArray("allowedNativeHandoffActions").length())
                    flowOf(ChatEvent.Delta("not a terminal answer"), done(scenario.answer))
                })
            assertEquals(scenario.expect, planner.next(DivePlannerInput(scenario.goal, screen, emptyList())))
            assertEquals(scenario.goal, recalledGoal)
            assertEquals(1, requests)
        }
    }

    @Test fun savedThinkingModesAndExplicitlySelectedMemoryUseSameRoute() = runBlocking {
        for ((mode, expected) in listOf("cahaya" to "low", "adaptive" to "medium", "gelap" to "high")) {
            for (notes in listOf("", "[Pilihan pengguna] Notebooks => ruled")) {
                val planner = DiveAdaptivePlanner({ mode }, { notes }) { payload ->
                    val prepared = NativeRequestPolicy.prepare(payload)
                    val native = prepared.getJSONObject("nativePlan")
                    assertEquals(mode, prepared.getString("thoughtMode"))
                    assertEquals(expected, native.getString("effort"))
                    assertEquals("provider", native.getString("outputBudgetMode"))
                    assertEquals(notes, prepared.optString("memoryNotes"))
                    assertEquals(notes.isNotBlank(), native.getBoolean("contextFallback"))
                    assertFalse(prepared.optBoolean("adaptiveTaskInference"))
                    assertEquals(0, prepared.getJSONArray("history").length())
                    assertTrue(native.getJSONArray("providers").toString().contains("ilmu"))
                    flowOf(done("""{"kind":"tap","index":3}"""))
                }
                assertEquals(DivePlan.Action(DiveActionKind.TAP, 3),
                    planner.next(DivePlannerInput("Find notebooks", screen, emptyList())))
            }
        }
    }

    @Test fun followUpIncludesOnlyCurrentAndScopedPriorContext() = runBlocking {
        val prior = DivePriorContext.capture("Find notebook", listOf(
            DiveActionReceipt(1, "private old label", "private old result", DiveActionKind.TAP, true, true,
                targetLabel = "private destination", semanticRole = "control")))
        val planner = DiveAdaptivePlanner({ "adaptive" }, { "" }) { payload ->
            val question = payload.getString("question")
            assertTrue(question.contains("Find notebook"))
            assertTrue(question.contains("Show the next result"))
            assertFalse(question.contains("private old"))
            assertFalse(question.contains("private destination"))
            assertTrue(question.contains("context_only"))
            assertTrue(question.contains("\"observed_evidence\":[\"screen_changed\"]"))
            flowOf(done("""{"kind":"scroll","index":1,"direction":"forward"}"""))
        }
        assertEquals(DivePlan.Action(DiveActionKind.SCROLL, 1, direction = DiveDirection.FORWARD),
            planner.next(DivePlannerInput("Show the next result", screen, emptyList(), prior)))
    }

    @Test fun rejectsPartialToolAmbiguousAndMalformedResponsesWithoutRedispatch() = runBlocking {
        val valid = done("""{"kind":"tap","index":0}""")
        val invalid = listOf(
            emptyList(),
            listOf(valid.copy(partial = true)),
            listOf(valid.copy(nativeAction = NativeActionDirective("web.search", "fixture", "ilmu", "fixture"))),
            listOf(valid.copy(actionTurn = NativeActionTurn(listOf(NativeActionTurn.Call("c1", "fixture", null)), null))),
            listOf(valid.copy(toolsUsed = listOf("web.search"))),
            listOf(valid.copy(sources = listOf("fixture" to "https://example.invalid"))),
            listOf(done("""{"kind":"tap","index":0,"index":3}""")),
            listOf(done("""{"kind":"tap","index":0,"approval":true}""")),
            listOf(done("""{"kind":"shell","command":"not supported"}""")),
            listOf(valid, valid.copy(reply = """{"kind":"tap","index":3}""")),
        )
        for (events in invalid) {
            var calls = 0
            val planner = DiveAdaptivePlanner({ "adaptive" }, { "" }) {
                calls++
                flowOf(*events.toTypedArray())
            }
            try {
                planner.next(DivePlannerInput("Inspect visible items", screen, emptyList()))
                fail("Invalid provider response was admitted")
            } catch (_: IOException) { }
            assertEquals("No retry or second dispatch", 1, calls)
        }
    }

    @Test fun protectedGoalOrSurfaceNeverStartsTransport() = runBlocking {
        var calls = 0
        val planner = DiveAdaptivePlanner({ "adaptive" }, { fail("Memory must not read"); "" }) {
            calls++
            flowOf(done("""{"kind":"tap","index":0}"""))
        }
        for (input in listOf(
            DivePlannerInput("Inspect visible items", screen.copy(protectedSurface = true), emptyList()),
            DivePlannerInput("password: fixture-value", screen, emptyList()),
        )) {
            try {
                planner.next(input)
                fail("Protected input was admitted")
            } catch (_: IOException) { }
        }
        assertEquals(0, calls)
    }

    @Test fun readOnlyAssessmentRequiresFinishAndGroundedEvidenceSchema() = runBlocking {
        val receipt = DiveActionReceipt(1, "private terminal description", "local observation", DiveActionKind.TAP,
            true, true, observedEvidence = setOf(DiveObservationEvidence.SCREEN_CHANGED))
        val input = DivePlannerInput("Inspect the requested result", screen, listOf(receipt), assessmentOnly = true)
        val planner = DiveAdaptivePlanner({ "gelap" }, { "" }) { payload ->
            val prompt = payload.getString("question")
            assertTrue(prompt.contains("\"assessment_only\":true"))
            assertTrue(prompt.contains("observed_evidence"))
            assertTrue(prompt.contains("screen_changed"))
            assertFalse(prompt.contains("private terminal description"))
            flowOf(done("""{"kind":"finish","completed":true,"message":"Result visible","evidence":["element:3","receipt:1"]}"""))
        }
        val result = planner.next(input) as DivePlan.Finish
        assertTrue(result.completed)
        assertEquals(listOf(DiveEvidenceRef.Element(3), DiveEvidenceRef.Receipt(1)), result.evidence)
        val adversarial = DiveAdaptivePlanner({ "gelap" }, { "" }) {
            flowOf(done("""{"kind":"tap","index":3}"""))
        }
        try {
            adversarial.next(input)
            fail("An assessment-only request admitted a mutating action")
        } catch (_: IOException) { }
    }

    @Test fun identicalInputCanYieldDifferentValidModelDecisions() = runBlocking {
        val input = DivePlannerInput("Find the desired item", screen, emptyList())
        val outputs = listOf(
            """{"kind":"tap","index":0}""" to DivePlan.Action(DiveActionKind.TAP, 0),
            """{"kind":"scroll","index":1,"direction":"forward"}""" to
                DivePlan.Action(DiveActionKind.SCROLL, 1, direction = DiveDirection.FORWARD),
        )
        val prompts = mutableListOf<String>()
        for ((response, expected) in outputs) {
            val planner = DiveAdaptivePlanner({ "adaptive" }, { "" }) {
                prompts.add(it.getString("question"))
                flowOf(done(response))
            }
            assertEquals(expected, planner.next(input))
        }
        assertEquals(2, prompts.size)
        assertEquals(prompts.first(), prompts.last())
    }
}
