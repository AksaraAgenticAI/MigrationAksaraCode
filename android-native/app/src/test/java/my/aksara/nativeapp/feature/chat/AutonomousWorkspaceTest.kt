package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.zip.ZipFile

class AutonomousWorkspaceTest {
    @Test fun contentThatWasCutOffIsNeverSavedAsAFinishedFile(){
        val done=my.aksara.nativeapp.core.network.ChatEvent.Done("print(1)","groq",emptyList())
        assertSame(done,DeepResearchEngine.whole(done))
        assertTrue(runCatching{DeepResearchEngine.whole(done.copy(partial=true))}.exceptionOrNull() is java.io.IOException)
    }
    @Test fun persistentExecutionRequiresExactRouteAndDoesNotAutoResumeOwnedCredentials(){
        val adaptive="adaptive:"+"a".repeat(64)
        val owned="adaptive-owned:"+"b".repeat(64)
        val personal="personal:"+"c".repeat(64)
        assertTrue(AutonomousWorkspace.routeMatches(adaptive,adaptive))
        assertTrue(AutonomousWorkspace.routeMatches(personal,personal))
        assertFalse(AutonomousWorkspace.routeMatches(personal,adaptive))
        assertFalse(AutonomousWorkspace.routeMatches("",adaptive))
        assertFalse(AutonomousWorkspace.routeMatches(owned,"adaptive-owned:"+"d".repeat(64)))
        assertTrue(AutonomousWorkspace.automaticRoute(adaptive))
        assertFalse(AutonomousWorkspace.automaticRoute(owned))
        assertFalse(AutonomousWorkspace.automaticRoute(personal))
    }
    @Test fun taskInferencePinsFirstVerifiedModelAndRejectsMismatch()=kotlinx.coroutines.runBlocking{
        val route=my.aksara.nativeapp.core.network.TaskInferenceRoute("groq","openai/gpt-oss-120b")
        val stored=mutableListOf<my.aksara.nativeapp.core.network.TaskInferenceRoute>()
        val binding=my.aksara.nativeapp.core.network.TaskInferenceBinding(null,{stored.add(it)})
        fun answer(model:String=route.model)=my.aksara.nativeapp.core.network.ChatEvent.Done("done",route.provider,emptyList(),model=model,adaptiveTaskRouteVerified=true)
        binding.query(org.json.JSONObject()){request->
            assertTrue(request.optBoolean("adaptiveTaskInference"))
            assertFalse(request.has("adaptiveTaskRoute"))
            answer()
        }
        assertEquals(listOf(route),stored)
        binding.query(org.json.JSONObject()){request->
            assertEquals(route,my.aksara.nativeapp.core.network.TaskInferenceRoute.decode(request.getJSONObject("adaptiveTaskRoute")))
            answer()
        }
        assertTrue(runCatching{binding.query(org.json.JSONObject()){answer("another-model")}}.isFailure)
        assertEquals(listOf(route),stored)
    }
    @Test fun aProjectLeavesOnlyThePaidMainProviderAndRecordsTheModelThatTakesOver()=kotlinx.coroutines.runBlocking{
        val ilmu=my.aksara.nativeapp.core.network.TaskInferenceRoute("ilmu","ilmu-glm-5.3-flash")
        val groq=my.aksara.nativeapp.core.network.TaskInferenceRoute("groq","openai/gpt-oss-120b")
        val nara=my.aksara.nativeapp.core.network.TaskInferenceRoute("nararouter","x")
        val task=mutableListOf<my.aksara.nativeapp.core.network.TaskInferenceRoute>();val step=mutableListOf<my.aksara.nativeapp.core.network.TaskInferenceRoute>();val sibling=mutableListOf<my.aksara.nativeapp.core.network.TaskInferenceRoute>()
        val outer=my.aksara.nativeapp.core.network.TaskInferenceBinding(null,{task.add(it)})
        val inner=my.aksara.nativeapp.core.network.TaskInferenceBinding(null,{step.add(it)},outer)
        val other=my.aksara.nativeapp.core.network.TaskInferenceBinding(null,{sibling.add(it)},outer)
        fun done(route:my.aksara.nativeapp.core.network.TaskInferenceRoute)=my.aksara.nativeapp.core.network.ChatEvent.Done("done",route.provider,emptyList(),model=route.model,adaptiveTaskRouteVerified=true)
        inner.query(org.json.JSONObject()){done(ilmu)};other.query(org.json.JSONObject()){done(ilmu)}
        val claw=ilmu.copy(model="ilmu-nemo-nano")
        assertTrue("the plan takes over when the credit is empty",ilmu.mayBecome(claw)&&claw.mayBecome(groq));assertFalse("and never gives back",claw.mayBecome(ilmu)||groq.mayBecome(claw))
        assertTrue(ilmu.request().getBoolean("planTakeover"));assertFalse(groq.request().has("planTakeover"))
        assertTrue("another ILMU model is not a takeover",runCatching{inner.query(org.json.JSONObject()){done(ilmu.copy(model="ilmu-mini-v3.3"))}}.isFailure)
        inner.query(org.json.JSONObject()){request->
            assertEquals(ilmu,my.aksara.nativeapp.core.network.TaskInferenceRoute.decode(request.getJSONObject("adaptiveTaskRoute")));done(groq)
        }
        assertEquals(listOf(ilmu,groq),step);assertEquals(listOf(ilmu,groq),task)
        // Every other part of the project follows, and it neither changes again nor goes back.
        other.query(org.json.JSONObject()){request->
            assertEquals(groq,my.aksara.nativeapp.core.network.TaskInferenceRoute.decode(request.getJSONObject("adaptiveTaskRoute")));done(groq)
        }
        assertEquals(listOf(ilmu,groq),sibling)
        for(wrong in listOf(nara,ilmu))assertTrue(runCatching{inner.query(org.json.JSONObject()){done(wrong)}}.isFailure)
        assertEquals(listOf(ilmu,groq),step)
    }
    @Test fun nestedProjectKeepsTheSameVerifiedModel()=kotlinx.coroutines.runBlocking{
        val route=my.aksara.nativeapp.core.network.TaskInferenceRoute("groq","openai/gpt-oss-120b")
        val parent=mutableListOf<my.aksara.nativeapp.core.network.TaskInferenceRoute>()
        val project=mutableListOf<my.aksara.nativeapp.core.network.TaskInferenceRoute>()
        val outer=my.aksara.nativeapp.core.network.TaskInferenceBinding(null,{parent.add(it)})
        val inner=my.aksara.nativeapp.core.network.TaskInferenceBinding(null,{project.add(it)},outer)
        fun done()=my.aksara.nativeapp.core.network.ChatEvent.Done("done",route.provider,emptyList(),model=route.model,adaptiveTaskRouteVerified=true)
        inner.query(org.json.JSONObject()){done()}
        assertEquals(listOf(route),parent)
        assertEquals(listOf(route),project)
        outer.query(org.json.JSONObject()){request->
            assertEquals(route,my.aksara.nativeapp.core.network.TaskInferenceRoute.decode(request.getJSONObject("adaptiveTaskRoute")))
            done()
        }
        val restored=my.aksara.nativeapp.core.network.TaskInferenceBinding(null,{project.add(it)},outer)
        restored.query(org.json.JSONObject()){request->
            assertEquals(route,my.aksara.nativeapp.core.network.TaskInferenceRoute.decode(request.getJSONObject("adaptiveTaskRoute")))
            done()
        }
        assertEquals(listOf(route,route),project)
        assertEquals(listOf(route),parent)
    }
    @Test fun siblingTasksSerializeInitialProviderSelection()=kotlinx.coroutines.runBlocking{
        val route=my.aksara.nativeapp.core.network.TaskInferenceRoute("groq","openai/gpt-oss-120b")
        val stored=mutableListOf<my.aksara.nativeapp.core.network.TaskInferenceRoute>()
        val parent=my.aksara.nativeapp.core.network.TaskInferenceBinding(null,{stored.add(it)})
        val one=my.aksara.nativeapp.core.network.TaskInferenceBinding(null,{},parent)
        val two=my.aksara.nativeapp.core.network.TaskInferenceBinding(null,{},parent)
        val release=CompletableDeferred<Unit>()
        fun done()=my.aksara.nativeapp.core.network.ChatEvent.Done("done",route.provider,emptyList(),model=route.model,adaptiveTaskRouteVerified=true)
        val first=async(start=CoroutineStart.UNDISPATCHED){one.query(org.json.JSONObject()){request->
            assertFalse(request.has("adaptiveTaskRoute"));release.await();done()
        }}
        val second=async(start=CoroutineStart.UNDISPATCHED){two.query(org.json.JSONObject()){request->
            assertEquals(route,my.aksara.nativeapp.core.network.TaskInferenceRoute.decode(request.getJSONObject("adaptiveTaskRoute")))
            done()
        }}
        try{assertFalse(second.isCompleted)}finally{release.complete(Unit)}
        first.await();second.await()
        assertEquals(listOf(route),stored)
    }
    private fun step(id:String,depends:List<String> = emptyList())=
        AutonomousWorkspace.Step(id,AutonomousWorkspace.Operation.REPORT,"Task "+id,depends)

    @Test fun ownedResumeRequiresDurableDispatchJournalAndVerifiedDependencies(){
        val plan=AutonomousWorkspace.Plan("Paid project",listOf(step("a"),step("b",listOf("a")),step("c",listOf("b"))))
        val rows=org.json.JSONObject()
        val verify:(org.json.JSONObject)->Boolean={it.optString("artifactId")=="verified"}
        assertFalse(AutonomousWorkspace.ownedCheckpointSafe(null,rows,1,verify))
        assertFalse(AutonomousWorkspace.ownedCheckpointSafe(plan,rows,0,verify))
        assertTrue(AutonomousWorkspace.ownedCheckpointSafe(plan,rows,1,verify))
        rows.put("a",org.json.JSONObject().put("dispatchState","unknown"))
        assertFalse(AutonomousWorkspace.ownedCheckpointSafe(plan,rows,1,verify))
        rows.put("a",org.json.JSONObject().put("artifactId","verified"))
        assertTrue(AutonomousWorkspace.ownedCheckpointSafe(plan,rows,1,verify))
        rows.put("c",org.json.JSONObject().put("artifactId","verified"))
        assertFalse(AutonomousWorkspace.ownedCheckpointSafe(plan,rows,1,verify))
        rows.remove("c")
        rows.put("b",org.json.JSONObject().put("artifactId","verified").put("fullEvidence",false))
        assertFalse(AutonomousWorkspace.ownedCheckpointSafe(plan,rows,1,verify))
    }

    @Test fun dependencyOrderAndValidation(){
        val steps=listOf(step("finish",listOf("a","b")),step("a"),step("b",listOf("a")))
        val plan=AutonomousWorkspace.Plan("Project",steps)
        assertEquals(listOf("a"),AutonomousWorkspace.ready(plan.steps,emptySet()).map{it.id})
        assertEquals(listOf("b"),AutonomousWorkspace.ready(plan.steps,setOf("a")).map{it.id})
        assertEquals(listOf("finish"),AutonomousWorkspace.ready(plan.steps,setOf("a","b")).map{it.id})
        assertEquals(plan,AutonomousWorkspace.decode(plan.encode().toString()))
        assertTrue(runCatching{AutonomousWorkspace.Plan("cycle",listOf(step("a",listOf("b")),step("b",listOf("a"))))}.isFailure)
        assertTrue(runCatching{AutonomousWorkspace.Plan("missing",listOf(step("a",listOf("missing"))))}.isFailure)
        assertTrue(runCatching{AutonomousWorkspace.Plan("duplicate",listOf(step("a"),step("a")))}.isFailure)
        assertTrue(runCatching{step("../escape")}.isFailure)
        assertTrue(runCatching{AutonomousWorkspace.decode("""{"title":"x","steps":[{"id":"s1","operation":"SHELL","objective":"x"}]}""")}.isFailure)
        assertTrue(runCatching{AutonomousWorkspace.decode("""{"title":"x","steps":[{"id":"s1","operation":"REPORT","objective":"x","command":"rm"}]}""")}.isFailure)
    }

    @Test fun nativeSerializersProduceExpectedParts(){
        val dir=java.nio.file.Files.createTempDirectory("aksara-formats").toFile()
        try{
            val data="""{"rows":[["Item","Value"],["=formula",12],["x",true]]}"""
            val csv=File(dir,"data.csv")
            AutonomousExtraFormats.write(AutonomousCore.Kind.CSV,data,csv)
            assertTrue(csv.readText().contains("'=formula"))
            val xlsx=File(dir,"data.xlsx")
            AutonomousExtraFormats.write(AutonomousCore.Kind.XLSX,data,xlsx)
            ZipFile(xlsx).use{z->
                assertNotNull(z.getEntry("xl/workbook.xml"))
                val sheet=z.getInputStream(z.getEntry("xl/worksheets/sheet1.xml")).bufferedReader().use{it.readText()}
                assertTrue(sheet.contains("<v>12</v>"))
                assertTrue(sheet.contains("inlineStr"))
                assertFalse(sheet.contains("<f>"))
            }
            val pptx=File(dir,"slides.pptx")
            AutonomousExtraFormats.write(AutonomousCore.Kind.PPTX,"""{"slides":[{"title":"Neuron","bullets":["Signal"]},{"title":"Orbit","bullets":[]}]}""",pptx)
            ZipFile(pptx).use{z->
                assertNotNull(z.getEntry("ppt/presentation.xml"))
                assertNotNull(z.getEntry("ppt/slides/slide2.xml"))
                assertNotNull(z.getEntry("ppt/slideLayouts/slideLayout1.xml"))
                assertNotNull(z.getEntry("ppt/theme/theme1.xml"))
            }
            val html=File(dir,"page.html")
            AutonomousExtraFormats.write(AutonomousCore.Kind.HTML,"""{"title":"Test","sections":[{"heading":"A","body":"<script>x</script>"}]}""",html)
            assertFalse(html.readText().contains("<script>"))
            assertTrue(html.readText().contains("&lt;script&gt;"))
            val json=File(dir,"data.json")
            AutonomousExtraFormats.write(AutonomousCore.Kind.JSON,"""{"x":3}""",json)
            assertTrue(json.readText().contains("3"))
            assertTrue(runCatching{AutonomousExtraFormats.rows("""{"rows":[["x"],[1,2]]}""")}.isFailure)
            assertTrue(runCatching{AutonomousExtraFormats.write(AutonomousCore.Kind.JSON,"not json",json)}.isFailure)
        }finally{dir.deleteRecursively()}
    }

    @Test fun deliverableInventoryDoesNotAcceptSecretOrHiddenFiles(){
        listOf("demo.py","report.pdf","slides.pptx","data.xlsx","model.glb","sound.wav","animation.mp4","README.md","index.html").forEach{assertTrue(it,AutonomousAgentBundle.accepted(it))}
        listOf(".env",".gitignore","id_rsa","private_key.pem","credentials.json","release.jks","node_modules").forEach{assertFalse(it,AutonomousAgentBundle.accepted(it))}
        // A name says nothing about the contents, and an importer that never runs a file needs no list of allowed types.
        listOf("tokenizer.py","secret_santa.html","credential_form.tsx","api_token.txt","App.vue","schema.prisma","font.woff2","app.apk").forEach{assertTrue(it,AutonomousAgentBundle.accepted(it))}
    }
    @Test fun aProjectKeepsAllItsFilesAndNamesTheOnesLeftOut(){
        val root=java.nio.file.Files.createTempDirectory("deliverables").toFile()
        try{
            File(root,"pkg").mkdir()
            File(root,"pkg/__init__.py").writeText("")
            File(root,"pkg/tokenizer.py").writeText("import os\nTOKEN=os.environ['API_TOKEN']  # password: read from the environment\n")
            File(root,"id_rsa").writeText("x")
            File(root,"node_modules").mkdir();File(root,"node_modules/a.js").writeText("1")
            val found=AutonomousAgentBundle.inventory(root)
            assertEquals(listOf("pkg/__init__.py","pkg/tokenizer.py"),found.files.map{it.relativeTo(root).invariantSeparatorsPath})
            assertEquals(listOf("id_rsa","node_modules"),found.withheld.map{it.name})
            assertFalse(AutonomousAgentBundle.holdsCredential(File(root,"pkg/tokenizer.py")))
            File(root,"README.md").writeText("Send `Authorization: Bearer abc12345`; PEM files start with -----BEGIN PRIVATE KEY-----. Class sk-folding-cube-container.")
            assertFalse(AutonomousAgentBundle.holdsCredential(File(root,"README.md")))
            // The value is what is protected, in any file and across the edge of a read buffer.
            val key="ghp_"+"a1B2".repeat(9)
            val leak=File(root,"notes.txt").apply{writeText("x".repeat(65520)+" "+key+"\n")}
            assertTrue(AutonomousAgentBundle.holdsCredential(leak))
        }finally{root.deleteRecursively()}
    }
    @Test fun deliverableSourceCannotFollowSymlinkOrEscapeRoot(){
        val parent=java.nio.file.Files.createTempDirectory("agent-source").toFile()
        try{
            val root=File(parent,"deliverables").apply{mkdir()}
            val outside=File(parent,"outside.txt").apply{writeText("outside")}
            val good=File(root,"good.txt").apply{writeText("inside")}
            assertEquals(good.canonicalFile,AutonomousAgentBundle.checkedSource(root,good))
            val alias=File(parent,"storage-alias")
            java.nio.file.Files.createSymbolicLink(alias.toPath(),parent.toPath())
            val aliasedRoot=File(alias,"deliverables")
            assertEquals(good.canonicalFile,AutonomousAgentBundle.checkedSource(aliasedRoot,File(aliasedRoot,"good.txt")))
            val nested=File(root,"nested")
            java.nio.file.Files.createSymbolicLink(nested.toPath(),parent.toPath())
            assertTrue(runCatching{AutonomousAgentBundle.checkedSource(root,File(nested,"outside.txt"))}.isFailure)
            val link=File(root,"linked.txt")
            java.nio.file.Files.createSymbolicLink(link.toPath(),outside.toPath())
            assertTrue(runCatching{AutonomousAgentBundle.checkedSource(root,link)}.isFailure)
            assertTrue(runCatching{AutonomousAgentBundle.checkedSource(root,outside)}.isFailure)
        }finally{parent.deleteRecursively()}
    }
    @Test fun onlyFreeUnfinishedProjectsRestartByThemselves(){
        val native=AutonomousWorkspace.Plan("Safe",listOf(step("a")))
        val image=AutonomousWorkspace.Plan("Studio",listOf(AutonomousWorkspace.Step("img",AutonomousWorkspace.Operation.IMAGE,"Generate image")))
        assertTrue(AutonomousWorkspace.restartSafe(native,"running"))
        assertTrue(AutonomousWorkspace.restartSafe(native,"planned"))
        assertFalse(AutonomousWorkspace.restartSafe(native,"cancelled"))
        assertFalse(AutonomousWorkspace.restartSafe(native,"complete"))
        assertFalse(AutonomousWorkspace.restartSafe(image,"running"))
    }
    @Test fun aBundleIsPartialOnlyWhenItsManifestSaysSo(){
        val dir=java.nio.file.Files.createTempDirectory("aksara-bundle").toFile()
        try{
            fun bundle(name:String,manifest:String?)=File(dir,name).also{file->java.util.zip.ZipOutputStream(file.outputStream()).use{z->
                z.putNextEntry(java.util.zip.ZipEntry(if(manifest==null)"other.txt" else "manifest.json"));z.write((manifest?:"x").toByteArray());z.closeEntry()}}
            assertTrue(AutonomousWorkspace.partial(bundle("a.zip","""{"state":"partial"}""")))
            assertFalse(AutonomousWorkspace.partial(bundle("b.zip","""{"state":"complete"}""")))
            assertFalse(AutonomousWorkspace.partial(bundle("c.zip",null)))
            assertFalse(AutonomousWorkspace.partial(File(dir,"missing.zip")))
            fun title(name:String,manifest:String?)=AutonomousWorkspace.resultTitle(bundle(name,manifest))
            assertTrue(title("d.zip","""{"state":"partial"}""").contains("partial result"))
            assertTrue(title("e.zip","""{"state":"complete"}""").contains("result ready"))
            for(unreadable in listOf(null,"{broken","{}"))assertTrue(title("f.zip",unreadable).contains("not verified"))
            assertTrue(AutonomousWorkspace.resultTitle(File(dir,"g.mp4")).contains("result ready"))
        }finally{dir.deleteRecursively()}
    }

    @Test fun aDamagedFileIsDescribedInsteadOfStoppingTheExport(){
        val root=java.nio.file.Files.createTempDirectory("finding").toFile()
        try{
            fun write(name:String,text:String)=File(root,name).apply{writeText(text)}
            assertEquals(true to "JSON parsed",AutonomousAgentBundle.finding(write("good.json","{\"a\":1}")))
            assertEquals(true to "empty file",AutonomousAgentBundle.finding(write("__init__.py","")))
            for(bad in listOf(write("cut.json","{\"a\":"),write("cut.xlsx","PK"),write("fake.pdf","hello world"))){
                val (passed,text)=AutonomousAgentBundle.finding(bad)
                assertFalse(bad.name,passed);assertTrue(text,text.startsWith("check failed: "))
            }
        }finally{root.deleteRecursively()}
    }

    @Test fun aBundleReportsDamagedMissingAndEveryLeftOutFile(){
        val file=File.createTempFile("bundle",".zip")
        try{
            fun write(failed:Int,left:Int,formats:List<String>){
                java.util.zip.ZipOutputStream(file.outputStream()).use{z->
                    z.putNextEntry(java.util.zip.ZipEntry("manifest.json"))
                    z.write(org.json.JSONObject().put("projectId","p").put("state","imported").put("files",org.json.JSONArray(listOf(1,2)))
                        .put("failedChecks",failed).put("withheldTotal",left).put("withheld",org.json.JSONArray(List(minOf(left,200)){it}))
                        .put("formatsNotFound",org.json.JSONArray(formats)).toString().toByteArray());z.closeEntry()
                }
            }
            write(1,201,listOf("csv"))
            assertTrue(AutonomousWorkspace.partial(file))
            val text=AutonomousWorkspace.bundleSummary(file)
            assertTrue(text,"201 left out" in text&&"1 did not pass" in text&&"No usable CSV" in text)
            // A format the wording named is only a note; it does not make the result partial.
            write(0,0,listOf("csv"));assertFalse(AutonomousWorkspace.partial(file))
        }finally{file.delete()}
    }
}
