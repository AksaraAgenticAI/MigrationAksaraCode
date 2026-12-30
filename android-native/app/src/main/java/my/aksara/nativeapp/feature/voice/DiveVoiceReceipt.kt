package my.aksara.nativeapp.feature.voice

import my.aksara.nativeapp.feature.dive.DiveObjectiveStatus

/** Spoken device receipts are local, language-selected metadata; never repeat goal or screen labels. */
internal object DiveVoiceReceipt {
    fun describe(started: Boolean, finished: Boolean, cancelled: Boolean, accepted: Int, verified: Int, language: String,
        objectiveStatus: DiveObjectiveStatus = DiveObjectiveStatus.NOT_ASSESSED): String {
        val done = accepted.coerceAtLeast(0)
        val changed = verified.coerceIn(0, done)
        return when (language) {
            "en" -> if (!started) "The device task was not started." else {
                val status = if (cancelled) "Dive stopped." else if (objectiveStatus == DiveObjectiveStatus.MODEL_ASSESSED_WITH_EVIDENCE) "The model assessed the objective from observed evidence; it was not independently verified." else if (objectiveStatus == DiveObjectiveStatus.UNVERIFIED) "The objective is unverified." else if (finished) "Dive finished its workflow." else "Dive did not complete the task."
                "$status Android accepted $done actions. Visible screen changes observed: $changed."
            }
            "zh" -> if (!started) "设备任务未启动。" else {
                val status = if (cancelled) "Dive 已停止。" else if (objectiveStatus == DiveObjectiveStatus.MODEL_ASSESSED_WITH_EVIDENCE) "模型根据观察到的证据评估了目标；未独立验证。" else if (objectiveStatus == DiveObjectiveStatus.UNVERIFIED) "目标尚未验证。" else if (finished) "Dive 已结束工作流程。" else "Dive 未完成任务。"
                "$status Android 接受了 $done 个操作，观察到 $changed 次可见屏幕变化。"
            }
            else -> if (!started) "Tugas peranti tidak dimulakan." else {
                val status = if (cancelled) "Dive dihentikan." else if (objectiveStatus == DiveObjectiveStatus.MODEL_ASSESSED_WITH_EVIDENCE) "Model menilai matlamat menggunakan bukti yang diperhatikan; belum disahkan secara bebas." else if (objectiveStatus == DiveObjectiveStatus.UNVERIFIED) "Matlamat belum disahkan." else if (finished) "Aliran kerja Dive selesai." else "Dive tidak menyelesaikan tugas."
                "$status Android menerima $done tindakan; $changed perubahan pada skrin diperhatikan."
            }
        }
    }
}
