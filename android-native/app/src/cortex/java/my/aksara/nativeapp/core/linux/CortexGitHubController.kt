package my.aksara.nativeapp.core.linux

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

internal data class CortexGitHubStatus(
    val state: String,
    val login: String = "",
    val gitProtocol: String = "",
    val detail: String = ""
)

internal object CortexGitHubStatusParser {
    fun parse(output: String, exitCode: Int): CortexGitHubStatus {
        if (exitCode != 0) {
            return CortexGitHubStatus("Disconnected", detail = "GitHub CLI authentication check failed (exit $exitCode)")
        }
        val accounts=Regex("""(?im)^[ \t]*(?:[✓*][ \t]*)?Logged in to github\.com (?:account|as) ([A-Za-z0-9-]{1,39})(?:[ \t]|$)""").findAll(output).toList()
        if(accounts.isEmpty())return CortexGitHubStatus("Disconnected",detail="GitHub auth did not return a verified account")
        val candidates=accounts.mapIndexed{index,match->
            val block=output.substring(match.range.first,accounts.getOrNull(index+1)?.range?.first?:output.length)
            val active=Regex("""(?im)^[ \t]*(?:[-*][ \t]*)?Active account:[ \t]*(true|false)[ \t]*$""").find(block)?.groupValues?.get(1)?.lowercase(java.util.Locale.ROOT)
            val protocol=Regex("""(?im)^[ \t]*(?:[-*][ \t]*)?Git operations protocol:[ \t]*(https|ssh)[ \t]*$""").find(block)?.groupValues?.get(1).orEmpty()
            Triple(match.groupValues[1],active,protocol)
        }
        val selected=candidates.filter{it.second=="true"}.singleOrNull()
            ?:candidates.singleOrNull()?.takeIf{it.second==null}
            ?:return CortexGitHubStatus("Unverified",detail="GitHub CLI did not identify a unique active account")
        return CortexGitHubStatus("Connected",selected.first,selected.third,"GitHub CLI reported an authenticated account")
    }

    fun validPart(value:String):Boolean =
        Regex("[A-Za-z0-9_][A-Za-z0-9_.-]{0,99}").matches(value) && value !in setOf(".", "..")

    fun repository(output:String,exitCode:Int,expected:String):CortexGitHubStatus {
        if(exitCode!=0)return CortexGitHubStatus("Disconnected",detail="Repository check failed (exit $exitCode)")
        val result=runCatching{JSONObject(output)}.getOrNull()
        val name=result?.optString("nameWithOwner").orEmpty()
        val visibility=result?.optString("visibility").orEmpty()
        val permission=result?.optString("viewerPermission").orEmpty()
        if(!name.equals(expected,ignoreCase=true)||visibility !in setOf("PUBLIC","PRIVATE","INTERNAL"))
            return CortexGitHubStatus("Unverified",detail="Repository response did not match the requested repository")
        val detail=listOf(name,visibility,permission.takeIf{it in setOf("ADMIN","MAINTAIN","WRITE","TRIAGE","READ")}.orEmpty()).filter{it.isNotBlank()}.joinToString(" · ")
        return CortexGitHubStatus("Connected",detail=detail)
    }
}

/** Drain stdout while the process is running; bound captured bytes, not the pipe.
 * Never persist CLI output or echo it into diagnostics (it can contain credentials). */
internal class CortexGitHubController(private val context: Context) {
    private data class Receipt(val exit:Int,val output:String)
    private suspend fun execute(args:List<String>,seconds:Long):Receipt?=withContext(Dispatchers.IO){
        val folder=runCatching{CortexAgentRuntime.workspace(context)}.getOrElse{CortexPreviewRuntime.home(context)}
        val process=CortexAgentRuntime.builder(context,folder,listOf("gh")+args).redirectErrorStream(true).start()
        val drain=FutureTask<String>{
            val captured=ByteArrayOutputStream()
            process.inputStream.use{stream->
                val buffer=ByteArray(4096)
                while(true){
                    val n=stream.read(buffer)
                    if(n<0)break
                    val remaining=16384-captured.size()
                    if(remaining>0)captured.write(buffer,0,minOf(n,remaining))
                }
            }
            captured.toString(Charsets.UTF_8.name())
        }
        val reader=Thread(drain,"cortex-gh-output").apply{isDaemon=true}
        try{
            process.outputStream.close()
            reader.start()
            if(!runInterruptible{process.waitFor(seconds,TimeUnit.SECONDS)})return@withContext null
            val output=runInterruptible{drain.get(3,TimeUnit.SECONDS)}
            Receipt(process.exitValue(),output)
        }finally{
            if(process.isAlive)process.destroyForcibly()
            drain.cancel(true)
            // Do not block cancellation waiting on a descendant process holding the pipe.
        }
    }

    suspend fun status(): CortexGitHubStatus {
        if(!CortexPreviewRuntime.installed(context))return CortexGitHubStatus("Unavailable",detail="Ubuntu Cortex is not installed")
        return try{
            val receipt=execute(listOf("auth","status","--hostname","github.com"),25)
                ?:return CortexGitHubStatus("Unverified",detail="GitHub auth check timed out")
            CortexGitHubStatusParser.parse(receipt.output,receipt.exit)
        }catch(e:CancellationException){throw e}
        catch(_:Exception){CortexGitHubStatus("Unavailable",detail="GitHub CLI check could not complete")}
    }

    suspend fun probeRepository(owner:String,repo:String):CortexGitHubStatus {
        val ownerValue=owner.trim()
        val repoValue=repo.trim()
        if(!CortexGitHubStatusParser.validPart(ownerValue)||!CortexGitHubStatusParser.validPart(repoValue))
            return CortexGitHubStatus("Disconnected",detail="Invalid owner or repository")
        if(!CortexPreviewRuntime.installed(context))return CortexGitHubStatus("Unavailable",detail="Ubuntu Cortex is not installed")
        val expected="$ownerValue/$repoValue"
        return try{
            val receipt=execute(listOf("repo","view",expected,"--json","nameWithOwner,visibility,viewerPermission"),30)
                ?:return CortexGitHubStatus("Unverified",detail="Repository check timed out")
            CortexGitHubStatusParser.repository(receipt.output,receipt.exit,expected)
        }catch(e:CancellationException){throw e}
        catch(_:Exception){CortexGitHubStatus("Unavailable",detail="Repository check could not complete")}
    }
}
