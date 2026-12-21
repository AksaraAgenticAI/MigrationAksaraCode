package my.aksara.nativeapp.core.linux

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class CortexWorkingDirectoryTest {
    private fun root(): File = Files.createTempDirectory("cortex-root").toFile().canonicalFile
    private fun proc(cwdTarget: String, pid: Int = 77): File {
        val proc = Files.createTempDirectory("cortex-proc").toFile()
        File(proc, "$pid").mkdirs()
        Files.createSymbolicLink(File(proc, "$pid/cwd").toPath(), File(cwdTarget).toPath())
        return proc
    }

    @Test fun theKernelCwdWinsOverAStaleShellReport() {
        val root = root()
        File(root, "home/cortex/renamed").mkdirs()
        // The shell reported the old name; the kernel already names the renamed directory.
        val result = CortexWorkingDirectory.resolve(proc(File(root, "home/cortex/renamed").path), 77, root, "/home/cortex/old")
        assertEquals(CortexWorkingDirectory.Result.Ready(File(root, "home/cortex/renamed"), "/home/cortex/renamed"), result)
    }

    @Test fun aDeletedDirectoryIsReportedAndNeverReplaced() {
        val root = root()
        val result = CortexWorkingDirectory.resolve(proc(File(root, "home/cortex/gone").path + " (deleted)"), 77, root, "/home/cortex")
        assertEquals(CortexWorkingDirectory.Result.Unavailable("/home/cortex/gone", CortexWorkingDirectory.Reason.DELETED), result)
        val text = CortexWorkingDirectory.explain(result as CortexWorkingDirectory.Result.Unavailable, true)
        assertTrue(text.contains("/home/cortex/gone")); assertTrue(text.contains("no task was started"))
        assertFalse(text.contains(root.path))
    }

    @Test fun aKernelPathOutsideTheRootIsRefused() {
        val root = root()
        val outside = Files.createTempDirectory("elsewhere").toFile()
        assertEquals(CortexWorkingDirectory.Result.Unavailable(null, CortexWorkingDirectory.Reason.OUTSIDE_ROOT),
            CortexWorkingDirectory.resolve(proc(outside.path), 77, root, "/home"))
    }

    @Test fun theAndroidDataAliasIsRecognisedAndExecutionUsesTheCanonicalRoot() {
        val root = root()
        File(root, "work").mkdirs()
        val alias = Files.createTempDirectory("cortex-alias").toFile().let { File(it, "cortex") }
        Files.createSymbolicLink(alias.toPath(), root.toPath())
        val result = CortexWorkingDirectory.resolve(proc(File(alias, "work").path), 77, root, null, listOf(alias))
        assertEquals(CortexWorkingDirectory.Result.Ready(File(root, "work"), "/work"), result)
    }

    @Test fun withoutProcTheShellReportIsResolvedInsideTheRoot() {
        val root = root()
        File(root, "home/cortex/app").mkdirs()
        val noProc = Files.createTempDirectory("cortex-proc").toFile()
        assertEquals(CortexWorkingDirectory.Result.Ready(File(root, "home/cortex/app"), "/home/cortex/app"),
            CortexWorkingDirectory.resolve(noProc, 77, root, "/home/cortex/app"))
        assertEquals(CortexWorkingDirectory.Result.Unavailable(null, CortexWorkingDirectory.Reason.UNKNOWN),
            CortexWorkingDirectory.resolve(noProc, null, root, null))
        assertEquals(CortexWorkingDirectory.Reason.MISSING,
            (CortexWorkingDirectory.resolve(noProc, null, root, "/home/cortex/missing") as CortexWorkingDirectory.Result.Unavailable).reason)
    }

    @Test fun guestSymlinksResolveWithTheRootAsSlashAndCannotEscape() {
        val root = root()
        File(root, "srv/project").mkdirs()
        File(root, "home").mkdirs()
        // Absolute guest link, relative link and a host-root spelling written by absolute-symlink repair.
        Files.createSymbolicLink(File(root, "home/abs").toPath(), File("/srv/project").toPath())
        Files.createSymbolicLink(File(root, "home/rel").toPath(), File("../srv/project").toPath())
        Files.createSymbolicLink(File(root, "home/host").toPath(), File(root, "srv/project").toPath())
        for (link in listOf("/home/abs", "/home/rel", "/home/host"))
            assertEquals(link, CortexWorkingDirectory.Result.Ready(File(root, "srv/project"), "/srv/project"), CortexWorkingDirectory.fromGuest(root, link))
        // ".." cannot climb above the guest root, and a link to a host directory outside the root stays inside it.
        assertEquals(CortexWorkingDirectory.Result.Ready(File(root, "srv/project"), "/srv/project"), CortexWorkingDirectory.fromGuest(root, "/../../srv/project"))
        val outside = Files.createTempDirectory("escape-target").toFile()
        Files.createSymbolicLink(File(root, "home/escape").toPath(), outside.toPath())
        val escaped = CortexWorkingDirectory.fromGuest(root, "/home/escape")
        assertFalse(escaped is CortexWorkingDirectory.Result.Ready && !escaped.host.path.startsWith(root.path))
        assertTrue(escaped is CortexWorkingDirectory.Result.Unavailable)
    }

    @Test fun linkLoopsFilesAndRelativePathsAreUnavailable() {
        val root = root()
        File(root, "loop").mkdirs()
        Files.createSymbolicLink(File(root, "loop/a").toPath(), File("b").toPath())
        Files.createSymbolicLink(File(root, "loop/b").toPath(), File("a").toPath())
        assertEquals(CortexWorkingDirectory.Reason.NOT_ACCESSIBLE, (CortexWorkingDirectory.fromGuest(root, "/loop/a") as CortexWorkingDirectory.Result.Unavailable).reason)
        File(root, "file").writeText("x")
        assertEquals(CortexWorkingDirectory.Reason.NOT_DIRECTORY, (CortexWorkingDirectory.fromGuest(root, "/file") as CortexWorkingDirectory.Result.Unavailable).reason)
        assertEquals(CortexWorkingDirectory.Reason.UNKNOWN, (CortexWorkingDirectory.fromGuest(root, "relative/dir") as CortexWorkingDirectory.Result.Unavailable).reason)
    }

    @Test fun recheckCatchesADirectoryRemovedBetweenRoutingAndExecution() {
        val root = root()
        val dir = File(root, "home/cortex/app").apply { mkdirs() }
        assertTrue(CortexWorkingDirectory.recheck(dir, root) is CortexWorkingDirectory.Result.Ready)
        dir.delete()
        assertEquals(CortexWorkingDirectory.Reason.MISSING, (CortexWorkingDirectory.recheck(dir, root) as CortexWorkingDirectory.Result.Unavailable).reason)
        assertEquals(CortexWorkingDirectory.Reason.OUTSIDE_ROOT,
            (CortexWorkingDirectory.recheck(Files.createTempDirectory("x").toFile(), root) as CortexWorkingDirectory.Result.Unavailable).reason)
    }

    @Test fun explanationsAreLocalisedAndNameOnlyTheGuestPath() {
        for (reason in CortexWorkingDirectory.Reason.values()) {
            val en = CortexWorkingDirectory.explain(CortexWorkingDirectory.Result.Unavailable("/w", reason), true)
            val ms = CortexWorkingDirectory.explain(CortexWorkingDirectory.Result.Unavailable("/w", reason), false)
            assertNotEquals(en, ms)
            assertTrue(en.isNotBlank() && ms.isNotBlank())
        }
    }
}

class CortexToolchainTest {
    private fun goTree(dir: File) { File(dir, "bin").mkdirs(); File(dir, "bin/go").writeText("go"); File(dir, "pkg/tool").mkdirs() }

    @Test fun goRootIsDiscoveredFromTheInstalledTreeWithoutAFixedVersion() {
        val root = Files.createTempDirectory("cortex-root").toFile().canonicalFile
        assertNull(CortexToolchain.goRoot(root))
        assertEquals(emptyList<String>(), CortexToolchain.environment(root, emptyList()))
        goTree(File(root, "usr/lib/go-1.9"))
        goTree(File(root, "usr/lib/go-1.27"))
        File(root, "usr/lib/go-2.0").mkdirs() // incomplete tree is ignored
        assertEquals("/usr/lib/go-1.27", CortexToolchain.goRoot(root))
        // The distribution's stable link wins, resolved inside the guest root.
        Files.createSymbolicLink(File(root, "usr/lib/go").toPath(), File("/usr/lib/go-1.9").toPath())
        assertEquals("/usr/lib/go", CortexToolchain.goRoot(root))
        assertEquals(listOf("GOROOT=/usr/lib/go"), CortexToolchain.environment(root, listOf("PATH=/usr/bin")))
    }

    @Test fun anExistingGoRootIsKept() {
        val root = Files.createTempDirectory("cortex-root").toFile().canonicalFile
        goTree(File(root, "usr/lib/go-1.27"))
        assertEquals(emptyList<String>(), CortexToolchain.environment(root, listOf("GOROOT=/opt/go")))
    }
}

class CortexShellMetadataTest {
    @Test fun idleReportCarriesLastExitAndBackgroundJobs() {
        val state = CortexComposerRoute.parseState("idle\npid:9\nexit:2\njobs:1\ncwd:/w\nll\n")!!
        assertEquals(2, state.lastExit); assertEquals(1, state.jobs); assertEquals("/w", state.cwd); assertEquals(setOf("ll"), state.names)
        val old = CortexComposerRoute.parseState("idle\npid:9\ncwd:/w\nll\n")!!
        assertNull(old.lastExit); assertNull(old.jobs); assertEquals("/w", old.cwd)
        assertNull(CortexComposerRoute.parseState("idle\npid:9\nexit:x\ncwd:/w\n")!!.lastExit)
    }

    @Test fun runtimeFactsStateTheTerminalDirectoryStatusAndJobs() {
        val shell = CortexComposerRoute.parseState("idle\npid:9\nexit:1\njobs:2\ncwd:/w\n")
        val text = CortexRuntimeFacts.describe("Ubuntu", "arm64-v8a", "16", "/w", emptyMap(), shell)
        assertTrue(text.contains("- Direktori kerja: /w (direktori semasa Terminal pengguna"))
        assertTrue(text.contains("status 1 (gagal"))
        assertTrue(text.contains("2 proses latar belakang"))
        val quiet = CortexRuntimeFacts.describe("Ubuntu", "arm64-v8a", "16", "/w", emptyMap(), CortexComposerRoute.parseState("idle\npid:9\nexit:0\njobs:0\ncwd:/w\n"))
        assertTrue(quiet.contains("status 0 (berjaya)")); assertFalse(quiet.contains("latar belakang"))
    }
}
