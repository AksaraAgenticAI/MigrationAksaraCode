package my.aksara.nativeapp.core.linux

import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class CortexComposerRouteTest {
    private val idle=CortexComposerRoute.parseState("idle\ncwd:/home/cortex/app\nll\nmyfn\n")
    private val path=setOf("git","ls","make","python3")
    private fun route(line:String,state:CortexComposerRoute.ShellState?=idle,task:Boolean=true)=
        CortexComposerRoute.route(line,state,task){it in path}

    @Test fun shellCommandsBuiltinsFunctionsAndSyntaxStayInTheTerminal() {
        for(line in listOf("git status","ls -la","cd src","export A=1","A=1 make","./run.sh","~/bin/x","ll","myfn arg",
            "\$EDITOR file","(cd x)","for f in *; do echo \$f; done","","python3","echo \"don't\"","make the button blue"))
            assertEquals(line,CortexComposerRoute.Target.SHELL,route(line))
    }
    @Test fun aLineTheIdleShellCannotStartIsATask() {
        for(line in listOf("fix the login bug in app.kt","betulkan ralat build ini","Refactor the parser","tambah ujian untuk modul cuaca"))
            assertEquals(line,CortexComposerRoute.Target.TASK,route(line))
    }
    @Test fun aRunningProgramOrAnUnreportedShellAlwaysReceivesTheInput() {
        val busy=CortexComposerRoute.parseState("busy")
        assertEquals(CortexComposerRoute.Target.SHELL,route("print('hi')",busy))
        assertEquals(CortexComposerRoute.Target.SHELL,route("fix the bug",null))
        assertEquals(CortexComposerRoute.Target.SHELL,route("fix the bug",task=false))
        assertNull(CortexComposerRoute.parseState("garbage"))
    }
    @Test fun severalLinesOfInstructionsAreATaskNotShellInput() {
        for(text in listOf(
            "Build a local analytics app.\nUse Python and SQLite.\nAdd tests.",
            "Bina aplikasi analitik tempatan.\n\n1. Guna Python\n2. Tambah ujian; pastikan lulus",
            "# Task\n\nRefactor the parser\n- keep the API\n- don't break callers",
            "if the user clicks save\nshow a toast"))
            assertEquals(text,CortexComposerRoute.Target.TASK,route(text))
    }
    @Test fun multilineScriptsHeredocsAndPipelinesStayInTheShell() {
        for(text in listOf(
            "cd src\nmake -j4\ngit status",
            "python3 - <<'EOF'\nimport os\nprint(\"it's fine\")\nEOF",
            "python3 - <<EOF && ls\nBuild a thing (really)\nEOF\ngit diff",
            "#!/bin/bash\nset -e\nfor f in *.py; do\n  python3 \"\$f\" || exit 1\ndone",
            "build() {\n  make all\n}\nbuild",
            "A=1 \\\nmake all |\n  python3 -c 'print(1)'",
            "files=(a b\n c)\nif [[ -f x && -d y ]]; then\n ls\nelse\n ./run.sh 2>&1 &>/dev/null\nfi",
            "case \$x in\n a) unknown-tool;;\n *) ls;;\nesac\nls",
            "for ((i=0;i<3;i++)); do ls; done\n(cd x && make)"))
            assertEquals(text,CortexComposerRoute.Target.SHELL,route(text))
    }
    @Test fun textThatCouldBeEitherIsAskedAboutAndNeverRuns() {
        for(text in listOf(
            "make the report page\nIt should work offline",
            "ls\nnot-installed-tool --x",
            "python3 - <<EOF\nprint(1)",
            "git status\necho \"unterminated"))
            assertEquals(text,CortexComposerRoute.Target.ASK,route(text))
    }
    @Test fun proseWhoseEveryLineStartsWithACommandIsAskedAboutAndNeverRuns() {
        for(text in listOf(
            "make a simple todo app in python",
            "read the spec and list the gaps",
            "test the login flow with bad input",
            "make the button blue.",
            "make a dashboard for monthly sales\ntest it",
            "git add support for tags to the parser\nmake sure nothing breaks"))
            assertEquals(text,CortexComposerRoute.Target.ASK,route(text))
    }
    @Test fun ordinaryCommandsWithPlainArgumentsStillRunAtOnce() {
        for(text in listOf(
            "git pull origin main","git checkout main","make clean all","ls -l alpha beta gamma delta",
            "echo hello to the whole world","myfn deploy the new build now","git add a.kt b.kt c.kt d.kt",
            "git log main > changes to review later","make all; git status; ls src",
            "for f in alpha beta gamma delta; do git add \"\$f\"; done","[[ -f x ]] && make all",
            "git pull origin main\nmake test\ngit status","echo starting the build right now\nmake all"))
            assertEquals(text,CortexComposerRoute.Target.SHELL,route(text))
    }
    @Test fun multilineInputStillGoesToARunningProgram() {
        val busy=CortexComposerRoute.parseState("busy")
        assertEquals(CortexComposerRoute.Target.SHELL,route("Build a thing\nwith tests",busy))
        assertEquals(CortexComposerRoute.Target.SHELL,route("Build a thing\nwith tests",null))
    }
    @Test fun shellStateCarriesWorkingDirectoryAndLocalProjectsMatchIt() {
        assertEquals("/home/cortex/app",idle?.cwd)
        assertEquals(setOf("ll","myfn"),idle?.names)
        val dir=CortexComposerRoute.localPath("app · local · /home/cortex/app")
        assertEquals("/home/cortex/app",dir)
        assertTrue(CortexComposerRoute.within("/home/cortex/app/src",dir))
        assertFalse(CortexComposerRoute.within("/home/cortex/application",dir))
        assertNull(CortexComposerRoute.localPath("remote · user@host:22"))
    }
    @Test fun guestPathLookupFindsExecutablesWithoutFollowingLinks() {
        val root=Files.createTempDirectory("cortex-root").toFile()
        java.io.File(root,"usr/bin").mkdirs()
        java.io.File(root,"usr/bin/git").writeText("")
        Files.createSymbolicLink(java.io.File(root,"usr/bin/vi").toPath(),java.io.File("/nonexistent").toPath())
        assertTrue(CortexComposerRoute.onGuestPath(root,"git"))
        assertTrue(CortexComposerRoute.onGuestPath(root,"vi"))
        assertFalse(CortexComposerRoute.onGuestPath(root,"fix"))
        val state=java.io.File(root,"tmp").apply{mkdirs()}.let{java.io.File(it,"aksara-shell-state")}
        state.writeText("idle\ncwd:/x\n")
        assertEquals("/x",CortexComposerRoute.readState(root)?.cwd)
        root.deleteRecursively()
    }

    @Test fun proseThatBashCouldNotReadAsOneCommandIsATask() {
        assertEquals(CortexComposerRoute.Target.TASK,route("make sure it's built for arm64"))
        assertEquals(CortexComposerRoute.Target.SHELL,route("git commit -m 'fix parser'"))
        assertEquals(CortexComposerRoute.Target.SHELL,route("python3 -c \"print('it')\""))
        assertEquals(CortexComposerRoute.Target.SHELL,route("ls # it's fine"))
        assertFalse(CortexComposerRoute.complete("ls \\"))
    }
    @Test fun reportCarriesTheShellPid() {
        val report=CortexComposerRoute.parseState("idle\npid:41\ncwd:/w\nll\n")
        assertEquals(41,report?.pid);assertEquals("/w",report?.cwd);assertEquals(setOf("ll"),report?.names)
        assertEquals(41,CortexComposerRoute.parseState("busy\npid:41\n")?.pid)
        assertEquals(false,CortexComposerRoute.parseState("busy\npid:41\n")?.idle)
    }
    @Test fun aStaleBusyReportNoLongerCapturesTheComposer() {
        val lastIdle=CortexComposerRoute.parseState("idle\npid:50\ncwd:/w\nmyfn\n")
        val staleBusy=CortexComposerRoute.parseState("busy\npid:7\n")
        val alive={pid:Int->pid==50}
        // Reported by a shell that no longer exists while the live shell owns the terminal: use the live report.
        val state=CortexComposerRoute.effectiveState(staleBusy,lastIdle,true,alive)
        assertTrue(state!!.idle);assertEquals(setOf("myfn"),state.names)
        assertEquals(CortexComposerRoute.Target.TASK,route("betulkan ujian yang gagal",state))
        // A builtin such as `read` in the live shell keeps its input.
        val reading=CortexComposerRoute.parseState("busy\npid:50\n")
        assertFalse(CortexComposerRoute.effectiveState(reading,lastIdle,true,alive)!!.idle)
        // A running job keeps the input even when the report says idle; unknown kernel state keeps the report.
        assertFalse(CortexComposerRoute.effectiveState(lastIdle,lastIdle,false,alive)!!.idle)
        assertSame(staleBusy,CortexComposerRoute.effectiveState(staleBusy,lastIdle,null,alive))
        assertEquals(50,CortexComposerRoute.liveShellPid(staleBusy,lastIdle,9,alive))
        assertEquals(9,CortexComposerRoute.liveShellPid(null,null,9,alive))
    }
    @Test fun kernelForegroundGroupDecidesTerminalOwnership() {
        val proc=Files.createTempDirectory("proc").toFile()
        fun stat(pid:Int,pgrp:Int,tpgid:Int)=java.io.File(proc,"$pid").apply{mkdirs()}.let{
            java.io.File(it,"stat").writeText("$pid (bash (x)) S 1 $pgrp $pgrp 34816 $tpgid 4194304 0 0")}
        stat(10,10,10)
        assertEquals(true,CortexComposerRoute.shellOwnsTerminal(proc,10,10))
        stat(10,10,22)
        assertEquals(false,CortexComposerRoute.shellOwnsTerminal(proc,10,10))
        assertNull(CortexComposerRoute.shellOwnsTerminal(proc,99,null))
        proc.deleteRecursively()
    }
}
