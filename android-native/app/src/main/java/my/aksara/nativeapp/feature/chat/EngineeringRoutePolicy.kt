package my.aksara.nativeapp.feature.chat

/** Shared deterministic selection policy. Eligibility is supplied by the existing owner.
 * A started task or pinned session never silently switches backend. */
internal object EngineeringRoutePolicy {
    enum class Engine { OPENCODE, HERMES }
    fun preferred(objective:String,code:Boolean=false):Engine =
        if(code||Regex("""\b(kod|coding|code|python|program|debug|kalkulator|aplikasi|script|website|dashboard|game|javascript|kotlin|java|rust|bash|sql|api|lsp|refactor|compile|build|test)\b""",RegexOption.IGNORE_CASE).containsMatchIn(objective))
            Engine.OPENCODE else Engine.HERMES

    /** Upstream OpenCode step completion is evidence only for the current turn. */
    fun completedOpenCodeStep(reason:String):Boolean=reason=="stop"

    fun select(preferred:Engine,eligible:Set<Engine>,pinned:Engine?=null,requirePreferred:Boolean=false):Engine? {
        if(pinned!=null)return pinned.takeIf{it in eligible}
        if(preferred in eligible)return preferred
        if(requirePreferred)return null
        return Engine.entries.firstOrNull{it in eligible}
    }
}
