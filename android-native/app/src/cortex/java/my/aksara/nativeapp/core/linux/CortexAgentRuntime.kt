package my.aksara.nativeapp.core.linux

import android.content.Context
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

/** Cortex native execution adapter. Compatibility layer, not a security sandbox. */
internal object CortexAgentRuntime {
    fun installed(context:Context)=CortexPreviewRuntime.installed(context)
    fun root(context:Context)=org.cortex.terminal.runtime.Environment.getCortexRoot(context)
    fun home(context:Context)=CortexPreviewRuntime.home(context)
    /** Other spellings of the root: Android exposes app data as both /data/user/0 and /data/data. */
    fun rootAliases(context:Context):List<File> {
        val root=root(context)
        val path=root.absolutePath
        val alias=when{
            path.startsWith("/data/user/0/")->File("/data/data/"+path.removePrefix("/data/user/0/"))
            path.startsWith("/data/data/")->File("/data/user/0/"+path.removePrefix("/data/data/"))
            else->null
        }
        return listOfNotNull(root,alias?.takeIf{runCatching{Files.isSameFile(it.toPath(),root.toPath())}.getOrDefault(false)})
    }
    fun workspace(context:Context):File {
        val home=home(context).canonicalFile
        val dir=File(home,"aksara-agent-workspace")
        require(!Files.isSymbolicLink(dir.toPath()) && (dir.isDirectory||dir.mkdir()) && dir.canonicalFile.parentFile==home)
        return dir
    }
    fun detected(context:Context,id:String):Boolean = health(context,id) in setOf("Installed","Setup Required","Verified")
    fun health(context:Context,id:String):String = health(context,id,verifyScripts=true)
    fun healthSnapshot(context:Context):Map<String,String> {
        val agents=listOf("opencode","hermes")
        if(!installed(context))return agents.associateWith{"Not Installed"}
        try { CortexPreviewRuntime.prepareAgentScripts(context) }
        catch(_:Exception){return agents.associateWith{"Unknown"}}
        return agents.associateWith{health(context,it,verifyScripts=false)}
    }
    private fun health(context:Context,id:String,verifyScripts:Boolean):String {
        if(!installed(context))return "Not Installed"
        if (id !in setOf("opencode","hermes")) return "Unknown"
        var process: Process? = null
        val log = runCatching { File.createTempFile("cortex-health-", ".txt",context.cacheDir) }.getOrNull() ?: return "Unknown"
        return try {
            val running = builder(context, home(context), listOf("bash","/usr/local/bin/aksara-agents","health",id),verifyScripts)
                .redirectErrorStream(true).redirectOutput(log).start()
            process = running
            running.outputStream.close()
            if (!running.waitFor(22, TimeUnit.SECONDS) || running.exitValue()!=0) "Unknown"
            else when(log.inputStream().use { it.readNBytes(4096).toString(Charsets.UTF_8) }.lineSequence().lastOrNull { it.isNotBlank() }?.trim()) {
                "Not Installed" -> "Not Installed"
                "Interrupted" -> "Interrupted"
                "Degraded" -> "Degraded"
                "Setup Required" -> "Setup Required"
                "Installed" -> "Installed"
                "Installed (last inference passed)" -> "Verified"
                else -> "Unknown"
            }
        } catch (interrupted:InterruptedException) { throw interrupted }
        catch (_: Exception) { "Unknown" }
        finally { process?.takeIf { it.isAlive }?.destroyForcibly(); log.delete() }
    }
    fun builder(context:Context,folder:File,command:List<String>):ProcessBuilder =
        builder(context,folder,command,verifyScripts=true)
    private fun builder(context:Context,folder:File,command:List<String>,verifyScripts:Boolean):ProcessBuilder {
        require(installed(context) && command.isNotEmpty() && folder.isDirectory)
        val scriptIndex=command.indexOf("/usr/local/bin/aksara-agents")
        if(scriptIndex>=0&&verifyScripts) CortexPreviewRuntime.prepareAgentScripts(context)
        val projectIndex=command.indexOf("/usr/local/bin/aksara-workspace")
        val hermesAppIdentity=scriptIndex>=0&&command.getOrNull(scriptIndex+2)=="hermes" ||
            (projectIndex>=0&&command.getOrNull(projectIndex+1)=="turn"&&command.getOrNull(projectIndex+4)=="hermes")
        val argv=CortexPreviewRuntime.agentArgv(context,"-c","cd -- \"\$1\" || exit 1; shift; exec \"\$@\"", "aksara",folder.absolutePath,*command.toTypedArray())
        return ProcessBuilder(listOf(CortexPreviewRuntime.runner(context).absolutePath)+argv.drop(1)).directory(folder).apply{
            environment().clear()
            CortexPreviewRuntime.agentEnv(context,hermesAppIdentity).forEach { value->environment()[value.substringBefore('=')]=value.substringAfter('=') }
            environment()["HERMES_HOME"]=CortexPreviewRuntime.agentPath(context,File(home(context),".hermes").absolutePath)
        }
    }
}
