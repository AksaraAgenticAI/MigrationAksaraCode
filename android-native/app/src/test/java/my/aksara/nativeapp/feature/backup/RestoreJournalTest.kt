package my.aksara.nativeapp.feature.backup

import java.io.File
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.util.concurrent.TimeUnit
import javax.crypto.spec.SecretKeySpec
import my.aksara.nativeapp.core.storage.ArchiveCipher
import my.aksara.nativeapp.core.storage.AesGcmArchiveCipher
import org.junit.Assert.*
import org.junit.Test

/** Production journal and backup stream encryption, real files, and separate
 * JVMs terminated without finally/shutdown hooks. This is not Android Keystore
 * or device evidence; the key below is exclusively a synthetic test fixture. */
internal object RestoreCrashFixture {
    val ids=setOf("sessions","context","drafts","writing","voice","wallpaper","absent","empty")
    private val key=SecretKeySpec(ByteArray(32){(it+31).toByte()},"AES")
    val cipher=AesGcmArchiveCipher{key}
    fun targets(home:File)=ids.associateWith{File(home,it)}
    fun journal(home:File,point:(String)->Unit={})=RestoreJournal(File(home,"journal"),targets(home),cipher,
        {directory->FileChannel.open(directory.toPath(),StandardOpenOption.READ).use{it.force(true)}},point)
    fun initialize(home:File) {
        for(id in listOf("sessions","writing","voice"))File(home,id).mkdirs()
        File(home,"sessions/manifest.enc").writeBytes(ByteArray(65539){it.toByte()})
        File(home,"sessions/segment.enc").writeBytes(ByteArray(131073){(it*7).toByte()})
        File(home,"writing/old.json").writeText("old writing, including an unreadable legacy draft")
        File(home,"voice/old.m4a").writeBytes(ByteArray(100003){(it+3).toByte()})
        File(home,"context").writeText("old memory")
        File(home,"drafts").writeText("old pending drafts")
        File(home,"wallpaper").writeText("old wallpaper")
        File(home,"empty").mkdirs()
        File(home,"settings").writeText("old settings")
    }
    fun mutate(home:File,after:(String)->Unit={}) {
        for(id in ids.sorted()) {
            val file=File(home,id)
            file.deleteRecursively()
            file.writeText("new $id")
            after("mutated:$id")
        }
        File(home,"settings").writeText("new settings")
        after("mutated:settings")
    }
    fun snapshot(home:File):Map<String,List<Byte>> = buildMap {
        for(id in ids+"settings") {
            val target=File(home,id)
            if(target.isDirectory)target.walkTopDown().forEach{
                put(it.relativeTo(home).invariantSeparatorsPath+if(it.isDirectory)"/" else "",if(it.isFile)it.readBytes().toList() else emptyList())
            } else if(target.exists())put(id,target.readBytes().toList())
        }
    }
    fun restoreSettings(home:File,bytes:ByteArray) {
        val json=org.json.JSONObject(String(bytes,Charsets.UTF_8))
        File(home,"settings").writeText(json.getString("old"))
    }
}

/** Invoked by the parent tests in a fresh process. */
object RestoreJournalCrashDriver {
    @JvmStatic fun main(args:Array<String>) {
        val home=File(args[0]);val mode=args[1];val stop=args[2]
        val halt:(String)->Unit={if(it==stop)Runtime.getRuntime().halt(73)}
        val journal=RestoreCrashFixture.journal(home,halt)
        journal.lock().use {
            if(mode=="rollback")journal.rollback{RestoreCrashFixture.restoreSettings(home,it)}
            else {
                journal.prepare(RestoreCrashFixture.ids,"{\"old\":\"old settings\"}".toByteArray())
                RestoreCrashFixture.mutate(home,halt)
                journal.finish()
            }
        }
    }
}

class RestoreJournalTest {
    private fun fixture(block:(File)->Unit) {
        val home=Files.createTempDirectory("restore-crash-test").toFile()
        try{RestoreCrashFixture.initialize(home);block(home)}finally{home.deleteRecursively()}
    }
    private fun child(home:File,mode:String,point:String) {
        val java=File(System.getProperty("java.home"),"bin/java").absolutePath
        // Gradle workers use an isolated test classloader; java.class.path alone
        // can name only gradle-worker.jar. Include actual class code locations.
        val classpath=(listOf(RestoreJournalCrashDriver::class.java,RestoreJournal::class.java,BackupKey::class.java,
            ArchiveCipher::class.java,kotlin.Unit::class.java,org.json.JSONObject::class.java).map{
            File(requireNotNull(it.protectionDomain?.codeSource?.location).toURI()).absolutePath
        }+System.getProperty("java.class.path").orEmpty().split(File.pathSeparator)).distinct().joinToString(File.pathSeparator)
        val log=File(home,"child-output")
        val process=ProcessBuilder(java,"-cp",classpath,RestoreJournalCrashDriver::class.java.name,
            home.absolutePath,mode,point).redirectErrorStream(true).redirectOutput(log).start()
        try {
            assertTrue("Child stalled at $point",process.waitFor(30,TimeUnit.SECONDS))
            assertEquals(log.readText(),73,process.exitValue())
        }finally{if(process.isAlive)process.destroyForcibly()}
    }
    @Test fun deathAfterEveryCanonicalWriteRestoresTheExactOldGeneration() {
        for(point in listOf("armed","canonical-synced")+(RestoreCrashFixture.ids+"settings").sorted().map{"mutated:$it"})fixture{home->
            val old=RestoreCrashFixture.snapshot(home)
            child(home,"commit",point)
            val journal=RestoreCrashFixture.journal(home)
            assertTrue(journal.pending)
            journal.lock().use{journal.rollback{RestoreCrashFixture.restoreSettings(home,it)}}
            assertFalse(journal.pending)
            assertEquals("restart after $point",old,RestoreCrashFixture.snapshot(home))
        }
    }
    @Test fun deathDuringRecoveryCanBeRetriedFromANewProcess() {
        for(point in listOf("verified","restored:absent","restored:context","restored:sessions","restore:voice:old.m4a","settings-restored"))fixture{home->
            val old=RestoreCrashFixture.snapshot(home)
            child(home,"commit","mutated:settings")
            child(home,"rollback",point)
            val journal=RestoreCrashFixture.journal(home)
            journal.lock().use{journal.rollback{RestoreCrashFixture.restoreSettings(home,it)}}
            assertEquals("recovery retry at $point",old,RestoreCrashFixture.snapshot(home))
        }
    }
    private fun contents(folder:File)=folder.walkTopDown().filter{it.isFile}.associate{it.relativeTo(folder).path to it.readBytes().toList()}
    @Test fun aRecoverySetAsideOpensNoMixedDataAndLosesNothing() {
        for(readable in listOf(true,false))fixture{home->
            child(home,"commit","mutated:sessions")
            val active=File(home,"journal/active")
            if(!readable)File(active,"manifest.enc").writeText("unreadable")
            val undo=contents(active)
            val targets=RestoreCrashFixture.targets(home)
            val present=RestoreCrashFixture.ids.filter{targets.getValue(it).exists()}
            val before=present.associateWith{id->targets.getValue(id).let{if(it.isFile)it.readBytes().toList() else contents(it)}}
            val journal=RestoreCrashFixture.journal(home)
            var settings=0
            val kept=journal.lock().use{journal.setAside{settings++}}
            assertFalse(journal.pending);assertEquals(if(readable)1 else 0,settings)
            assertTrue("no half-restored store is left to open",RestoreCrashFixture.ids.none{targets.getValue(it).exists()})
            assertEquals(undo,contents(File(kept,"journal")))
            assertEquals(before,present.associateWith{id->File(kept,id).let{if(it.isFile)it.readBytes().toList() else contents(it)}})
            // The next restore works, and its cleanup leaves the copy alone.
            val copy=contents(kept)
            journal.lock().use{journal.prepare(RestoreCrashFixture.ids,"{}".toByteArray());journal.finish()}
            assertEquals(copy,contents(kept))
        }
    }
    @Test fun durableSuccessNeverRollsBackOnRestart()=fixture{home->
        child(home,"commit","retired")
        val committed=RestoreCrashFixture.snapshot(home)
        val journal=RestoreCrashFixture.journal(home)
        assertFalse(journal.pending)
        journal.rollback{fail("completed transaction must not restore settings")}
        assertEquals(committed,RestoreCrashFixture.snapshot(home))
        assertFalse(File(home,"journal/completed").exists())
    }
    @Test fun interruptedPreparationNeverTouchesCanonicalFiles()=fixture{home->
        val old=RestoreCrashFixture.snapshot(home)
        child(home,"commit","snapshot:context:")
        val journal=RestoreCrashFixture.journal(home)
        assertFalse(journal.pending)
        journal.rollback{fail("not armed")}
        assertEquals(old,RestoreCrashFixture.snapshot(home))
        assertFalse(File(home,"journal/preparing").exists())
    }
    @Test fun unreadableUndoPayloadFailsBeforeAnyRecoveryMutationAndIsRetained()=fixture{home->
        child(home,"commit","mutated:settings")
        val mixed=RestoreCrashFixture.snapshot(home)
        val sealed=File(home,"journal/active").listFiles()!!.first{it.extension=="sealed"}
        val bytes=sealed.readBytes();bytes[bytes.lastIndex]=(bytes.last().toInt() xor 1).toByte();sealed.writeBytes(bytes)
        val journal=RestoreCrashFixture.journal(home)
        assertThrows(BackupException::class.java){journal.rollback{RestoreCrashFixture.restoreSettings(home,it)}}
        assertTrue(journal.pending)
        assertEquals(mixed,RestoreCrashFixture.snapshot(home))
    }
    @Test fun onlySelectedTargetsAreUndoneAndNoPlaintextOrRawKeysArePersisted()=fixture{home->
        val journal=RestoreCrashFixture.journal(home)
        journal.prepare(setOf("context"),"{}".toByteArray())
        File(home,"context").writeText("new memory")
        File(home,"wallpaper").writeText("an unrelated new choice")
        File(home,"journal/active").listFiles()!!.forEach{file->
            assertFalse(file.readBytes().toString(Charsets.ISO_8859_1).contains("old memory"))
            assertFalse(file.name.contains("context"))
        }
        journal.rollback{}
        assertEquals("old memory",File(home,"context").readText())
        assertEquals("an unrelated new choice",File(home,"wallpaper").readText())
    }
    @Test fun frameworkSandboxAliasDoesNotWeakenNestedLinkRejection()=fixture{home->
        val physical=File(home,"physical").apply{mkdirs()}
        val alias=File(home,"framework-alias")
        Files.createSymbolicLink(alias.toPath(),physical.toPath())
        val privateDir=File(physical,"private").apply{mkdirs()}
        val target=File(privateDir,"canonical").apply{mkdirs();File(this,"original").writeText("original")}
        val saved=File(home,"outside").apply{writeText("outside")}
        val anchored=restoreSandboxPath(alias,File(alias,"private/canonical"))
        assertEquals(target.absoluteFile,anchored)
        assertThrows(IllegalArgumentException::class.java){
            restoreSandboxPath(alias,saved)
        }
        fun journal()=RestoreJournal(File(home,"alias-journal"),mapOf("data" to anchored),RestoreCrashFixture.cipher,
            {dir->FileChannel.open(dir.toPath(),StandardOpenOption.READ).use{it.force(true)}})
        val link=File(target,"nested-link")
        Files.createSymbolicLink(link.toPath(),saved.toPath())
        val rejected=journal()
        assertThrows(IllegalArgumentException::class.java){rejected.prepare(setOf("data"),"{}".toByteArray())}
        assertFalse(rejected.pending);assertEquals("outside",saved.readText())
        Files.delete(link.toPath())
        val transaction=journal()
        transaction.prepare(setOf("data"),"{}".toByteArray())
        File(target,"original").writeText("changed")
        // Even an in-sandbox link is rejected during recovery, before any canonical write.
        Files.createSymbolicLink(link.toPath(),File(target,"original").toPath())
        assertThrows(IllegalArgumentException::class.java){transaction.rollback{fail("linked target must not mutate")}}
        assertTrue(transaction.pending);assertEquals("changed",File(target,"original").readText())
        Files.delete(link.toPath())
        transaction.rollback{}
        assertFalse(transaction.pending);assertEquals("original",File(target,"original").readText())
        assertEquals("outside",saved.readText())
    }
    @Test fun snapshotDurabilityFailureCannotArmOrMutateCanonicalData()=fixture{home->
        val old=RestoreCrashFixture.snapshot(home)
        val journal=RestoreJournal(File(home,"journal"),RestoreCrashFixture.targets(home),RestoreCrashFixture.cipher,
            {throw java.io.IOException("synthetic full disk")})
        assertThrows(java.io.IOException::class.java){journal.prepare(RestoreCrashFixture.ids,"{}".toByteArray())}
        assertFalse(journal.pending)
        journal.rollback{fail("preparation was not armed")}
        assertEquals(old,RestoreCrashFixture.snapshot(home))
    }
    @Test fun failedRetirementSyncKeepsTheUndoGenerationAvailable()=fixture{home->
        val old=RestoreCrashFixture.snapshot(home)
        var fail=false
        val root=File(home,"journal")
        val journal=RestoreJournal(root,RestoreCrashFixture.targets(home),RestoreCrashFixture.cipher,{directory->
            if(fail&&directory==root)throw java.io.IOException("synthetic sync failure")
            FileChannel.open(directory.toPath(),StandardOpenOption.READ).use{it.force(true)}
        })
        journal.prepare(RestoreCrashFixture.ids,"{\"old\":\"old settings\"}".toByteArray())
        RestoreCrashFixture.mutate(home)
        fail=true
        assertThrows(java.io.IOException::class.java){journal.finish()}
        assertTrue(journal.pending)
        fail=false
        journal.rollback{RestoreCrashFixture.restoreSettings(home,it)}
        assertEquals(old,RestoreCrashFixture.snapshot(home))
    }
}
