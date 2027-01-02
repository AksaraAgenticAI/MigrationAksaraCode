package my.aksara.nativeapp.core.linux

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.time.LocalDate
import my.aksara.nativeapp.feature.backup.BackupException
import my.aksara.nativeapp.feature.backup.BackupKey
import my.aksara.nativeapp.feature.backup.BackupProblem
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

/** With the machine's own GNU tar, which is also what Ubuntu has. */
class CortexBackupTest {
    private val root=Files.createTempDirectory("cortex-backup").toFile()
    private val home=File(root,"home").apply{mkdirs()}
    private val key=BackupKey.create("satu ayat panjang",1_000)
    private fun start(command:List<String>)=ProcessBuilder(command).directory(root).apply{environment()["LC_ALL"]="C"}.start()
    private fun put(path:String,text:String="x")=File(home,path).apply{parentFile!!.mkdirs();writeText(text)}
    @After fun clean(){CortexArchive.remove(root)}

    private fun sealed():ByteArray {
        val bytes=CortexArchive.measure(home.path,::start)
        return ByteArrayOutputStream().also{CortexArchive.write(home.path,bytes,key,it,::start)}.toByteArray()
    }
    private fun restore(file:ByteArray):File {
        val folder=CortexArchive.newFolder(root,LocalDate.of(2026,12,25))
        CortexArchive.unpack(CortexArchive.open(key,ByteArrayInputStream(file)).second,folder.path,::start)
        return folder
    }

    @Test fun filesLinksAndPermissionsComeBack(){
        put("projects/demo/run.sh","echo hi").toPath().let{Files.setPosixFilePermissions(it,PosixFilePermissions.fromString("rwxr-x---"))}
        put("projects/demo/.env","A=1");put(".bashrc","alias")
        Files.createSymbolicLink(File(home,"projects/demo/latest").toPath(),File("run.sh").toPath())
        Files.createSymbolicLink(File(home,"phone").toPath(),File("/storage/emulated/0").toPath())
        val file=sealed();val back=restore(file)
        assertEquals("echo hi",File(back,"projects/demo/run.sh").readText())
        assertEquals("rwxr-x---",PosixFilePermissions.toString(Files.getPosixFilePermissions(File(back,"projects/demo/run.sh").toPath())))
        assertEquals("run.sh",Files.readSymbolicLink(File(back,"projects/demo/latest").toPath()).toString())
        // Stored as a link, never as what it points at. Whether tar also puts back a link that leads out of the folder
        // depends on the machine's tar, so that is read from the archive here.
        val listed=start(listOf("tar","-tvzf","-")).let{list->
            CortexArchive.open(key,ByteArrayInputStream(file)).second.use{content->list.outputStream.use{content.copyTo(it)}}
            list.inputStream.bufferedReader().readLines()
        }
        assertTrue(listed.joinToString("\n"),listed.any{it.startsWith("l")&&it.endsWith("./phone -> /storage/emulated/0")})
        assertEquals("A=1",File(back,"projects/demo/.env").readText());assertTrue(File(back,".bashrc").isFile)
    }
    @Test fun keysAndSignInsStayOnThePhone(){
        val left=listOf(".ssh/id_ed25519",".config/gh/hosts.yml",".git-credentials",".netrc",".local/share/opencode/auth.json",".aksara-auto-free-token",".aws/credentials",".local/state/aksara-agents/x",".cache/big",".npm/x",".bash_history")
        left.forEach{put(it,"rahsia")}
        // The same names inside a project are the person's own work.
        put("projects/site/.ssh/readme","docs");put("projects/site/.cache/keep","mine");put(".config/nvim/init.lua","lua")
        val back=restore(sealed())
        for(path in left)assertFalse(path,File(back,path).exists())
        for(path in listOf("projects/site/.ssh/readme","projects/site/.cache/keep",".config/nvim/init.lua"))assertTrue(path,File(back,path).isFile)
    }
    @Test fun theSizeIsKnownBeforeAnythingIsUnpacked(){
        put("big","0".repeat(3_000_000))
        val (bytes,_)=CortexArchive.open(key,ByteArrayInputStream(sealed()))
        assertTrue("$bytes",bytes in 3_000_000..3_100_000)
    }
    @Test fun aCutFileOrAnotherKindIsRefused(){
        val random=java.util.Random(4);put("noise").writeBytes(ByteArray(300_000).also(random::nextBytes))
        val whole=sealed();val cut=whole.copyOf(whole.size-70_000)
        val folder=CortexArchive.newFolder(root,LocalDate.of(2026,12,25))
        val problem=assertThrows(BackupException::class.java){CortexArchive.unpack(CortexArchive.open(key,ByteArrayInputStream(cut)).second,folder.path,::start)}
        assertEquals(BackupProblem.DAMAGED,problem.problem)
        assertTrue(CortexArchive.remove(folder));assertFalse(folder.exists())
        val other=ByteArrayOutputStream().also{out->key.seal(out).use{it.write("a chat backup".toByteArray())}}.toByteArray()
        assertEquals(BackupProblem.NOT_A_BACKUP,assertThrows(BackupException::class.java){CortexArchive.open(key,ByteArrayInputStream(other))}.problem)
    }
    @Test fun aTarThatStopsLeavesNoWholeFile(){
        put("a")
        assertThrows(IOException::class.java){CortexArchive.write(home.path,1,key,ByteArrayOutputStream(),{ProcessBuilder("sh","-c","printf half; exit 2").start()})}
    }
    @Test fun filesThatWereMissedOrStillChangingAreCounted(){
        val said="tar: ./a: Warning: Cannot open: Permission denied\ntar: ./b: file changed as we read it\ntar: ./c: File removed before we read it\n"
        val gaps=CortexArchive.write(home.path,1,key,ByteArrayOutputStream(),{ProcessBuilder("sh","-c","printf data; printf '$said' >&2; exit 1").start()})
        assertEquals(CortexArchive.Gaps(1,2),gaps)
        assertFalse("--warning=no-file-changed" in CortexArchive.tar(home.path,"-cf","-"))
    }
    @Test fun measurementDeadlineIncludesWaitingForStderrAndReapsChild(){
        lateinit var child:Process
        val began=System.nanoTime()
        assertThrows(IOException::class.java){
            CortexArchive.measure(home.path,{ProcessBuilder("sleep","4").start().also{child=it}},timeoutMs=100)
        }
        val elapsed=(System.nanoTime()-began)/1_000_000
        assertFalse("Timed out child remains alive",child.isAlive)
        assertTrue("Deadline was deferred: ${elapsed}ms",elapsed<2_000)
    }
    @Test fun aLargeHomeThatTakesLongerThanAFewSecondsIsStillMeasured(){
        assertTrue(CortexArchive.MEASURE_TIMEOUT_MS>=60_000)
        assertEquals(1024L,CortexArchive.measure(home.path,{ProcessBuilder("sh","-c","sleep 6; echo 'Total bytes written: 1024' >&2").start()}))
    }
    @Test fun whatTarSaysLastIsReadAlsoWhenItArrivesAfterItsEnd(){
        // The pipe looks empty, tar ends, and only then its last line is there.
        val process=object:Process(){
            @Volatile var ended=false
            val said=ByteArrayInputStream("Total bytes written: 1024\n".toByteArray())
            override fun getOutputStream()=ByteArrayOutputStream()
            override fun getInputStream()=ByteArrayInputStream(ByteArray(0))
            override fun getErrorStream()=object:java.io.InputStream(){
                private var looked=false
                override fun available()=if(!looked){looked=true;ended=true;0}else said.available()
                override fun read()=said.read()
            }
            override fun waitFor():Int{while(!ended)Thread.sleep(1);return 0}
            override fun waitFor(timeout:Long,unit:java.util.concurrent.TimeUnit)=waitFor()==0
            override fun exitValue()=if(ended)0 else throw IllegalThreadStateException()
            override fun isAlive()=!ended
            override fun destroy(){ended=true}
        }
        assertEquals(1024L,CortexArchive.measure(home.path,{process}))
    }
    @Test fun measurementRejectsFatalTarEvenWithTotals(){
        assertThrows(IOException::class.java){
            CortexArchive.measure(home.path,{ProcessBuilder("sh","-c","echo 'Total bytes written: 1024' >&2; exit 2").start()})
        }
    }
    @Test fun aRestoreNeverUsesAFolderThatIsThere(){
        val day=LocalDate.of(2026,12,25)
        assertEquals(listOf("restored-2026-12-25","restored-2026-12-25-2"),listOf(CortexArchive.newFolder(home,day).name,CortexArchive.newFolder(home,day).name))
    }
    @Test fun removingFollowsNoLink(){
        val kept=put("kept");val folder=File(root,"half").apply{mkdirs()}
        Files.createSymbolicLink(File(folder,"link").toPath(),home.toPath())
        assertTrue(CortexArchive.remove(folder));assertTrue(kept.isFile)
    }
}
