package my.aksara.nativeapp.feature.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TurnAdmissionTest {
    private fun facts(
        attachment: Boolean = false, uploads: Boolean = false, deterministic: Boolean = false,
        local: Boolean = false, blank: Boolean = false
    ) = TurnAdmission.Facts(attachment, uploads, deterministic, local, blank)

    @Test fun plainTurnIsAdmitted() = assertNull(TurnAdmission.rejection(facts()))

    @Test fun nativeExecutionRejectsCloudReceiptsButKeepsLocalAttachments() {
        val message = "Native execution requires local attachments, without cloud receipts."
        assertEquals(message, TurnAdmission.rejection(facts(deterministic = true, uploads = true)))
        assertNull(TurnAdmission.rejection(facts(deterministic = true, attachment = true)))
    }

    @Test fun localOnlyAllowsTextOnly() {
        val message = "On-Device LLM currently supports text chat without attachments."
        assertEquals(message, TurnAdmission.rejection(facts(local = true, attachment = true)))
        assertEquals(message, TurnAdmission.rejection(facts(local = true, blank = true)))
        assertNull(TurnAdmission.rejection(facts(local = true)))
        assertNull(TurnAdmission.rejection(facts(local = true, deterministic = true, attachment = true)))
    }

    @Test fun skillAndPluginFactsNoLongerExist() {
        val names = TurnAdmission.Facts::class.java.declaredFields.map { it.name }.toSet()
        for (gone in listOf("pluginBytes", "selectedSkillIds", "hasPlugin", "goalQuery", "runtimeCommand"))
            assert(gone !in names) { gone }
    }
}
