package my.aksara.nativeapp.feature.dive

import java.util.Locale

/** Process-local user grant, for this task and explicitly named ordinary app only. A model cannot grant or widen it. */
internal class DiveVisualSessionGrant private constructor(
    val generation: Long, val taskId: String, val packageName: String,
) {
    companion object {
        fun issue(request: DiveVisualTaskRequest): DiveVisualSessionGrant? =
            if (eligible(request.screen) && request.generation > 0 && request.taskId.isNotBlank())
                DiveVisualSessionGrant(request.generation, request.taskId, request.screen.packageName)
            else null
        fun eligible(screen: DiveScreen): Boolean = !screen.protectedSurface &&
            screen.packageName.isNotBlank() && screen.windowId >= 0 && screen.elements.none { it.editable }
    }
    fun admits(request: DiveVisualTaskRequest): Boolean = request.generation == generation &&
        request.taskId == taskId && request.screen.packageName == packageName && eligible(request.screen)
    fun active(session: DiveSession, screen: DiveScreen, ownsDevice: Boolean, activeTaskId:String): Boolean =
        activeTaskId == taskId && ownsDevice && session.isActive && session.taskRunning && session.generation == generation &&
            screen.packageName == packageName && eligible(screen)

    /** Scroll is routine motion. Ambiguous taps, drag/drop, reactions, submission and mutations
     * never inherit permission. Navigation taps require exact local OCR and explicit matching objective. */
    fun admitsRoutine(request: DiveVisualTaskRequest, target: DiveVisualTarget, targetOcr: String, screenOcr:String): Boolean {
        if (!admits(request)) return false
        if (target.kind in setOf(DiveActionKind.SCROLL,DiveActionKind.SWIPE)) return target.direction != null
        if (target.kind != DiveActionKind.TAP) return false
        val label = normal(target.label)
        // Safety admission only, never semantic intent routing or application-specific scripts.
        if (label !in setOf("back", "home", "menu", "search", "kembali", "utama", "carian")) return false
        if (request.screen.elements.any(DiveVisualGrounding::blocksGesture) ||
            screenOcr.lineSequence().any { DiveObservationPolicy.ownerOnlyCommit(it) ||
                DiveObservationPolicy.externalTextCommit(it, editorVisible = false) }) return false
        if (targetOcr.lineSequence().none { normal(it) == label }) return false
        val goal = " " + normal(request.goal) + " "
        return " $label " in goal &&
            listOf("go", "open", "navigate", "return", "show", "find", "search", "back",
                   "pergi", "buka", "kembali", "papar", "cari").any { " $it " in goal }
    }

    private fun normal(value: String): String = value.lowercase(Locale.ROOT).trim()
        .map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("").split(' ')
        .filter { it.isNotBlank() }.joinToString(" ")
}
