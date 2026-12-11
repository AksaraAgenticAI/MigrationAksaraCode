package my.aksara.nativeapp.feature.chat

import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile

/** Bounded upstream JSON evidence. No raw commands, paths, or tool output are emitted. */
internal open class AgentOutcomeUnverified(message:String):IllegalStateException(message)
internal class OpenCodeOutcomeUnverified:AgentOutcomeUnverified("OpenCode outcome unverified: terminal step or tool completion missing. Inspect the workspace before retrying.")
internal class HermesOutcomeUnverified:AgentOutcomeUnverified("Hermes outcome unverified: no matching successful final receipt. Inspect the workspace before retrying.")

internal class AutonomousOpenCodeProgress(private val hermesJob:String?=null,private val openCodeJob:String?=null,private val interactive:Boolean=false,expectedSession:String="") {
    init{require(hermesJob==null||openCodeJob==null)}
    private val identity=(hermesJob?:openCodeJob)?.let{EngineeringReceiptIdentity(it,expectedSession)}
    private var hermesSession=""
    private var hermesResultSeen=false
    private var approvalNonce=""
    private var pendingApproval:EngineeringApproval?=null
    internal fun takeApproval():EngineeringApproval?=pendingApproval.also{pendingApproval=null}
    internal fun ownsSession(session:String)=identity?.ownsSession(session)==true
    internal fun failedEvidence():Boolean=fatal
    internal fun invalidate(){fatal=true}
    private var offset=0L
    private val pending=mutableMapOf<String,String>()
    private var terminal=false
    private var fatal=false
    private val answer=StringBuilder()
    internal fun finalText():String=answer.toString().trim()
    internal fun complete():Boolean=terminal&&!fatal&&pending.isEmpty()&&approvalNonce.isEmpty()
    fun drain(file:File,emit:(String,String)->Unit,final:Boolean=false){
        if(!file.isFile)return
        val limit=file.length()
        if(limit>512_000||limit<offset){fatal=true;return}
        RandomAccessFile(file,"r").use{reader->
            reader.seek(offset)
            val base=offset
            val bytes=ByteArray((limit-base).toInt())
            reader.readFully(bytes)
            var start=0
            while(start<bytes.size){
                var end=start
                while(end<bytes.size&&bytes[end]!=10.toByte())end++
                val ended=end<bytes.size
                if(!ended&&!final){offset=base+start;break}
                val line=String(bytes,start,end-start,Charsets.UTF_8)
                start=if(ended)end+1 else end
                offset=base+start
                val j=runCatching{JSONObject(line)}.getOrNull()
                if(j==null){if(line.trimStart().startsWith("{"))fatal=true;continue}
                accept(j,emit)
            }
        }
    }
    private fun approval(j:JSONObject,session:String,job:String,closing:Boolean){
        val nonce=j.optString("nonce")
        if(!interactive||terminal||identity?.accepts(session)!=true||j.optString("job_id")!=job||!Regex("[a-f0-9]{32}").matches(nonce)){fatal=true;return}
        if(closing){
            if(approvalNonce!=nonce)fatal=true else {approvalNonce="";pendingApproval=null}
        }else if(approvalNonce.isNotEmpty())fatal=true else{
            val prompt=j.opt("prompt_id") as? String
            val command=j.opt("command") as? String
            val description=j.opt("description") as? String
            if(prompt==null||!Regex("[A-Za-z0-9_.:-]{1,160}").matches(prompt)||command.isNullOrBlank()||command.length>8000||description==null||description.length>2000||
                (command+description).any{Character.isISOControl(it)&&it!='\n'&&it!='\r'&&it!='\t'}){
                fatal=true;return
            }
            approvalNonce=nonce
            pendingApproval=EngineeringApproval(job,nonce,session,prompt,command,description,j.optBoolean("always_allowed"),if(hermesJob!=null)"hermes" else "opencode")
        }
    }
    private fun acceptHermes(j:JSONObject,job:String,emit:(String,String)->Unit){
        val session=j.optString("session_id")
        when(j.optString("type")){
            "system"->when(j.optString("subtype")){
                "cortex_session"->{
                    if(identity?.bind(j.optString("job_id"),session)!=true)fatal=true
                    else hermesSession=session
                }
                "cortex_admission"->{
                    val admission=j.optString("admission_id")
                    if(identity?.admit(j.optString("job_id"),session,admission)!=true)fatal=true
                }
                "cortex_cancel"->{if(j.optString("job_id")==job){fatal=true;terminal=false}}
                "cortex_approval","cortex_approval_closed"->approval(j,session,job,j.optString("subtype")=="cortex_approval_closed")
            }
            "text"->{if(terminal||session!=hermesSession||hermesSession.isEmpty())fatal=true else emit("autonomous.agent.response","running")}
            "tool_use"->emit("autonomous.agent.tool","running")
            "tool_result"->emit("autonomous.agent.tool",if(j.optBoolean("is_error"))"unavailable" else "returned")
            "result"->{
                val text=j.opt("text") as? String
                if(hermesResultSeen||identity?.accepts(session)!=true||
                    !EngineeringRoutePolicy.completedHermesResult(j.opt("exit_code"))||text==null||text.length>100_000||text.isBlank()){
                    fatal=true;terminal=false;emit("autonomous.agent.response","unavailable")
                }else{
                    answer.setLength(0);answer.append(text);terminal=true
                    emit("autonomous.agent.response","returned")
                }
                hermesResultSeen=true
            }
            "error"->{fatal=true;terminal=false;emit("autonomous.agent.response","unavailable")}
        }
    }
    private fun acceptPrivateOpenCode(j:JSONObject,emit:(String,String)->Unit){
        val session=j.optString("sessionID")
        val job=j.optString("job_id")
        val admission=j.optString("admission_id")
        when(j.optString("type")){
            "system"->when(j.optString("subtype")){
                "cortex_opencode_session"->if(identity?.bind(job,session)!=true)fatal=true
                "cortex_opencode_admission"->if(identity?.admit(job,session,admission)!=true)fatal=true
                "cortex_opencode_terminal"->{
                    if(terminal||identity?.accepts(job,session,admission)!=true||
                        !EngineeringRoutePolicy.completedHermesResult(j.opt("exit_code"))||answer.isBlank())fatal=true
                    else terminal=true
                }
                "cortex_approval","cortex_approval_closed"->approval(j,session,requireNotNull(openCodeJob),j.optString("subtype")=="cortex_approval_closed")
                "cortex_opencode_permission_required"->fatal=true
            }
            "text","tool_use","step_start"->{
                if(terminal||identity?.accepts(session)!=true){fatal=true;return}
                val part=j.optJSONObject("part")
                when(j.optString("type")){
                    "text"->{
                        val text=part?.opt("text") as? String
                        if(text==null||text.length+answer.length>100_000)fatal=true else answer.append(text)
                        emit("autonomous.agent.response","running")
                    }
                    "tool_use"->{
                        // Private API settlement is authoritative; tool names are not unique call IDs.
                        val state=part?.optJSONObject("state")?.optString("status")
                        emit("autonomous.agent.tool",when(state){"completed"->"returned";"error"->"unavailable";else->"running"})
                    }
                    else->emit("autonomous.agent.response","running")
                }
            }
            "error"->{fatal=true;terminal=false}
        }
    }
    internal fun accept(j:JSONObject,emit:(String,String)->Unit){
        if(hermesJob!=null){acceptHermes(j,hermesJob,emit);return}
        if(openCodeJob!=null){acceptPrivateOpenCode(j,emit);return}
        val part=j.optJSONObject("part")
        when(j.optString("type")){
            "step_start"->{terminal=false;emit("autonomous.agent.response","running")}
            "text"->{
                val text=part?.optString("text").orEmpty()
                if(text.length+answer.length>100_000)fatal=true else answer.append(text)
                emit("autonomous.agent.response","returned")
            }
            "tool_use"->{
                val key=when(part?.optString("tool")?.lowercase(java.util.Locale.ROOT)){
                    "bash","shell","terminal"->"autonomous.agent.shell"
                    "read","write","edit","glob","grep","apply_patch"->"autonomous.agent.files"
                    else->"autonomous.agent.tool"
                }
                val call=part?.optString("callID").orEmpty().ifBlank{part?.optString("id").orEmpty()}
                val state=part?.optJSONObject("state")?.optString("status")
                if(call.isBlank()){
                    // Never let an unidentified terminal tool record clear another call.
                    if(state in setOf("pending","running"))fatal=true
                    emit(key,if(state=="error")"unavailable" else "partial")
                    return
                }
                when(state){
                    "pending","running"->{pending[call]=key;terminal=false;emit(key,"running")}
                    "completed","error"->{
                        pending.remove(call)
                        emit(key,if(key in pending.values)"running" else if(state=="error")"unavailable" else "returned")
                    }
                }
            }
            "step_finish"->{
                val reason=part?.optString("reason").orEmpty()
                terminal=EngineeringRoutePolicy.completedOpenCodeStep(reason)
                if(reason in setOf("error","length","content-filter"))fatal=true
                if(terminal)emit("autonomous.agent.response","returned")
            }
            "error"->{fatal=true;terminal=false;emit("autonomous.agent.response","unavailable")}
        }
    }
    fun finish(emit:(String,String)->Unit){
        // Incomplete tool events are not treated as success just because the process exited.
        pending.values.toSet().forEach{emit(it,"partial")}
    }
}
