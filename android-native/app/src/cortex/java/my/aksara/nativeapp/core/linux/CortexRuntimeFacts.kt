package my.aksara.nativeapp.core.linux

import android.content.Context
import java.io.File

/**
 * What the engineering agents are told about the environment they run in. Every line is either read from the
 * device and the installed guest at task start (Ubuntu release, ABI, Android release, working directory, which
 * developer tools are actually on the guest PATH) or an architectural fact of Cortex itself (Native ELF Loader,
 * no PRoot, no root). Nothing is assumed: an unreadable fact is reported as unavailable, a missing tool as missing.
 */
internal object CortexRuntimeFacts {
    const val MAX_CHARS = 1400
    /** Tools whose presence changes how a task should be approached; each is checked, never assumed. */
    internal val probes = listOf("git","python3","node","npm","gcc","clang","make","cmake","cargo","go","java","ffmpeg","sqlite3","curl","rg")

    fun prettyName(osRelease:String?):String? = osRelease?.lineSequence()
        ?.firstOrNull{it.startsWith("PRETTY_NAME=")}?.substringAfter('=')?.trim()?.trim('"')?.takeIf{it.isNotBlank()&&it.length<=80&&it.none(Char::isISOControl)}

    /** [terminal] is the Terminal shell's report when the task runs in the shell's own directory. */
    fun describe(os:String?,abi:String?,androidRelease:String?,workingDirectory:String?,tools:Map<String,Boolean>,
                 terminal:CortexComposerRoute.ShellState?=null):String = buildString {
        append("\n\nPersekitaran runtime sebenar (disahkan semasa tugasan bermula; jangan andaikan kemampuan lain):\n")
        append("- OS guest: ").append(os?:"tidak dapat dibaca").append(" · seni bina ").append(abi?:"tidak diketahui")
            .append(" · Android ").append(androidRelease?:"tidak diketahui").append('\n')
        append("- Pelaksanaan: Native ELF Loader Cortex dalam sandbox aplikasi Android. Tiada PRoot, tiada root atau sudo; apt hanya melalui laluan pakej Cortex yang disediakan.\n")
        append("- Android seccomp dan sandbox boleh menolak sesetengah syscall (contohnya mount atau bind port bawah 1024). Laporkan ralat sebenar; jangan dakwa berjaya.\n")
        workingDirectory?.let{append("- Direktori kerja: ").append(it).append(" (direktori semasa Terminal pengguna; laluan relatif bermula di sini)").append('\n')}
        terminal?.lastExit?.let{append("- Command Terminal terakhir tamat dengan status ").append(it).append(if(it==0)" (berjaya)" else " (gagal; semak semula jika berkaitan)").append('\n')}
        terminal?.jobs?.takeIf{it>0}?.let{append("- Terminal mempunyai ").append(it).append(" proses latar belakang yang masih berjalan; jangan hentikan tanpa arahan pengguna.\n")}
        val present=tools.filterValues{it}.keys
        val missing=tools.filterValues{!it}.keys
        if(present.isNotEmpty())append("- Tool tersedia pada PATH: ").append(present.joinToString(", ")).append('\n')
        if(missing.isNotEmpty())append("- Tool tiada: ").append(missing.joinToString(", ")).append(" (pasang hanya jika objektif memerlukannya dan dibenarkan)\n")
    }.take(MAX_CHARS)

    /** The path the guest sees for a host directory inside its root, or null when it lies outside. */
    fun guestPath(root:File,dir:File):String? {
        val base=root.path.trimEnd('/')
        return when{dir.path==base->"/";dir.path.startsWith("$base/")->dir.path.removePrefix(base);else->null}
    }

    fun collect(context:Context,folder:File?):String {
        val root=org.cortex.terminal.runtime.Environment.getCortexRoot(context).canonicalFile
        val os=runCatching{File(root,"etc/os-release").takeIf{it.isFile&&it.length()<16384}?.readText()}.getOrNull()
        val abi=android.os.Build.SUPPORTED_ABIS.firstOrNull()
        val cwd=folder?.let{runCatching{guestPath(root,it.canonicalFile)}.getOrNull()}
        // Shell metadata applies only when the task runs where the shell is.
        val shell=CortexComposerRoute.readState(root)?.takeIf{it.idle&&cwd!=null&&it.cwd!=null&&
            CortexWorkingDirectory.fromGuest(root,it.cwd).let{r->r is CortexWorkingDirectory.Result.Ready&&r.guest==cwd}}
        return describe(prettyName(os),abi,android.os.Build.VERSION.RELEASE,cwd,probes.associateWith{CortexComposerRoute.onGuestPath(root,it)},shell)
    }
}
