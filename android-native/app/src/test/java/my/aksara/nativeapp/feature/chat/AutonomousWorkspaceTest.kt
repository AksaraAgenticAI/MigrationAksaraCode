package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.zip.ZipFile

class AutonomousWorkspaceTest {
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
    @Test fun nestedQueueProjectKeepsTheSameVerifiedModel()=kotlinx.coroutines.runBlocking{
        val route=my.aksara.nativeapp.core.network.TaskInferenceRoute("groq","openai/gpt-oss-120b")
        val queue=mutableListOf<my.aksara.nativeapp.core.network.TaskInferenceRoute>()
        val project=mutableListOf<my.aksara.nativeapp.core.network.TaskInferenceRoute>()
        val outer=my.aksara.nativeapp.core.network.TaskInferenceBinding(null,{queue.add(it)})
        val inner=my.aksara.nativeapp.core.network.TaskInferenceBinding(null,{project.add(it)},outer)
        fun done()=my.aksara.nativeapp.core.network.ChatEvent.Done("done",route.provider,emptyList(),model=route.model,adaptiveTaskRouteVerified=true)
        inner.query(org.json.JSONObject()){done()}
        assertEquals(listOf(route),queue)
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
        assertEquals(listOf(route),queue)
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

    @Test fun explicitRoutingAndLegacyCompatibility(){
        assertEquals(AutonomousCore.Agent.PROJECT,AutonomousCore.parse("/agent buat PDF dan PPTX tentang neuron").agent)
        assertEquals(AutonomousCore.Agent.PROJECT,AutonomousCore.parse("/agent kaji neuron dan buat PDF").agent)
        assertEquals(AutonomousCore.Agent.PROJECT_AGENT,AutonomousCore.parse("/agent bina aplikasi kalkulator dan uji fungsi").agent)
        assertEquals(AutonomousCore.Agent.PROJECT_AGENT,AutonomousCore.parse("/agent run project: bina projek Python").agent)
        assertEquals(AutonomousCore.Agent.PROJECT_TEAM,AutonomousCore.parse("/agent run team: bina kalkulator").agent)
        assertEquals(AutonomousCore.Agent.PROJECT_TEAM,AutonomousCore.parse("/agent bina aplikasi guna Hermes dan OpenCode").agent)
        assertEquals(AutonomousCore.Agent.MEDIA_AGENT,AutonomousCore.parse("/agent buat video neuron 3D dengan audio").agent)
        assertEquals(AutonomousCore.Agent.LOCAL,AutonomousCore.parse("/agent buat video kubus 3D 10 saat").agent)
        assertEquals(AutonomousCore.Kind.PDF,AutonomousCore.parse("/agent buat PDF tentang projek Aksara").kind)
        assertEquals(AutonomousCore.Kind.XLSX,AutonomousCore.parse("/agent buat Excel tentang inventori").kind)
        assertEquals(AutonomousCore.Kind.PPTX,AutonomousCore.parse("/agent buat PPTX tentang neuron").kind)
        assertEquals(AutonomousCore.Agent.PROJECT_RESUME,AutonomousCore.parse("/agent projectresume: 12345678-1234-1234-1234-123456789abc").agent)
        assertTrue(AutonomousCore.isStatus("/agent capabilities"))
        assertTrue(AutonomousCore.isStatus("/agent projects"))
        assertFalse(AutonomousCore.isRequest("bina aplikasi kalkulator"))
        assertTrue(runCatching{AutonomousCore.parse("/agent team: bina kalkulator")}.isFailure)
        assertTrue(runCatching{AutonomousCore.parse("/agent jangan buat projek")}.isFailure)
        assertTrue(runCatching{AutonomousCore.parsePlan("""{"kind":"ZIP"}""","x")}.isFailure)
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
        listOf(".env",".gitignore","id_rsa","private_key.pem","credentials.json","api_token.txt","unknown.bin").forEach{assertFalse(it,AutonomousAgentBundle.accepted(it))}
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
    @Test fun studioAndBackgroundRecoveryRoutes(){
        assertEquals(AutonomousCore.Kind.IMAGE,AutonomousCore.parse("/agent buat gambar neuron").kind)
        assertEquals(AutonomousCore.Kind.IMAGE,AutonomousCore.parse("/agent image: neuron").kind)
        assertEquals(AutonomousCore.Agent.PROJECT,AutonomousCore.parse("/agent buat imej dan video neuron").agent)
        assertTrue(AutonomousCore.isStatus("/agent stop"))
        assertTrue(AutonomousCore.isStatus("/agent skills"))
        assertTrue(AutonomousCore.isStatus("/agent metrics"))
        assertTrue(AutonomousCore.isStatus("/agent knowledge"))
        val native=AutonomousWorkspace.Plan("Safe",listOf(step("a")))
        val image=AutonomousWorkspace.Plan("Studio",listOf(AutonomousWorkspace.Step("img",AutonomousWorkspace.Operation.IMAGE,"Generate image")))
        assertTrue(AutonomousWorkspace.restartSafe(native,"running"))
        assertTrue(AutonomousWorkspace.restartSafe(native,"planned"))
        assertFalse(AutonomousWorkspace.restartSafe(native,"cancelled"))
        assertFalse(AutonomousWorkspace.restartSafe(native,"complete"))
        assertFalse(AutonomousWorkspace.restartSafe(image,"running"))
    }
    @Test fun developerSetupAndProviderProbe(){
        assertEquals(AutonomousCore.Agent.SETUP,AutonomousCore.parse("/agent run setup: numpy matplotlib").agent)
        assertEquals(listOf("python3-numpy","python3-matplotlib"),AutonomousRuntimeCatalog.packages("numpy, matplotlib numpy"))
        assertEquals(AutonomousCore.Agent.BENCHMARK,AutonomousCore.parse("/agent benchmark providers").agent)
        assertTrue(runCatching{AutonomousCore.parse("/agent setup: numpy")}.isFailure)
        assertTrue(runCatching{AutonomousRuntimeCatalog.packages("numpy;rm")}.isFailure)
        assertTrue(runCatching{AutonomousRuntimeCatalog.packages("hermes")}.isFailure)
    }
}
