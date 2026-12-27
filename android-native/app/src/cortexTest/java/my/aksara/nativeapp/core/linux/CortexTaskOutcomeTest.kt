package my.aksara.nativeapp.core.linux

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import my.aksara.nativeapp.core.linux.CortexTaskOutcome.Deliverable

class CortexTaskOutcomeTest {
    private fun run(exit:Int=0,terminal:Boolean=true,answer:String="ok",engine:String="Completed",changes:Int=0,tools:Int=0,
        deliverable:Pair<Deliverable,Set<String>> =Deliverable.NONE_REQUESTED to emptySet())=
        CortexTaskOutcome.run(exit,terminal,3,answer,engine,changes,tools,deliverable)

    @Test fun aConversationSucceedsWithoutFilesEvenWhenTheScanWasIncomplete() {
        val d=CortexTaskOutcome.deliverable("hai, apa khabar?",emptyList(),emptyList(),0,scanComplete=false)
        val result=run(deliverable=d)
        assertEquals("Completed",result.status);assertEquals(Deliverable.NONE_REQUESTED,result.deliverable);assertTrue(result.settled)
    }
    @Test fun aNamedFormatThatWasNotSeenIsReportedWithoutStoppingTheQueue() {
        val prompt="Generate a CSV report"
        fun state(changed:List<String>,existing:List<String> =emptyList(),tools:Int=2,complete:Boolean=true)=
            CortexTaskOutcome.deliverable(prompt,changed,existing,tools,complete)
        assertEquals(Deliverable.OBSERVED,state(listOf("app/report.csv")).first)
        assertEquals(Deliverable.NOT_OBSERVED to setOf("csv"),state(listOf("app/main.py")))
        assertEquals(Deliverable.SCAN_INCOMPLETE,state(emptyList(),complete=false).first)
        assertEquals(Deliverable.EXISTING_UNCHANGED,state(emptyList(),listOf("app/old.csv")).first)
        assertEquals(Deliverable.NO_FILE_CREATED,state(emptyList(),tools=0).first)
        for(d in listOf(state(listOf("app/main.py")),state(emptyList(),complete=false),state(emptyList(),tools=0))){
            val result=run(deliverable=d)
            assertEquals("Completed",result.status);assertTrue(result.settled);assertEquals(setOf("csv"),result.unseen)
        }
        assertTrue(run(deliverable=state(listOf("app/report.csv"))).unseen.isEmpty())
        // The format is only the input here, whatever language or negation says so.
        for(p in listOf("Create a script that reads data.csv","Buat skrip Python yang baca fail CSV, jangan hasilkan CSV"))
            assertTrue(p,run(deliverable=CortexTaskOutcome.deliverable(p,listOf("app/read.py"),emptyList(),2,true)).settled)
    }
    @Test fun failuresInterruptionsAndUnsettledRunsStayHonest() {
        assertEquals("Failed",run(exit=1,engine="Failed").status)
        assertEquals("Interrupted",run(exit=130,engine="Interrupted").status)
        assertEquals("Outcome Unknown",run(exit=70,terminal=false,engine="Unsupported or Incomplete Stream").status)
        assertEquals("Partial / Unverified",run(answer="").status)
        // A read-only task may finish its tool calls without a closing sentence or a changed file.
        assertTrue(run(answer="",tools=1).settled)
        assertFalse(run(exit=1,engine="Failed").settled)
    }

    private fun entry(path:String,dir:Boolean=false,bytes:Long=5,modified:Long=10)=
        CortexPreviewRuntime.StorageEntry(path.substringAfterLast('/'),path,dir,bytes,modified)
    private fun tree(vararg files:CortexPreviewRuntime.StorageEntry):suspend (String)->CortexPreviewRuntime.StorageListing={folder->
        val prefix=if(folder.isEmpty())"" else "$folder/"
        val below=files.filter{it.relative.startsWith(prefix)}
        CortexPreviewRuntime.StorageListing(below.filter{'/' !in it.relative.removePrefix(prefix)}+
            below.map{it.relative.removePrefix(prefix)}.filter{'/' in it}.map{it.substringBefore('/')}.distinct().map{entry(prefix+it,true)},false)
    }
    private fun snapshot(vararg files:CortexPreviewRuntime.StorageEntry,start:String="")=runBlocking{CortexArtifacts.walk(start,{0L},tree(*files))}

    @Test fun newAndModifiedFilesAreToldApartAndUntouchedOnesAreNotListed() {
        val before=snapshot(entry("app/a.py"),entry("app/data.db"))
        val after=snapshot(entry("app/a.py"),entry("app/data.db",bytes=9),entry("app/out/new.csv",modified=30))
        val changes=CortexArtifacts.changes(before,after,20)
        assertEquals(listOf("app/out/new.csv" to CortexArtifact.Change.NEW,"app/data.db" to CortexArtifact.Change.MODIFIED),changes.map{it.entry.relative to it.change})
    }
    @Test fun anIncompleteEarlierScanDoesNotHideOrInventNewFiles() {
        val before=CortexArtifacts.Snapshot(emptyMap(),true,setOf(""))
        val after=snapshot(entry("big/old.py",modified=5),entry("big/made.py",modified=50))
        assertEquals(listOf("big/made.py" to CortexArtifact.Change.CHANGED),CortexArtifacts.changes(before,after,20).map{it.entry.relative to it.change})
    }
    @Test fun dependenciesAndVirtualEnvironmentsAreNotScanned() {
        val seen=snapshot(entry("app/main.js"),entry("app/node_modules/x/i.js"),entry("env/pyvenv.cfg"),entry("env/bin/python"))
        assertEquals(setOf("app/main.js"),seen.entries.keys);assertFalse(seen.partial)
    }
    @Test fun aProjectBeyondFortyEightFoldersIsStillFound() {
        val files=(1..120).map{entry("lib/d$it/f.txt")}+entry("zz-project/report.html")
        val seen=snapshot(*files.toTypedArray())
        assertFalse(seen.partial);assertTrue("zz-project/report.html" in seen.entries)
    }
    @Test fun theProjectComesFromTheTaskNotFromUnrelatedFolders() {
        val files=arrayOf(entry("aksara-local-analytics/server.py"),entry("aksara-local-analytics/data/app.db"),entry("other/x.txt"))
        val state=snapshot(*files)
        // Only read during the task: an existing project with no changes.
        val project=CortexArtifacts.project(state,state,emptyList(),listOf("/home/aksara-local-analytics/server.py","/home/aksara-local-analytics","/etc/hosts"))
        assertEquals(CortexTaskProject("aksara-local-analytics",true),project)
        assertEquals(2,CortexArtifacts.within(state,project).size)
        assertNull(CortexArtifacts.project(state,state,emptyList(),emptyList()))
        val made=snapshot(*files,entry("fresh/main.c",modified=40))
        assertEquals(CortexTaskProject("fresh",false),CortexArtifacts.project(state,made,CortexArtifacts.changes(state,made,20),emptyList()))
    }
    @Test fun engineStateAndCredentialsAreHiddenButProjectDatabasesAreNot() {
        for(name in listOf(".local","auth.json","id_rsa",".git"))assertTrue(name,CortexPreviewRuntime.privateStorageName(name))
        for(name in listOf("app.db","analytics.sqlite","server.log","config.yaml","config.yml","hosts.yml","backups"))assertFalse(name,CortexPreviewRuntime.privateStorageName(name))
    }

    @Test fun activityComesFromTheToolEventItself() {
        assertEquals(CortexActivityKind.COMPILE,CortexActivityKind.of("bash","cd app && CXX=g++ make -j8"))
        assertEquals(CortexActivityKind.TEST,CortexActivityKind.of("bash","timeout 60 python3 -m pytest -q"))
        assertEquals(CortexActivityKind.TEST,CortexActivityKind.of("terminal","npm run test"))
        assertEquals(CortexActivityKind.INSPECT,CortexActivityKind.of("bash","ls -la /home"))
        assertEquals(CortexActivityKind.VERIFY,CortexActivityKind.of("bash","sha256sum out.bin"))
        assertEquals(CortexActivityKind.PROGRAM,CortexActivityKind.of("bash","./start.sh"))
        assertEquals(CortexActivityKind.COMMAND,CortexActivityKind.of("bash"))
        assertEquals(CortexActivityKind.READ,CortexActivityKind.of("read"))
        assertEquals(CortexActivityKind.TOOL,CortexActivityKind.of("something_new"))
    }
    @Test fun oneToolCallIsOneRecordWithItsRawEvidence() {
        fun event(state:String,command:String="",exit:Int?=null,output:String="")=
            CortexToolRecord("bash",state,command,exit,output,CortexActivityKind.of("bash",command))
        var records=emptyList<CortexToolRecord>()
        for(e in listOf(event("running"),event("running","make"),event("completed",exit=2,output="error: x"),event("running","ls")))
            records=CortexTaskActivity.record(records,e)
        assertEquals(2,records.size)
        assertEquals("make",records[0].command);assertEquals(2,records[0].exit);assertTrue(records[0].failed);assertEquals(CortexActivityKind.COMPILE,records[0].kind)
        assertTrue(records[1].open);assertFalse(records[1].failed)
        assertEquals(listOf(CortexActivityKind.COMPILE to 1,CortexActivityKind.INSPECT to 1),CortexTaskActivity.steps(records))
    }
    @Test fun twoCallsOfOneToolStayApartByTheirIds() {
        fun event(id:String,state:String,command:String="",output:String="")=requireNotNull(CortexNativeAgentEngine.parse("opencode",JSONObject().put("type","tool_use").put("sessionID","ses_a")
            .put("part",JSONObject().put("tool","shell").put("callID",id).put("state",JSONObject().put("status",state).put("input",JSONObject().put("command",command)).put("output",output))).toString())?.record)
        val records=listOf(event("a","running","make"),event("b","running","ls"),event("a","completed","make","built"),event("b","completed","ls","files"))
            .fold(emptyList<CortexToolRecord>()){all,e->CortexTaskActivity.record(all,e)}
        assertEquals(listOf("make" to "built","ls" to "files"),records.map{it.command to it.output})
    }
    @Test fun pathsComeFromStructuredInput() {
        val input=JSONObject().put("filePath","/home/app/a.py").put("command","cd /home/app && python3 a.py; cat /etc/passwd")
        assertEquals(listOf("/home/app/a.py","/home/app"),CortexTaskActivity.paths(input))
        assertTrue(CortexTaskActivity.paths(null).isEmpty())
    }
}
