package my.aksara.nativeapp.core.linux

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

/** Read-only fixed-argv diagnostics, separated from the interactive PTY. */
internal object CortexPanelProbe {
    data class Result(val exit:Int,val lines:List<String>)
    private val packageNames=listOf("git","gh","openssh-client","curl","wget","nano","python3","python3-venv","python3-pip","nodejs","npm","gcc","g++","dpkg-dev","cmake","make","rustc","cargo","ffmpeg","vim","tmux","htop","dnsutils")
    internal const val PACKAGE_FORMAT = "-f=${'$'}{Package}\t${'$'}{db:Status-Abbrev}\t${'$'}{Version}\n"
    internal fun packageAliases(versions:Map<String,String>):Map<String,String> {
        val dns=versions["dnsutils"] ?: versions["bind9-dnsutils"] ?: return versions
        return versions + ("dnsutils" to dns)
    }
    internal fun packageQuery():List<String> = listOf("dpkg-query","-W",PACKAGE_FORMAT)+packageNames+"bind9-dnsutils"
    suspend fun packages(context:Context):Result = run(context,packageQuery(),20_000)
    suspend fun fullInventory(context:Context):Result = run(context,listOf("dpkg-query","-W",PACKAGE_FORMAT),30_000,maxBytes=512*1024,maxLines=4000)
    suspend fun github(context:Context,verify:Boolean):Result = run(context,listOf("bash","-c",if(verify) GITHUB_REMOTE else GITHUB_LOCAL),35_000)
    suspend fun doctor(context:Context,network:Boolean=false,onLines:(List<String>)->Unit={}):Result =
        run(context,listOf("bash","/usr/local/bin/aksara-doctor")+(if(network) listOf("--network") else emptyList()),if(network) 50_000 else 420_000,onLines)
    // Opening Doctor never launches network, compiler or repair operations.
    suspend fun quickDoctor(context:Context,onLines:(List<String>)->Unit={}):Result =
        run(context,listOf("bash","-c",QUICK_LOCAL),25_000,onLines)
    private val QUICK_LOCAL = """
        failed=0
        probe() {
          label="${'1"; shift
          if timeout 3 "$@" >/dev/null 2>&1; then printf '[PASS] %s\n' "$label"
          else printf '[FAIL] %s\n' "$label"; failed=1; fi
        }
        probe 'RootFS directory' test -d "$CORTEX_ROOT/usr"
        probe 'ARM64' bash -c 'test "$(uname -m)" = aarch64'
        for tool in apt-get git python3 gcc node npm pnpm ffmpeg opencode hermes; do
          if command -v "$tool" >/dev/null 2>&1; then printf '[PASS] %s present (not execution tested)\n' "$tool"
          else printf '[MISSING] %s\n' "$tool"; failed=1; fi
        done
        if test -r /storage/emulated/0/Download && test -w /storage/emulated/0/Download; then
          printf '[PASS] Shared storage accessible\n'
        else printf '[LIMITED] Shared storage: Android permission required\n'; fi
        exit "$failed"
    """
}1"; shift
          if timeout 3 "${'@" >/dev/null 2>&1; then printf '[PASS] %s\n' "$label"
          else printf '[FAIL] %s\n' "$label"; failed=1; fi
        }
        probe 'RootFS & Native ELF' test -d "$CORTEX_ROOT/usr"
        probe 'ARM64' bash -c 'test "$(uname -m)" = aarch64'
        for tool in apt-get git python3 gcc node npm pnpm ffmpeg opencode hermes; do
          if command -v "$tool" >/dev/null 2>&1; then printf '[PASS] %s present (not execution tested)\n' "$tool"
          else printf '[MISSING] %s\n' "$tool"; failed=1; fi
        done
        if test -r /storage/emulated/0/Download && test -w /storage/emulated/0/Download; then
          printf '[PASS] Shared storage accessible\n'
        else printf '[LIMITED] Shared storage: Android permission required\n'; fi
        exit "$failed"
    """
}@" >/dev/null 2>&1; then printf '[PASS] %s\n' "${'label"
          else printf '[FAIL] %s\n' "$label"; failed=1; fi
        }
        probe 'RootFS & Native ELF' test -d "$CORTEX_ROOT/usr"
        probe 'ARM64' bash -c 'test "$(uname -m)" = aarch64'
        for tool in apt-get git python3 gcc node npm pnpm ffmpeg opencode hermes; do
          if command -v "$tool" >/dev/null 2>&1; then printf '[PASS] %s present (not execution tested)\n' "$tool"
          else printf '[MISSING] %s\n' "$tool"; failed=1; fi
        done
        if test -r /storage/emulated/0/Download && test -w /storage/emulated/0/Download; then
          printf '[PASS] Shared storage accessible\n'
        else printf '[LIMITED] Shared storage: Android permission required\n'; fi
        exit "$failed"
    """
}label"
          else printf '[FAIL] %s\n' "${'label"; failed=1; fi
        }
        probe 'RootFS & Native ELF' test -d "$CORTEX_ROOT/usr"
        probe 'ARM64' bash -c 'test "$(uname -m)" = aarch64'
        for tool in apt-get git python3 gcc node npm pnpm ffmpeg opencode hermes; do
          if command -v "$tool" >/dev/null 2>&1; then printf '[PASS] %s present (not execution tested)\n' "$tool"
          else printf '[MISSING] %s\n' "$tool"; failed=1; fi
        done
        if test -r /storage/emulated/0/Download && test -w /storage/emulated/0/Download; then
          printf '[PASS] Shared storage accessible\n'
        else printf '[LIMITED] Shared storage: Android permission required\n'; fi
        exit "$failed"
    """
}label"; failed=1; fi
        }
        probe 'RootFS & Native ELF' test -d "${'CORTEX_ROOT/usr"
        probe 'ARM64' bash -c 'test "$(uname -m)" = aarch64'
        for tool in apt-get git python3 gcc node npm pnpm ffmpeg opencode hermes; do
          if command -v "$tool" >/dev/null 2>&1; then printf '[PASS] %s present (not execution tested)\n' "$tool"
          else printf '[MISSING] %s\n' "$tool"; failed=1; fi
        done
        if test -r /storage/emulated/0/Download && test -w /storage/emulated/0/Download; then
          printf '[PASS] Shared storage accessible\n'
        else printf '[LIMITED] Shared storage: Android permission required\n'; fi
        exit "$failed"
    """
}CORTEX_ROOT/usr"
        probe 'ARM64' bash -c 'test "${'(uname -m)" = aarch64'
        for tool in apt-get git python3 gcc node npm pnpm ffmpeg opencode hermes; do
          if command -v "$tool" >/dev/null 2>&1; then printf '[PASS] %s present (not execution tested)\n' "$tool"
          else printf '[MISSING] %s\n' "$tool"; failed=1; fi
        done
        if test -r /storage/emulated/0/Download && test -w /storage/emulated/0/Download; then
          printf '[PASS] Shared storage accessible\n'
        else printf '[LIMITED] Shared storage: Android permission required\n'; fi
        exit "$failed"
    """
}(uname -m)" = aarch64'
        for tool in apt-get git python3 gcc node npm pnpm ffmpeg opencode hermes; do
          if command -v "${'tool" >/dev/null 2>&1; then printf '[PASS] %s present (not execution tested)\n' "$tool"
          else printf '[MISSING] %s\n' "$tool"; failed=1; fi
        done
        if test -r /storage/emulated/0/Download && test -w /storage/emulated/0/Download; then
          printf '[PASS] Shared storage accessible\n'
        else printf '[LIMITED] Shared storage: Android permission required\n'; fi
        exit "$failed"
    """
}tool" >/dev/null 2>&1; then printf '[PASS] %s present (not execution tested)\n' "${'tool"
          else printf '[MISSING] %s\n' "$tool"; failed=1; fi
        done
        if test -r /storage/emulated/0/Download && test -w /storage/emulated/0/Download; then
          printf '[PASS] Shared storage accessible\n'
        else printf '[LIMITED] Shared storage: Android permission required\n'; fi
        exit "$failed"
    """
}tool"
          else printf '[MISSING] %s\n' "${'tool"; failed=1; fi
        done
        if test -r /storage/emulated/0/Download && test -w /storage/emulated/0/Download; then
          printf '[PASS] Shared storage accessible\n'
        else printf '[LIMITED] Shared storage: Android permission required\n'; fi
        exit "$failed"
    """
}tool"; failed=1; fi
        done
        if test -r /storage/emulated/0/Download && test -w /storage/emulated/0/Download; then
          printf '[PASS] Shared storage accessible\n'
        else printf '[LIMITED] Shared storage: Android permission required\n'; fi
        exit "${'failed"
    """
}failed"
    """
    private val GITHUB_LOCAL = """
        for c in git gh ssh; do
          if command -v "${'$'}c" >/dev/null 2>&1; then printf '%s\tDetected\n' "${'$'}c"; else printf '%s\tMissing\n' "${'$'}c"; fi
        done
        if command -v gh >/dev/null && gh auth token >/dev/null 2>&1; then printf 'auth\tConfigured\n'; else printf 'auth\tNot Configured\n'; fi
        if git config --get-all credential.https://github.com.helper 2>/dev/null | grep -q 'gh auth git-credential'; then printf 'helper\tConfigured\n'; else printf 'helper\tNot Configured\n'; fi
    """
    private val GITHUB_REMOTE = """
        if user=${'$'}(timeout 20 gh api user --jq .login 2>/dev/null) && [ -n "${'$'}user" ]; then printf 'account\t%s\n' "${'$'}user"; else printf 'account\tVerification Failed\n'; exit 1; fi
    """
    private suspend fun run(context:Context,command:List<String>,limit:Long,onLines:(List<String>)->Unit={},maxBytes:Int=96*1024,maxLines:Int=300):Result = withContext(Dispatchers.IO) {
        if(!CortexPreviewRuntime.installed(context)) return@withContext Result(69,listOf("Ubuntu Not Installed"))
        val log=File.createTempFile("cortex-panel-",".txt",context.cacheDir)
        var process:Process?=null
        try {
            val p=CortexAgentRuntime.builder(context,CortexPreviewRuntime.home(context),command).redirectErrorStream(true).redirectOutput(log).start()
            process=p
            p.outputStream.close()
            val start=android.os.SystemClock.elapsedRealtime()
            var previous=-1L
            fun read():List<String> = log.inputStream().use { it.readNBytes(maxBytes).toString(Charsets.UTF_8) }.lines().filter{it.isNotBlank()}.take(maxLines)
            while(p.isAlive) {
                if(log.length()>maxBytes || android.os.SystemClock.elapsedRealtime()-start>limit) return@withContext Result(124,read())
                if(log.length()!=previous){previous=log.length();val lines=read();withContext(Dispatchers.Main){onLines(lines)}}
                delay(200)
            }
            val lines=read()
            withContext(Dispatchers.Main){onLines(lines)}
            Result(if(log.length()>maxBytes) 124 else p.exitValue(),lines)
        } finally {
            process?.takeIf{it.isAlive}?.destroyForcibly()
            log.delete()
        }
    }
}
