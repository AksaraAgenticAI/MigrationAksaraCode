package my.aksara.nativeapp.feature.voice

import my.aksara.nativeapp.feature.dive.DiveObjectiveStatus
import org.junit.Assert.*
import org.junit.Test

class DiveVoiceReceiptTest {
    @Test fun localReceiptsUseSelectedLanguageAndDoNotAssertExternalCompletion() {
        assertEquals("Tugas peranti tidak dimulakan.", DiveVoiceReceipt.describe(false, false, false, 0, 0, "ms"))
        assertEquals("The device task was not started.", DiveVoiceReceipt.describe(false, false, false, 0, 0, "en"))
        assertEquals("设备任务未启动。", DiveVoiceReceipt.describe(false, false, false, 0, 0, "zh"))
        val en = DiveVoiceReceipt.describe(true, true, false, 3, 1, "en")
        assertTrue(en.contains("finished its workflow"))
        assertTrue(en.contains("accepted 3 actions"))
        assertTrue(en.contains("Visible screen changes observed: 1"))
        assertFalse(en.contains("transaction"))
        val assessed = DiveVoiceReceipt.describe(true, false, false, 3, 1, "en", DiveObjectiveStatus.MODEL_ASSESSED_WITH_EVIDENCE)
        assertTrue(assessed.contains("not independently verified"))
        val unverified = DiveVoiceReceipt.describe(true, false, false, 1, 1, "ms", DiveObjectiveStatus.UNVERIFIED)
        assertTrue(unverified.contains("Matlamat belum disahkan"))
        assertTrue(DiveVoiceReceipt.describe(true, false, true, 1, 0, "ms").contains("Dive dihentikan"))
        assertTrue(DiveVoiceReceipt.describe(true, false, false, 0, 0, "zh").contains("未完成任务"))
    }
}
