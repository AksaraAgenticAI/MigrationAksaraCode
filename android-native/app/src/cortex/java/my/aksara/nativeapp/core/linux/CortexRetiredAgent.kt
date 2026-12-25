package my.aksara.nativeapp.core.linux

import android.content.Context
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption

/**
 * Hermes was bundled up to Cortex workstation 8fc0374 and is no longer part of Aksara. An installation made before
 * that still holds it (about 3 GB, with its own profile and keys), so it is removed once per installation.
 * Nothing else in the app knows the name.
 */
internal object CortexRetiredAgent {
    private const val NAME="hermes"
    private const val MARKER="opt/aksara/.retired-agent-removed-v1"
    private val scripts=listOf("aksara-hermes-acceptance.py","aksara-hermes-diagnose.py","aksara_hermes_auto_free.py","aksara_hermes_bridge.py","aksara-profile.py")

    /** One time only: a copy the user installs in the terminal later is theirs and is never touched. */
    fun removeFrom(root:File):Boolean {
        val marker=File(root,MARKER)
        if(marker.isFile)return true
        val payload=File(root,"opt/aksara/$NAME")
        if(!keepPythonTools(root,payload))return false
        val home=File(root,"home")
        val state=File(home,".local/state/aksara-agents")
        val targets=listOf(payload,File(root,"usr/local/bin/$NAME"),File(home,".$NAME"),File(home,"agents/$NAME"),File(home,".local/bin/$NAME"))+
            scripts.map{File(root,"usr/local/bin/$it")}+
            // Receipts, job records and profile backups of that agent only; OpenCode shares these folders.
            listOf(state,File(state,"jobs"),File(state,"backups"),File(state,"cache")).flatMap{folder->
                if(Files.isSymbolicLink(folder.toPath()))emptyList() else folder.listFiles().orEmpty().filter{NAME in it.name}
            }
        if(!targets.map(CortexInstallMaintenance::deleteTree).all{it})return false
        return marker.parentFile?.isDirectory==true&&runCatching{marker.writeText("1\n")}.isSuccess
    }

    /** `uv` and `uvx` were links into the payload; the Python projects of Cortex still need them. */
    private fun keepPythonTools(root:File,payload:File):Boolean {
        if(!payload.isDirectory||Files.isSymbolicLink(payload.toPath()))return true
        for(name in listOf("uv","uvx","bun")){
            val link=File(root,"usr/local/bin/$name").toPath()
            if(!Files.isSymbolicLink(link))continue
            val target=runCatching{link.toRealPath()}.getOrNull()
            if(target!=null&&!target.startsWith(payload.toPath().toRealPath()))continue
            val moved=runCatching{
                if(target!=null&&Files.isRegularFile(target,LinkOption.NOFOLLOW_LINKS))Files.move(target,link,StandardCopyOption.REPLACE_EXISTING)
                else Files.delete(link)
            }.isSuccess
            if(!moved)return false
        }
        return true
    }

    /** What the app itself kept for that agent: checkpoint, encrypted profiles, history, queue, saved output, journal. */
    fun removeRecords(context:Context) {
        val key=NAME.uppercase()
        for(name in listOf("cortex_native_sessions","cortex_encrypted_profiles_v1"))
            context.getSharedPreferences(name,Context.MODE_PRIVATE).takeIf{it.contains(key)}?.edit()?.remove(key)?.apply()
        for(folder in listOf(context.noBackupFilesDir,File(context.filesDir,"cortex-diagnostics")))
            folder.listFiles().orEmpty().filter{it.isFile&&NAME in it.name}.forEach{it.delete()}
    }
}
