package my.aksara.nativeapp

import my.aksara.nativeapp.feature.chat.WebBrainBridge
import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.core.storage.ThoughtEntry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class WebBrainBridgeTest {
    private fun row(id: String, role: String, content: String, incomplete: Boolean = false) =
        Message(id, role, content, incomplete = incomplete)

    @Test fun webOwnsRoutingThinkingToolsResearchAndEvidence() {
        val payload = WebBrainBridge.chatPayload(
            question = "Audit sumber sekarang", completed = listOf(
                row("1", "user", "Baca https://example.org"),
                row("2", "assistant", "Sedang menyemak pautan.")),
            thoughtMode = "gelap", summary = "", memoryEnabled = false,
            memoryNotes = "Rahsia yang tidak boleh dihantar",
            thoughtLedger = listOf(ThoughtEntry("Kesimpulan terdahulu", "premis")))
        assertEquals("gelap", payload.getString("thoughtMode"))
        assertFalse(payload.getBoolean("contextFallback"))
        assertFalse(payload.getBoolean("mediaFallback"))
        assertEquals("", payload.getString("memoryNotes"))
        assertEquals(0, payload.getJSONArray("thoughtLedger").length())
        // Never create a competing system prompt, tool catalog, provider or model.
        for (forbidden in listOf("systemInstruction", "system", "tools", "model", "provider", "routing"))
            assertFalse("Client must defer $forbidden to Web Brain", payload.has(forbidden))
        assertEquals(2, payload.getJSONArray("history").length())
    }

    @Test fun memoryRequiresOptInAndCompletedHistoryOnly() {
        val rows = listOf(row("1", "user", "Asal"),
            row("2", "assistant", "Respons lengkap"),
            row("3", "assistant", "Separuh", incomplete = true))
        val thoughts = listOf(ThoughtEntry("Kesimpulan terdahulu", "premis"))
        val disabled = WebBrainBridge.chatPayload("Lagi", rows, "cahaya", "Ringkasan terdahulu",
            false, "Nota projek Kotlin", thoughts)
        val enabled = WebBrainBridge.chatPayload("Lagi", rows, "cahaya", "Ringkasan terdahulu",
            true, "Nota projek Kotlin", thoughts)
        assertEquals("", disabled.getString("memoryNotes"))
        assertEquals("", disabled.getString("summary"))
        assertEquals(0, disabled.getJSONArray("thoughtLedger").length())
        assertEquals("Nota projek Kotlin", enabled.getString("memoryNotes"))
        assertEquals("Ringkasan terdahulu", enabled.getString("summary"))
        assertEquals(1, enabled.getJSONArray("thoughtLedger").length())
        val protected = WebBrainBridge.chatPayload("Lagi", rows, "cahaya", "",
            true, "Nota peribadi", emptyList())
        assertEquals("Nota peribadi", protected.getString("memoryNotes"))
        val credential = WebBrainBridge.chatPayload("Lagi", rows, "cahaya", "",
            true, "token = fixture-only", emptyList())
        assertEquals("", credential.getString("memoryNotes"))
        assertEquals(2, enabled.getJSONArray("history").length())
        assertFalse(enabled.toString().contains("Separuh"))
    }

    @Test fun privateQuestionNeverAddsCrossSessionLearnedNotes() {
        val payload=WebBrainBridge.chatPayload("kata laluan peribadi",emptyList(),"cahaya","",
            true,"Nota pengguna yang tidak berkaitan",emptyList())
        assertEquals("",payload.getString("memoryNotes"))
    }

    @Test fun imagesAndFileReceiptsKeepBackendMediaContract() {
        val images = JSONArray().put(JSONObject().put("mimeType", "image/png").put("data", "AQID"))
        val uploads = JSONArray().put("signed-receipt")
        val payload = WebBrainBridge.chatPayload("Semak gambar", emptyList(),
            "unknown-mode", "", false, "", emptyList(), "Teks fail",
            "bukti.pdf", images, uploads)
        assertEquals("cahaya", payload.getString("thoughtMode"))
        assertEquals("Teks fail", payload.getString("documentText"))
        assertEquals("image/png", payload.getJSONArray("media").getJSONObject(0).getString("mimeType"))
        assertEquals("signed-receipt", payload.getJSONArray("fileUploads").getString(0))
    }

    @Test fun summaryAlsoForbidsPrivateProviderFallback() {
        val summary = WebBrainBridge.summaryPayload(listOf(row("1", "user", "Keputusan awal"),
            row("2", "assistant", "Ringkasan"), row("3", "assistant", "Separuh", true)), "")
        assertTrue(summary.getBoolean("summarize"))
        assertFalse(summary.getBoolean("contextFallback"))
        assertEquals(2, summary.getJSONArray("history").length())
    }

    @Test fun selectedSkillContextIsNotDocumentContent() {
        val payload = WebBrainBridge.chatPayload("Semak kod", emptyList(), "cahaya", "", false, "", emptyList(),
            documentText = "actual document", skillContext = "selected guidance")
        assertEquals("actual document", payload.getString("documentText"))
        assertEquals("selected guidance", payload.getString("skillContext"))
    }

    @Test fun resolvedSemanticHistoryIsSerializedWithoutSecondSelection() {
        val rows = (1..24).map { n -> row(n.toString(), if (n % 2 == 0) "assistant" else "user", "Distinct recall $n") }
        val payload = WebBrainBridge.chatPayload("Unrelated query", rows,
            "cahaya", "", true, "", emptyList(), historyAlreadySelected = true)
        assertEquals(24, payload.getJSONArray("history").length())
        for (n in 1..24) assertEquals("Distinct recall $n", payload.getJSONArray("history").getJSONObject(n - 1).getString("content"))
    }

    @Test fun adaptiveModeUsesPreGreetingHistoryAndKeepsTransportBytes() {
        val rows = listOf(row("1","user","Question"),row("2","assistant","Answer"))
        val plain = WebBrainBridge.chatPayload("sambung",rows,"adaptive","",false,"",emptyList(),historyAlreadySelected=true)
        val withGreeting = WebBrainBridge.chatPayload("sambung",rows,"adaptive","",false,"",emptyList(),
            historyAlreadySelected=true,ambientReply="Hello")
        assertEquals(plain.getString("thoughtMode"),withGreeting.getString("thoughtMode"))
        assertEquals("Answer",plain.getJSONArray("history").getJSONObject(1).getString("content"))
        assertTrue(withGreeting.getJSONArray("history").getJSONObject(1).getString("content").contains("Hello"))
        val fixed = WebBrainBridge.chatPayload("sambung",rows,"cahaya","",false,"",emptyList(),historyAlreadySelected=true)
        assertEquals("cahaya",fixed.getString("thoughtMode"))
        assertEquals(plain.getJSONArray("history").toString(),fixed.getJSONArray("history").toString())
    }

    @Test fun adaptiveModeUsesSelectedHistoryEvenWhenMemoryConsumesTransportRoom() {
        val rows = listOf(row("1","user","Question"),row("2","assistant","Answer"))
        val plain = WebBrainBridge.chatPayload("sambung",rows,"adaptive","",false,"",emptyList(),historyAlreadySelected=true)
        val bounded = WebBrainBridge.chatPayload("sambung",rows,"adaptive","",true,"x".repeat(290),emptyList(),
            historyAlreadySelected=true,personalContextLimits=my.aksara.nativeapp.core.network.PersonalContextBudget.Limits(300,24))
        assertEquals(0,bounded.getJSONArray("history").length())
        assertEquals(plain.getString("thoughtMode"),bounded.getString("thoughtMode"))
    }

    @Test fun profileRecallDoesNotSpendDeliveryBudgetOnExactDuplicateNotes() {
        val notes = "Nota projek biasa\nNota projek biasa\n[Pengetahuan pengguna] projek satu => Kotlin\n[Pengetahuan pengguna] projek dua => Kotlin"
        val selected = my.aksara.nativeapp.feature.chat.ContextPolicy.selectMemory(notes,"ringkasan memori")
        assertEquals(1,selected.lines().count { it == "Nota projek biasa" })
        assertTrue(selected.contains("projek satu => Kotlin"))
        assertTrue(selected.contains("projek dua => Kotlin"))
    }

    @Test fun transportWindowRespectsBackend24MessageCapWithoutLosingRecentTurns() {
        val rows = (1..55).map { n -> row(n.toString(),
            if (n % 2 == 0) "assistant" else "user", "Giliran teks $n") }
        val payload = WebBrainBridge.chatPayload("Sambung perbincangan", rows,
            "cahaya", "", false, "", emptyList())
        val history = payload.getJSONArray("history")
        assertTrue(history.length() <= 24)
        assertTrue(history.toString().contains("Giliran teks 55"))
    }
}
