package my.aksara.nativeapp

import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.feature.chat.SessionTransferCodec
import my.aksara.nativeapp.feature.chat.groupSessions
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SessionTransferCodecTest {
    private val rows=listOf(Message("a","user","Uji",100),
        Message("b","assistant","Jawapan",200,provider="gemini"),
        Message("c","user","Lagi",300))

    @Test fun exportImportPreservesConversationBoundariesWithoutReusingIds() {
        val json=SessionTransferCodec.encode(rows,listOf("a","c"))
        val imported=SessionTransferCodec.decode(json)
        assertEquals(listOf("Uji","Jawapan","Lagi"),imported.messages.map { it.text })
        assertEquals(2,groupSessions(imported.messages,imported.sessionStarts).size)
        assertTrue(imported.messages.none { it.id in listOf("a","b","c") })
        assertEquals("gemini",imported.messages[1].provider)
        assertFalse(json.contains("memoryNotes"))
        assertFalse(json.contains("fileUploads"))
    }

    @Test fun newEnvelopeReplyCanBeImportedWithoutLosingText() {
        val long="bab ".repeat(30_000)
        val source=listOf(Message("u","user","Tulis cerita"),Message("a","assistant",long))
        val imported=SessionTransferCodec.decode(SessionTransferCodec.encode(source,listOf("u")))
        assertEquals(long,imported.messages[1].text)
    }


    @Test fun rejectsUnknownFormatAndInvalidRolesWithoutImportSideEffects() {
        assertThrows(IllegalArgumentException::class.java) { SessionTransferCodec.decode("{\"format\":\"unknown\",\"conversations\":[]}") }
        val json=JSONObject(SessionTransferCodec.encode(rows,listOf("a")))
        json.getJSONArray("conversations").getJSONArray(0).getJSONObject(0).put("role","system")
        assertThrows(IllegalArgumentException::class.java) { SessionTransferCodec.decode(json.toString()) }
    }

    @Test fun retiredSkillSelectionFieldsAreNeitherWrittenNorRequired(){
        val encoded=SessionTransferCodec.encode(rows,listOf("a"))
        assertFalse(encoded.contains("selectedSkill"))
        // Archives written before Skill Plugins were retired still import; the legacy fields are ignored.
        val json=JSONObject(encoded)
        json.getJSONArray("conversations").getJSONArray(0).getJSONObject(0)
            .put("selectedSkillIds",org.json.JSONArray(listOf("a".repeat(24)))).put("selectedSkillDigest","b".repeat(64))
        assertEquals(rows.size,SessionTransferCodec.decode(json.toString()).messages.size)
    }
    @Test fun providerNamesAreSanitizedDuringImport() {
        val json=JSONObject(SessionTransferCodec.encode(rows,listOf("a")))
        json.getJSONArray("conversations").getJSONArray(0).getJSONObject(1)
            .put("provider","gemini\nunsafe")
        val snapshot=SessionTransferCodec.decode(json.toString())
        assertNull(snapshot.messages[1].provider)
    }

    @Test fun limitAndEmptyArchiveCannotBeMistakenForValidBackup() {
        assertThrows(IllegalArgumentException::class.java) { SessionTransferCodec.decode(" ") }
        assertThrows(IllegalArgumentException::class.java) {
            SessionTransferCodec.decode(SessionTransferCodec.encode(emptyList(),emptyList()))
        }
    }

    @Test fun privateConnectorMarkersSurviveExplicitExportImport(){
        val privateRows=listOf(Message("u","user","Private fixture",researchStatus="mcp_private_request"),
            Message("a","assistant","Private result",researchStatus="mcp_private_result",toolsUsed=listOf("mcp.connector-notion.lookup")))
        val result=SessionTransferCodec.decode(SessionTransferCodec.encode(privateRows,listOf("u"))).messages
        assertEquals(privateRows.map{it.researchStatus},result.map{it.researchStatus})
        assertEquals(privateRows[1].toolsUsed,result[1].toolsUsed)
        assertTrue(my.aksara.nativeapp.feature.chat.NativeEpisodicMemory.cloudHistory(result).isEmpty())
        assertTrue(my.aksara.nativeapp.feature.chat.LocalChatRoute.cloudSafeHistory(result).isEmpty())
    }
    @Test fun anExportSaysWhenItIsTooLargeToComeBack() {
        fun rows(count:Int)=(0 until count).map{Message("m$it","user","t",it.toLong())}
        assertTrue(SessionTransferCodec.importable(SessionTransferCodec.encode(rows(8000),listOf("m0"))))
        assertFalse(SessionTransferCodec.importable(SessionTransferCodec.encode(rows(8001),listOf("m0"))))
        assertFalse(SessionTransferCodec.importable(SessionTransferCodec.encode(listOf(Message("a","user","x".repeat(100_001),1)),listOf("a"))))
    }
}
