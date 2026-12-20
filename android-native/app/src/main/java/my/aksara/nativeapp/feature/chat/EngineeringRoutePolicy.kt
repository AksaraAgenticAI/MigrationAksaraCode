package my.aksara.nativeapp.feature.chat

/** Shared deterministic selection policy. Eligibility is supplied by the existing owner.
 * A started task or pinned session never silently switches backend. */
internal object EngineeringRoutePolicy {
    enum class Engine { OPENCODE, HERMES }
    /**
     * Cortex is one engineering environment, so its tasks start on the coding agent (project workspace,
     * plan/build modes, language servers, recoverable sessions). Only a task that the planner has
     * already typed as a general document or media job starts on the general agent. The decision is
     * structural: no keyword list, no language-specific wording, no regular expression.
     */
    fun preferred(generalPurposeTask:Boolean=false):Engine =
        if(generalPurposeTask)Engine.HERMES else Engine.OPENCODE

    /** Upstream OpenCode step completion is evidence only for the current turn. */
    fun completedOpenCodeStep(reason:String):Boolean=reason=="stop"

    /** Same pinned Hermes bridge protocol for finite Main Chat and interactive Code.
     * The caller owns approvals, credentials, session and process lifecycle. */
    fun hermesStreamArgs(workspace:String,session:String=""):List<String> {
        require(session.isEmpty()||Regex("[A-Za-z0-9_.:-]{1,160}").matches(session))
        return buildList{
            if(workspace.isNotEmpty())addAll(listOf("--in",workspace))
            addAll(listOf("chat","--oneshot","--format","stream-json","--query-file","-"))
            if(session.isNotEmpty())addAll(listOf("--resume",session))
        }
    }
    fun completedHermesResult(exitCode:Any?):Boolean=exitCode is Int&&exitCode==0

    fun select(preferred:Engine,eligible:Set<Engine>,pinned:Engine?=null,requirePreferred:Boolean=false):Engine? {
        if(pinned!=null)return pinned.takeIf{it in eligible}
        if(preferred in eligible)return preferred
        if(requirePreferred)return null
        return Engine.entries.firstOrNull{it in eligible}
    }
}

/** Receipt identity belongs to one dispatch only. A mismatch is sticky, never a fallback. */
internal class EngineeringReceiptIdentity(private val job:String,private val expectedSession:String=""){
    private val valid=Regex("[A-Za-z0-9_.:-]{1,160}")
    private var session=""
    private var admission=""
    private var invalid=false
    fun bind(jobId:String,sessionId:String):Boolean{
        if(jobId!=job||!valid.matches(sessionId)||(expectedSession.isNotEmpty()&&sessionId!=expectedSession)||(session.isNotEmpty()&&session!=sessionId))invalid=true
        else session=sessionId
        return !invalid
    }
    fun admit(jobId:String,sessionId:String,admissionId:String):Boolean{
        if(jobId!=job||session.isEmpty()||sessionId!=session||!valid.matches(admissionId)||(admission.isNotEmpty()&&admissionId!=admission))invalid=true
        else admission=admissionId
        return !invalid
    }
    fun ownsSession(sessionId:String):Boolean=!invalid&&session.isNotEmpty()&&sessionId==session
    fun accepts(sessionId:String):Boolean=!invalid&&session.isNotEmpty()&&admission.isNotEmpty()&&sessionId==session
    fun accepts(jobId:String,sessionId:String,admissionId:String):Boolean=accepts(sessionId)&&jobId==job&&admissionId==admission
}
