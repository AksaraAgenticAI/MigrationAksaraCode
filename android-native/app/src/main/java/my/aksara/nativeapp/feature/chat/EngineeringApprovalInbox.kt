package my.aksara.nativeapp.feature.chat
import android.content.Context
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.linux.CortexAgentRuntime
import my.aksara.nativeapp.core.linux.LinuxPublishOnce
import org.json.JSONObject

/** What the owner answered to a card. [ALWAYS] exists only where the engine offered a scope it can keep. */
internal enum class ApprovalChoice(val wire:String) {
    DENY("deny"),ONCE("once"),ALWAYS("always");
    val allowed get()=this!=DENY
}

/** What the bridge says a card covers, in the language of the app. The bridge writes its heading in English; patterns stay exact. */
internal fun approvalScope(said:String,english:Boolean):String {
    val saved="Saved permission patterns:\n"
    return when{
        said.startsWith(saved)->(if(english)"Will be remembered:\n" else "Yang akan diingati:\n")+said.removePrefix(saved)
        said=="One-time permission only"->if(english)"This time only" else "Untuk kali ini sahaja"
        else->said
    }
}

/** In-memory request-bound approval, never stored in history. */
internal data class EngineeringApproval(val job:String,val nonce:String,val session:String,val promptId:String,val command:String,val description:String,val alwaysAllowed:Boolean,val agent:String){
    override fun toString()="[Private engineering approval]"
    companion object{
        /** Invisible formatting and half characters, also beyond the first 65,536 code points; the bridge refuses the same. */
        private val unshowable=setOf(Character.FORMAT.toInt(),Character.SURROGATE.toInt())
        fun parse(event:JSONObject,agent:String,session:String):EngineeringApproval?{
            val job=event.opt("job_id") as? String?:return null
            val nonce=event.opt("nonce") as? String?:return null
            val prompt=event.opt("prompt_id") as? String?:return null
            val command=event.opt("command") as? String?:return null
            val description=event.opt("description") as? String?:return null
            if(event.has("always_allowed")&&event.opt("always_allowed") !is Boolean)return null
            if(agent!="opencode"||event.opt("sessionID")!=session||
                !Regex("[a-f0-9]{32}").matches(job)||!Regex("[a-f0-9]{32}").matches(nonce)||
                !Regex("[A-Za-z0-9_.:-]{1,160}").matches(session)||!Regex("[A-Za-z0-9_.:-]{1,160}").matches(prompt)||
                command.isBlank()||command.length>8000||description.length>2000||
                (command+description).codePoints().anyMatch{Character.isISOControl(it)&&it!='\n'.code&&it!='\r'.code&&it!='\t'.code||Character.getType(it) in unshowable})return null
            return EngineeringApproval(job,nonce,session,prompt,command,description,event.opt("always_allowed")==true,agent)
        }
    }
}
internal object EngineeringApprovalInbox {
    suspend fun publish(context:Context,approval:EngineeringApproval,choice:String):Boolean=withContext(Dispatchers.IO){
        require(choice in setOf("once","deny")||choice=="always"&&approval.alwaysAllowed)
        require(Regex("[a-f0-9]{32}").matches(approval.job)&&Regex("[a-f0-9]{32}").matches(approval.nonce)&&Regex("[A-Za-z0-9_.:-]{1,160}").matches(approval.session))
        val home=CortexAgentRuntime.home(context).canonicalFile
        var dir=home
        for(part in listOf(".local","state","aksara-agents","jobs")){
            val child=File(dir,part)
            require(child.isDirectory&&!Files.isSymbolicLink(child.toPath())&&child.canonicalFile.parentFile==dir)
            dir=child.canonicalFile
        }
        require(approval.agent=="opencode")
        val job=File(dir,approval.agent+"-"+approval.job+".json")
        require(admitted(job,approval))
        val target=File(dir,approval.agent+"-"+approval.job+"-decision-"+approval.nonce+".json")
        if(target.exists()||Files.isSymbolicLink(target.toPath()))return@withContext false
        val temp=File.createTempFile(".native-decision-",".json",dir)
        try{
            temp.writeText(JSONObject().put("job",approval.job).put("nonce",approval.nonce).put("choice",choice).toString())
            // The first decision stands; a later one never replaces it.
            LinuxPublishOnce.publish(temp,target)&&stillOpen(job,target,approval)
        }finally{temp.delete()}
    }
    private fun admitted(job:File,approval:EngineeringApproval):Boolean {
        if(!job.isFile||Files.isSymbolicLink(job.toPath())||job.length() !in 1..16384)return false
        val record=JSONObject(Files.newInputStream(job.toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS).use{String(it.readNBytes(16385),Charsets.UTF_8)})
        return record.optString("job_id")==approval.job&&record.optString("state")=="admitted"&&record.optString("session_id")==approval.session
    }
    /**
     * The Linux side ends a job under a lock Android cannot take, and removes the job before its decisions. A job that is
     * gone after the decision was written can therefore no longer read it: the decision is taken back, not acknowledged.
     */
    internal fun stillOpen(job:File,decision:File,approval:EngineeringApproval):Boolean=
        runCatching{admitted(job,approval)}.getOrDefault(false).also{open->if(!open)decision.delete()}

}
