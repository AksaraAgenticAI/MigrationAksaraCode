package my.aksara.nativeapp.feature.dive

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import my.aksara.nativeapp.core.network.NativeRequestPolicy
import my.aksara.nativeapp.core.storage.FactStamp
import my.aksara.nativeapp.core.storage.LearningLedger
import my.aksara.nativeapp.core.storage.SavedConversationContext
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DiveMemoryContinuityTest {
    private val coffee = "[Pilihan pengguna] Kopi => espresso"
    private val saved = SavedConversationContext(memoryNotes = """
        $coffee
        [Pilihan pengguna] Wallpaper => Purple
        [Pilihan pengguna] Panggilan => Private name
        [Pengetahuan pengguna] Identiti => Private identity
        [Pengetahuan pengguna] Individu Ali => Private third-party fact
        [Kemahiran Aksara] Kopi => Private lesson
        Unstructured private note about Kopi
        [Pilihan pengguna] Kopi password => password: secret-key
    """.trimIndent())

    @Test fun onlyMatchingStructuredPreferencesLeaveDevice() = runBlocking {
        val selected = DiveMemoryContext({ true }, { saved }).recall("Cari kedai kopi")
        assertEquals(coffee, selected)
        assertEquals("", DiveMemoryContext({ true }, { saved }).recall("Open Instagram"))
    }

    @Test fun eitherExistingSettingOffOrLoadFailureFailsClosed() = runBlocking {
        var reads = 0
        assertEquals("", DiveMemoryContext({ false }, { reads++; saved }).recall("Cari kopi"))
        assertEquals(0, reads)
        assertEquals("", DiveMemoryContext({ true }, { saved.copy(memoryEnabled = false) }).recall("Cari kopi"))
        assertEquals("", DiveMemoryContext({ true }, { error("Corrupt memory") }).recall("Cari kopi"))
        var sharing = true
        val revoked = DiveMemoryContext({ sharing }, { sharing = false; saved })
        assertEquals("", revoked.recall("Cari kopi"))
        val cancelled = DiveMemoryContext({ true }, { throw CancellationException("stop") })
        try {
            cancelled.recall("Cari kopi")
            fail("Cancellation must propagate")
        } catch (_: CancellationException) { }
    }

    @Test fun currentOwnerMemoryEditsAndTombstonesAreRespected() = runBlocking {
        var source = SavedConversationContext(memoryNotes = coffee)
        val memory = DiveMemoryContext({ true }, { source })
        assertEquals(coffee, memory.recall("Cari kopi"))
        source = source.copy(memoryNotes = "[Pilihan pengguna] Kopi => latte")
        assertEquals("[Pilihan pengguna] Kopi => latte", memory.recall("Cari kopi"))
        source = source.copy(learning = LearningLedger(factStamps = listOf(FactStamp("Kopi", 2, 1, forgotten = true))))
        assertEquals("", memory.recall("Cari kopi"))
    }

    @Test fun selectedMemoryUsesConsentedAdaptivePlanWithoutProjectOrTools() {
        fun base() = JSONObject().put("question", "Plan one safe device action")
            .put("nativeSynthesis", true).put("contextFallback", false).put("webSearchEnabled", false)
        val prepared = NativeRequestPolicy.prepare(DiveMemoryContext.attach(base(), coffee))
        assertEquals(coffee, prepared.optString("memoryNotes"))
        assertTrue(prepared.getJSONObject("nativePlan").getBoolean("equalProviderPool"))
        assertTrue(prepared.getJSONObject("nativePlan").getBoolean("contextFallback"))
        assertTrue(prepared.getJSONObject("nativePlan").getJSONArray("providers").toString().contains("ilmu"))
        assertFalse(prepared.optBoolean("nativeSynthesis"))
        assertFalse(prepared.optBoolean("adaptiveTaskInference"))
        assertFalse(prepared.optBoolean("nativeIntentRouting"))
        assertFalse(prepared.optBoolean("webSearchEnabled"))
        assertEquals(0, prepared.getJSONArray("allowedNativeHandoffActions").length())
        val ordinary = DiveMemoryContext.attach(base(), "")
        assertFalse(ordinary.has("memoryNotes"))
        assertFalse(ordinary.optBoolean("contextFallback"))
    }

    @Test fun explicitFollowupReceivesOnlyPriorObjectiveAndSanitizedEvidence() {
        val previous = DiveActionReceipt(1, "private prior screen label", "private outcome", DiveActionKind.SCROLL, true, true)
        val prior = DivePriorContext.capture("Scroll the requested feed", listOf(previous))
        assertEquals("Scroll the requested feed", prior.priorGoal)
        val wire = prior.json().toString()
        assertTrue(wire.contains("scroll"))
        assertTrue(wire.contains("visible_change"))
        assertTrue(wire.contains("context_only"))
        assertFalse(wire.contains("private"))
        val typed = previous.copy(kind = DiveActionKind.TYPE_TEXT, description = "private draft")
        val redacted = DivePriorContext.capture("Write private draft", listOf(typed)).json()
        assertTrue(redacted.isNull("prior_owner_objective"))
        assertFalse(redacted.toString().contains("private draft"))
        assertTrue(DivePriorContext.capture("password: secret-value", emptyList()).json().isNull("prior_owner_objective"))
    }

    @Test fun multipleExplicitFollowupsKeepBoundedPriorObjectives() {
        val first = DivePriorContext.capture("Find a useful recipe", emptyList())
        val second = DivePriorContext.capture("Scroll past the first result", emptyList(), first)
        val third = DivePriorContext.capture("Review the ingredients", emptyList(), second)
        val wire = third.json()
        assertEquals("Review the ingredients", wire.getString("prior_owner_objective"))
        assertEquals(2, wire.getJSONArray("earlier_followups").length())
        assertTrue(wire.toString().contains("Find a useful recipe"))
        val fourth = DivePriorContext.capture("Check reviews", emptyList(), third).json()
        assertEquals(2, fourth.getJSONArray("earlier_followups").length())
        assertFalse(fourth.toString().contains("Find a useful recipe"))
    }

    @Test fun actualPlannerPromptOnlyIncludesTypedReceiptEvidence() {
        val privateReceipt = DiveActionReceipt(1, "Private old label", "Private old outcome", DiveActionKind.TAP,
            true, true, targetLabel = "Private prior recipient", semanticRole = "reaction")
        val prior = DivePriorContext.capture("Browse the visible feed", listOf(privateReceipt))
        val prompt = DivePlannerPrompt.question(DivePlannerInput("Scroll to the next item", DiveScreen(), listOf(privateReceipt), prior))!!
        assertTrue(prompt.contains("Browse the visible feed"))
        assertTrue(prompt.contains("reaction"))
        assertTrue(prompt.contains("latest owner goal is the only authority"))
        assertFalse(prompt.contains("Private old"))
        assertFalse(prompt.contains("Private prior recipient"))
        assertEquals("", DivePriorContext.safeRole("untrusted label"))
    }
}
