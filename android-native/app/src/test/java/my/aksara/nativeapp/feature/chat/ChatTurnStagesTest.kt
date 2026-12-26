package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import my.aksara.nativeapp.core.network.ApiFailure
import my.aksara.nativeapp.core.storage.Message
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** What each stage of a chat turn decides, independent of the screen and of any provider. */
class ChatTurnStagesTest {
    private val waiting = ChatState(messages = listOf(Message("u", "user", "Soalan"), Message("a", "assistant", "", incomplete = true)), completedRequests = 3, failedRequests = 1)
    private fun sent(vararg names: String) = Message("p", "user", "Tolong\n\n[Lampiran: " + names.joinToString(", ") + "]")
    private fun attached(name: String = "laporan.pdf", since: Long = 0, receipts: String = "[]") = ActiveAttachment(listOf(name), "", "", "[]", receipts, since)
    private fun decide(question: String, input: TurnInput = TurnInput(), previous: List<Message> = emptyList(), active: ActiveAttachment? = null, mayReuse: Boolean = true, now: Long = 1_000) =
        ChatTurnAttachments.decide(question, input, previous, active, mayReuse, now)

    @Test fun aLocalAnswerFillsOnlyTheWaitingMessageAndCountsItsOutcome() {
        val done = waiting.answeredLocally("a", "Siap", "native-episodic-v1")
        assertEquals("Soalan", done.messages[0].text)
        assertEquals("Siap", done.messages[1].text)
        assertFalse(done.messages[1].incomplete)
        assertEquals("aksara_local" to "native-episodic-v1", done.messages[1].provider to done.messages[1].model)
        assertEquals(listOf(4, 1), listOf(done.completedRequests, done.failedRequests))
        assertEquals("finalizing", done.responsePhase)
        val failed = waiting.answeredLocally("a", "Gagal", "native-calculator", succeeded = false)
        assertEquals(listOf(3, 2), listOf(failed.completedRequests, failed.failedRequests))
    }

    @Test fun aRunnerThatProducedNoArtifactReportsNoTool() {
        val failed = waiting.answeredByRunner("a", ChatAutonomousTurnRunner.Outcome("Tiada", false, "autonomous.artifact"), "m").messages[1]
        assertEquals(emptyList<String>(), failed.toolsUsed)
        assertEquals("native_unavailable", failed.researchStatus)
        val done = waiting.answeredByRunner("a", ChatAutonomousTurnRunner.Outcome("Ada", true, "autonomous.artifact"), "m").messages[1]
        assertEquals(listOf("autonomous.artifact"), done.toolsUsed)
        assertEquals("native_observation", done.researchStatus)
    }

    @Test fun announcedWorkThatNeverRanIsNotLeftRunning() = assertEquals(
        mapOf("a" to "unavailable", "b" to "unavailable", "c" to "returned"),
        ChatState(executionTools = mapOf("a" to "queued", "b" to "running", "c" to "returned")).withUnfinishedToolsUnavailable().executionTools)

    @Test fun aNewAttachmentAlwaysWinsAndKeepsItsSharingChoice() {
        val use = decide("Ringkaskan", TurnInput(documentText = "isi", documentName = "baru.txt", attachmentNames = listOf("baru.txt"), sharingAuthorized = true),
            active = attached()) as ChatTurnAttachments.Decision.Use
        assertEquals(listOf("baru.txt"), use.attachment!!.names)
        assertTrue(use.attachment!!.sharingAuthorized)
        assertEquals(1_000L, use.attachment!!.sinceMs)
    }

    @Test fun anEarlierAttachmentContinuesOnlyWhenTheTurnIsAboutIt() {
        val active = attached()
        assertEquals(ChatTurnAttachments.Decision.Use(active), decide("Apa kesimpulannya?", previous = listOf(sent("laporan.pdf")), active = active))
        val later = listOf(sent("laporan.pdf"), Message("q", "user", "Cuaca?"))
        assertEquals(ChatTurnAttachments.Decision.Use(null), decide("Apa kesimpulannya?", previous = later, active = active))
        assertEquals(ChatTurnAttachments.Decision.Use(active), decide("Semak laporan.pdf semula", previous = later, active = active))
        assertEquals(ChatTurnAttachments.Decision.Use(null), decide("Apa kesimpulannya?", previous = listOf(sent("laporan.pdf")), active = active, mayReuse = false))
    }

    @Test fun aMissingOrExpiredFileIsRequestedOnlyWhenTheUserNamesIt() {
        val history = listOf(sent("laporan.pdf"))
        assertEquals(ChatTurnAttachments.Decision.Reject(ChatTurnAttachments.RELOADED, forget = false), decide("Semak laporan.pdf", previous = history))
        assertEquals(ChatTurnAttachments.Decision.Use(null), decide("Terima kasih", previous = history))
        val expired = attached(receipts = JSONArray().put(JSONObject().put("uri", "x")).toString())
        val now = AttachmentContinuity.FILE_RECEIPT_SAFE_MS + 1
        assertEquals(ChatTurnAttachments.Decision.Reject(ChatTurnAttachments.EXPIRED, forget = true), decide("Semak laporan.pdf", previous = history, active = expired, now = now))
        assertEquals(ChatTurnAttachments.Decision.Use(null), decide("Terima kasih", previous = history, active = expired, now = now))
    }

    @Test fun onlyOneInlineFileCanBeAReference() {
        fun media(vararg types: String) = attached().copy(mediaJson = JSONArray(types.map { JSONObject().put("mimeType", it) }).toString())
        assertTrue(ChatTurnAttachments.isReferenceImage(media("image/png")))
        assertFalse(ChatTurnAttachments.isReferenceAudio(media("image/png")))
        assertTrue(ChatTurnAttachments.isReferenceAudio(media("audio/mpeg")))
        assertFalse(ChatTurnAttachments.isReferenceImage(media("image/png", "image/png")))
        assertFalse(ChatTurnAttachments.isReferenceImage(media("image/png").copy(documentText = "teks")))
        assertFalse(ChatTurnAttachments.isReferenceImage(null))
    }

    @Test fun deltasArriveInOrderAndTheResultIsReturned() = runBlocking {
        val seen = StringBuilder()
        val result = pumpDeltas({ seen.append(it) }, { seen.append(it) }) { emit -> listOf("Sela", "mat ", "pagi").forEach(emit); 7 }
        assertEquals("Selamat pagi", seen.toString())
        assertEquals(7, result)
    }

    @Test fun stoppingKeepsEveryDeltaThatWasAlreadyAccepted() = runBlocking {
        val seen = StringBuilder()
        val emitted = CompletableDeferred<Unit>()
        val job = async {
            pumpDeltas<Unit>({ seen.append(it) }, { seen.append(it) }) { emit -> emit("sudah "); emit("diterima"); emitted.complete(Unit); awaitCancellation() }
        }
        emitted.await()
        job.cancelAndJoin()
        assertEquals("sudah diterima", seen.toString())
    }

    @Test fun aFailureKeepsAcceptedTextAndReachesTheCaller() = runBlocking {
        val seen = StringBuilder()
        val error = runCatching { pumpDeltas<Unit>({ seen.append(it) }, { seen.append(it) }) { emit -> emit("separuh"); throw ApiFailure(503, "Sibuk") } }.exceptionOrNull()
        assertEquals("separuh", seen.toString())
        assertEquals(503, (error as ApiFailure).status)
    }

    @Test fun rememberingIsConfirmedOnlyAfterItWasReadBack() {
        val entry = listOf("[Profil] nama => Aina")
        fun reply(available: Boolean = true, failed: Boolean = false, saved: Boolean = false, management: Boolean = false, malay: Boolean = true) =
            OwnerMemoryReply.text(available, failed, saved, management, entry) { english, ms -> if (malay) ms else english }
        assertTrue(reply(saved = true).startsWith("Disimpan dalam memori Aksara:\nnama: Aina\n"))
        assertTrue(reply(saved = true, management = true).startsWith("Perubahan memori disahkan"))
        assertTrue(reply(available = false, saved = true).contains("Tiada maklumat disimpan"))
        assertTrue(reply(failed = true, saved = true).startsWith("Aku belum dapat mengesahkan"))
        assertTrue(reply().startsWith("Maklumat ini belum disimpan"))
        assertTrue(reply(saved = true, malay = false).startsWith("Saved in Aksara's memory:\nnama: Aina\n"))
        assertTrue(reply(available = false, saved = true, malay = false).contains("Nothing was saved"))
    }

    @Test fun aFailureSaysWhatHappenedAndWhenToRetry() {
        val limited = ChatTurnFailure.message(ApiFailure(429, "Had dicapai.", retryAfter = "30"), mayAskPublicly = true)
        assertTrue(limited, limited.startsWith("Had dicapai. "))
        assertTrue(limited, limited.endsWith(" Retry after 30 seconds."))
        assertFalse(limited, limited.contains("/umum"))
        val refused = ApiFailure(403, "Route cannot carry protected context.")
        assertTrue(ChatTurnFailure.message(refused, mayAskPublicly = true).contains("/umum"))
        assertFalse(ChatTurnFailure.message(refused, mayAskPublicly = false).contains("/umum"))
        val cut = ChatTurnFailure.message(ApiFailure(502, "The provider's answer was interrupted. The partial text is kept."), mayAskPublicly = false)
        assertEquals(1, Regex("partial text is kept").findAll(cut).count())
        assertTrue(ChatTurnFailure.message(RuntimeException(), mayAskPublicly = false).startsWith("The connection failed."))
    }

    @Test fun theDiagnosticNeverInventsAnHttpStatus() {
        val snapshot = ProviderHealthSnapshot(null, listOf(
            ProviderHealthDetail("groq", "Groq", "ready", "m", null, null, "", emptyList()),
            ProviderHealthDetail("gemini", "Gemini", "online", "m", 200, 85, "probe", emptyList())), emptyList(), 0, "")
        val text = ProviderDiagnosticReport.overview(snapshot, listOf("groq" to "Ready", "gemini" to "Online"))
        assertTrue(text, text.contains("- **Groq**: Ready · HTTP not reported\n"))
        assertTrue(text, text.contains("- **Gemini**: Online · HTTP 200 · 85 ms · probe\n"))
        assertTrue(ProviderDiagnosticReport.overview(null, emptyList()).contains("The gateway is not confirmed"))
        assertTrue(ProviderDiagnosticReport.memoryParserWorks())
    }
}
