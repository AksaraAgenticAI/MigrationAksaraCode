package my.aksara.nativeapp.core.linux

import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class CortexComposerRouteTest {
    private val idle=CortexComposerRoute.parseState("idle\ncwd:/home/cortex/app\nll\nmyfn\n")
    private val path=setOf("git","ls","make","python3")
    private val files=setOf("src","x")
    /** Stands in for the programs' own completion; [realProgramsTellCommandsFromInstructions] asks the real ones. */
    private val recognised=mapOf("git" to setOf("status","diff","pull","push","add","commit","clone","checkout","origin","main"),"make" to setOf("all","clean","test"))
    private fun route(line:String,state:CortexComposerRoute.ShellState?=idle,task:Boolean=true):CortexComposerRoute.Target{
        val decision=CortexComposerRoute.route(line,state,task,{it in files}){it in path}
        return decision.settle(decision.questions.flatMapIndexed{q,question->question.open.filter{question.words[it] in recognised[question.words[0]].orEmpty()}.map{q to it}}.toSet()).target
    }

    @Test fun shellCommandsBuiltinsFunctionsAndSyntaxStayInTheTerminal() {
        for(line in listOf("git status","ls -la","cd src","export A=1","A=1 make","./run.sh","~/bin/x","ll","myfn x",
            "\$EDITOR notes.txt","(cd x)","for f in *; do echo \$f; done","","python3","echo \"don't\"","!!","!git","done","make -j4"))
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
    @Test fun aWordNothingAccountsForIsNeverRunOnItsOwn() {
        // Two to eleven words, with and without punctuation, in several languages: the reason is the same every time.
        for(text in listOf(
            "make it","make the button blue","make the button blue.","read the spec and list the gaps",
            "test the login flow","time to go make","make tolong betulkan butang ni","make 按钮 变蓝","git tolong commit semua",
            "make a table with name | ls size","make the login work && test the flow","make the page better > notes.txt",
            "make a dashboard for monthly sales\ntest it","myfn everything we discussed",
            "git add support for tags to the parser\nmake sure nothing breaks"))
            assertNotEquals(text,CortexComposerRoute.Target.SHELL,route(text))
        // A new name on a real command is just as unaccounted for; it is asked about, not guessed.
        val decision=CortexComposerRoute.route("git clone thing && make notes",idle,true,{it in files}){it in path}
        assertEquals(CortexComposerRoute.Target.ASK,decision.target)
        assertEquals(listOf(listOf(1,2),listOf(1)),decision.questions.map{it.open})
    }
    @Test fun wordsAccountedForBySyntaxOrFilesRunAtOnce() {
        for(text in listOf(
            "ls -l src","python3 script.py","python3 -m venv","git pull origin main","make clean all","git commit -m \"make the button blue\"","make CC=clang",
            "ls *.kt","ls src x","git clone https://example.com/a/b.git","cd ..","cd src && ls -la | python3 -c 'print(1)'","kill 1234","fg %1",
            "echo hello to the whole world","printf done","[ -f a -a b ]","export A=1; ls",
            "for f in alpha beta gamma; do git add \"\$f\" more; done","[[ -f x ]] && ls",
            "if git diff --quiet; then make everything; fi","python3 - all words here <<'EOF'\nmake the button blue\nEOF"))
            assertEquals(text,CortexComposerRoute.Target.SHELL,route(text))
        // A path is an operand of a program, not of a builtin that takes names or expressions.
        assertEquals(CortexComposerRoute.Target.ASK,route("read docs/spec.md"))
        assertEquals(CortexComposerRoute.Target.ASK,route("test src"))
        // A comment starts no command, on one line or several.
        assertEquals(CortexComposerRoute.Target.TASK,route("# rename the module"))
        assertEquals(CortexComposerRoute.Target.TASK,route("# rename the module\n# keep the API"))
    }
    @Test fun theAnswerOfTheProgramSettlesOnlyWhatItAnswered() {
        val decision=CortexComposerRoute.route("make clean docs; git pull origin main",idle,true){it in path}
        assertEquals(CortexComposerRoute.Target.ASK,decision.settle(emptySet()).target)
        val partly=decision.settle(setOf(0 to 1,0 to 2,1 to 1))
        assertEquals(CortexComposerRoute.Target.ASK,partly.target)
        assertEquals(listOf(listOf(2,3)),partly.questions.map{it.open})
        assertEquals(CortexComposerRoute.Target.SHELL,decision.settle(setOf(0 to 1,0 to 2,1 to 1,1 to 2,1 to 3)).target)
        // Text Bash could not run as written is never settled by a completion.
        assertEquals(CortexComposerRoute.Target.ASK,CortexComposerRoute.route("ls\nnot-installed-tool",idle,true){it in path}.settle(setOf(0 to 1)).target)
    }
    @Test fun completionOnlyEverSeesPlainWords() {
        val decision=CortexComposerRoute.route("git \$(touch pwned) thing; make clean",idle,true){it in path}
        val (arguments,positions)=CortexCommandEvidence.arguments(decision.questions)!!
        assertEquals(listOf("1","2","make","clean"),arguments);assertEquals(listOf(1),positions)
        assertEquals(setOf(1 to 1),CortexCommandEvidence.parse("0 1\nnoise\n7 1\n",positions))
        assertNull(CortexCommandEvidence.arguments(decision.questions.take(1)))
    }

    /** The shipped script against real Bash completion, a real Makefile and a real repository. */
    @Test fun realProgramsTellCommandsFromInstructions() {
        val completion=java.io.File("/usr/share/bash-completion/bash_completion")
        org.junit.Assume.assumeTrue("bash-completion is not installed on this host",completion.isFile)
        val work=Files.createTempDirectory("evidence").toFile()
        java.io.File(work,"Makefile").writeText("all:\n\ttrue\nclean:\n\ttouch ran\n")
        fun sh(vararg command:String)=ProcessBuilder(*command).directory(work).redirectErrorStream(true).start().let{p->
            val text=p.inputStream.bufferedReader().readText();p.waitFor();text}
        sh("git","init","-q");sh("git","-c","user.name=t","-c","user.email=t@example.com","commit","-q","--allow-empty","-m","t");sh("git","branch","release")
        val script=java.io.File("src/cortex/assets/cortex-foundation/aksara-command-evidence").absolutePath
        val programs=path+setOf("apt","sudo","find","which","touch","install","clear","watch","cut","sort","top")
        fun settle(line:String):CortexComposerRoute.Target{
            val decision=CortexComposerRoute.route(line,idle,true,{java.io.File(work,it).exists()}){it in programs}
            val (arguments,positions)=CortexCommandEvidence.arguments(decision.questions)?:return decision.target
            return decision.settle(CortexCommandEvidence.parse(sh("bash",script,work.path,*arguments.toTypedArray()),positions)).target
        }
        try{
            val shell=mutableListOf("clear","ls -la","make","make clean","make all clean","python3 script.py","git status","git checkout release",
                "echo \"make the button blue\"","which git","type git","help cd","make clean && git status",
                "python3 - <<'EOF'\nprint(\"make the button blue\")\nEOF","make clean\ngit status")
            if(java.io.File("/usr/share/bash-completion/completions/apt").isFile&&listOf("git","curl","wget").all{java.io.File("/var/lib/dpkg/info/$it.list").exists()})
                shell+=listOf("apt install git curl wget","sudo apt install git")
            for(line in shell)assertEquals(line,CortexComposerRoute.Target.SHELL,settle(line))
            for(line in listOf("make the button blue","read the spec and list the gaps","find the root cause of this error",
                "sudo make the button blue","git push the fix","make clean the kitchen","touch up the header","install the app","which one is better",
                "help me fix this","cut the loading time","sort out the imports","top of the page overlaps","watch for regressions","make clean lagi laju"))
                assertEquals(line,CortexComposerRoute.Target.ASK,settle(line))
            for(line in listOf("build a simple Android application","check why my application crashes","tolong semak projek aku",
                "betulkan masalah keyboard ni","audit code ni dan improve performance","cuba tengok kenapa build failed","修复登录错误"))
                assertEquals(line,CortexComposerRoute.Target.TASK,settle(line))
            assertFalse("a lookup must never run the command",java.io.File(work,"ran").exists())
        }finally{work.deleteRecursively()}
    }

    @Test fun onlyAnExactVerdictFromTheProviderCounts() {
        assertEquals(CortexComposerRoute.Target.SHELL,CortexIntentReader.verdict("{\"input\":\"shell\"}"))
        assertEquals(CortexComposerRoute.Target.TASK,CortexIntentReader.verdict("```json\n{\"input\": \"task\"}\n```"))
        assertEquals(CortexComposerRoute.Target.ASK,CortexIntentReader.verdict("{\"input\":\"unsure\"}"))
        for(reply in listOf(null,"","shell","It is a shell command.","{\"input\":\"run\"}","{\"input\":true}","{\"input\":\"shell\",\"run\":\"rm\"}","{\"input\":\"shell\"} {\"input\":\"task\"}"))
            assertNull(reply,CortexIntentReader.verdict(reply))
    }
    @Test fun theProviderIsAskedOnceAndOnlyForWhatTheProgramsLeaveOpen()=kotlinx.coroutines.runBlocking {
        var asked=0;var held=0
        suspend fun resolve(line:String,known:Set<Pair<Int,Int>>,answer:suspend ()->String?):CortexComposerRoute.Target{
            asked=0;held=0
            return CortexComposerRoute.resolve(CortexComposerRoute.route(line,idle,true){it in path},{known},{held++}){asked++;CortexIntentReader.ask(200,answer)}
        }
        assertEquals(CortexComposerRoute.Target.SHELL,resolve("make clean",setOf(0 to 1)){error("not needed")})
        assertEquals(0,asked);assertEquals(0,held)
        assertEquals(CortexComposerRoute.Target.TASK,resolve("make the button blue",emptySet()){"{\"input\":\"task\"}"})
        assertEquals(1,asked);assertEquals(1,held)
        assertEquals(CortexComposerRoute.Target.SHELL,resolve("git clone thing",emptySet()){"{\"input\":\"shell\"}"})
        // Offline, a failing or slow provider, no provider, and an unsure or malformed answer all leave it with the user.
        val failures=listOf<suspend ()->String?>({throw java.io.IOException("offline")},{throw IllegalStateException("no provider")},
            {kotlinx.coroutines.delay(5_000);"{\"input\":\"shell\"}"},{null},{"{\"input\":\"unsure\"}"},{"Sure, running it now"})
        for(failure in failures){
            assertEquals(CortexComposerRoute.Target.ASK,resolve("make tolong betulkan butang",emptySet(),failure))
            assertEquals("no retry",1,asked)
        }
    }
    @Test fun theProviderSeesTheLineAndUnrecognisedWordsOnly() {
        val decision=CortexComposerRoute.route("make the \"Save\" button blue",idle,true){it in path}
        val prompt=CortexIntentReader.prompt("make the \"Save\" button blue",decision.questions)
        val row=org.json.JSONObject(prompt.substring(prompt.lastIndexOf('\n')+1))
        assertEquals("make the \"Save\" button blue",row.getString("text"))
        assertEquals("[\"the\",\"button\",\"blue\"]",row.getJSONArray("facts").getJSONObject(0).getJSONArray("unrecognised").toString())
        assertFalse(prompt.contains("/home/"))
        assertTrue(CortexIntentReader.eligible("make the button blue"))
        assertFalse(CortexIntentReader.eligible("mysql login password: hunter2secret"))
        assertFalse(CortexIntentReader.eligible("curl x ghp_abcdefghijklmnopqrstuvwxyz0123456789"))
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

    @Test fun commandsTheUserInstalledForThemselvesAreCommands() {
        val root=Files.createTempDirectory("cortex-root").toFile().canonicalFile
        try {
            val own=java.io.File(root,"home/cortex/.local/bin").apply{mkdirs()}
            java.io.File(own,"ruff").apply{writeText("");setExecutable(true)}
            java.io.File(own,"notes").writeText("")
            java.io.File(own,"build").mkdirs()
            val outside=Files.createTempDirectory("outside").toFile()
            // Bash may name a directory from `/` or under the root's Android path; neither may leave the root.
            val report=CortexComposerRoute.parseState("idle\npid:9\nexit:0\njobs:0\ncwd:/w\npath:/usr/bin:/home/cortex/.local/bin:$root/home/cortex/.local/bin::relative:/missing:$outside\nll\n")!!
            assertEquals(setOf("ll"),report.names);assertEquals("/w",report.cwd)
            val dirs=CortexComposerRoute.userPath(root,report.path)
            assertEquals(setOf(own),dirs.toSet())
            assertTrue(CortexComposerRoute.onGuestPath(root,"ruff"){dirs})
            assertFalse(CortexComposerRoute.onGuestPath(root,"ruff"))
            assertFalse(CortexComposerRoute.onGuestPath(root,"notes"){dirs})
            assertFalse(CortexComposerRoute.onGuestPath(root,"build"){dirs})
            assertEquals(CortexComposerRoute.Target.SHELL,CortexComposerRoute.route("ruff",report,true){CortexComposerRoute.onGuestPath(root,it){dirs}}.target)
            // A report from an older script has no PATH and keeps working.
            assertNull(CortexComposerRoute.parseState("idle\npid:9\ncwd:/w\nll\n")!!.path)
            outside.deleteRecursively()
        } finally { root.deleteRecursively() }
    }
}
