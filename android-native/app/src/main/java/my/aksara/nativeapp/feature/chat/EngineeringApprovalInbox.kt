package my.aksara.nativeapp.feature.chat
import android.content.Context
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.linux.CortexAgentRuntime
import org.json.JSONObject

/** In-memory request-bound approval, never stored in history. */
internal data class EngineeringApproval(val job:String,val nonce:String,val session:String,val promptId:String,val command:String,val description:String,val alwaysAllowed:Boolean,val agent:String){
    override fun toString()="[Private engineering approval]"
    companion object{
        fun parse(event:JSONObject,agent:String,session:String):EngineeringApproval?{
            val job=event.opt("job_id") as? String?:return null
            val nonce=event.opt("nonce") as? String?:return null
            val prompt=event.opt("prompt_id") as? String?:return null
            val command=event.opt("command") as? String?:return null
            val description=event.opt("description") as? String?:return null
            val sessionField=if(agent=="hermes")"session_id" else "sessionID"
            if(event.has("always_allowed")&&event.opt("always_allowed") !is Boolean)return null
            if(agent !in setOf("hermes","opencode")||event.opt(sessionField)!=session||
                !Regex("[a-f0-9]{32}").matches(job)||!Regex("[a-f0-9]{32}").matches(nonce)||
                !Regex("[A-Za-z0-9_.:-]{1,160}").matches(session)||!Regex("[A-Za-z0-9_.:-]{1,160}").matches(prompt)||
                command.isBlank()||command.length>8000||description.length>2000||
                (command+description).any{Character.isISOControl(it)&&it!='\n'&&it!='\r'&&it!='\t'||Character.getType(it)==Character.FORMAT.toInt()})return null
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
        require(approval.agent in setOf("hermes","opencode"))
        val job=File(dir,approval.agent+"-"+approval.job+".json")
        require(job.isFile&&!Files.isSymbolicLink(job.toPath())&&job.length() in 1..16384)
        val record=JSONObject(Files.newInputStream(job.toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS).use{String(it.readNBytes(16385),Charsets.UTF_8)})
        require(record.optString("job_id")==approval.job&&record.optString("state")=="admitted"&&record.optString("session_id")==approval.session)
        val target=File(dir,approval.agent+"-"+approval.job+"-decision-"+approval.nonce+".json")
        if(target.exists()||Files.isSymbolicLink(target.toPath()))return@withContext false
        val temp=File.createTempFile(".native-decision-",".json",dir)
        try{
            temp.writeText(JSONObject().put("job",approval.job).put("nonce",approval.nonce).put("choice",choice).toString())
            // ATOMIC_MOVE may replace an existing destination on Unix, even
            // without REPLACE_EXISTING. Publish a fully written inode exactly once.
            try {
                Files.createLink(target.toPath(),temp.toPath())
                true
            }catch(_:java.nio.file.FileAlreadyExistsException){false}
        }finally{temp.delete()}
    }

}
