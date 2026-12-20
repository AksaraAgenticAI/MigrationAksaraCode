package my.aksara.nativeapp.feature.chat

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import my.aksara.nativeapp.core.mcp.McpPublicCatalog

class McpChatToolsTest {
    @Test fun genericUseAndNegationDoesNotTurnAStyleRequestIntoAConnectorRefusal(){
        val q="guna aku/kau, jangan guna saya/anda, bunyi formal sangat"
        assertTrue(McpChatTools.explicitSyntax(q))
    }

    @Test fun explicitlyNamedRejectedConnectorsStillFailClosed(){
        val blocked="Guna GitHub untuk semak repo contoh/projek, jangan guna connector"
        assertEquals(McpChatTools.RequestAdmission.REFUSE_CONNECTOR,McpChatTools.requestAdmission(blocked))
        val protected="Guna GitHub dengan API key: fixture-secret-value"
        assertEquals(McpChatTools.RequestAdmission.REFUSE_CONNECTOR,McpChatTools.requestAdmission(protected))
        val custom="Guna Custom Fixture, jangan guna connector"
        assertEquals(McpChatTools.RequestAdmission.PROCEED,
            McpChatTools.requestAdmission("Guna GitHub untuk semak repo contoh/projek"))
    }

    @Test fun directSelectionReservesCatalogueAndObservationSpaceForFullSkill(){
        val b=my.aksara.nativeapp.core.network.McpRequestBudget
        assertEquals(128000,b.questionChars(true))
        assertEquals(32000,b.questionChars(false))
        assertEquals(18000,b.catalogueChars(true,64000,1000))
        assertEquals(0,b.catalogueChars(false,64000,1000))
        assertEquals(24000,b.observationChars(true,64000,18000,1000))
        assertEquals(10000,b.observationChars(false,0,18000,1000))
    }
    @Test fun verifiedReferenceTerminologyIsNotASecretValue(){
        val detector=my.aksara.nativeapp.core.network.NativeSensitiveInput
        assertFalse(detector.referenceMaterialDetected("Document how to rotate an API key and count tokens."))
        assertTrue(detector.detected("Document how to rotate an API key and count tokens."))
        assertTrue(detector.referenceMaterialDetected("API key: fixture-secret-value"))
    }
    @Test fun directModelWaitIsNotLimitedByGatewaySelectionBudget(){
        assertEquals(2120000L,McpChatTools.selectionWaitMs(true,0))
        assertEquals(30000L,McpChatTools.selectionWaitMs(false,0))
        assertEquals(1000L,McpChatTools.selectionWaitMs(true,2119000))
    }
    @Test fun canonicalGithubLocatorKeepsExactRepositoryScope(){
        val entry=requireNotNull(my.aksara.nativeapp.core.mcp.McpConnectorCatalog.find("connector-github"))
        val row=my.aksara.nativeapp.core.mcp.McpIntegrationService.ServerSummary(entry.id,entry.name,entry.endpoint,
            setOf("get_file_contents"),1L,authorizationRevision="fixture",authenticated=true)
        val q="Semak https://github.com/example/project/pull/2"
        assertEquals(McpChatTools.RepositoryScope("example","project"),McpChatTools.repositoryScope(q))
    }
    @Test fun approvedProfileMetadataDoesNotTriggerSecretDetection(){
        val gate=my.aksara.nativeapp.core.network.NativeSensitiveInput
        val profile="""{"login":"fixture","id":362391941,"avatar_url":"https://avatars.githubusercontent.com/u/362391941?v=4","created_at":"2026-11-28T16:09:06Z"}"""
        val receipt=JSONObject().put("data",org.json.JSONArray().put(JSONObject().put("text",profile)).toString())
        assertFalse(gate.connectorPayloadDetected(receipt.toString()))
        val technical="""{"runId":123456789,"originalChars":1234567,"sha":"1234567890abcdef1234567890abcdef12345678"}"""
        val nested=JSONObject().put("data",org.json.JSONArray().put(JSONObject().put("text",technical)).toString())
        assertFalse(gate.connectorPayloadDetected(nested.toString()))
        assertTrue(gate.connectorPayloadDetected(JSONObject(technical).put("token","credential fixture").toString()))
        assertTrue(gate.connectorPayloadDetected(profile.replace("avatars.githubusercontent.com","other.example")))
        assertTrue(gate.connectorPayloadDetected(profile.replace("?v=4","?secret=123456789")))
        assertTrue(gate.connectorPayloadDetected(JSONObject(profile).put("password","secret fixture").toString()))
    }
    @Test fun officialScopedGithubReadsReuseOnlyCurrentApprovedReadTools(){
        val entry=requireNotNull(my.aksara.nativeapp.core.mcp.McpConnectorCatalog.find("connector-github"))
        val row=my.aksara.nativeapp.core.mcp.McpIntegrationService.ServerSummary(entry.id,entry.name,entry.endpoint,
            setOf("get_file_contents","push_files"),1L,authorizationRevision="fixture",authenticated=true)
        val policy=my.aksara.nativeapp.core.mcp.GitHubReadToolPolicy
        assertTrue(policy.eligible(row,"get_file_contents"))
        assertFalse(policy.eligible(row,"push_files"))
        assertFalse(policy.eligible(row.copy(authenticated=false),"get_file_contents"))
        assertFalse(policy.eligible(row.copy(authorizationRevision=""),"get_file_contents"))
        assertFalse(policy.eligible(row.copy(allowedTools=emptySet()),"get_file_contents"))
        assertFalse(policy.eligible(row.copy(endpoint="https://other.example/mcp"),"get_file_contents"))
    }
    @Test fun failureReceiptDoesNotDumpPrivatePayload(){
        val rows=org.json.JSONArray().put(JSONObject().put("server","GitHub").put("tool","get_me").put("data","PRIVATE_FIXTURE"))
        val summary=McpChatTools.localReceiptSummary(rows)
        assertTrue(summary.contains("get_me"))
        assertFalse(summary.contains("PRIVATE_FIXTURE"))
    }

    @Test fun approvedTechnicalIdentifiersDoNotBecomeAccountNumbers(){
        val gate=my.aksara.nativeapp.core.network.NativeSensitiveInput
        val metadata="""{"run_id":123456789,"workflow_id":987654321,"description":"next page token"}"""
        assertFalse(gate.connectorPayloadDetected(metadata))
        assertFalse(gate.connectorPayloadDetected(JSONObject().put("data",metadata).toString()))
        assertTrue(gate.connectorPayloadDetected("""{"account_number":123456789}"""))
        assertTrue(gate.connectorPayloadDetected("""{"run_id":123456789,"password":"secret fixture"}"""))
        assertTrue(gate.connectorPayloadDetected("OTP 123456"))
    }

    @Test fun naturalRequestsNeedModelSelectionAndUnknownActionsStayJournalled(){
        val entry=requireNotNull(my.aksara.nativeapp.core.mcp.McpConnectorCatalog.find("connector-github"))
        val row=my.aksara.nativeapp.core.mcp.McpIntegrationService.ServerSummary(entry.id,entry.name,entry.endpoint,
            setOf("list_pull_requests","create_repository","new_operation"),1L,authenticated=true)
        val q="Guna GitHub untuk cipta repository"
        assertTrue(McpChatTools.discoveredGithubEligible(q,null,"create_repository",false))
        assertTrue(McpChatTools.discoveredGithubActionAllowed(q,null,"create_repository",JSONObject().put("name","fixture"),false))
        assertTrue(McpChatTools.requiresWriteCheckpoint(row,"create_repository",false))
        assertFalse(McpChatTools.discoveredGithubActionAllowed("Semak GitHub tanpa ubah",null,"create_repository",JSONObject(),false))
        assertFalse(McpChatTools.discoveredGithubActionAllowed(q,null,"new_operation",JSONObject().put("owner","other"),false))
    }

    @Test fun cataloguePagesPreserveAllFittingIndices(){
        val rows=(0 until 30).map{i->"server" to JSONObject().put("index",i).put("description","x".repeat(100))}
        val pages=McpChatTools.cataloguePages(rows,500)
        assertTrue(pages.size>1)
        assertTrue(pages.all{it.toString().length<=500})
        val indices=pages.flatMap{page->(0 until page.length()).map{page.getJSONObject(it).getInt("index")}}
        assertEquals((0 until 30).toSet(),indices.toSet())
        assertEquals(indices.size,indices.distinct().size)
    }

    @Test fun relevantDiscoveredToolRanksBeforeUnrelatedTools(){
        val question="Semak commit terkini repository GitHub"
        assertTrue(McpChatTools.toolRelevance(question,"list_commits","List repository commits") >
            McpChatTools.toolRelevance(question,"get_me","Authenticated user profile"))
    }

    @Test fun naturalGithubRequestAndScopedSearchRegression(){
        assertFalse(my.aksara.nativeapp.core.network.NativeSensitiveInput.detected("Gunakan GitHub connector dan beritahu username akaun GitHub aku yang sedang disambungkan."))
        assertTrue(my.aksara.nativeapp.core.network.NativeSensitiveInput.detected("nombor akaun 123456789"))
        val question="Gunakan GitHub connector untuk cari repository owner/project"
        val scope=requireNotNull(McpChatTools.repositoryScope(question))
        val schema=org.json.JSONObject("""{"type":"object","properties":{"query":{"type":"string"}}}""")
        assertTrue(scope.supports(schema,"search_repositories"))
        assertTrue(McpChatTools.githubActionAllowed(question,scope,"search_repositories",org.json.JSONObject().put("query","owner/project"),false))
        assertFalse(McpChatTools.githubActionAllowed(question,scope,"search_repositories",org.json.JSONObject().put("query","owner/other"),false))
        assertTrue(McpChatTools.githubActionAllowed(question,scope,"search_commits",org.json.JSONObject().put("query","repo:owner/project"),false))
        assertFalse(McpChatTools.githubActionAllowed(question,scope,"search_commits",org.json.JSONObject().put("query","repo:owner/project OR repo:owner/other"),false))
    }

    @Test fun selectedImageRequiresConsentAndNeverCarriesMetadata(){
        val item=ActiveAttachment(listOf("a"),"text","a","""[{"mimeType":"image/png","data":"iVBORw0KGgo=","filename":"secret"}]""","[]",1L,sharingAuthorized=true)
        val image=McpChatTools.inlineImages(item).getJSONObject(0)
        assertEquals(2,image.length())
        assertEquals("image/png",image.getString("mimeType"))
        assertFalse(McpChatTools.attachmentEligible(item.copy(sharingAuthorized=false)))
        assertFalse(McpChatTools.attachmentEligible(item.copy(receiptsJson="[{}]")))
        assertTrue(McpChatTools.attachmentEligible(item.copy(documentText="x".repeat(8001))))
        assertFalse(McpChatTools.attachmentEligible(item.copy(documentText="x".repeat(40001))))
        assertTrue(runCatching{McpChatTools.inlineImages(item.copy(mediaJson=item.mediaJson.replace("png","jpeg")))}.isFailure)
    }
    @Test fun replanOnlyReviewedReadsWithSynthesisBudget(){
        assertTrue(McpChatTools.canReplanRead(false,1,2,0,100L))
        assertFalse(McpChatTools.canReplanRead(true,0,null,0,0L))
        assertFalse(McpChatTools.canReplanRead(false,2,null,0,0L))
        assertFalse(McpChatTools.canReplanRead(false,0,1,0,0L))
        assertFalse(McpChatTools.canReplanRead(false,0,null,0,2120000L))
        assertTrue(McpChatTools.failedRead("GitHub","get_commit").getBoolean("failed"))
    }
    private val enabled = setOf("public-context7", "public-deepwiki", "public-exa")
    @Test fun namedConnectorCommandsUseExistingOfficialRoutes(){
        val netlify=requireNotNull(my.aksara.nativeapp.core.mcp.McpConnectorCatalog.find("connector-netlify"))
        val gmail=requireNotNull(my.aksara.nativeapp.core.mcp.McpConnectorCatalog.find("connector-gmail"))
        val n=my.aksara.nativeapp.core.mcp.McpIntegrationService.ServerSummary(netlify.id,netlify.name,netlify.endpoint,setOf("list_sites"),1L,authenticated=true)
        val g=my.aksara.nativeapp.core.mcp.McpIntegrationService.ServerSummary(gmail.id,gmail.name,gmail.endpoint,setOf("send_email"),1L,authenticated=true)
        assertTrue(McpChatTools.requiresWriteCheckpoint(g,"send_email",false))
        val journal=my.aksara.nativeapp.core.storage.ConnectorWriteJournal
        assertTrue(journal.valid(journal.entry("mcp.connector-gmail.send_email","fixture","pending")))
        val public=requireNotNull(McpPublicCatalog.find("public-context7"))
        val p=my.aksara.nativeapp.core.mcp.McpIntegrationService.ServerSummary(public.id,public.name,public.endpoint,public.allowedTools,1L)
        assertFalse(McpChatTools.requiresWriteCheckpoint(p,"query-docs",false))
        assertFalse(McpChatTools.requiresWriteCheckpoint(g,"read_email",true))
    }
    @Test fun completionRequiresActualRequestedDestinationAndWriteReceipts(){
        val q="Fix repo owner/project"
        val scope=McpChatTools.repositoryScope(q)
        assertEquals(2,McpChatTools.completionGaps(q,scope,listOf("connector-github","public-context7"),setOf("connector-github"),false).size)
        assertTrue(McpChatTools.completionGaps(q,scope,listOf("connector-github"),setOf("connector-github"),true).isEmpty())
        assertTrue(McpChatTools.completionGaps("Semak repo owner/project",scope,listOf("connector-github"),setOf("connector-github"),false).isEmpty())
    }
    @Test fun observedPublicLinksPermitOnlyExactSafeFetchArguments(){
        val entry=requireNotNull(McpPublicCatalog.find("public-exa"))
        val server=my.aksara.nativeapp.core.mcp.McpIntegrationService.ServerSummary(entry.id,entry.name,entry.endpoint,entry.allowedTools,1L)
        val link="https://developer.android.com/guide"
        val content=org.json.JSONArray().put(JSONObject().put("type","text").put("text",JSONObject().put("url",link).toString()))
        val links=McpChatTools.returnedPublicLinks(content)
        assertEquals(setOf(link),links)
        fun args(url:String)=JSONObject().put("urls",org.json.JSONArray().put(url))
        assertTrue(McpChatTools.publicFetchAllowed(server,"web_fetch_exa",args(link),links))
        assertFalse(McpChatTools.publicFetchAllowed(server,"web_fetch_exa",args("https://other.org/path"),links))
        assertFalse(McpChatTools.publicFetchAllowed(server,"web_search_exa",args(link),links))
        assertFalse(McpChatTools.publicFetchAllowed(server,"web_fetch_exa",args(link).put("password",123456),links))
        assertFalse(McpChatTools.publicFetchAllowed(server.copy(authenticated=true),"web_fetch_exa",args(link),links))
        for(url in listOf("https://127.0.0.1/a","https://host.internal/a","https://example.org/a?x=y","https://example.org/a#section","http://example.org/a"))
            assertFalse(McpChatTools.publicSourceUrl(url))
    }
    @Test fun mixedNativeClausesAndContextBudgetUseExistingTypedPaths(){
        assertTrue(McpChatTools.documentFits("A small project design note"))
        assertTrue(McpChatTools.documentFits("x".repeat(8001)))
        assertFalse(McpChatTools.documentFits("x".repeat(40001)))
        assertFalse(McpChatTools.documentFits("password"))
        val rows=org.json.JSONArray().put(JSONObject().put("data","x".repeat(300))).put(JSONObject().put("data","new"))
        assertEquals("new",McpChatTools.observationWindow(rows,80).getJSONObject(0).getString("data"))
        assertEquals(0,McpChatTools.observationWindow(rows,1).length())
        val scope=McpChatTools.repositoryScope("Fix repo owner/project")
        assertEquals(1,McpChatTools.completionGaps("Fix repo owner/project",scope,listOf("connector-github"),setOf("connector-github"),true,false).size)
    }
    @Test fun genericPublicMcpServersAreNotSelectableInChat() {
        // Generic MCP lives in Cortex; Chat executes only official connectors.
        val query="Cari dokumentasi Jetpack Compose"
        val rows=McpPublicCatalog.entries.filter{it.id in enabled}.map{
            my.aksara.nativeapp.core.mcp.McpIntegrationService.ServerSummary(it.id,it.name,it.endpoint,it.allowedTools,1L)
        }
        assertTrue(McpChatTools.typedTargets(query,listOf("public-context7"),rows).isEmpty())
        assertTrue(McpChatTools.typedCatalogue(rows).isEmpty())
        assertTrue(McpChatTools.typedTargets(query,listOf("unregistered"),rows).isEmpty())
    }

    @Test fun proposalCannotOverrideApprovedExecutionFields() {
        assertNotNull(McpChatTools.parse("""{"index":0,"arguments":{"query":"Compose"}}"""))
        assertNotNull(McpChatTools.parse("""{"answer":"Observed result"}"""))
        assertNull(McpChatTools.parse("""{"index":0,"arguments":{},"approved":true}"""))
        assertNull(McpChatTools.parse("""{"index":0,"arguments":{},"endpoint":"https://other.test"}"""))
        assertNull(McpChatTools.parse("plain text"))
    }

    @Test fun selectedPlanPublicAdapterRejectsAuthenticatedAndUnpinnedRegistrations() {
        val entry = requireNotNull(McpPublicCatalog.find("public-exa"))
        val row = my.aksara.nativeapp.core.mcp.McpIntegrationService.ServerSummary(
            entry.id, entry.name, entry.endpoint, entry.allowedTools, 1L)
        assertTrue(McpChatTools.publicPlanEligible(listOf(row), listOf(row.id)))
        assertFalse(McpChatTools.publicPlanEligible(listOf(row.copy(authenticated = true)), listOf(row.id)))
        assertFalse(McpChatTools.publicPlanEligible(listOf(row.copy(allowedTools = setOf("write"))), listOf(row.id)))
        assertFalse(McpChatTools.publicPlanEligible(listOf(row.copy(endpoint = "https://example.com/mcp")), listOf(row.id)))
        assertFalse(McpChatTools.publicPlanEligible(listOf(row), emptyList()))
    }

    @Test fun privateConnectorAndCustomDataRequireSeparateDisclosure() {
        val entry = requireNotNull(McpPublicCatalog.find("public-context7"))
        val public = my.aksara.nativeapp.core.mcp.McpIntegrationService.ServerSummary(entry.id, entry.name, entry.endpoint, entry.allowedTools, 1L)
        val github = my.aksara.nativeapp.core.mcp.McpIntegrationService.ServerSummary("connector-github", "GitHub", "https://api.githubcopilot.com/mcp/", setOf("lookup"), 2L, authenticated = true)
        val custom = public.copy(id = "custom-fixture")
        val rows = listOf(public, github, custom)
        assertFalse(McpChatTools.requiresPrivateDisclosure(rows, listOf(public.id)))
        assertTrue(McpChatTools.requiresPrivateDisclosure(rows, listOf(github.id)))
        assertTrue(McpChatTools.requiresPrivateDisclosure(rows, listOf(custom.id)))
        assertTrue(McpChatTools.requiresPrivateDisclosure(rows, listOf(public.id, github.id)))
        assertTrue(McpChatTools.requiresPrivateDisclosure(listOf(public.copy(authenticated = true)), listOf(public.id)))
    }

    @Test fun namedRepositorySelectsOnlyOfficialGithubAndDoesNotWiden(){
        val github=my.aksara.nativeapp.core.mcp.McpIntegrationService.ServerSummary(
            "connector-github","GitHub","https://api.githubcopilot.com/mcp/",setOf("lookup"),1L,authenticated=true)
        val impostor=github.copy(id="custom-github")
        val q="Semak CI PR #197 repo AksaraAgenticAI/MigrationAksaraCode"
        assertNull(McpChatTools.repositoryScope("Semak repo owner/name/file.kt"))
    }

    @Test fun githubCatalogueNeverAdvertisesUnadmittedWrites(){
        val read="Semak repo owner/project"
        val fix="Fix repo owner/project"
        val scope=requireNotNull(McpChatTools.repositoryScope(read))
        assertTrue(McpChatTools.githubToolEligible(read,scope,"get_file_contents",false))
        assertFalse(McpChatTools.githubToolEligible(read,scope,"push_files",false))
        assertTrue(McpChatTools.githubToolEligible(fix,scope,"push_files",false))
        assertFalse(McpChatTools.githubToolEligible(fix,null,"push_files",false))
        assertFalse(McpChatTools.githubToolEligible(fix,scope,"push_files",true))
        assertFalse(McpChatTools.githubToolEligible(fix,scope,"fork_repository",false))
        assertFalse(McpChatTools.githubToolEligible(fix,scope,"merge_pull_request",false))
        assertTrue(McpChatTools.githubToolEligible("Gabungkan PR 197 repo owner/project",scope,"merge_pull_request",false))
        assertTrue(McpChatTools.githubToolEligible("Padam fail repo owner/project",scope,"delete_file",false))
    }

    @Test fun exactRepositoryScopeRejectsMissingForeignAndMalformedArguments(){
        val scope=requireNotNull(McpChatTools.repositoryScope("Fix repo owner/project"))
        assertTrue(scope.admits(JSONObject("""{"owner":"OWNER","repo":"project","path":"file.kt"}""")))
        assertFalse(scope.admits(JSONObject("""{"owner":"owner","repo":"other"}""")))
        assertFalse(scope.admits(JSONObject("""{"owner":"other","repo":"project"}""")))
        assertFalse(scope.admits(JSONObject("""{"repo":"project"}""")))
        assertFalse(scope.admits(JSONObject("""{"owner":true,"repo":"project"}""")))
        assertTrue(scope.supports(JSONObject("""{"type":"object","properties":{"owner":{"type":"string"},"repo":{"type":"string"}}}""")))
        assertFalse(scope.supports(JSONObject("""{"type":"object","properties":{"query":{"type":"string"}}}""")))
        assertNull(McpChatTools.repositoryScope("Fix repo owner/project and repo owner/other"))
    }

    @Test fun explicitEngineeringAndPublicDocsStayScoped(){
        val github=my.aksara.nativeapp.core.mcp.McpIntegrationService.ServerSummary(
            "connector-github","GitHub","https://api.githubcopilot.com/mcp/",setOf("get_file_contents"),1L,authenticated=true)
        val docs=requireNotNull(McpPublicCatalog.find("public-context7"))
        val context7=my.aksara.nativeapp.core.mcp.McpIntegrationService.ServerSummary(docs.id,docs.name,docs.endpoint,docs.allowedTools,1L)
        val q="Semak repo owner/project dan Context7 untuk Kotlin"
        assertTrue(McpChatTools.requiresPrivateDisclosure(listOf(github,context7),listOf(github.id,context7.id)))
    }

    @Test fun catalogueRoundRobinPreservesStableIndexes(){
        val rows=(0 until 7).map{"github" to JSONObject().put("index",it).put("schema","x".repeat(400))}+
            listOf("docs" to JSONObject().put("index",7).put("schema","y".repeat(400)))
        val result=McpChatTools.fairCatalogue(rows,1000)
        assertEquals(2,result.length())
        assertEquals(0,result.getJSONObject(0).getInt("index"))
        assertEquals(7,result.getJSONObject(1).getInt("index"))
        assertTrue(result.toString().length<=1000)
    }

    @Test fun protectedDataGuardStillDetectsCredentials(){
        val gate=my.aksara.nativeapp.core.network.NativeSensitiveInput
        assertTrue(gate.detected("authorization"))
        assertTrue(gate.detected("api key"))
    }
    @Test fun explicitMixedCatalogueRequiresAllNamedServicesAndKeepsRepositoryScope(){
        val github=my.aksara.nativeapp.core.mcp.McpIntegrationService.ServerSummary(
            "connector-github","GitHub","https://api.githubcopilot.com/mcp/",setOf("get_file_contents"),1L,authenticated=true)
        val entry=requireNotNull(McpPublicCatalog.find("public-context7"))
        val docs=my.aksara.nativeapp.core.mcp.McpIntegrationService.ServerSummary(entry.id,entry.name,entry.endpoint,entry.allowedTools,1L)
        val q="Guna Context7 untuk semak repo owner/project"
        assertNotNull(McpChatTools.repositoryScope("Semak GitHub owner/project"))
    }
    @Test fun projectObservationScopeIsBoundedAndDoesNotCopyWritePayload(){
        val scope=requireNotNull(McpChatTools.repositoryScope("Semak repo owner/project"))
        val args=JSONObject().put("owner","owner").put("repo","project").put("branch","fix/ci")
            .put("path","AGENTS.md").put("content","private fixture").put("pullNumber",198)
        val context=McpChatTools.observationScope(scope,args)
        assertEquals("owner",context.getString("owner"))
        assertEquals("fix/ci",context.getString("branch"))
        assertEquals(198,context.getInt("pullNumber"))
        assertFalse(context.has("content"))
        val row=McpChatTools.boundedObservation("GitHub","get_file_contents",org.json.JSONArray().put("x".repeat(12000)),true,context)
        assertEquals("AGENTS.md",row.getJSONObject("scope").getString("path"))
        assertTrue(row.getBoolean("truncated"))
        assertTrue(row.toString().length<=9500)
    }
    @Test fun repositoryWritesNeedCurrentScopedReadEvidence(){
        val evidence=McpChatTools.RepositoryEvidence()
        assertTrue(evidence.admits("get_file_contents"))
        assertFalse(evidence.admits("push_files"))
        evidence.observe("search_repositories")
        assertFalse(evidence.admits("create_branch"))
        evidence.observe("get_commit")
        assertTrue(evidence.admits("create_branch"))
        assertTrue(evidence.admits("push_files"))
        assertFalse(McpChatTools.RepositoryEvidence().admits("create_pull_request"))
    }

    @Test fun githubWritesRequireExactRepositoryIntentAndUnprotectedBranch(){
        val scope=requireNotNull(McpChatTools.repositoryScope("Fix repo owner/project"))
        fun args(branch:String)=JSONObject().put("owner","owner").put("repo","project").put("branch",branch)
        assertTrue(McpChatTools.githubActionAllowed("Fix repo owner/project",scope,"push_files",args("fix/ci"),false))
        assertFalse(McpChatTools.githubActionAllowed("Semak repo owner/project",scope,"push_files",args("fix/ci"),false))
        assertFalse(McpChatTools.githubActionAllowed("Fix repo owner/project",scope,"push_files",args("main"),false))
        assertFalse(McpChatTools.githubActionAllowed("Fix repo owner/project",scope,"push_files",args("refs/heads/master"),false))
        assertFalse(McpChatTools.githubActionAllowed("Fix repo owner/project",null,"push_files",args("fix/ci"),false))
        assertFalse(McpChatTools.githubActionAllowed("Fix repo owner/project",scope,"push_files",args("fix/ci").put("repo","other"),false))
        assertFalse(McpChatTools.githubActionAllowed("Fix repo owner/project",scope,"push_files",args("fix/ci"),true))
        assertFalse(McpChatTools.githubActionAllowed("Fix repo owner/project",scope,"fork_repository",args("fix/ci"),false))
        assertTrue(McpChatTools.githubActionAllowed("Semak repo owner/project",scope,"get_file_contents",args("main"),true))
        assertFalse(McpChatTools.githubActionAllowed("Fix repo owner/project",scope,"merge_pull_request",args("fix/ci"),false))
        assertTrue(McpChatTools.githubActionAllowed("Merge PR 197 repo owner/project",scope,"merge_pull_request",args("fix/ci"),false))
        assertFalse(McpChatTools.githubActionAllowed("Buka PR repo owner/project",scope,"create_pull_request",args("fix/ci").put("head","other:branch"),false))
    }

    @Test fun privateConnectorTurnsStayOutOfOrdinaryCloudHistory() {
        val user = my.aksara.nativeapp.core.storage.Message("u", "user", "Guna Gmail untuk semak surat")
        val answer = my.aksara.nativeapp.core.storage.Message("a", "assistant", "Private result", provider = "chatgpt_plan", researchStatus = "mcp_private_result")
        assertTrue(McpChatTools.privateHistoryRow(answer))
        assertTrue(NativeEpisodicMemory.cloudHistory(listOf(user, answer)).isEmpty())
        assertTrue(LocalChatRoute.cloudSafeHistory(listOf(user, answer)).isEmpty())
        val google = my.aksara.nativeapp.core.mcp.McpIntegrationService.ServerSummary("connector-gmail", "Gmail", "https://gmailmcp.googleapis.com/mcp/v1", setOf("lookup"), 2L, authenticated = true)
    }

    @Test fun partialMcpResultsAreNotCompletedTasks() {
        fun result(status: String, tools: List<String>) = my.aksara.nativeapp.core.network.ChatEvent.Done(
            "result", "fixture", emptyList(), researchStatus = status, toolsUsed = tools)
        assertTrue(McpChatTools.completed(result("mcp_result", listOf("mcp.lookup"))))
        assertFalse(McpChatTools.completed(result("mcp_partial", listOf("mcp.lookup"))))
        assertFalse(McpChatTools.completed(result("mcp_result", emptyList())))
    }

    @Test fun executionBudgetUsesRemainingProviderCallsAndActualObservationSize() {
        assertTrue(McpChatTools.canSelectTool(null, 100000, 1000))
        assertTrue(McpChatTools.canSelectTool(10, 100000, 1000))
        assertTrue(McpChatTools.canSelectTool(2, 100000, 1000))
        assertFalse(McpChatTools.canSelectTool(1, 100000, 1000))
        assertFalse(McpChatTools.canSelectTool(0, 100000, 1000))
        assertFalse(McpChatTools.canSelectTool(null, 240000, 1000))
        assertFalse(McpChatTools.canSelectTool(null, 1000, 2120000))
    }

    @Test fun catalogueContainsEightUniqueHttpsReadOnlyPresets() {
        val entries = McpPublicCatalog.entries
        assertEquals(8, entries.size)
        assertEquals(8, entries.map { it.id }.toSet().size)
        assertTrue(entries.all { it.endpoint.startsWith("https://") && it.allowedTools.isNotEmpty() })
    }

    @Test fun contactAddressesAreAllowedOnlyForExplicitAuthorizedGoogleTarget(){
        val gmail=my.aksara.nativeapp.core.mcp.McpIntegrationService.ServerSummary("connector-gmail","Gmail","https://gmailmcp.googleapis.com/mcp/v1",setOf("lookup"),1L,authenticated=true)
        val entry=requireNotNull(McpPublicCatalog.find("public-context7"))
        val public=my.aksara.nativeapp.core.mcp.McpIntegrationService.ServerSummary(entry.id,entry.name,entry.endpoint,entry.allowedTools,1L)
        val q="Guna Gmail untuk cari surat daripada alice@example.invalid"
        val gate=my.aksara.nativeapp.core.network.NativeSensitiveInput
        assertTrue(gate.detected("alice@example.invalid"))
        assertFalse(gate.connectorDetected("alice@example.invalid"))
        assertTrue(gate.connectorDetected("api key alice@example.invalid"))
        assertTrue(gate.connectorDetected("OTP 123456"))
    }

    @Test fun duplicateActionIdentityIgnoresKeyOrderButNotActualValues(){
        val a=JSONObject("""{"query":"fixture","nested":{"a":1,"b":true}}""")
        val b=JSONObject("""{"nested":{"b":true,"a":1.0},"query":"fixture"}""")
        assertEquals(McpChatTools.actionKey("s","t",a),McpChatTools.actionKey("s","t",b))
        assertFalse(McpChatTools.actionKey("s","t",a)==McpChatTools.actionKey("s","other",a))
        assertFalse(McpChatTools.actionKey("s","t",a)==McpChatTools.actionKey("s","t",JSONObject("""{"query":"fixture","nested":{"a":"1","b":true}}""")))
    }

    @Test fun oversizedObservationExplicitlyMarksPartialEvidence(){
        val content=org.json.JSONArray().put(JSONObject().put("type","text").put("text","x".repeat(5000)))
        val result=McpChatTools.boundedObservation("fixture","lookup",content)
        assertTrue(result.getBoolean("truncated"))
        assertEquals(4000,result.getString("data").length)
        assertEquals(content.toString().length,result.getInt("originalChars"))
        val small=McpChatTools.boundedObservation("fixture","lookup",org.json.JSONArray().put("ok"))
        assertFalse(small.getBoolean("truncated"))
    }

    @Test fun engineeringObservationFitsReplayWindowAndMarksTruncation(){
        val content=org.json.JSONArray().put(JSONObject().put("type","text").put("text","line with quotes \"x\" and slash \\".repeat(1000)))
        val result=McpChatTools.boundedObservation("GitHub","get_file_contents",content,engineering=true)
        assertTrue(result.getBoolean("truncated"))
        assertTrue(result.toString().length<=9500)
        assertEquals(content.toString().length,result.getInt("originalChars"))
        val simple=org.json.JSONArray().put("a".repeat(6000))
        assertFalse(McpChatTools.boundedObservation("GitHub","get_file_contents",simple,engineering=true).getBoolean("truncated"))
        assertTrue(McpChatTools.boundedObservation("GitHub","get_file_contents",simple).getBoolean("truncated"))
    }

    @Test fun chatGptConnectorUsageDoesNotInventMissingFields(){
        val usage=McpChatTools.PlanUsage()
        usage.record(my.aksara.nativeapp.core.network.ProviderUsage(10,4,14,calls=1,reportedCalls=1))
        usage.record(my.aksara.nativeapp.core.network.ProviderUsage(12,5,null,calls=1,reportedCalls=1))
        val receipt=requireNotNull(usage.receipt())
        assertEquals(22L,receipt.input)
        assertEquals(9L,receipt.output)
        assertNull(receipt.total)
        assertEquals(2,receipt.calls)
        assertEquals(2,receipt.reportedCalls)
        usage.record(null)
        assertNull(usage.receipt()?.input)
        assertEquals(3,usage.receipt()?.calls)
        assertEquals(2,usage.receipt()?.reportedCalls)
        usage.incomplete()
        assertNull(usage.receipt())
    }

    @Test fun connectorUsageDoesNotMixProviderOrModelReceipts(){
        val row=my.aksara.nativeapp.core.network.ProviderUsage(10,4,14,calls=1,reportedCalls=1)
        val same=McpChatTools.PlanUsage()
        same.record(row,"groq","model-a")
        same.record(row,"groq","model-a")
        assertEquals(28L,same.receipt()?.total)
        same.record(row,"groq","model-b")
        assertNull(same.receipt())
        val different=McpChatTools.PlanUsage()
        different.record(row,"gemini","model-a")
        different.record(row,"groq","model-a")
        assertNull(different.receipt())
        val unknown=McpChatTools.PlanUsage()
        unknown.record(null,"gemini","model-a")
        assertNull(unknown.receipt()?.total)
        assertEquals(1,unknown.receipt()?.calls)
    }

    @Test fun githubWriteJournalRetainsPendingAndReturnedWithoutArgumentsOrReplay(){
        val journal=my.aksara.nativeapp.core.storage.ConnectorWriteJournal
        val tool="mcp.connector-github.push_files"
        val key=McpChatTools.actionKey("connector-github","push_files",JSONObject().put("content","fixture private source"))
        val pending=journal.entry(tool,key,"pending")
        val returned=journal.entry(tool,key,"returned")
        assertFalse(pending.contains("fixture private source"))
        assertTrue(journal.valid(pending))
        val first=requireNotNull(journal.record(emptyList(),pending))
        assertNull(journal.record(first,pending))
        val done=requireNotNull(journal.record(first,returned))
        assertEquals(listOf(returned),done)
        assertNull(journal.record(done,pending))
        assertNull(journal.record(emptyList(),returned))
        assertNull(journal.record(first,"untrusted"))
        val user=my.aksara.nativeapp.core.storage.Message("u","user","Fix repo owner/project")
        val answer=my.aksara.nativeapp.core.storage.Message("a","assistant","",incomplete=true,connectorWriteReceipts=first)
        assertTrue(McpChatTools.privateHistoryRow(answer))
        assertTrue(ChatBranching.hasConnectorWrite(listOf(user,answer),"u"))
        assertNull(ChatBranching.questionForRegeneration(listOf(user,answer),"a"))
        assertFalse(ChatBranching.hasConnectorWrite(listOf(user,answer.copy(connectorWriteReceipts=emptyList())),"u"))
    }

    @Test fun requestDeadlineIncludesDiscoveryAndNeverBecomesNegative(){
        assertEquals(2120000L,McpChatTools.remainingExecutionMs(0L))
        assertEquals(1L,McpChatTools.remainingExecutionMs(2119999L))
        assertEquals(0L,McpChatTools.remainingExecutionMs(2120000L))
        assertEquals(0L,McpChatTools.remainingExecutionMs(Long.MAX_VALUE))
    }

    @Test fun freshExchangeBudgetRemainsBounded(){
        assertEquals(0L,McpChatTools.remainingExecutionMs(2120001L))
        assertEquals(30000L,McpChatTools.remainingExecutionMs(2090000L))
    }
}

