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
    fun workspace(context:Context):File {
        val home=home(context).canonicalFile
        val dir=File(home,"aksara-agent-workspace")
        require(!Files.isSymbolicLink(dir.toPath()) && (dir.isDirectory||dir.mkdir()) && dir.canonicalFile.parentFile==home)
        return dir
    }
    fun detected(context:Context,id:String):Boolean {
        if(!installed(context))return false
        if (id !in setOf("opencode","hermes")) return false
        var process: Process? = null
        return try {
            val running = builder(context, home(context), listOf("bash","/usr/local/bin/aksara-agents","probe",id))
                .redirectErrorStream(true).redirectOutput(File("/dev/null")).start()
            process = running
            running.outputStream.close()
            running.waitFor(22, TimeUnit.SECONDS) && running.exitValue() == 0
        } catch (_: Exception) { false }
        finally { process?.takeIf { it.isAlive }?.destroyForcibly() }
    }
    fun builder(context:Context,folder:File,command:List<String>):ProcessBuilder {
        require(installed(context) && command.isNotEmpty() && folder.isDirectory)
        if(command.contains("/usr/local/bin/aksara-agents")) CortexPreviewRuntime.prepareAgentScripts(context)
        val argv=CortexPreviewRuntime.agentArgv(context,"-c","cd -- \"\$1\" || exit 1; shift; exec \"\$@\"", "aksara",folder.absolutePath,*command.toTypedArray())
        return ProcessBuilder(listOf(CortexPreviewRuntime.runner(context).absolutePath)+argv.drop(1)).directory(folder).apply{
            environment().clear()
            CortexPreviewRuntime.agentEnv(context).forEach { value->environment()[value.substringBefore('=')]=value.substringAfter('=') }
            environment()["HERMES_HOME"]=CortexPreviewRuntime.agentPath(context,File(home(context),".hermes").absolutePath)
        }
    }
}
