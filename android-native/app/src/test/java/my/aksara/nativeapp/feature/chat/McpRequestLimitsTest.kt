package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.mcp.McpConnectorCatalog
import my.aksara.nativeapp.core.mcp.McpIntegrationService
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A refusal reaches as far as its own object: never further, and never less. */
class McpRequestLimitsTest {
    private val rows=McpConnectorCatalog.entries.map{McpIntegrationService.ServerSummary(it.id,it.name,it.endpoint,setOf("read"),1L,authenticated=true)}
    private val all=rows.map{it.id}.toSet()
    private fun allowed(q:String)=if(McpChatTools.requestAdmission(q)==McpChatTools.RequestAdmission.REFUSE_CONNECTOR)emptySet() else
        all.filter{McpChatTools.typedTargets(q,listOf(it),rows).isNotEmpty()}.map{it.removePrefix("connector-")}.toSet()
    private val every=setOf("github","netlify","sentry","notion")

    @Test fun aRefusalCoversTheConnectorItNamesAndNoOther(){
        for(q in listOf("Guna GitHub, jangan guna Notion","Guna GitHub, jangan sentuh Notion","semak GitHub tapi jangan guna Notion","jangan guna Notion, GitHub boleh",
            "Check GitHub without using Notion","Don't use Notion. Use GitHub instead.","jangan baca data dari Notion; semak GitHub","semak isu tanpa Notion","aku tak nak kau guna Notion",
            "Notion jangan guna, GitHub je","tak payah guna Notion untuk semak GitHub","jangan guna connector Notion","don’t call Notion, read GitHub","jangan langsung guna Notion","jangan guna langsung Notion, semak GitHub","jangan sekali-kali buka data peribadi dalam Notion"))
            assertEquals(q,every-"notion",allowed(q))
        for(q in listOf("jangan guna Notion atau Sentry","jangan guna Notion, Sentry","never use Notion and Sentry","jangan guna Notion/Sentry"))assertEquals(q,setOf("github","netlify"),allowed(q))
        for(q in listOf("guna GitHub, jangan guna connector lain","use GitHub, don't use other connectors","jangan guna connector selain GitHub"))assertEquals(q,setOf("github"),allowed(q))
    }
    @Test fun aRefusalThatNamesNoneCoversAll(){
        for(q in listOf("jangan guna connector","Guna GitHub untuk semak repo contoh/projek, jangan guna connector","jawab tanpa MCP","do not use any tools","jawab je, jangan cari","jangan guna connector lain"))
            assertEquals(q,emptySet<String>(),allowed(q))
    }
    @Test fun negationOfSomethingElseIsNotARefusal(){
        for(q in listOf("Jangan guna internet; semak GitHub","guna aku/kau, jangan guna saya/anda","jangan guna bahasa kasar dan semak GitHub","semak GitHub, jangan ubah apa-apa",
            "jangan lupa semak GitHub","semak GitHub untuk teks \"jangan guna connector\"","cari isu bertajuk `never use GitHub`","never mind, check Notion"))assertEquals(q,every,allowed(q))
    }

    private val scope=requireNotNull(McpChatTools.repositoryScope("repo demo/example"))
    private fun args(branch:String="kerja/satu",path:String="src/a.kt")=JSONObject().put("owner","demo").put("repo","example").put("branch",branch)
        .put("files",JSONArray().put(JSONObject().put("path",path)))
    private fun writes(q:String,a:JSONObject=args())=McpChatTools.githubToolEligible(q,scope,"push_files",false)&&McpChatTools.githubActionAllowed(q,scope,"push_files",a,false)

    @Test fun anyVerbMayLeadToAProposedChange(){
        for(q in listOf("Baiki repo demo/example","Refactor repo demo/example","Kemaskan repo demo/example","Optimumkan modul auth dalam repo demo/example","Migrate repo demo/example to Kotlin",
            "Semak repo demo/example dan refactor modul auth","Boleh refactor repo demo/example?","Semak repo demo/example, kemudian baiki ujian","Repo demo/example: refactor modul auth",
            "Baiki bug read-only filesystem dalam repo demo/example","Refactor repo demo/example, jangan merge dan padam","Jangan merge dan refactor repo demo/example","Semak repo demo/example, jangan merge, baiki ujian"))assertTrue(q,writes(q))
    }
    @Test fun aRequestToLookStaysReadOnly(){
        for(q in listOf("Semak repo demo/example","Tolong semak repo demo/example, jangan ubah apa-apa","Apa status repo demo/example?","Boleh semak repo demo/example?","Semak dan ringkaskan repo demo/example",
            "Refactor repo demo/example tanpa ubah","Refactor repo demo/example without making changes","Baiki repo demo/example, jangan push","Baiki repo demo/example, jangan buat perubahan lagi","Audit repo demo/example, read-only.","Audit repo demo/example, fokus pada regex.","Refactor repo demo/example, read-only",
            "Repo demo/example: audit kod, fokus pada regex","Guna GitHub untuk semak repo demo/example, baca sahaja","Audit repo demo/example, read-only, kemudian baiki","Refactor repo demo/example, jangan sentuh apa-apa","Refactor repo demo/example, jangan ubah kod atau README.md",
            "Audit repo demo/example, jangan merge dan padam","Audit repo demo/example, jangan padam, ubah atau merge","Audit repo demo/example, jangan merge dan baiki",
            "Refactor repo demo/example, read-only please","Refactor repo demo/example read-only sahaja","Audit repo demo/example in read-only mode please"))assertFalse(q,writes(q))
        assertFalse("a change needs the repository",McpChatTools.githubToolEligible("Refactor kod",null,"push_files",false))
        assertFalse("nothing is inherited",McpChatTools.githubToolEligible("Refactor repo demo/example",scope,"push_files",true))
    }
    @Test fun aNamedBranchOrFileStaysUntouched(){
        val q="Baiki repo demo/example, jangan ubah README.md atau docs/, jangan merge"
        assertTrue(writes(q));assertFalse(writes(q,args(path="README.md")));assertFalse(writes(q,args(path="docs/a.md")))
        val branch="Jangan push ke main, refactor repo demo/example di branch baru"
        assertTrue(writes(branch));assertFalse(writes(branch,args("main")))
        for(verb in listOf("sentuh","usik","kacau","libatkan","ubah fail","tukar isi")){
            val said="Refactor repo demo/example, jangan $verb README.md"
            assertTrue(said,writes(said));assertFalse(said,writes(said,args(path="README.md")))
            for(key in listOf("path","new_path","ref","head"))assertFalse(said+key,McpChatTools.githubActionAllowed(said,scope,"create_branch",args().put(key,"README.md"),false))
            assertFalse("an unknown operation could reach it",McpChatTools.discoveredGithubEligible(said,scope,"new_operation",false))
        }
        val pull=JSONObject().put("owner","demo").put("repo","example").put("head","kerja/satu").put("base","main").put("body","lihat README.md")
        assertTrue("opening a pull request changes nothing on main",McpChatTools.githubActionAllowed("Jangan push ke main, buka PR repo demo/example",scope,"create_pull_request",pull,false))
        assertFalse(McpChatTools.githubToolEligible("Merge PR 5 repo demo/example, jangan sentuh main",scope,"merge_pull_request",false))
    }
    @Test fun anUnknownOperationNeedsARequestForAChange(){
        for(q in listOf("Audit repo demo/example","Audit repo demo/example, read-only.","Semak GitHub","Guna GitHub untuk semak akaun","Refactor repo demo/example, jangan merge")){
            assertFalse(q,McpChatTools.discoveredGithubEligible(q,scope,"dispatch_workflow",false));assertFalse(q,McpChatTools.discoveredGithubActionAllowed(q,scope,"dispatch_workflow",args(),false))}
        assertTrue(McpChatTools.discoveredGithubEligible("Audit repo demo/example",scope,"list_code_alerts",false))
        assertTrue(McpChatTools.discoveredGithubEligible("Jalankan workflow repo demo/example",scope,"dispatch_workflow",false))
    }
    @Test fun mergingAndDeletingAreNamedByTheOwner(){
        for((q,tool) in listOf("Refactor repo demo/example" to "merge_pull_request","Refactor repo demo/example" to "delete_file","Refactor repo demo/example" to "issue_write",
            "Buka PR repo demo/example, jangan merge" to "merge_pull_request","Kemaskan repo demo/example, jangan padam" to "delete_file"))assertFalse(q+tool,McpChatTools.githubToolEligible(q,scope,tool,false))
        val merge="Merge PR #5 repo demo/example";val number=JSONObject().put("owner","demo").put("repo","example").put("pullNumber",5)
        assertTrue(McpChatTools.githubActionAllowed(merge,scope,"merge_pull_request",number,false))
        for(q in listOf("$merge, jangan sentuh README.md","$merge, jangan ubah branch kerja/dua"))assertFalse("its files are not known here: "+q,McpChatTools.githubActionAllowed(q,scope,"merge_pull_request",number,false))
        assertFalse(McpChatTools.githubToolEligible("Refactor repo demo/example, jangan merge PR 5 dan padam fail",scope,"delete_file",false))
        assertTrue(McpChatTools.githubToolEligible("Hapus fail lama repo demo/example",scope,"delete_file",false))
        assertTrue(McpChatTools.githubToolEligible("Balas #12 repo demo/example",scope,"add_issue_comment",false))
    }
    @Test fun aChangeThatWasNotMadeIsReported(){
        fun gaps(q:String)=McpChatTools.completionGaps(q,scope,emptyList(),emptySet(),false)
        assertEquals(1,gaps("Refactor repo demo/example").size)
        for(q in listOf("Semak repo demo/example","Semak repo demo/example, jangan ubah","Semak kod dan ujian repo demo/example"))assertEquals(q,0,gaps(q).size)
    }
}
