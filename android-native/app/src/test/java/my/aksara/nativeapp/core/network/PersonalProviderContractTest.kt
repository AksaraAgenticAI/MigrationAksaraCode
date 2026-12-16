package my.aksara.nativeapp.core.network

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PersonalProviderContractTest {
    @Test fun mediaDiscoveryDoesNotDependOnAnInventedProbeModel(){
        val q="Jana imej taman 2048x2048 max quality"
        assertTrue(PersonalMediaRequest.mayRequestMedia(q))
        assertNull(PersonalMediaRequest.naturalCommand(PersonalProviderVault.Profile("openai","gpt-image-1"),q))
        assertNotNull(PersonalMediaRequest.naturalCommand(PersonalProviderVault.Profile("openai","gpt-image-2.6-flare"),q))
        assertTrue(PersonalMediaRequest.mayRequestMedia("Jana audio voice custom: Good morning"))
        assertFalse(PersonalMediaRequest.mayRequestMedia("Jangan jana video taman"))
        assertFalse(PersonalMediaRequest.mayRequestMedia("Buat prompt gambar taman"))
        assertFalse(PersonalMediaRequest.mayRequestMedia("Terangkan gambar ini",true))
    }
    @Test fun explicitMediaDiscoveryUsesExactRequestedModelAndContract(){
        val model="vendor/video"
        val row=PersonalProviderCatalog.Model(model,null,null,setOf("text_to_video","video_duration:8","video_resolution:1080p","video_aspect:16:9"),outputModalities=setOf("video"),mediaAdapter="openrouter_video")
        val q="/agent run premiumvideo: openrouter/vendor/video 8 1080p 16:9: garden"
        val task=PersonalMediaRequest.explicitRequest(q)!!
        val selected=PersonalMediaRequest.selectDiscoveredProfile("openrouter",listOf(row.copy(id="vendor/other"),row),q)!!
        assertEquals(model,selected.model)
        assertTrue(PersonalMediaRequest.supportsRequest(selected,task))
        assertNull(PersonalMediaRequest.selectDiscoveredProfile("openrouter",listOf(row.copy(id="vendor/other")),q))
        assertNull(PersonalMediaRequest.selectDiscoveredProfile("openrouter",listOf(row),q.replace(" 8 "," 9 ")))
        assertNull(PersonalMediaRequest.selectDiscoveredProfile("gemini",listOf(row),q))
        assertNull(PersonalMediaRequest.selectDiscoveredProfile("openrouter",listOf(row),"/agent run recovervideo: 123e4567-e89b-12d3-a456-426614174000"))
    }
    @Test fun omniUsesDocumented4kUriDeliveryAndDefaultDuration(){
        val profile=PersonalProviderVault.Profile("gemini","gemini-omni-1.2-flash")
        val cmd=PersonalMediaRequest.naturalCommand(profile,"Jana video taman 4K")!!
        val task=PersonalMediaRequest.parse("premiumvideo",cmd.substringAfter("premiumvideo: "))
        assertEquals(10,task.seconds)
        assertEquals("4k",task.size)
        val req=PersonalMediaWire.request(task,"fixture-key")
        val buffer=okio.Buffer();req.body!!.writeTo(buffer)
        val format=JSONObject(buffer.readUtf8()).getJSONObject("response_format")
        assertEquals("4k",format.getString("resolution"))
        assertEquals("uri",format.getString("delivery"))
    }
    @Test fun geminiVideoLocatorCannotRedirectCredential(){
        fun response(uri:String)=JSONObject().put("steps",org.json.JSONArray().put(JSONObject().put("type","model_output")
            .put("content",org.json.JSONArray().put(JSONObject().put("type","video").put("mime_type","video/mp4").put("uri",uri)))))
        assertEquals("abc-123",PersonalMediaWire.geminiVideoFileId(response("files/abc-123")))
        assertEquals("abc-123",PersonalMediaWire.geminiVideoFileId(response("https://generativelanguage.googleapis.com/v1beta/files/abc-123:download?alt=media")))
        assertThrows(IllegalArgumentException::class.java){PersonalMediaWire.geminiVideoFileId(response("https://other.example/files/abc-123"))}
        val request=PersonalMediaWire.geminiFileRequest("abc-123","fixture-key",true)
        assertEquals("generativelanguage.googleapis.com",request.url.host)
        assertEquals("fixture-key",request.header("x-goog-api-key"))
    }
    @Test fun imageQualityAndDimensionsFollowActualProviderContracts(){
        val openai=PersonalMediaRequest.parse("premiumimage","gpt-image-2.6-sunburst 3840x2160 max: garden")
        val openaiWire=okio.Buffer();PersonalMediaWire.request(openai,"fixture-key").body!!.writeTo(openaiWire)
        val openaiJson=JSONObject(openaiWire.readUtf8())
        assertEquals("3840x2160",openaiJson.getString("size"))
        assertEquals("max",openaiJson.getString("quality"))
        assertThrows(IllegalArgumentException::class.java){PersonalMediaRequest.parse("premiumimage","gpt-image-2 3840x2160 max: garden")}
        assertThrows(IllegalArgumentException::class.java){PersonalMediaRequest.parse("premiumimage","gpt-image-2.6-flare 3840x3840 high: garden")}
        assertTrue(PersonalMediaRequest.supportsOpenAiImageParameters("gpt-image-2","auto","auto"))
        val model=PersonalProviderCatalog.openRouterImages(JSONObject("""{"data":[{"id":"vendor/image","supported_parameters":{"resolution":{"values":["1K","2K","4K"]},"aspect_ratio":{"values":["16:9","1:1"]},"quality":{"values":["high","low"]}}}]}""")).single()
        val profile=PersonalProviderVault.Profile("openrouter",model.id,outputModalities=model.outputModalities,discoveredMediaAdapter=model.mediaAdapter,mediaMethods=model.methods)
        val task=my.aksara.nativeapp.feature.chat.AutonomousCore.parse(PersonalMediaRequest.naturalCommand(profile,"Jana imej taman 4K 16:9 high quality")!!).personalMedia!!
        assertTrue(PersonalMediaRequest.supportsRouterImageParameters(profile,task.size,task.quality,task.renderQuality))
        assertFalse(PersonalMediaRequest.supportsRouterImageParameters(profile,"4K","9:16","high"))
        val routerWire=okio.Buffer();PersonalMediaWire.request(task,"fixture-key").body!!.writeTo(routerWire)
        val routerJson=JSONObject(routerWire.readUtf8())
        assertEquals("4K",routerJson.getString("resolution"))
        assertEquals("16:9",routerJson.getString("aspect_ratio"))
        assertEquals("high",routerJson.getString("quality"))
    }

    @Test fun nanoBananaSendsRequestedSizeAndAspectInNativeFormat(){
        val task=PersonalMediaRequest.parse("premiumimage","gemini/gemini-nano-banana-3 4K 16:9: garden")
        val req=PersonalMediaWire.request(task,"fixture-key")
        val buffer=okio.Buffer();req.body!!.writeTo(buffer)
        val format=JSONObject(buffer.readUtf8()).getJSONObject("response_format")
        assertEquals("4K",format.getString("image_size"))
        assertEquals("16:9",format.getString("aspect_ratio"))
        assertThrows(IllegalArgumentException::class.java){PersonalMediaRequest.parse("premiumimage","gemini/gemini-nano-banana-2.1 8K 1:1: garden")}
    }
    @Test fun directMcpReplayAcceptsFullSelectedGuideWithoutGatewayCeiling(){
        val text="Selected procedure: "+"x".repeat(64_000)
        for(provider in PersonalProviderCatalog.providers){
            val rows=PersonalMcpReplay(provider.id,text).requestHistory()
            val row=rows.getJSONObject(0)
            val actual=if(provider.id=="gemini")row.getJSONArray("parts").getJSONObject(0).getString("text") else row.getString("content")
            assertEquals(text,actual)
        }
    }
    @Test fun mistralSpeechUsesNativeWireAndExactModel(){
        val profile=PersonalProviderVault.Profile("mistral","voxtral-mini-tts-3-0")
        val cmd=PersonalMediaRequest.naturalCommand(profile,"Jana audio: Selamat pagi")!!
        val task=PersonalMediaRequest.parse("premiumspeech",cmd.substringAfter("premiumspeech: "))
        assertEquals("gb_jane_neutral",task.voice)
        val request=PersonalMediaWire.request(task,"fixture-key")
        assertEquals("https://api.mistral.ai/v1/audio/speech",request.url.toString())
        val buffer=okio.Buffer()
        request.body!!.writeTo(buffer)
        val body=JSONObject(buffer.readUtf8())
        assertEquals("voxtral-mini-tts-3-0",body.getString("model"))
        assertEquals("gb_jane_neutral",body.getString("voice_id"))
        assertEquals("wav",body.getString("response_format"))
    }
    @Test fun typedInputMetadataWorksAcrossProvidersAndNegativeWins(){
        val row=JSONObject("""{"input_modalities":[{"type":"text"},{"type":"image"}],"output_modalities":[{"type":"text"}]}""")
        for(provider in listOf("openai","anthropic","gemini","deepseek","openrouter","groq","mistral")){
            assertTrue(PersonalProviderDiscovery.supportsModelInput(provider,"fixture-model",row,setOf("text","image")))
        }
        row.put("capabilities",JSONObject().put("vision",false))
        assertFalse(PersonalProviderDiscovery.supportsModelInput("mistral","fixture-model",row,setOf("text","image")))
    }
    @Test fun additionalOpenAiTranscriptionModelsUseNativeEndpoint(){
        for(model in listOf("gpt-4o-transcribe","gpt-4o-mini-transcribe")){
            assertEquals("openai_transcription",PersonalProviderCatalog.mediaAdapter("openai",model))
        }
    }
    @Test fun routerVideoUsesAdvertisedQualityAndNonDefaultAspect(){
        val rows=PersonalProviderCatalog.openRouterVideos(JSONObject("""{"data":[{"id":"vendor/quality","required_input_modalities":["text"],"supported_durations":[8],"supported_resolutions":["720p","2K"],"supported_aspect_ratios":["1:1","21:9"]}]}"""))
        val profile=PersonalMediaRequest.selectDiscoveredProfile("openrouter",rows,"Jana video taman 8 saat kualiti tinggi 1:1")!!
        val cmd=PersonalMediaRequest.naturalCommand(profile,"Jana video taman 8 saat kualiti tinggi 1:1")!!
        val task=my.aksara.nativeapp.feature.chat.AutonomousCore.parse(cmd).personalMedia!!
        assertEquals("2K",task.size)
        assertEquals("1:1",task.quality)
        assertEquals(8,task.seconds)
        assertNull(PersonalMediaRequest.naturalCommand(profile,"Jana video taman 8 saat 4K 1:1"))
        assertNull(PersonalMediaRequest.naturalCommand(profile,"Jana video taman 8 saat 2K 9:16"))
    }
    @Test fun mcpImageIsEncodedOnceOnOriginalUserTurnWithReplay(){
        val png="iVBORw0KGgo="
        val media=JSONArray().put(JSONObject().put("mimeType","image/png").put("data",png))
        val turns=JSONArray().put(JSONObject().put("role","user").put("content","inspect"))
        for(id in listOf("openai","anthropic","openrouter","gemini")){
            val history=PersonalMcpReplay(id,"inspect").requestHistory()
            history.put(JSONObject().put("role","assistant").put("content","replay-marker"))
            val request=PersonalInferenceWire.request(PersonalProviderVault.Profile(id,"model-test",toolCalling=true),
                "synthetic-test-key","shared",turns,1000,images=PersonalInferenceWire.images(id,media),
                toolSelection=true,mcpSelection=true,mcpHistory=history)
            val buffer=okio.Buffer()
            request.body!!.writeTo(buffer)
            val encoded=buffer.readUtf8()
            assertEquals(2,encoded.split(png).size)
            assertTrue(encoded.contains("replay-marker"))
            assertTrue(encoded.contains(PersonalToolSelection.MCP_NAME))
            assertFalse(history.toString().contains(png))
        }
    }

    @Test fun calculatorFunctionChecksExactArgumentsAcrossExistingAdapters(){
        val openrouter=JSONObject("""{"choices":[{"finish_reason":"tool_calls","message":{"tool_calls":[{"type":"function","function":{"name":"aksara_calculate","arguments":"{\"expression\":\"37 * 24\"}"}}]}}]}""")
        val gemini=JSONObject("""{"candidates":[{"finishReason":"STOP","content":{"parts":[{"functionCall":{"name":"aksara_calculate","args":{"expression":"37*24"}}}]}}]}""")
        val anthropic=JSONObject("""{"stop_reason":"tool_use","content":[{"type":"tool_use","name":"aksara_calculate","input":{"expression":"37*24"}}]}""")
        for((id,data) in listOf("openrouter" to openrouter,"gemini" to gemini,"anthropic" to anthropic)){
            assertTrue(PersonalToolSelection.calculatorMatched(data,id,"37*24"))
            assertFalse(PersonalToolSelection.calculatorMatched(data,id,"37*25"))
            val body=JSONObject();PersonalToolSelection.applyCalculator(body,id)
            assertTrue(body.toString().contains("aksara_calculate"))
        }
        assertFalse(CalculatorFunctionContract.matches(JSONObject().put("expression","37*24").put("extra","bad"),"37*24"))
    }
    @Test fun fixedOriginAndProviderSpecificAuthentication(){
        val key="synthetic-test-key"
        for(provider in PersonalProviderCatalog.providers){
            val request=PersonalProviderDiscovery.request(provider.id,key)
            assertEquals("https",request.url.scheme)
            assertEquals(provider.modelsUrl,request.url.toString())
            assertNull(request.url.query)
            assertFalse(request.url.toString().contains(key))
            assertEquals("GET",request.method)
            val headers=listOf("Authorization","x-api-key","x-goog-api-key").mapNotNull{request.header(it)}
            assertEquals(1,headers.size)
            assertTrue(headers.single().endsWith(key))
        }
        assertThrows(IllegalStateException::class.java){PersonalProviderDiscovery.request("https://evil.invalid",key)}
        assertThrows(IllegalArgumentException::class.java){PersonalProviderDiscovery.request("openai","test-key\nInjected")}
    }
    @Test fun cataloguePreservesActualModelIdsAndDoesNotInventLimits(){
        val response=JSONObject("""{"models":[{"name":"models/model-a","inputTokenLimit":2000000,"outputTokenLimit":65536,"supportedGenerationMethods":["generateContent"]},{"name":"models/model-b"},{"name":"bad model"},{"name":"models/model-a"}]}""")
        val rows=PersonalProviderCatalog.parse("gemini",response)
        assertEquals(listOf("model-a","model-b"),rows.map{it.id})
        assertEquals(2000000,rows[0].contextTokens)
        assertEquals(65536,rows[0].outputTokens)
        assertTrue(rows[0].methods.contains("generateContent"))
        assertNull(rows[1].contextTokens)
        assertNull(rows[1].outputTokens)
        val premium=PersonalProviderCatalog.parse("openrouter",JSONObject("""{"data":[{"id":"vendor/premium","context_length":1000000}]}"""))
        assertEquals("vendor/premium",premium.single().id)
        assertEquals(1000000,premium.single().contextTokens)
        assertNull(premium.single().outputTokens)
    }
    @Test fun mediaMetadataIsSeparateFromRegisteredExecutionAdapter(){
        val rows=PersonalProviderCatalog.parse("openrouter",JSONObject("""{"data":[{"id":"vendor/video","architecture":{"output_modalities":["text","video"]}}]}"""))
        assertEquals(setOf("text","video"),rows.single().outputModalities)
        assertNull(rows.single().mediaAdapter)
        val image=PersonalProviderCatalog.parse("openai",JSONObject("""{"data":[{"id":"gpt-image-1"}]}""")).single()
        assertEquals("openai_image",image.mediaAdapter)
        assertTrue(image.outputModalities.isEmpty())
        assertEquals("gemini_video",PersonalProviderVault.Profile("gemini","gemini-omni-1.2-flash").mediaAdapter)
        assertNull(PersonalProviderVault.Profile("gemini","unknown",outputModalities=setOf("video")).mediaAdapter)
    }
    @Test fun credentialDebugRepresentationIsRedacted(){
        val credential=PersonalProviderVault.Credential(PersonalProviderVault.Profile("openai","model-test"),"synthetic-test-key")
        assertFalse(credential.toString().contains("synthetic-test-key"))
        assertFalse(credential.profile.toString().contains("synthetic-test-key"))
    }

    @Test fun personalAdaptersUseRealModelAndExplicitOutputBudget(){
        val turns=org.json.JSONArray().put(JSONObject().put("role","user").put("content","test"))
        for(p in PersonalProviderCatalog.providers){
            val profile=PersonalProviderVault.Profile(p.id,"model-test",1000000,16000)
            val request=PersonalInferenceWire.request(profile,"synthetic-test-key","shared",turns,12000,true)
            assertEquals("https",request.url.scheme)
            assertEquals("POST",request.method)
            assertFalse(request.url.toString().contains("synthetic-test-key"))
            val buffer=okio.Buffer();request.body!!.writeTo(buffer)
            val body=JSONObject(buffer.readUtf8())
            assertFalse(body.toString().contains("synthetic-test-key"))
            when(p.id){
                "gemini"->{assertEquals(12000,body.getJSONObject("generationConfig").getInt("maxOutputTokens"));assertEquals("sse",request.url.queryParameter("alt"))}
                "anthropic"->{assertEquals(12000,body.getInt("max_tokens"));assertEquals("model-test",body.getString("model"))}
                else->{assertEquals(12000,body.getInt(if(p.id in setOf("openai","groq"))"max_completion_tokens"else"max_tokens"));assertEquals("model-test",body.getString("model"))}
            }
        }
    }
    @Test fun sseSeparatesHiddenReasoningAndRequiresTerminalEvidence(){
        val d=PersonalSseDecoder("openai")
        assertEquals("",d.accept("""{"model":"actual-model","choices":[{"delta":{"reasoning_content":"hidden"}}]}"""))
        assertEquals("visible",d.accept("""{"choices":[{"delta":{"content":"visible"}}]}"""))
        assertFalse(d.terminal)
        d.accept("""{"choices":[{"finish_reason":"stop","delta":{}}]}""")
        d.accept("[DONE]")
        assertTrue(d.terminal);assertEquals("visible",d.text);assertEquals("actual-model",d.model)
        val broken=PersonalSseDecoder("openai")
        assertThrows(java.io.IOException::class.java){broken.accept("[DONE]")}
        val gemini=PersonalSseDecoder("gemini")
        assertEquals("visible",gemini.accept("""{"modelVersion":"observed","candidates":[{"content":{"parts":[{"thought":true,"text":"hidden"},{"text":"visible"}]},"finishReason":"MAX_TOKENS"}]}"""))
        assertTrue(gemini.terminal);assertTrue(gemini.truncated)
        val claude=PersonalSseDecoder("anthropic")
        claude.accept("""{"type":"message_start","message":{"model":"claude-test"}}""")
        assertEquals("",claude.accept("""{"type":"content_block_delta","delta":{"type":"thinking_delta","thinking":"hidden"}}"""))
        assertEquals("text",claude.accept("""{"type":"content_block_delta","delta":{"type":"text_delta","text":"text"}}"""))
        claude.accept("""{"type":"message_delta","delta":{"stop_reason":"end_turn"}}""")
        claude.accept("""{"type":"message_stop"}""")
        assertTrue(claude.terminal);assertEquals("text",claude.text)
    }


    @Test fun personalResponsesRejectAmbiguousAndCrossProtocolCompletion(){
        val claude=PersonalSseDecoder("anthropic")
        claude.accept("""{"type":"content_block_delta","delta":{"type":"text_delta","text":"partial"}}""")
        claude.accept("""{"type":"message_delta","delta":{"stop_reason":"end_turn"}}""")
        assertThrows(java.io.IOException::class.java){claude.accept("[DONE]")}
        assertFalse(claude.terminal)
        claude.accept("""{"type":"message_stop"}""")
        assertTrue(claude.terminal)
        val openai=PersonalSseDecoder("openai")
        assertThrows(java.io.IOException::class.java){openai.accept("""{"choices":[{"index":0,"delta":{"content":"A"}},{"index":1,"delta":{"content":"B"}}]}""")}
        assertThrows(java.io.IOException::class.java){openai.accept("""{"choices":[{"index":1,"delta":{"content":"B"}}]}""")}
        assertEquals("",openai.text)
        val gemini=PersonalSseDecoder("gemini")
        assertThrows(java.io.IOException::class.java){gemini.accept("""{"candidates":[{"content":{"parts":[{"text":"A"}]}},{"content":{"parts":[{"text":"B"}]}}]}""")}
        assertFalse(gemini.terminal)
        val profile=PersonalProviderVault.Profile("openai","model-test")
        assertThrows(ApiFailure::class.java){PersonalInferenceWire.parse(profile,JSONObject("""{"choices":[{"finish_reason":"stop","message":{"content":"A"}},{"finish_reason":"stop","message":{"content":"B"}}]}"""))}
        assertThrows(ApiFailure::class.java){PersonalInferenceWire.parse(profile,JSONObject("""{"error":{"message":"failed"},"choices":[{"finish_reason":"stop","message":{"content":"A"}}]}"""))}
        assertEquals("A",PersonalInferenceWire.parse(profile,JSONObject("""{"choices":[{"finish_reason":"stop","message":{"content":"A"}}]}""")).first)
    }

    @Test fun knownModelWindowExpandsSharedContextWithoutChangingUnknownDefaults(){
        val access=PersonalProviderVault.Access("BYOK","openai",8192,1)
        val known=PersonalProviderVault.Profile("openai","model-test",1000000,16000)
        val limits=PersonalContextBudget.limits(known,access,28000)
        assertTrue(limits.chars>60000)
        assertTrue(limits.turns>24)
        assertEquals(PersonalContextBudget.Limits(28000,24),PersonalContextBudget.limits(known.copy(contextTokens=null),access,28000))
        assertEquals(limits,PersonalContextBudget.limits(known,access,28000,100000)) // Both estimates remain above the local history ceiling.
        val smaller=known.copy(contextTokens=100000)
        assertEquals(PersonalContextBudget.limits(smaller,access,28000).chars-100000,
            PersonalContextBudget.limits(smaller,access,28000,100000).chars)
    }
    @Test fun contextMetadataIsAdvisoryAndUsesActualIdentitySize(){
        val access=PersonalProviderVault.Access("BYOK","openai",4096,1)
        val known=PersonalProviderVault.Profile("openai","fixture",32768,8192)
        val budget=PersonalContextBudget.limits(known,access,28000,2000,10000)
        assertTrue(budget.chars>60000)
        assertEquals(budget.chars-1000,PersonalContextBudget.limits(known,access,28000,3000,10000).chars)
        val gemini=known.copy(provider="gemini")
        assertEquals(budget.chars+4096*3,PersonalContextBudget.limits(gemini,access.copy(provider="gemini"),28000,2000,10000).chars)
    }

    @Test fun automaticTranscriptionDiscoversModelsOnlyForSelectedAudio(){
        val row=PersonalProviderCatalog.openRouterTranscriptions(JSONObject("""{"data":[{"id":"vendor/transcribe","input_modalities":[{"type":"audio"}],"output_modalities":[{"type":"transcription"}]}]}""")).single()
        val profile=PersonalMediaRequest.selectDiscoveredProfile("openrouter",listOf(row),"Transkripsikan audio ini",referenceAudio=true)!!
        val task=my.aksara.nativeapp.feature.chat.AutonomousCore.parse(PersonalMediaRequest.naturalCommand(profile,"Transkripsikan audio ini",referenceAudio=true)!!).personalMedia!!
        assertTrue(task.transcription)
        assertTrue(task.requiresAudio)
        assertFalse(task.requiresImage)
        assertFalse(task.audio)
        val input=PersonalAudioInput("audio/wav","RIFF0000WAVE".toByteArray())
        assertEquals("https://openrouter.ai/api/v1/audio/transcriptions",PersonalMediaWire.request(task,"synthetic-test-key",audioInput=input).url.toString())
        assertNull(PersonalMediaRequest.naturalCommand(profile,"Transkripsikan audio ini"))
        assertNull(PersonalMediaRequest.naturalCommand(profile,"Terangkan audio ini",referenceAudio=true))
        val openai=PersonalProviderVault.Profile("openai","gpt-transcribe")
        val direct=my.aksara.nativeapp.feature.chat.AutonomousCore.parse(PersonalMediaRequest.naturalCommand(openai,"Transcribe this audio",referenceAudio=true)!!).personalMedia!!
        assertEquals("https://api.openai.com/v1/audio/transcriptions",PersonalMediaWire.request(direct,"synthetic-test-key",audioInput=input).url.toString())
    }
    @Test fun audioGenerationUsesCurrentDocumentedModelsAndRealContainers(){
        val music=PersonalProviderVault.Profile("gemini","lyria-3.5")
        val speech=PersonalProviderVault.Profile("gemini","gemini-3.8-flash-tts")
        val voice=PersonalProviderVault.Profile("openai","gpt-audio-1.5")
        val song=my.aksara.nativeapp.feature.chat.AutonomousCore.parse(PersonalMediaRequest.naturalCommand(music,"Jana muzik instrumental piano")!!)
        assertTrue(song.personalMedia!!.music)
        assertEquals("output.mp3",song.kind!!.nameOnDisk)
        for(profile in listOf(speech,voice)){
            val task=my.aksara.nativeapp.feature.chat.AutonomousCore.parse(PersonalMediaRequest.naturalCommand(profile,"Jana audio: Selamat pagi")!!)
            assertTrue(task.personalMedia!!.speech)
            assertEquals("output.wav",task.kind!!.nameOnDisk)
            assertEquals(if(profile.provider=="gemini")"https://generativelanguage.googleapis.com/v1beta/interactions" else "https://api.openai.com/v1/chat/completions",
                PersonalMediaWire.request(task.personalMedia!!,"synthetic-test-key").url.toString())
        }
        assertTrue(PersonalMediaWire.validAudio("RIFF0000WAVE".toByteArray(),"wav"))
        assertFalse(PersonalMediaWire.validAudio("RIFF0000WAVE".toByteArray(),"mp3"))
        assertFalse(PersonalMediaWire.validAudio("ID3abcdefghijk".toByteArray(),"wav"))
        assertNull(PersonalProviderCatalog.mediaAdapter("gemini","lyria-realtime-exp"))
    }
    @Test fun openRouterMusicUsesDedicatedStreamingContractAndTaskFit(){
        val clip="google/lyria-3-clip-preview"
        val pro="google/lyria-3-pro-preview"
        val rows=PersonalProviderCatalog.parse("openrouter",JSONObject("""{"data":[{"id":"$pro","architecture":{"output_modalities":["text","audio"]}},{"id":"$clip","architecture":{"output_modalities":["text","audio"]}}]}"""))
        val profile=PersonalMediaRequest.selectDiscoveredProfile("openrouter",rows,"Jana muzik klip piano")!!
        assertEquals(clip,profile.model)
        assertEquals(pro,PersonalMediaRequest.selectDiscoveredProfile("openrouter",rows,"Jana muzik piano")!!.model)
        assertEquals(pro,PersonalMediaRequest.selectDiscoveredProfile("openrouter",rows,"Jana lagu penuh piano")!!.model)
        val task=my.aksara.nativeapp.feature.chat.AutonomousCore.parse(PersonalMediaRequest.naturalCommand(profile,"Jana muzik piano")!!).personalMedia!!
        assertTrue(task.music)
        val request=PersonalMediaWire.request(task,"synthetic-test-key")
        assertEquals("https://openrouter.ai/api/v1/chat/completions",request.url.toString())
        val buffer=okio.Buffer()
        request.body!!.writeTo(buffer)
        val json=JSONObject(buffer.readUtf8())
        assertTrue(json.getBoolean("stream"))
        assertEquals("audio",json.getJSONArray("modalities").getString(0))
        assertFalse(json.has("voice"))
        val first="ID3abc".toByteArray()
        val second="defghijkl".toByteArray()
        fun event(bytes:ByteArray):String{
            val audio=JSONObject().put("data",java.util.Base64.getEncoder().encodeToString(bytes))
            val choice=JSONObject().put("delta",JSONObject().put("audio",audio))
            return "data: "+JSONObject().put("choices",JSONArray().put(choice)).toString()+"\n\n"
        }
        val stream=event(first)+event(second)+"data: [DONE]\n\n"
        assertArrayEquals(first+second,PersonalMediaWire.decodeRouterMusic(okio.Buffer().writeUtf8(stream)))
        assertTrue(runCatching{PersonalMediaWire.decodeRouterMusic(okio.Buffer().writeUtf8(event(first)+event(second)))}.isFailure)
    }
    @Test fun automaticMediaDiscoverySelectsActualCompatibleModelWithoutChangingChatProfile(){
        val chat=PersonalProviderCatalog.Model("vendor/text",null,null,emptySet(),outputModalities=setOf("text"))
        val image=PersonalProviderCatalog.Model("vendor/image",null,null,emptySet(),outputModalities=setOf("image"),mediaAdapter="openrouter_image",mediaReference=true)
        val video=PersonalProviderCatalog.Model("vendor/video",null,null,setOf("text_to_video"),outputModalities=setOf("video"),mediaAdapter="openrouter_video",mediaReference=true)
        val rows=listOf(chat,image,video)
        val selected=PersonalMediaRequest.selectDiscoveredProfile("openrouter",rows,"Jana video taman")!!
        assertEquals("vendor/video",selected.model)
        assertEquals("vendor/text",chat.id)
        assertEquals("vendor/image",PersonalMediaRequest.selectDiscoveredProfile("openrouter",rows,"Edit gambar ini",true)!!.model)
        assertNull(PersonalMediaRequest.selectDiscoveredProfile("openrouter",rows,"Terangkan video"))
        assertNull(PersonalMediaRequest.selectDiscoveredProfile("openrouter",listOf(chat),"Jana video taman"))
        assertNull(PersonalMediaRequest.selectDiscoveredProfile("deepseek",rows,"Jana video taman"))
        assertTrue(PersonalMediaRequest.mayRequestMedia("Jana video taman"))
        assertFalse(PersonalMediaRequest.mayRequestMedia("Bagaimana cara menjana video?"))
    }
    @Test fun dedicatedSpeechUsesRealMp3ArtifactAndDiscoveredVoice(){
        val model=PersonalProviderCatalog.openRouterSpeech(JSONObject("""{"data":[{"id":"vendor/speech","input_modalities":[{"type":"text"}],"output_modalities":[{"type":"speech","supported_parameters":{"response_format":{"values":["mp3"]},"voice":{"values":["fixture_voice"]}}}]}]}""")).single()
        val profile=PersonalProviderVault.Profile("openrouter",model.id,outputModalities=model.outputModalities,
            discoveredMediaAdapter=model.mediaAdapter,mediaMethods=model.methods)
        val parsed=my.aksara.nativeapp.feature.chat.AutonomousCore.parse(PersonalMediaRequest.naturalCommand(profile,"Jana audio: Selamat pagi")!!)
        val task=parsed.personalMedia!!
        assertTrue(task.speech)
        assertFalse(task.video)
        assertEquals("fixture_voice",task.voice)
        assertEquals("Selamat pagi",task.prompt)
        assertEquals("output.mp3",parsed.kind!!.nameOnDisk)
        assertEquals("https://openrouter.ai/api/v1/audio/speech",PersonalMediaWire.request(task,"synthetic-test-key").url.toString())
        assertNull(PersonalMediaRequest.naturalCommand(profile,"Terangkan audio"))
    }
    @Test fun mediaSelectionHonorsAdvertisedVideoParametersAndFullSongCapability(){
        val rows=PersonalProviderCatalog.openRouterVideos(JSONObject("""{"data":[
            {"id":"vendor/a","input_modalities":[{"type":"text"}],"supported_durations":[5],"supported_resolutions":["720p"],"supported_aspect_ratios":["16:9"]},
            {"id":"vendor/z","input_modalities":[{"type":"text"}],"supported_durations":[8],"supported_resolutions":["1080p"],"supported_aspect_ratios":["9:16"]}
        ]}"""))
        val selected=PersonalMediaRequest.selectDiscoveredProfile("openrouter",rows,"Jana video taman 8 saat 1080p 9:16")!!
        assertEquals("vendor/z",selected.model)
        assertNull(PersonalMediaRequest.selectDiscoveredProfile("openrouter",rows,"Jana video taman 9 saat"))
        assertEquals("vendor/z",PersonalMediaRequest.selectDiscoveredProfile("openrouter",rows,"Jana video taman kualiti tinggi")!!.model)
        val clip=PersonalProviderVault.Profile("openrouter","google/lyria-3-clip-preview")
        assertNull(PersonalMediaRequest.naturalCommand(clip,"Jana lagu penuh piano"))
    }
    @Test fun dedicatedOpenRouterVideoUsesCatalogAndProviderBoundRecovery(){
        val row=PersonalProviderCatalog.openRouterVideos(JSONObject("""{"data":[{"id":"alibaba/wan-2.7","input_modalities":[{"type":"text"},{"type":"image"}],"required_input_modalities":["text"],"supported_frame_images":["first_frame"]}]}""")).single()
        val profile=PersonalProviderVault.Profile("openrouter",row.id,outputModalities=row.outputModalities,
            discoveredMediaAdapter=row.mediaAdapter,discoveredMediaReference=row.mediaReference,mediaMethods=row.methods)
        val task=my.aksara.nativeapp.feature.chat.AutonomousCore.parse(PersonalMediaRequest.naturalCommand(profile,"Jana video taman 6 saat")!!).personalMedia!!
        assertTrue(task.video)
        assertEquals("alibaba/wan-2.7",task.model)
        assertEquals(6,task.seconds)
        assertEquals("default",task.size)
        assertEquals("https://openrouter.ai/api/v1/videos",PersonalMediaWire.request(task,"synthetic-test-key").url.toString())
        assertEquals("https://openrouter.ai/api/v1/videos/job-abc123/content?index=0",PersonalMediaWire.routerPoll("job-abc123","synthetic-test-key",true).url.toString())
        assertEquals("gemini",PersonalVideoReceipt("job-abc123","a".repeat(64)).provider)
        assertEquals("openrouter",PersonalVideoReceipt("job-abc123","a".repeat(64),"openrouter").provider)
        assertTrue(my.aksara.nativeapp.feature.chat.AutonomousCore.parse(PersonalMediaRequest.naturalCommand(profile,"Animasikan gambar ini",true)!!).personalMedia!!.referenceVideo)
    }
    @Test fun videoIdentityValidationIsSharedByGenerationAndRecovery(){
        for(provider in listOf("gemini","openrouter")){
            val receipt=PersonalVideoReceipt("job-abc123","a".repeat(64),provider,model="example/model")
            fun status(id:String=receipt.operation,model:String="example/model")=
                org.json.JSONObject().put("id",id).put("model",model)
            PersonalMediaWire.validateVideoIdentity(receipt,status())
            PersonalMediaWire.validateVideoIdentity(receipt,status(model=""))
            assertTrue(runCatching{PersonalMediaWire.validateVideoIdentity(receipt,status(id="different-job"))}.isFailure)
            assertTrue(runCatching{PersonalMediaWire.validateVideoIdentity(receipt,status(model="different-model"))}.isFailure)
        }
    }
    @Test fun videoRecoveryWaitsForExistingOperationAndRejectsIdentityChanges()=kotlinx.coroutines.runBlocking{
        for(provider in listOf("gemini","openrouter")){
            val receipt=PersonalVideoReceipt("job-abc123","a".repeat(64),provider,model="example/model")
            fun status(state:String,id:String=receipt.operation,model:String="example/model")=
                org.json.JSONObject().put("id",id).put("status",state).put("model",model)
            val pending=mutableListOf(status("queued"),status("in_progress"),status("completed"))
            var reads=0
            var pauses=0
            val completed=PersonalMediaWire.awaitVideoCompletion(receipt,{reads++;pending.removeAt(0)},{pauses++})
            assertEquals("completed",completed.optString("status"))
            assertEquals(3,reads)
            assertEquals(2,pauses)
            for(invalid in listOf(status("completed","different-job"),status("completed",model="different-model"),status("failed"))){
                assertTrue(runCatching{PersonalMediaWire.awaitVideoCompletion(receipt,{invalid},{error("must not poll invalid status")})}.isFailure)
            }
        }
    }
    @Test fun nativeGeminiAndDedicatedOpenRouterImagesReuseExistingMediaExecutor(){
        val gemini=PersonalProviderVault.Profile("gemini","gemini-3.1-flash-image")
        val model=PersonalProviderCatalog.openRouterImages(JSONObject("""{"data":[{"id":"vendor/image","supported_parameters":{"input_references":{"max":2}}}]}""")).single()
        val router=PersonalProviderVault.Profile("openrouter",model.id,outputModalities=model.outputModalities,
            discoveredMediaAdapter=model.mediaAdapter,discoveredMediaReference=model.mediaReference)
        for(profile in listOf(gemini,router)){
            val command=PersonalMediaRequest.naturalCommand(profile,"Jana imej taman")!!
            val task=my.aksara.nativeapp.feature.chat.AutonomousCore.parse(command).personalMedia!!
            assertFalse(task.video)
            assertEquals(profile.provider,task.provider)
            assertEquals(profile.model,task.model)
            assertEquals("default",task.size)
            val request=PersonalMediaWire.request(task,"synthetic-test-key")
            assertEquals(if(profile.provider=="gemini")"https://generativelanguage.googleapis.com/v1beta/interactions" else "https://openrouter.ai/api/v1/images",request.url.toString())
            val edit=my.aksara.nativeapp.feature.chat.AutonomousCore.parse(PersonalMediaRequest.naturalCommand(profile,"Edit gambar ini",true)!!).personalMedia!!
            assertTrue(edit.edit)
            assertFalse(edit.video)
        }
        assertNull(PersonalMediaRequest.naturalCommand(PersonalProviderVault.Profile("openrouter","vendor/image",outputModalities=setOf("image")),"Jana imej taman"))
        assertNull(PersonalMediaRequest.naturalCommand(router.copy(discoveredMediaReference=false),"Edit gambar ini",true))
    }
    @Test fun naturalReferenceMediaReusesExistingEditAndAnimationContracts(){
        val image=PersonalProviderVault.Profile("openai","gpt-image-1.5")
        val video=PersonalProviderVault.Profile("gemini","gemini-omni-1.2-flash")
        val edit=PersonalMediaRequest.naturalCommand(image,"Tolong edit gambar ini jadi hitam putih",true)!!
        assertTrue(my.aksara.nativeapp.feature.chat.AutonomousCore.parse(edit).personalMedia!!.edit)
        val animate=PersonalMediaRequest.naturalCommand(video,"Animasikan gambar ini 6 saat",true)!!
        val task=my.aksara.nativeapp.feature.chat.AutonomousCore.parse(animate).personalMedia!!
        assertTrue(task.referenceVideo)
        assertEquals(6,task.seconds)
        assertNull(PersonalMediaRequest.naturalCommand(image,"Edit gambar ini",false))
        assertNull(PersonalMediaRequest.naturalCommand(image,"Terangkan gambar ini",true))
        assertNull(PersonalMediaRequest.naturalCommand(video,"Jangan animasikan gambar ini",true))
        assertNull(PersonalMediaRequest.naturalCommand(video,"Jana video taman",true))
    }
    @Test fun naturalMediaUsesOnlySelectedSupportedMediaModelAndKeepsExplicitCommands(){
        val image=PersonalProviderVault.Profile("openai","gpt-image-1.5")
        val video=PersonalProviderVault.Profile("gemini","gemini-omni-1.2-flash")
        val command=PersonalMediaRequest.naturalCommand(image,"Jana imej taman")!!
        val imageRequest=my.aksara.nativeapp.feature.chat.AutonomousCore.parse(command).personalMedia!!
        assertEquals("gpt-image-1.5",imageRequest.model)
        assertEquals("Jana imej taman",imageRequest.prompt)
        assertEquals("auto",imageRequest.size)
        val square=PersonalMediaRequest.naturalCommand(image,"Jana imej taman 1024x1024")!!
        assertEquals("1024x1024",my.aksara.nativeapp.feature.chat.AutonomousCore.parse(square).personalMedia!!.size)
        assertEquals("auto",imageRequest.quality)
        val low=PersonalMediaRequest.naturalCommand(image,"Jana imej taman kualiti rendah")!!
        assertEquals("low",my.aksara.nativeapp.feature.chat.AutonomousCore.parse(low).personalMedia!!.quality)
        val videoCommand=PersonalMediaRequest.naturalCommand(video,"Jana video 6 saat 720p 9:16 taman")!!
        val videoRequest=my.aksara.nativeapp.feature.chat.AutonomousCore.parse(videoCommand).personalMedia!!
        assertEquals(6,videoRequest.seconds)
        assertEquals("720p",videoRequest.size)
        assertEquals("9:16",videoRequest.quality)
        assertNull(PersonalMediaRequest.naturalCommand(image.copy(model="gpt-5"),"Jana imej taman"))
        assertNull(PersonalMediaRequest.naturalCommand(video,"Jangan jana video taman"))
        assertNull(PersonalMediaRequest.naturalCommand(video,"Jana video 99 saat taman"))
        assertNull(PersonalMediaRequest.naturalCommand(image,"Buat prompt gambar taman"))
        for(mode in listOf("premiumimage","premiumedit","premiumvideo","premiumanimate","recovervideo")){
            assertTrue(mode,PersonalMediaRequest.explicitCommand("/agent run $mode: fixture"))
        }
        assertFalse(PersonalMediaRequest.explicitCommand("/agent premiumvideo: fixture"))
    }

    @Test fun imageAttachmentsAreEncodedForTheSelectedProviderOnly(){
        val png=java.util.Base64.getEncoder().encodeToString(byteArrayOf(0x89.toByte(),0x50,0x4e,0x47,0x0d,0x0a,0x1a,0x0a))
        val media=org.json.JSONArray().put(JSONObject().put("mimeType","image/png").put("data",png))
        val turns=org.json.JSONArray().put(JSONObject().put("role","user").put("content","Fahami imej"))
        for(id in listOf("openai","openrouter","anthropic","gemini")){
            val images=PersonalInferenceWire.images(id,media)
            val request=PersonalInferenceWire.request(PersonalProviderVault.Profile(id,"model-test"),"synthetic-test-key","shared",turns,1000,false,images)
            val buffer=okio.Buffer();request.body!!.writeTo(buffer)
            val body=JSONObject(buffer.readUtf8())
            when(id){
                "gemini"->assertEquals(png,body.getJSONArray("contents").getJSONObject(0).getJSONArray("parts").getJSONObject(1).getJSONObject("inlineData").getString("data"))
                "anthropic"->assertEquals(png,body.getJSONArray("messages").getJSONObject(0).getJSONArray("content").getJSONObject(1).getJSONObject("source").getString("data"))
                else->assertEquals("data:image/png;base64,"+png,body.getJSONArray("messages").getJSONObject(1).getJSONArray("content").getJSONObject(1).getJSONObject("image_url").getString("url"))
            }
        }
        assertEquals(1,PersonalInferenceWire.images("deepseek",media).size)
        assertThrows(ApiFailure::class.java){PersonalInferenceWire.images("openai",org.json.JSONArray().put(JSONObject().put("mimeType","image/jpeg").put("data",png)))}
    }

    @Test fun reasoningParametersRequireAdvertisedModelSupport(){
        val openrouter=PersonalProviderCatalog.parse("openrouter",JSONObject("""{"data":[{"id":"vendor/model","context_length":100000,"top_provider":{"max_completion_tokens":16000},"supported_parameters":["reasoning","tools"]}]}""")).single()
        assertEquals(16000,openrouter.outputTokens)
        val known=PersonalProviderVault.Profile("openrouter",openrouter.id,openrouter.contextTokens,openrouter.outputTokens,openrouter.reasoning)
        val body=JSONObject()
        assertTrue(PersonalInferenceWire.applyReasoning(known,body,"high"))
        assertEquals("high",body.getJSONObject("reasoning").getString("effort"))
        assertTrue(body.getJSONObject("provider").getBoolean("require_parameters"))
        assertTrue(body.getJSONObject("reasoning").getBoolean("exclude"))
        val unknown=JSONObject()
        assertFalse(PersonalInferenceWire.applyReasoning(known.copy(reasoning=emptySet()),unknown,"high"))
        assertEquals(0,unknown.length())
        val claude=PersonalProviderCatalog.parse("anthropic",JSONObject("""{"data":[{"id":"claude-model","capabilities":{"thinking":{"types":{"adaptive":{"supported":true}}},"effort":{"high":{"supported":true}}}}]}""")).single()
        val cp=PersonalProviderVault.Profile("anthropic",claude.id,reasoning=claude.reasoning)
        val cb=JSONObject()
        assertTrue(PersonalInferenceWire.applyReasoning(cp,cb,"high"))
        assertEquals("adaptive",cb.getJSONObject("thinking").getString("type"))
        assertEquals("high",cb.getJSONObject("output_config").getString("effort"))
        assertFalse(PersonalInferenceWire.applyReasoning(cp,JSONObject(),"medium"))
    }

    @Test fun publicResearchConsentAndPrivacyGate(){
        assertFalse(PersonalProviderVault.Access("BYOK","openai").publicResearch)
        assertTrue(publicEvidenceEligible("Cari web dan buat penyelidikan tentang sejarah fizik."))
        assertFalse(publicEvidenceEligible("Cari web tentang kata laluan private"))
        assertFalse(publicEvidenceEligible("Cari web tentang alice@example.com"))
        assertFalse(publicEvidenceEligible("Tulis puisi tentang hujan"))
        assertTrue(publicResearchTopicEligible("GitHub API and Kotlin"))
        assertFalse(publicResearchTopicEligible("a".repeat(1800)+" kata laluan private"))
        assertFalse(publicResearchTopicEligible("kata laluan private"))
        assertFalse(publicResearchTopicEligible(""))
        val isolated=publicEvidencePayload("Cari web tentang sejarah fizik.")
        assertEquals(setOf("question","thoughtMode","contextFallback","mediaFallback"),isolated.keys().asSequence().toSet())
        assertFalse(isolated.getBoolean("contextFallback"))
        assertFalse(isolated.getBoolean("mediaFallback"))
        assertThrows(IllegalArgumentException::class.java){publicEvidencePayload("Cari web tentang alice@example.com")}

    }
    @Test fun premiumMediaExplicitParametersAndFixedOrigins(){
        val image=PersonalMediaRequest.parse("premiumimage","gpt-image-1.5 1024x1024 low: a garden")
        val video=PersonalMediaRequest.parse("premiumvideo","gemini-omni-1.2-flash 3 360p 16:9: a garden: rain")
        assertEquals("a garden: rain",video.prompt)
        val key="synthetic-test-key"
        val ir=PersonalMediaWire.request(image,key)
        val vr=PersonalMediaWire.request(video,key)
        assertEquals("https://api.openai.com/v1/images/generations",ir.url.toString())
        assertEquals("https://generativelanguage.googleapis.com/v1beta/interactions",vr.url.toString())
        assertEquals("Bearer "+key,ir.header("Authorization"))
        assertEquals(key,vr.header("x-goog-api-key"))
        val ib=okio.Buffer();ir.body!!.writeTo(ib)
        val vb=okio.Buffer();vr.body!!.writeTo(vb)
        val im=JSONObject(ib.readUtf8());val vi=JSONObject(vb.readUtf8())
        assertEquals(1,im.getInt("n"));assertEquals("png",im.getString("output_format"))
        assertEquals("3s",vi.getJSONObject("response_format").getString("duration"))
        assertEquals("16:9",vi.getJSONObject("response_format").getString("aspect_ratio"))
        assertFalse(im.toString().contains(key));assertFalse(vi.toString().contains(key))
        assertThrows(IllegalArgumentException::class.java){PersonalMediaRequest.parse("premiumvideo","gemini-omni-1.2-flash 99 360p 16:9: test")}
        assertThrows(IllegalArgumentException::class.java){PersonalMediaRequest.parse("premiumimage","https://evil.invalid 1024x1024 low: test")}
        assertThrows(IllegalArgumentException::class.java){PersonalMediaWire.decode(video,JSONObject("""{"status":"in_progress"}"""))}
        assertThrows(IllegalArgumentException::class.java){PersonalMediaWire.decode(image,JSONObject("""{"data":[{"url":"https://evil.invalid"}]}"""))}
    }

    @Test fun observedToolSelectionRequiresConsentBudgetAndValidTypedAction(){
        val catalog=PersonalProviderCatalog.parse("openrouter",JSONObject("""{"data":[{"id":"vendor/model","supported_parameters":["tools","tool_choice"]},{"id":"vendor/no-tools","supported_parameters":["tools"]}]}"""))
        val model=catalog.first{it.id=="vendor/model"}
        assertTrue(model.toolCalling)
        assertFalse(catalog.first{it.id=="vendor/no-tools"}.toolCalling)
        val profile=PersonalProviderVault.Profile("openrouter",model.id,toolCalling=model.toolCalling)
        val access=PersonalProviderVault.Access("BYOK","openrouter",maxCalls=2)
        assertTrue(PersonalToolSelection.eligible(profile,access,"Jana imej taman"))
        assertTrue(PersonalToolSelection.eligible(profile,access,"Semak RAM "+ "konteks projek ".repeat(100)))
        assertFalse(PersonalToolSelection.eligible(profile,access.copy(maxCalls=1),"Jana imej taman"))
        assertFalse(PersonalToolSelection.eligible(profile.copy(toolCalling=false),access,"Jana imej taman"))
        val body=JSONObject()
        PersonalToolSelection.apply(body)
        assertTrue(body.getJSONObject("provider").getBoolean("require_parameters"))
        assertEquals("aksara_select_action",body.getJSONObject("tool_choice").getJSONObject("function").getString("name"))
        val args=JSONObject().put("action","studio.generate").put("prompt","taman")
        val fn=JSONObject().put("name","aksara_select_action").put("arguments",args.toString())
        val call=JSONObject().put("type","function").put("function",fn)
        val calls=org.json.JSONArray().put(call)
        val choice=JSONObject().put("finish_reason","tool_calls").put("message",JSONObject().put("tool_calls",calls))
        val result=JSONObject().put("model","vendor/model").put("choices",org.json.JSONArray().put(choice))
        assertEquals("studio.generate",PersonalToolSelection.parse(result)?.action)
        assertEquals("byok_openrouter",PersonalToolSelection.parse(result)?.provider)
        for(action in listOf("studio.history","system.monitor","linux.inventory","explorer.list","provider.health")){
            fn.put("arguments",JSONObject().put("action",action).put("prompt","").toString())
            assertEquals(action,PersonalToolSelection.parse(result)?.action)
        }
        fn.put("arguments",JSONObject().put("action","deep_research").put("prompt","Kotlin").toString())
        assertEquals("deep_research",PersonalToolSelection.parse(result)?.action)
        assertNull(PersonalToolSelection.parse(JSONObject(result.toString()).put("error",JSONObject())))
        fn.put("arguments",args.put("action","terminal.run").toString())
        assertNull(PersonalToolSelection.parse(result))
        fn.put("arguments",args.put("action","studio.generate").put("extra","execute").toString())
        assertNull(PersonalToolSelection.parse(result))
        args.remove("extra")
        fn.put("arguments",args.toString())
        calls.put(call)
        assertNull(PersonalToolSelection.parse(result))
    }

    @Test fun nativeClaudeAndGeminiSelectionUsesSameRestrictedActionContract(){
        val claude=PersonalProviderCatalog.parse("anthropic",JSONObject("""{"data":[{"id":"claude-sonnet-5-5"},{"id":"claude-unknown"}]}"""))
        assertTrue(claude.first{it.id=="claude-sonnet-5-5"}.toolCalling)
        assertFalse(claude.first{it.id=="claude-unknown"}.toolCalling)
        val gemini=PersonalProviderCatalog.parse("gemini",JSONObject("""{"models":[{"name":"models/gemini-3.6-flash","supportedGenerationMethods":["generateContent"]},{"name":"models/gemini-3.5-flash-lite","supportedGenerationMethods":["countTokens"]}]}"""))
        assertTrue(gemini.first{it.id=="gemini-3.6-flash"}.toolCalling)
        assertFalse(gemini.first{it.id=="gemini-3.5-flash-lite"}.toolCalling)
        val turns=org.json.JSONArray().put(JSONObject().put("role","user").put("content","Jana imej taman"))
        for((provider,model) in listOf("anthropic" to "claude-sonnet-5-5","gemini" to "gemini-3.6-flash")){
            val profile=PersonalProviderVault.Profile(provider,model,toolCalling=true)
            assertTrue(PersonalToolSelection.eligible(profile,PersonalProviderVault.Access("BYOK",provider,maxCalls=2),"Jana imej taman"))
            val request=PersonalInferenceWire.request(profile,"synthetic-test-key","selector",turns,512,toolSelection=true)
            val buffer=okio.Buffer();request.body!!.writeTo(buffer)
            val body=JSONObject(buffer.readUtf8())
            assertFalse(body.has("thinking"))
            assertFalse(body.has("reasoning"))
            if(provider=="anthropic"){
                assertEquals("auto",body.getJSONObject("tool_choice").getString("type"))
                assertTrue(body.getJSONArray("tools").getJSONObject(0).has("input_schema"))
            }else{
                assertEquals("AUTO",body.getJSONObject("toolConfig").getJSONObject("functionCallingConfig").getString("mode"))
                assertTrue(body.getJSONArray("tools").getJSONObject(0).getJSONArray("functionDeclarations").getJSONObject(0).has("parametersJsonSchema"))
            }
        }
        val claudeResult=JSONObject("""{"model":"claude-sonnet-5-5","stop_reason":"tool_use","content":[{"type":"tool_use","name":"aksara_select_action","input":{"action":"studio.generate","prompt":"taman"}}]}""")
        assertEquals("byok_anthropic",PersonalToolSelection.parse(claudeResult,"anthropic")?.provider)
        claudeResult.put("stop_reason","max_tokens")
        assertNull(PersonalToolSelection.parse(claudeResult,"anthropic"))
        val geminiResult=JSONObject("""{"modelVersion":"gemini-3.6-flash","candidates":[{"finishReason":"STOP","content":{"parts":[{"functionCall":{"name":"aksara_select_action","args":{"action":"studio.generate","prompt":"taman"}}}]}}]}""")
        assertEquals("byok_gemini",PersonalToolSelection.parse(geminiResult,"gemini")?.provider)
        val parts=geminiResult.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts")
        parts.put(parts.getJSONObject(0))
        assertNull(PersonalToolSelection.parse(geminiResult,"gemini"))
    }


    @Test fun nativeMcpDecisionUsesExistingProviderFunctionContracts(){
        val args=JSONObject().put("decision","call").put("index",2).put("arguments_json","{\"query\":\"fixture\"}").put("answer","")
        fun openrouter(a:JSONObject)=JSONObject().put("choices",JSONArray().put(JSONObject().put("finish_reason","tool_calls")
            .put("message",JSONObject().put("tool_calls",JSONArray().put(JSONObject().put("type","function")
                .put("function",JSONObject().put("name",PersonalToolSelection.MCP_NAME).put("arguments",a.toString())))))))
        val gemini=JSONObject().put("candidates",JSONArray().put(JSONObject().put("finishReason","STOP")
            .put("content",JSONObject().put("parts",JSONArray().put(JSONObject().put("functionCall",
                JSONObject().put("name",PersonalToolSelection.MCP_NAME).put("args",args)))))))
        val anthropic=JSONObject().put("stop_reason","tool_use").put("content",JSONArray().put(JSONObject().put("type","tool_use")
            .put("name",PersonalToolSelection.MCP_NAME).put("input",args)))
        for((provider,data) in listOf("openrouter" to openrouter(args),"gemini" to gemini,"anthropic" to anthropic)){
            val body=JSONObject();PersonalToolSelection.applyMcp(body,provider)
            assertTrue(body.toString().contains(PersonalToolSelection.MCP_NAME))
            val decision=requireNotNull(PersonalToolSelection.parseMcp(data,provider))
            assertEquals(2,decision.getInt("index"))
            assertEquals("fixture",decision.getJSONObject("arguments").getString("query"))
        }
        assertNull(PersonalToolSelection.parseMcp(openrouter(JSONObject(args.toString()).put("approved",true)),"openrouter"))
        assertNull(PersonalToolSelection.parseMcp(openrouter(JSONObject(args.toString()).put("index",1.5)),"openrouter"))
        val answer=JSONObject().put("decision","answer").put("index",-1).put("arguments_json","{}").put("answer","Verified result")
        assertEquals("Verified result",PersonalToolSelection.parseMcp(openrouter(answer),"openrouter")?.getString("answer"))
    }

    @Test fun nativeMcpReplayPreservesCallIdentityAndOpaqueProviderBlocks(){
        val args=JSONObject().put("decision","call").put("index",0).put("arguments_json","{}").put("answer","")
        val observation=JSONObject().put("server","fixture").put("tool","lookup").put("data","verified")
        val openMessage=JSONObject("""{"role":"assistant","content":null,"reasoning_details":[{"type":"reasoning.encrypted","data":"opaque"}]}""")
            .put("tool_calls",JSONArray().put(JSONObject().put("id","call_fixture").put("type","function")
                .put("function",JSONObject().put("name",PersonalToolSelection.MCP_NAME).put("arguments",args.toString()))))
        val open=JSONObject().put("choices",JSONArray().put(JSONObject().put("finish_reason","tool_calls").put("message",openMessage)))
        val claude=JSONObject().put("stop_reason","tool_use").put("content",JSONArray().put(JSONObject().put("type","tool_use")
            .put("id","toolu_fixture").put("name",PersonalToolSelection.MCP_NAME).put("input",args)))
        val gemini=JSONObject().put("candidates",JSONArray().put(JSONObject().put("finishReason","STOP").put("content",
            JSONObject().put("role","model").put("parts",JSONArray().put(JSONObject().put("thoughtSignature","opaque")
                .put("functionCall",JSONObject().put("id","g_fixture").put("name",PersonalToolSelection.MCP_NAME).put("args",args)))))))
        for((provider,response) in listOf("openrouter" to open,"anthropic" to claude,"gemini" to gemini)){
            val replay=PersonalMcpReplay(provider,"fixture request")
            replay.accept(response)
            assertThrows(IllegalStateException::class.java){replay.requestHistory()}
            replay.resolve(observation)
            val rows=replay.requestHistory()
            assertEquals(3,rows.length())
            val result=rows.getJSONObject(2).toString()
            assertTrue(result.contains("verified"))
            assertTrue(result.contains(when(provider){"gemini"->"g_fixture";"anthropic"->"toolu_fixture";else->"call_fixture"}))
            if(provider!="anthropic")assertTrue(rows.getJSONObject(1).toString().contains("opaque"))
            val body=JSONObject()
            PersonalToolSelection.applyMcp(body,provider,false)
            assertTrue(body.toString().contains(if(provider=="gemini")"NONE" else "none"))
            assertThrows(IllegalArgumentException::class.java){replay.resolve(observation)}
        }
    }

    @Test fun documentedCompatibleProvidersReuseMcpSelectionAndResultReplay(){
        val fixtures=mapOf("openai" to "gpt-4.1","deepseek" to "deepseek-flash","groq" to "llama-3.1-8b-instant","mistral" to "mistral-small-2506")
        for((provider,model) in fixtures){
            assertTrue(PersonalToolSelection.documentedMcpSupport(provider,model))
            assertFalse(PersonalToolSelection.documentedMcpSupport(provider,"unknown-model"))
            val profile=PersonalProviderVault.Profile(provider,model,toolCalling=true)
            val access=PersonalProviderVault.Access("BYOK",provider,maxCalls=2)
            assertTrue(PersonalToolSelection.mcpEligible(profile,access))
            assertTrue(PersonalToolSelection.eligible(profile,access,"Jana imej taman"))
            assertTrue(PersonalToolSelection.calculatorEligible(profile,access))
            val selection=JSONObject()
            PersonalToolSelection.apply(selection,provider)
            assertEquals(1,selection.getJSONArray("tools").length())
            val body=JSONObject()
            PersonalToolSelection.applyMcp(body,provider)
            assertFalse(body.has("provider"))
            assertTrue(body.getJSONArray("tools").length()==1)
            if(provider=="mistral")assertEquals("any",body.getString("tool_choice"))
            val args=JSONObject().put("decision","call").put("index",0).put("arguments_json","{}").put("answer","")
            val message=JSONObject().put("role","assistant").put("content",JSONObject.NULL)
                .put("reasoning_content","opaque fixture")
                .put("tool_calls",org.json.JSONArray().put(JSONObject().put("id","call_fixture").put("type","function")
                    .put("function",JSONObject().put("name",PersonalToolSelection.MCP_NAME).put("arguments",args.toString()))))
            val response=JSONObject().put("choices",org.json.JSONArray().put(JSONObject().put("finish_reason","tool_calls").put("message",message)))
            assertEquals(0,PersonalToolSelection.parseMcp(response,provider)?.getInt("index"))
            val replay=PersonalMcpReplay(provider,"fixture request")
            replay.accept(response)
            replay.resolve(JSONObject().put("server","fixture").put("tool","lookup").put("data","result"))
            val history=replay.requestHistory()
            assertEquals("call_fixture",history.getJSONObject(2).getString("tool_call_id"))
            assertEquals(provider=="deepseek",history.getJSONObject(1).has("reasoning_content"))
            PersonalToolSelection.applyMcp(body,provider,false)
            assertEquals("none",body.getString("tool_choice"))
        }
    }
    @Test fun mistralExplicitCapabilityCanEnableOrDisableMcp(){
        val models=PersonalProviderCatalog.parse("mistral",JSONObject("""{"data":[{"id":"fixture","capabilities":{"function_calling":true}},{"id":"mistral-small-2506","capabilities":{"function_calling":false}}]}"""))
        assertTrue(models.first{it.id=="fixture"}.toolCalling)
        assertFalse(models.first{it.id=="mistral-small-2506"}.toolCalling)
    }

    @Test fun extendedMediaUsesExactSelectedProviderAndTypedParts(){
        fun row(mime:String,text:String)=JSONObject().put("mimeType",mime)
            .put("data",java.util.Base64.getEncoder().encodeToString(text.toByteArray(Charsets.US_ASCII)))
        val media=JSONArray().put(row("audio/wav","RIFF0000WAVE")).put(row("video/mp4","0000ftyp")).put(row("application/pdf","%PDF-1.7"))
        val turns=JSONArray().put(JSONObject().put("role","user").put("content","Analyze all three"))
        val profile=PersonalProviderVault.Profile("openrouter","fixture/omni")
        val inputs=PersonalInferenceWire.inlineMedia(profile.provider,media)
        val request=PersonalInferenceWire.request(profile,"synthetic-key","shared",turns,1000,inlineMedia=inputs)
        val buf=okio.Buffer();request.body!!.writeTo(buf)
        val body=JSONObject(buf.readUtf8())
        assertEquals(profile.model,body.getString("model"))
        val parts=body.getJSONArray("messages").getJSONObject(1).getJSONArray("content")
        assertEquals(4,parts.length())
        assertEquals("input_audio",parts.getJSONObject(1).getString("type"))
        assertEquals("video_url",parts.getJSONObject(2).getString("type"))
        assertEquals("file",parts.getJSONObject(3).getString("type"))
        assertEquals("native",body.getJSONArray("plugins").getJSONObject(0).getJSONObject("pdf").getString("engine"))
        assertFalse(body.getJSONObject("provider").getBoolean("allow_fallbacks"))
        assertThrows(ApiFailure::class.java){PersonalInferenceWire.inlineMedia("deepseek",media)}
        assertThrows(ApiFailure::class.java){PersonalInferenceWire.inlineMedia("openrouter",JSONArray().put(row("audio/wav","not audio")))}
        val catalogue=JSONObject("""{"data":[{"id":"fixture/omni","architecture":{"input_modalities":["text","audio","video","file"],"output_modalities":["text"]}}]}""")
        assertTrue(PersonalProviderDiscovery.supportsOpenRouterInput(catalogue,profile.model,setOf("text","audio","video","file")))
        assertFalse(PersonalProviderDiscovery.supportsOpenRouterInput(catalogue,profile.model,setOf("image")))
        assertFalse(PersonalProviderDiscovery.supportsOpenRouterInput(catalogue,"fixture/other",setOf("text","audio")))
    }

    @Test fun everyPersonalProviderHasAnInputWireAndOnlyCapableModelsAreAdmitted(){
        val pdf=JSONArray().put(JSONObject().put("mimeType","application/pdf").put("data",java.util.Base64.getEncoder().encodeToString("%PDF-1.7".toByteArray())))
        val turns=JSONArray().put(JSONObject().put("role","user").put("content","Read PDF"))
        assertTrue(PersonalProviderCatalog.providers.all{it.input.modalities.isNotEmpty()})
        for(id in listOf("openai","anthropic","mistral","gemini","openrouter")){
            val input=PersonalInferenceWire.inlineMedia(id,pdf)
            val req=PersonalInferenceWire.request(PersonalProviderVault.Profile(id,"fixture-model"),"synthetic-key","system",turns,1000,inlineMedia=input)
            val b=okio.Buffer();req.body!!.writeTo(b)
            val body=b.readUtf8()
            assertTrue(id,body.contains(when(id){"anthropic"->"document";"mistral"->"document_url";"gemini"->"inlineData";else->"file_data"}))
        }
        for(id in listOf("deepseek","groq"))assertThrows(ApiFailure::class.java){PersonalInferenceWire.inlineMedia(id,pdf)}
        assertTrue(PersonalProviderDiscovery.supportsModelInput("deepseek","deepseek-flash",JSONObject(),setOf("text","image")))
        assertFalse(PersonalProviderDiscovery.supportsModelInput("deepseek","deepseek-v4-pro",JSONObject(),setOf("text","image")))
        assertTrue(PersonalProviderDiscovery.supportsModelInput("mistral","future-model",JSONObject("""{"capabilities":{"vision":true}}"""),setOf("image")))
        assertFalse(PersonalProviderDiscovery.supportsModelInput("openai","gpt-audio",JSONObject("""{"input_modalities":["text"]}"""),setOf("audio")))
    }
    @Test fun groqAndMistralTranscriptionUseSelectedAccountAndDedicatedWire(){
        val input=PersonalAudioInput("audio/wav","RIFF0000WAVE".toByteArray())
        val routes=listOf(Triple("groq","whisper-large-v3-turbo","https://api.groq.com/openai/v1/audio/transcriptions"),
            Triple("mistral","voxtral-mini-transcribe-3","https://api.mistral.ai/v1/audio/transcriptions"))
        for((id,model,url) in routes){
            val rows=PersonalProviderCatalog.parse(id,JSONObject().put("data",JSONArray().put(JSONObject().put("id",model))))
            val profile=PersonalMediaRequest.selectDiscoveredProfile(id,rows,"Transkripsikan audio ini",referenceAudio=true)!!
            assertEquals(id,profile.provider)
            assertEquals(model,profile.model)
            val task=my.aksara.nativeapp.feature.chat.AutonomousCore.parse(PersonalMediaRequest.naturalCommand(profile,"Transkripsikan audio ini",referenceAudio=true)!!).personalMedia!!
            assertTrue(task.transcription)
            assertEquals(url,PersonalMediaWire.request(task,"synthetic-test-key",audioInput=input).url.toString())
            assertNull(PersonalMediaRequest.naturalCommand(profile,"Terangkan audio ini",referenceAudio=true))
        }
        assertTrue(PersonalProviderDiscovery.supportsModelInput("mistral","voxtral-small-latest",JSONObject(),setOf("text","audio")))
    }

    @Test fun groqSpeechUsesActualModelVoiceAndWavContract(){
        val model="canopylabs/orpheus-v1-english"
        val rows=PersonalProviderCatalog.parse("groq",JSONObject().put("data",JSONArray().put(JSONObject().put("id",model))))
        val profile=PersonalMediaRequest.selectDiscoveredProfile("groq",rows,"Generate audio: Good morning")!!
        val task=my.aksara.nativeapp.feature.chat.AutonomousCore.parse(PersonalMediaRequest.naturalCommand(profile,"Generate audio: Good morning")!!).personalMedia!!
        val req=PersonalMediaWire.request(task,"synthetic-test-key")
        assertEquals("https://api.groq.com/openai/v1/audio/speech",req.url.toString())
        val buffer=okio.Buffer();req.body!!.writeTo(buffer)
        val body=JSONObject(buffer.readUtf8())
        assertEquals(model,body.getString("model"))
        assertEquals("hannah",body.getString("voice"))
        assertEquals("wav",body.getString("response_format"))
        assertNull(PersonalMediaRequest.naturalCommand(profile,"Generate audio voice noura: Good morning"))
        assertNull(PersonalMediaRequest.naturalCommand(profile,"Generate audio: "+"x".repeat(201)))
    }

    @Test fun explicitToolMetadataAppliesToAllPersonalTransports(){
        for(provider in PersonalProviderCatalog.providers){
            val row=JSONObject().put(if(provider.id=="gemini")"name" else "id",if(provider.id=="gemini")"models/fixture-model" else "fixture-model")
                .put("supported_parameters",JSONArray(listOf("tools","tool_choice")))
                .put("capabilities",JSONObject().put("function_calling",true))
            val envelope=JSONObject().put(if(provider.id=="gemini")"models" else "data",JSONArray().put(row))
            assertTrue(provider.id,PersonalProviderCatalog.parse(provider.id,envelope).single().toolCalling)
            row.put("supports_function_calling",false)
            assertFalse(provider.id,PersonalProviderCatalog.parse(provider.id,envelope).single().toolCalling)
        }
    }

}
