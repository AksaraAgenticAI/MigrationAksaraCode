package my.aksara.nativeapp.core.linux

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class CortexPackageDatabaseTest {
    private val name="coreutils-from-uutils"
    private val stanza=org.cortex.terminal.runtime.AptConfigurator.UUTILS_STAND_IN.trim()
    private fun root(record:String=stanza,list:String?="",manifest:String?=null):File {
        val root=Files.createTempDirectory("cortex-dpkg").toFile()
        val info=File(root,"var/lib/dpkg/info").apply{mkdirs()}
        File(root,"var/lib/dpkg/status").writeText(record+"\n\n")
        list?.let{File(info,"$name.list").writeText(it)}
        manifest?.let{File(info,"$name.md5sums").writeText(it)}
        return root
    }
    private fun manifest(root:File)=File(root,"var/lib/dpkg/info/$name.md5sums")

    @Test fun anInstalledStandInGetsTheEmptyManifestDpkgWritesForAFilelessPackage() {
        val root=root()
        assertEquals(CortexPackageDatabase.Result.REGISTERED,CortexPackageDatabase.completeStandIn(root))
        assertEquals(0L,manifest(root).length())
        assertEquals(CortexPackageDatabase.Result.COMPLETE,CortexPackageDatabase.completeStandIn(root))
        val dpkg=File("/usr/bin/dpkg").takeIf{it.canExecute()}
        if(dpkg!=null){
            val audit=ProcessBuilder(dpkg.path,"--admindir="+File(root,"var/lib/dpkg").path,"--audit").redirectErrorStream(true).start()
            val output=audit.inputStream.bufferedReader().readText()
            audit.waitFor();assertEquals("",output)
        }
        root.deleteRecursively()
    }
    @Test fun nothingIsWrittenForAnotherPackageOrOneThatOwnsFiles() {
        for(root in listOf(root(stanza.replace(Regex("(?m)^Version: .*$"),"Version: 9.9-real")),root(list="/.\n/usr/bin/ls\n"),root(list=null))){
            assertEquals(CortexPackageDatabase.Result.NOT_APPLICABLE,CortexPackageDatabase.completeStandIn(root))
            assertFalse(manifest(root).exists());root.deleteRecursively()
        }
    }
    @Test fun anExistingManifestIsNeverReplaced() {
        val root=root(manifest="kept")
        CortexPackageDatabase.completeStandIn(root)
        assertEquals("kept",manifest(root).readText());root.deleteRecursively()
    }
}
