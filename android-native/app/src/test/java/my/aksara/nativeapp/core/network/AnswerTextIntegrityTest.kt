package my.aksara.nativeapp.core.network

import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import my.aksara.nativeapp.core.design.MarkdownTable
import my.aksara.nativeapp.core.design.normalizeChatMath
import my.aksara.nativeapp.core.design.normalizeSafeInlineMarkdown
import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.core.storage.MessageCodec
import my.aksara.nativeapp.core.storage.StreamingCheckpoint
import my.aksara.nativeapp.feature.chat.UnifiedContextEngine
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/**
 * What a provider wrote is what the user reads and what is stored, whatever the language and however the text was
 * split on the way. The same answers run through the gateway in `aksara-native-text-integrity.test.cjs`.
 */
class AnswerTextIntegrityTest {
    private val cases=JSONObject(listOf("../../contracts/multilingual-text.json","contracts/multilingual-text.json")
        .map(::File).first(File::isFile).readText()).getJSONArray("cases").let{rows->List(rows.length()){rows.getJSONObject(it).let{r->r.getString("name") to r.getString("text")}}}
    /** One UTF-16 unit at a time separates the halves of an emoji; seven separates words from their endings. */
    private fun splits(text:String)=listOf(text.map{it.toString()},text.chunked(7),listOf(text))
    private fun event(content:Any)="data: "+JSONObject().put("model","served/model").put("choices",JSONArray().put(JSONObject().put("delta",JSONObject().put("content",content))))
        // Half an emoji can only travel as an escape; no server can write it as UTF-8.
        .toString().map{if(it.isSurrogate())"\\u%04x".format(it.code) else it.toString()}.joinToString("")+"\n\n"
    private val finish="data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}]}\n\ndata: [DONE]\n\n"

    private fun <T> direct(block:(answer:(String,Int)->Pair<String,String>)->T):T{
        val web=MockWebServer();web.start()
        val wire=PublicInferenceWire(OkHttpClient())
        val provider=PublicProviderCatalog.provider("kilo").copy(base=web.url("/v1").toString())
        val turns=JSONArray().put(JSONObject().put("role","user").put("content","Uji"))
        return try{block{body,size->
            web.enqueue(MockResponse().setHeader("Content-Type","text/event-stream").setChunkedBody(body,size))
            val shown=StringBuilder();var reply=""
            runBlocking{withTimeout(20_000){wire.stream(provider,wire.request(provider,PublicProviderCatalog.Model("test/model"),"S",turns)){
                ChatEvent.Done(it.text,provider.id,emptyList())}.collect{e->when(e){is ChatEvent.Delta->shown.append(e.text);is ChatEvent.Done->reply=e.reply;else->Unit}}}}
            shown.toString() to reply}
        }finally{web.shutdown()}
    }
    @Test fun aDirectAnswerIsShownUnchanged()=direct{answer->
        for((name,text) in cases)for(split in splits(text))for(size in listOf(1,8192))
            assertEquals(name,text to text,answer(split.joinToString(""){event(it)}+finish,size))
        assertEquals("Identical consecutive deltas are separate text","ha ha ha!!",answer(listOf("ha"," ha"," ha","!","!").joinToString(""){event(it)}+finish,8192).first)
    }
    @Test fun typedContentPartsReadAsOneText()=direct{answer->
        fun parts(text:String)=JSONArray().put(JSONObject().put("type","thinking").put("thinking","private")).put(JSONObject().put("type","text").put("text",text))
        assertEquals("menyapu lantai" to "menyapu lantai",answer(event(parts("menya"))+event("pu ")+event(parts("lantai"))+finish,8192))
        val profile=PersonalProviderVault.Profile("openai_compatible","served/model")
        val buffered=JSONObject().put("model","served/model").put("choices",JSONArray().put(JSONObject().put("finish_reason","stop").put("message",
            JSONObject().put("content",JSONArray().put(parts("menya").get(1)).put(parts("pu").get(1))))))
        assertEquals("Nothing is put between parts","menyapu",PersonalInferenceWire.parse(profile,buffered).first)
    }
    @Test fun everyPersonalProviderDialectKeepsTheText(){
        fun openai(t:String)=JSONObject().put("choices",JSONArray().put(JSONObject().put("delta",JSONObject().put("content",t))))
        fun anthropic(t:String)=JSONObject().put("type","content_block_delta").put("index",0).put("delta",JSONObject().put("type","text_delta").put("text",t))
        fun gemini(t:String)=JSONObject().put("candidates",JSONArray().put(JSONObject().put("content",JSONObject().put("parts",
            JSONArray().put(JSONObject().put("text","private").put("thought",true)).put(JSONObject().put("text",t))))))
        for((dialect,frame) in listOf<Pair<String,(String)->JSONObject>>("openai" to ::openai,"anthropic" to ::anthropic,"gemini" to ::gemini))
            for((name,text) in cases)for(split in splits(text)){
                val decoder=PersonalSseDecoder(dialect)
                assertEquals("$dialect / $name",text,split.joinToString(""){decoder.accept(frame(it).toString())})
                assertEquals(text,decoder.text)
            }
    }
    @Test fun appendOnlyVoiceCommitIsAnExactCorrelatedPreDeltaStage(){
        assertEquals(ChatEvent.Stage(VOICE_TEXT_COMMITTED),Ndjson.parse("""{"type":"stage","phase":"voice_text_committed"}"""))
        assertNull(Ndjson.parse("""{"type":"stage","phase":"voice_text_committed_extra"}"""))
        assertEquals(ChatEvent.Stage("researching"),Ndjson.parse("""{"type":"stage","phase":"researching"}"""))
        assertTrue(voiceCommitAdmitted(true,true,null,false))
        assertFalse(voiceCommitAdmitted(false,true,null,false))
        assertFalse(voiceCommitAdmitted(true,false,null,false))
        assertFalse(voiceCommitAdmitted(true,true,1L,false))
        assertFalse(voiceCommitAdmitted(true,true,null,true))
    }
    @Test fun aGatewayAnswerIsReadUnchanged(){
        for((name,text) in cases){
            for(split in splits(text))assertEquals(name,text,split.joinToString(""){
                (Ndjson.parse(JSONObject().put("type","delta").put("text",it).toString()) as ChatEvent.Delta).text})
            assertEquals(name,text,(Ndjson.parse(JSONObject().put("type","done").put("reply",text).toString()) as ChatEvent.Done).reply)
            for(split in splits(text)){
                val filter=NativeActionFrame(listOf("web.read"),"0123456789abcdef0123456789abcdef")
                assertEquals(name,text,split.joinToString(""){filter.delta(it)}+filter.tail())
            }
        }
    }
    @Test fun aStoredAnswerIsReadBackUnchanged(){
        for((name,text) in cases){
            val bytes=MessageCodec.encode(Message("m","assistant",text,at=1)).toString().toByteArray()
            assertEquals(name,text,MessageCodec.decode(JSONObject(String(bytes,Charsets.UTF_8))).text)
            assertEquals(name,text,StreamingCheckpoint.decode(String(StreamingCheckpoint("m",1,text).encode().toByteArray(),Charsets.UTF_8)).text)
        }
    }
    /** Up to the Markdown renderer. The renderer itself draws into an Android view and is not exercised here. */
    @Test fun preparingAnAnswerForDisplayDoesNotRewriteIt(){
        for((name,text) in cases){
            assertEquals(name,text,UnifiedContextEngine.visibleAssistantText(text))
            assertEquals(name,text,UnifiedContextEngine.visibleAssistantText(text,streaming=true))
            assertEquals(name,text,normalizeSafeInlineMarkdown(normalizeChatMath(text)))
            if(name!="Markdown")assertEquals(name,text.trim(),MarkdownTable.split(text).joinToString("\n"){(it as MarkdownTable.Block.Text).text}.trim())
        }
    }
    @Test fun everyRouteAsksForTheSameCareInWriting(){
        val provider=PublicProviderCatalog.provider("kilo");val turns=JSONArray().put(JSONObject().put("role","user").put("content","Uji"))
        fun body(model:PublicProviderCatalog.Model)=okio.Buffer().also{PublicInferenceWire(OkHttpClient()).request(provider,model,"S",turns).body!!.writeTo(it)}.readUtf8().let(::JSONObject)
        assertEquals(0.35,body(PublicProviderCatalog.Model("a/b")).getDouble("temperature"),0.0)
        assertEquals(0.35,body(PublicProviderCatalog.Model("a/b",temperature=true)).getDouble("temperature"),0.0)
        assertFalse("A model whose endpoint does not list the parameter is not sent it",body(PublicProviderCatalog.Model("a/b",temperature=false)).has("temperature"))
        val rows=PublicProviderCatalog.parse(provider,JSONArray("""[{"id":"x/tuned:free","supported_parameters":["temperature","tools"]},
            {"id":"x/fixed:free","supported_parameters":["max_tokens"]},{"id":"x/unknown:free"}]"""))
        assertEquals(listOf(true,false,null),rows.map{it.temperature})
        rows.forEach{assertEquals(it,PublicProviderCatalog.Model.fromJson(it.toJson()))}
    }
}
