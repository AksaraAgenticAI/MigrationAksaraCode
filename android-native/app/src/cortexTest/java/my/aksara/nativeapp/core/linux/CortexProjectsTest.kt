package my.aksara.nativeapp.core.linux

import androidx.compose.ui.graphics.Color
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class CortexProjectsTest {
    private val home=Files.createTempDirectory("projects").toFile()
    private val projects=File(home,"projects").apply{mkdirs()}
    @After fun clean(){home.deleteRecursively()}

    private fun run(script:String,vararg args:String):List<String> {
        val process=ProcessBuilder(listOf("bash","-c",script,"test")+args).redirectErrorStream(true).apply{environment()["HOME"]=home.path;environment()["LC_ALL"]="C"}.start()
        process.outputStream.close()
        val lines=process.inputStream.bufferedReader().readLines()
        assertTrue(process.waitFor(20,TimeUnit.SECONDS))
        return lines
    }
    private fun repository(name:String)=File(projects,name).apply{
        mkdirs();File(this,"a.txt").writeText("one\ntwo\n")
        run("cd \"\$1\" && git init -q -b main && git add . && git -c user.name=t -c user.email=t@t commit -qm first",path)
    }

    @Test fun onlyRealFoldersAreListedNewestFirst(){
        File(projects,"old").apply{mkdirs();setLastModified(1_000_000)}
        File(projects,"new").apply{mkdirs();setLastModified(9_000_000)}
        File(projects,".hidden").mkdirs();File(projects,"file").writeText("x")
        Files.createSymbolicLink(File(projects,"link").toPath(),home.toPath())
        assertEquals(listOf("new","old"),CortexProjectFolders.list(projects).map{it.name})
        assertTrue(CortexProjectFolders.list(File(home,"missing")).isEmpty())
    }
    @Test fun gitItselfSaysTheBranchAndTheChanges(){
        val changed=repository("it's here");repository("same")
        File(changed,"a.txt").appendText("three\n");File(changed,"b.txt").writeText("new")
        val names=listOf("it's here","same","gone")
        val states=CortexProjectFolders.states(run(CortexPanelProbe.PROJECTS,*names.map{File(projects,it).path}.toTypedArray()),names)
        assertEquals(CortexProjectState("main",2),states["it's here"])
        assertEquals(CortexProjectState("main",0),states["same"])
        assertEquals(-1,states["gone"]!!.changes)
    }
    @Test fun lookingStartsNothingTheRepositoryNames(){
        val folder=repository("trap");val mark=File(home,"started")
        File(folder,"a.txt").appendText("more\n")
        run("cd \"\$1\" && git config core.fsmonitor \"touch \$2\" && git config diff.external \"touch \$2\" && git config diff.x.textconv \"touch \$2\" && echo '*.txt diff=x' > .gitattributes",folder.path,mark.path)
        assertFalse("setup starts nothing",mark.exists())
        val shown=run(CortexPanelProbe.CHANGES,folder.path)
        run(CortexPanelProbe.PROJECTS,folder.path)
        assertTrue(shown.joinToString("\n"),"+more" in shown)
        assertFalse(mark.exists())
        assertFalse(File(folder,".git/index.lock").exists())
    }
    @Test fun aNewRepositoryWithoutACommitAlsoShowsItsChanges(){
        val folder=File(projects,"empty").apply{mkdirs();File(this,"a.txt").writeText("first\n")}
        run("cd \"\$1\" && git init -q -b main && git add .",folder.path)
        assertTrue("+first" in run(CortexPanelProbe.CHANGES,folder.path))
    }
    @Test fun namesNeverBecomeCommands(){
        assertEquals("cd ~/projects/demo",CortexProjectFolders.open("demo"))
        val nasty="a'; touch \$HOME/bad; '"
        run(CortexProjectFolders.create(nasty))
        assertTrue(File(projects,nasty).isDirectory);assertFalse(File(home,"bad").exists())
        for(name in listOf("","../x","-rf",".git","a/b","a\nb"," a"))assertFalse(name,CortexProjectFolders.validName(name))
        val line="mkdir -p ~/projects && cd ~/projects && git clone https://github.com/acme/app.git && cd app"
        for(text in listOf("acme/app"," https://github.com/acme/app.git ","https://github.com/acme/app/","git@github.com:acme/app.git"))assertEquals(text,line,CortexProjectFolders.clone(text))
        for(text in listOf("acme","acme/..","https://evil.example/acme/app","acme/app;ls","-u/app","acme/-x"))assertNull(text,CortexProjectFolders.clone(text))
    }
    @Test fun onlyLinesOfTheDiffAreColoured(){
        val text=diffText(listOf("- not a diff","diff --git a/x b/x","--- a/x","+++ b/x","@@ -1 +1 @@","-old","+new"),Color.Green,Color.Red)
        assertEquals(listOf("-old","+new"),text.spanStyles.map{text.text.substring(it.start,it.end)})
    }
}
