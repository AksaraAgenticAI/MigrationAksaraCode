package my.aksara.nativeapp.feature.chat

import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import my.aksara.nativeapp.core.mcp.ConnectorSharingPolicy
import my.aksara.nativeapp.core.mcp.McpConnectorCatalog
import my.aksara.nativeapp.core.mcp.McpIntegrationService
import my.aksara.nativeapp.core.mcp.StreamableMcpClient
import my.aksara.nativeapp.core.network.ChatApi
import my.aksara.nativeapp.core.network.ChatEvent
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** A whole connector task: the real loop and the real gateway client against a scripted gateway and one connector that writes. */
class ConnectorTaskTest {
    private val asked=CopyOnWriteArrayList<JSONObject>()
    private val approvals=CopyOnWriteArrayList<McpChatTools.Approval>()
    private val writes=CopyOnWriteArrayList<String>()
    private var mode=ConnectorSharingPolicy.Mode.AUTOMATIC
    private val server=McpIntegrationService.ServerSummary("connector-netlify","Notes",requireNotNull(McpConnectorCatalog.find("connector-netlify")).endpoint,setOf("add_note"),1L,authenticated=true)
    private val tool=StreamableMcpClient.Tool("add_note","Add a note",JSONObject("""{"type":"object","properties":{"text":{"type":"string"}},"required":["text"]}"""))
    private val host=object:McpChatTools.Host{
        override fun registrations()=listOf(server)
        override suspend fun ensureConnected(id:String)=listOf(tool)
        override fun discoveryReport(id:String)=null
        override fun eligibleScopedRead(expected:McpIntegrationService.ServerSummary,tool:String)=false
        override suspend fun callTool(server:McpIntegrationService.ServerSummary,tool:StreamableMcpClient.Tool,arguments:JSONObject,scopedRead:ConnectorSharingPolicy.Snapshot?):StreamableMcpClient.ToolResult{
            writes+=arguments.getString("text")
            return StreamableMcpClient.ToolResult(JSONArray().put(JSONObject().put("type","text").put("text","Saved.")),false)
        }
        override fun sharing()=ConnectorSharingPolicy.Snapshot(mode,"r")
        override fun label(english:String,malay:String)=english
    }
    private val model=mapOf("ilmu" to "ilmu-mini-v3.3","groq" to "openai/gpt-oss-120b")
    private fun failure(status:Int,code:String?="MAIN_PROVIDER_REFUSED")=MockResponse().setResponseCode(status).setBody(JSONObject().put("error","x").also{o->code?.let{o.put("code",it)}}.toString())
    /** [selection] answers the n-th selection that a provider was asked for; null is the ordinary reply: write once, then answer. */
    private fun run(approve:(McpChatTools.Approval)->Boolean={true},selection:(String,Int)->MockResponse?):ChatEvent.Done?{
        asked.clear();approvals.clear();writes.clear()
        return MockWebServer().use{web->
            web.dispatcher=object:Dispatcher(){override fun dispatch(request:RecordedRequest):MockResponse{
                val body=JSONObject(request.body.readUtf8());asked+=body
                val reply=JSONObject().put("nativeProtocol",1).put("nativeMcpProtocol",2)
                if(body.optBoolean("discover")){val id=if(body.optString("avoid")=="ilmu")"groq" else "ilmu";return MockResponse().setBody(reply.put("provider",id).put("model",model[id]).toString())}
                val id=body.getString("recipient");val turn=asked.count{it.optString("recipient")==id}
                selection(id,turn)?.let{return it}
                reply.put("provider",id).put("model",model[id]).put("toolsUsed",JSONArray()).put("nativeDecision",true)
                val index=Regex("\"index\":(\\d+)").find(body.getString("question").substringAfter('\n'))!!.groupValues[1].toInt()
                if(body.getString("question").contains("Saved."))reply.put("reply","""{"answer":"Done, the note is saved."}""")
                else reply.put("reply","""{"index":$index,"arguments":{"text":"susu"}}""").put("continuation",JSONObject().put("provider",id).put("model",model[id]).put("id","call-$turn")
                    .put("args",JSONObject().put("decision","call").put("index",index).put("arguments_json","""{"text":"susu"}""")).put("signature",""))
                return MockResponse().setBody(reply.toString())
            }}
            runBlocking{McpChatTools.run(host,ChatApi(web.url("/").toString().removeSuffix("/"),OkHttpClient()),"Tambah nota susu",{approvals+=it;approve(it)},{_,_->},{true},targetIds=listOf(server.id))}
        }
    }
    private fun recipients()=asked.filter{it.has("recipient")}.map{it.getString("recipient")}
    private fun disclosures()=approvals.filter{it.tool.contains("disclosure")}

    @Test fun ilmuDoesTheWholeTaskWhileItAnswers(){
        val done=run{_,_->null}
        assertEquals("Done, the note is saved.",done!!.reply);assertEquals(listOf("ilmu","ilmu"),recipients());assertEquals(listOf("susu"),writes)
        assertEquals(1,disclosures().size)
    }
    @Test fun aRefusalBeforeAnyActionGoesToANewRecipientThatTheOwnerApprovesByName(){
        for(sharing in listOf(ConnectorSharingPolicy.Mode.AUTOMATIC,ConnectorSharingPolicy.Mode.ASK)){
            mode=sharing
            val done=run{id,_->if(id=="ilmu")failure(503) else null}
            assertEquals("Done, the note is saved.",done!!.reply);assertEquals("groq",done.provider)
            assertEquals(listOf("ilmu","groq","groq"),recipients());assertEquals("written once",listOf("susu"),writes)
            assertTrue(disclosures()[0].server.contains("ilmu"));assertTrue(disclosures()[1].server.contains("groq"))
            assertEquals(if(sharing==ConnectorSharingPolicy.Mode.ASK)3 else 2,disclosures().size)
        }
    }
    @Test fun theNewRecipientGetsNothingWithoutApproval(){
        run({!it.server.contains("groq")}){id,_->if(id=="ilmu")failure(503) else null}
        assertEquals(listOf("ilmu"),recipients());assertTrue(writes.isEmpty())
        // Stop while the approval is open.
        assertTrue(runCatching{run({if(it.server.contains("groq"))throw CancellationException("stop");true}){id,_->if(id=="ilmu")failure(503) else null}}.exceptionOrNull() is CancellationException)
        assertEquals(listOf("ilmu"),recipients());assertTrue(writes.isEmpty())
    }
    @Test fun anErrorThatIsNotIlmusOwnRefusalChangesNothing(){
        for(status in listOf(400,429,499,503)){
            run{_,_->failure(status,code=null)}
            assertEquals("HTTP $status",listOf("ilmu"),recipients());assertEquals(1,asked.count{it.optBoolean("discover")});assertTrue(writes.isEmpty())
        }
    }
    @Test fun afterAWriteTheTaskEndsWithItsReceiptAndNeverWritesAgain(){
        val done=run{_,turn->if(turn>1)failure(503) else null}
        assertEquals(listOf("ilmu","ilmu"),recipients());assertEquals(listOf("susu"),writes)
        assertEquals("mcp_private_partial",done!!.researchStatus);assertTrue(done.reply,done.reply.contains("add_note: result received"))
        // The same when the provider that took over fails later.
        run{id,turn->if(id=="ilmu"||turn>1)failure(503) else null}
        assertEquals(listOf("ilmu","groq","groq"),recipients());assertEquals(listOf("susu"),writes)
    }
}
