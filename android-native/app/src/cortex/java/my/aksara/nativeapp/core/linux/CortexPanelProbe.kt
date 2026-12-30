package my.aksara.nativeapp.core.linux

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

/** Read-only fixed-argv diagnostics, separated from the interactive PTY. */
internal object CortexPanelProbe {
    /** [stopped]: why the run was ended from here (time limit, output limit); null when it exited by itself. */
    data class Result(val exit:Int,val lines:List<String>,val stopped:String?=null)
    private val packageNames=listOf("git","gh","openssh-client","curl","wget","nano","python3","python3-venv","python3-pip","nodejs","npm","gcc","g++","dpkg-dev","cmake","make","rustc","cargo","ffmpeg","vim","tmux","htop","dnsutils")
    internal const val PACKAGE_FORMAT = "-f=${'$'}{Package}\t${'$'}{db:Status-Abbrev}\t${'$'}{Version}\n"
    internal fun packageAliases(versions:Map<String,String>):Map<String,String> {
        val dns=versions["dnsutils"] ?: versions["bind9-dnsutils"] ?: return versions
        return versions + ("dnsutils" to dns)
    }
    internal fun packageQuery():List<String> = listOf("dpkg-query","-W",PACKAGE_FORMAT)+packageNames+"bind9-dnsutils"
    /** Package and version of each installed row. A held package (hi) is installed too; "rc" is only its leftover settings. */
    internal fun installedPackages(lines:List<String>):Map<String,String> = packageAliases(lines.mapNotNull { line ->
        val columns=line.split('\t')
        if(columns.size==3 && columns[1].trim().getOrNull(1)=='i') columns[0] to columns[2] else null
    }.toMap())
    suspend fun packages(context:Context):Result = run(context,packageQuery(),20_000)
    suspend fun github(context:Context,verify:Boolean):Result = run(context,listOf("bash","-c",if(verify) GITHUB_REMOTE else GITHUB_LOCAL),35_000)
    /** Chat observes only the same fixed local probes. Do not ask the CLI to return a token or remote account. */
    suspend fun githubToolStatus(context:Context):Result = run(context,listOf("bash","-c",GITHUB_TOOLS),20_000)
    /** Same local workspace profile reader as the SSH page, without opening a connection. */
    suspend fun workspaceProfiles(context:Context):Result = run(context,listOf("/usr/local/bin/aksara-workspace","profiles"),25_000)
    /** Doctor's health overview: four categories of functional evidence, each check bounded in the guest. */
    suspend fun health(context:Context,onLines:(List<String>)->Unit={}):Result =
        run(context,CortexDoctorHealth.COMMAND,CortexDoctorHealth.TIME_LIMIT_MS,onLines)
    suspend fun dependencies(context:Context,onLines:(List<String>)->Unit={}):Result =
        run(context,listOf("bash","/usr/local/bin/aksara-doctor","--dependencies"),120_000,onLines)
    /** Branch and number of changes of each folder in [paths]: "index, branch, count" per line; count -1 when Git refuses. */
    suspend fun projects(context:Context,paths:List<String>,onLines:(List<String>)->Unit):Result =
        run(context,listOf("bash","-c",PROJECTS,"aksara-projects")+paths,60_000,onLines)
    /** What Git itself says changed in [path]. Reads only. */
    suspend fun changes(context:Context,path:String):Result =
        run(context,listOf("bash","-c",CHANGES,"aksara-changes",path),30_000,maxBytes=128*1024,maxLines=2_000,keepBlank=true)
    /**
     * Git without anything that writes or that a repository could name to be started: no lock files, no file monitor,
     * no hooks, no external or text-conversion diff programs, no fetch of missing objects.
     */
    private const val GIT="""
        export GIT_OPTIONAL_LOCKS=0 GIT_TERMINAL_PROMPT=0 GIT_NO_LAZY_FETCH=1 GIT_PAGER=cat
        look() { timeout 12 git -c core.fsmonitor=false -c core.hooksPath=/dev/null -c color.ui=false "${'$'}@"; }
    """
    internal const val PROJECTS=GIT+"""
        i=0
        for d in "${'$'}@"; do
          b=; n=0
          while IFS= read -r line; do
            case "${'$'}line" in '# branch.head '*) b=${'$'}{line#'# branch.head '};; [12u?]' '*) n=${'$'}((n+1));; esac
          done < <(look -C "${'$'}d" status --porcelain=v2 --branch 2>/dev/null)
          [ -n "${'$'}b" ] || n=-1
          printf '%s\t%s\t%s\n' "${'$'}i" "${'$'}b" "${'$'}n"
          i=${'$'}((i+1))
        done
    """
    internal const val CHANGES=GIT+"""
        cd -- "${'$'}1" || exit 1
        look status --short --branch || exit 1
        base=HEAD; look rev-parse --verify -q HEAD >/dev/null || base=${'$'}(git hash-object -t tree /dev/null)
        look diff --no-ext-diff --no-textconv --stat "${'$'}base" --
        printf '\n'
        look diff --no-ext-diff --no-textconv "${'$'}base" -- | head -c 90000
    """
    private val GITHUB_TOOLS = """
        for c in git gh ssh; do
          if command -v "${'$'}c" >/dev/null 2>&1; then printf '%s\tDetected\n' "${'$'}c"; else printf '%s\tMissing\n' "${'$'}c"; fi
        done
        if git config --get-all credential.https://github.com.helper 2>/dev/null | grep -q 'gh auth git-credential'; then printf 'helper\tConfigured\n'; else printf 'helper\tNot Configured\n'; fi
    """
    private val GITHUB_LOCAL = GITHUB_TOOLS + """
        if command -v gh >/dev/null && gh auth token >/dev/null 2>&1; then printf 'auth\tConfigured\n'; else printf 'auth\tNot Configured\n'; fi
    """
    private val GITHUB_REMOTE = """
        if user=${'$'}(timeout 20 gh api user --jq .login 2>/dev/null) && [ -n "${'$'}user" ]; then printf 'account\t%s\n' "${'$'}user"; else printf 'account\tVerification Failed\n'; exit 1; fi
    """
    /**
     * Runs [command] as the child of a small guest supervisor. SIGTERM (time limit, output limit, cancel) makes it
     * freeze and kill the whole descendant tree, level by level from /proc, so probes in their own process group or
     * session (timeout, setsid, dpkg, compilers) cannot outlive the Doctor run. SIGKILL follows only if it hangs.
     */
    internal val SUPERVISOR = """
        "${'$'}@" & child=${'$'}!
        stop() {
          trap '' TERM INT HUP
          local all=() frontier=("${'$'}child") next s p f stat
          while [ "${'$'}{#frontier[@]}" -gt 0 ]; do
            kill -STOP "${'$'}{frontier[@]}" 2>/dev/null
            all+=("${'$'}{frontier[@]}"); next=()
            for s in /proc/[0-9]*/stat; do
              read -r stat < "${'$'}s" 2>/dev/null || continue
              p=${'$'}{s#/proc/}; p=${'$'}{p%/stat}; stat=${'$'}{stat##*) }; set -- ${'$'}stat
              for f in "${'$'}{frontier[@]}"; do [ "${'$'}2" != "${'$'}f" ] || next+=("${'$'}p"); done
            done
            frontier=("${'$'}{next[@]}")
          done
          kill -KILL "${'$'}{all[@]}" 2>/dev/null
          exit 143
        }
        trap stop TERM INT HUP
        wait "${'$'}child"
    """.trimIndent()

    private suspend fun run(context:Context,command:List<String>,limit:Long,onLines:(List<String>)->Unit={},maxBytes:Int=96*1024,maxLines:Int=300,keepBlank:Boolean=false):Result = withContext(Dispatchers.IO) {
        if(!CortexPreviewRuntime.installed(context)) return@withContext Result(69,listOf("Ubuntu Not Installed"))
        val log=File.createTempFile("cortex-panel-",".txt",context.cacheDir)
        var process:Process?=null
        try {
            val p=CortexAgentRuntime.builder(context,CortexPreviewRuntime.home(context),listOf("bash","-c",SUPERVISOR,"aksara-doctor-supervisor")+command)
                .redirectErrorStream(true).redirectOutput(log).start()
            process=p
            p.outputStream.close()
            val start=android.os.SystemClock.elapsedRealtime()
            var previous=-1L
            fun read():List<String> = log.inputStream().use { it.readNBytes(maxBytes).toString(Charsets.UTF_8) }.lines().filter{keepBlank||it.isNotBlank()}.take(maxLines)
            while(p.isAlive) {
                if(log.length()>maxBytes) return@withContext Result(124,read(),"Output exceeded ${maxBytes/1024} KB; the run was stopped")
                if(android.os.SystemClock.elapsedRealtime()-start>limit) return@withContext Result(124,read(),"Timed out after ${limit/1000} s; the run was stopped")
                if(log.length()!=previous){previous=log.length();val lines=read();withContext(Dispatchers.Main){onLines(lines)}}
                delay(200)
            }
            val lines=read()
            withContext(Dispatchers.Main){onLines(lines)}
            if(log.length()>maxBytes) Result(124,lines,"Output exceeded ${maxBytes/1024} KB") else Result(p.exitValue(),lines)
        } finally {
            // Cancel and limits: SIGTERM lets the supervisor take down the whole tree; SIGKILL only if it does not exit.
            process?.takeIf{it.isAlive}?.let { p ->
                p.destroy()
                if(!p.waitFor(3,java.util.concurrent.TimeUnit.SECONDS)) p.destroyForcibly()
            }
            log.delete()
        }
    }
}
