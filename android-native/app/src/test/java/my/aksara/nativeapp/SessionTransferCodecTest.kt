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

    @Test fun experienceRoundTripsOnlyAsUserBoolean(){
        val accepted=rows.mapIndexed{i,m->m.copy(saraExperience=i==0)}
        val json=JSONObject(SessionTransferCodec.encode(accepted,listOf("a")))
        assertEquals(listOf(true,null,false),SessionTransferCodec.decode(json.toString()).messages.map{it.saraExperience})
        val entries=json.getJSONArray("conversations").getJSONArray(0)
        entries.getJSONObject(0).put("saraExperience","true")
        entries.getJSONObject(1).put("saraExperience",true)
        assertEquals(listOf(null,null,false),SessionTransferCodec.decode(json.toString()).messages.map{it.saraExperience})
    }

    @Test fun rejectsUnknownFormatAndInvalidRolesWithoutImportSideEffects() {
        assertThrows(IllegalArgumentException::class.java) { SessionTransferCodec.decode("{\"format\":\"unknown\",\"conversations\":[]}") }
        val json=JSONObject(SessionTransferCodec.encode(rows,listOf("a")))
        json.getJSONArray("conversations").getJSONArray(0).getJSONObject(0).put("role","system")
        assertThrows(IllegalArgumentException::class.java) { SessionTransferCodec.decode(json.toString()) }
    }

    @Test fun selectedSkillIdentityRoundTripsOnlyForUserTurns(){
        val id="a".repeat(24)
        val digest="b".repeat(64)
        val selected=rows.map{it.copy(selectedSkillIds=listOf(id),selectedSkillDigest=digest)}
        val imported=SessionTransferCodec.decode(SessionTransferCodec.encode(selected,listOf("a"))).messages
        assertEquals(listOf(id),imported[0].selectedSkillIds)
        assertEquals(digest,imported[0].selectedSkillDigest)
        assertTrue(imported[1].selectedSkillIds.isEmpty())
        assertNull(imported[1].selectedSkillDigest)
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
            Message("a","assistant","Private result",researchStatus="mcp_private_result",toolsUsed=listOf("mcp.connector-gmail.lookup")))
        val result=SessionTransferCodec.decode(SessionTransferCodec.encode(privateRows,listOf("u"))).messages
        assertEquals(privateRows.map{it.researchStatus},result.map{it.researchStatus})
        assertEquals(privateRows[1].toolsUsed,result[1].toolsUsed)
        assertTrue(my.aksara.nativeapp.feature.chat.NativeEpisodicMemory.cloudHistory(result).isEmpty())
        assertTrue(my.aksara.nativeapp.feature.chat.LocalChatRoute.cloudSafeHistory(result).isEmpty())
    }
}
