package my.aksara.nativeapp.feature.chat

/** What counts as a finished engineering turn, for Main Chat and for Code. */
internal object EngineeringRoutePolicy {
    /** Upstream OpenCode step completion is evidence only for the current turn. */
    fun completedOpenCodeStep(reason:String):Boolean=reason=="stop"
    fun completedExit(exitCode:Any?):Boolean=exitCode is Int&&exitCode==0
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
