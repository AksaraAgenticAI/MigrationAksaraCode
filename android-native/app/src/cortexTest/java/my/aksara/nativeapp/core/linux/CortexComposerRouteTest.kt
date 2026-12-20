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
        assertEquals(CortexComposerRoute.Target.SHELL,route("fix\nthe bug"))
        assertNull(CortexComposerRoute.parseState("garbage"))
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
}
