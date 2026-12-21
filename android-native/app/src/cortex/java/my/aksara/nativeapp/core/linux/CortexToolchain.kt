package my.aksara.nativeapp.core.linux

import java.io.File

/**
 * Toolchain environment that every Cortex process (Terminal, agents, Doctor, non-interactive subprocesses)
 * inherits. Distribution Go is built with -trimpath and derives GOROOT from its own executable, which under the
 * Native ELF Loader is the loader; GOROOT must therefore be explicit. The installed tree is discovered from the
 * guest filesystem (never a fixed version), a GOROOT already present in the environment is kept, and nothing is
 * set when Go is not installed. The `/usr/local/bin/go` wrapper performs the same discovery per call, so Go
 * installed or upgraded during a running session also works.
 */
internal object CortexToolchain {
    /** Guest GOROOT for the installed Go, preferring the distribution's stable `/usr/lib/go` link. */
    fun goRoot(root: File): String? {
        val stable = CortexWorkingDirectory.fromGuest(root, "/usr/lib/go")
        if (stable is CortexWorkingDirectory.Result.Ready && valid(stable.host)) return "/usr/lib/go"
        val lib = File(root, "usr/lib")
        val versioned = lib.listFiles { f -> f.isDirectory && Regex("go-[0-9][0-9A-Za-z.]*").matches(f.name) && valid(f) }.orEmpty()
        return versioned.maxWithOrNull(compareBy<File, List<Int>>(VersionOrder) { version(it.name) })?.let { "/usr/lib/" + it.name }
    }

    fun environment(root: File, existing: List<String>): List<String> {
        if (existing.any { it.startsWith("GOROOT=") }) return emptyList()
        return listOfNotNull(goRoot(root)?.let { "GOROOT=$it" })
    }

    private fun valid(dir: File) = File(dir, "bin/go").isFile && File(dir, "pkg/tool").isDirectory
    private fun version(name: String) = name.removePrefix("go-").split('.').map { part -> part.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }

    private object VersionOrder : Comparator<List<Int>> {
        override fun compare(a: List<Int>, b: List<Int>): Int {
            for (i in 0 until maxOf(a.size, b.size)) {
                val c = (a.getOrNull(i) ?: 0).compareTo(b.getOrNull(i) ?: 0)
                if (c != 0) return c
            }
            return 0
        }
    }
}
