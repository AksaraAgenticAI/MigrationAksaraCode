package my.aksara.nativeapp.feature.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TurnAdmissionTest {
    private fun facts(
        pluginBytes: Int = 0, ids: List<String> = emptyList(), plugin: Boolean = false, goal: Boolean = false,
        attachment: Boolean = false, uploads: Boolean = false, deterministic: Boolean = false,
        local: Boolean = false, blank: Boolean = false, runtime: Boolean = false
    ) = TurnAdmission.Facts(pluginBytes, 100, ids, { it.matches(Regex("[a-f0-9]{8}")) }, plugin, goal,
        attachment, uploads, deterministic, local, blank, runtime)

    @Test fun plainTurnIsAdmitted() = assertNull(TurnAdmission.rejection(facts()))

    @Test fun pluginBudgetIsEnforcedFirst() =
        assertEquals("Gabungan plugin melebihi bajet konteks.", TurnAdmission.rejection(facts(pluginBytes = 101, ids = listOf("zz"))))

    @Test fun selectedSkillsNeedAValidDistinctPluginContext() {
        val message = "Invalid selected skill identity."
        assertEquals(message, TurnAdmission.rejection(facts(ids = listOf("abcdef01"), plugin = false)))
        assertEquals(message, TurnAdmission.rejection(facts(ids = listOf("abcdef01", "abcdef01"), plugin = true)))
        assertEquals(message, TurnAdmission.rejection(facts(ids = listOf("not-valid"), plugin = true)))
        assertNull(TurnAdmission.rejection(facts(ids = listOf("abcdef01"), plugin = true)))
    }

    @Test fun goalQueryRejectsAttachmentsAndPlugins() {
        assertEquals("Semak matlamat setempat tanpa lampiran atau plugin.", TurnAdmission.rejection(facts(goal = true, attachment = true)))
        assertEquals("Semak matlamat setempat tanpa lampiran atau plugin.", TurnAdmission.rejection(facts(goal = true, plugin = true)))
    }

    @Test fun nativeExecutionRejectsPluginsAndCloudReceiptsButKeepsLocalAttachments() {
        val message = "Native execution requires local attachments, without plugins or cloud receipts."
        assertEquals(message, TurnAdmission.rejection(facts(deterministic = true, plugin = true)))
        assertEquals(message, TurnAdmission.rejection(facts(deterministic = true, uploads = true)))
        assertNull(TurnAdmission.rejection(facts(deterministic = true, attachment = true)))
    }

    @Test fun localOnlyAllowsTextOnly() {
        val message = "On-Device LLM currently supports text chat without attachments or plugins."
        assertEquals(message, TurnAdmission.rejection(facts(local = true, attachment = true)))
        assertEquals(message, TurnAdmission.rejection(facts(local = true, blank = true)))
        assertNull(TurnAdmission.rejection(facts(local = true)))
        assertNull(TurnAdmission.rejection(facts(local = true, deterministic = true, attachment = true)))
    }

    @Test fun runtimeCommandsRejectAnActivePlugin() {
        assertEquals("Buang plugin aktif sebelum menggunakan arahan runtime atau /umum.", TurnAdmission.rejection(facts(plugin = true, runtime = true)))
        assertNull(TurnAdmission.rejection(facts(runtime = true)))
    }
}
