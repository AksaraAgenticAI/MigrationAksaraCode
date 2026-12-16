package my.aksara.nativeapp.core.network

import org.json.JSONObject
import org.json.JSONArray

/** Fixed provider origins. A discovered model is metadata, never permission to spend. */
internal object PersonalProviderCatalog {
    data class InputWire(val protocol:String,val modalities:Set<String>)
    data class Provider(val id:String,val name:String,val modelsUrl:String,val auth:String,val input:InputWire)
    // Each configured provider has an input protocol. Model capability is evaluated separately.
    fun inputSupports(provider:String,modality:String,mime:String):Boolean {
        val wire=provider(provider).input
        return modality in wire.modalities&&!(wire.protocol=="openai_chat"&&modality=="audio"&&mime !in setOf("audio/mpeg","audio/wav"))
    }
    data class Model(val id:String,val contextTokens:Int?,val outputTokens:Int?,val methods:Set<String>,val reasoning:Set<String> = emptySet(),val toolCalling:Boolean=false,
        val outputModalities:Set<String> = emptySet(),val mediaAdapter:String?=null,val mediaReference:Boolean=false)
    internal val transcriptionAdapters=setOf("openai_transcription","openrouter_transcription","groq_transcription","mistral_transcription")
    fun groqVoices(model:String):Set<String> = when(model){
        "canopylabs/orpheus-v1-english"->setOf("hannah","autumn","diana","austin","daniel","troy")
        "canopylabs/orpheus-arabic-saudi"->setOf("noura","abdullah","fahad","sultan","lulwa","aisha")
        else->emptySet()
    }
    // Known wire contract, not a guess based on generic catalogue modalities.
    fun mediaAdapter(provider:String,model:String):String? = when {
        provider=="openai"&&(model=="chatgpt-image-latest"||model.matches(Regex("gpt-image-[A-Za-z0-9.-]{1,100}")))->"openai_image"
        provider=="gemini"&&model=="gemini-omni-1.2-flash"->"gemini_video"
        provider=="gemini"&&model in setOf("lyria-3-clip-preview","lyria-3.5")->"gemini_music"
        provider=="openrouter"&&model in setOf("google/lyria-3-clip-preview","google/lyria-3-pro-preview","google/lyria-3-clip-preview-20260330","google/lyria-3-pro-preview-20260330")->"openrouter_music"
        provider=="gemini"&&model in setOf("gemini-3.8-flash-tts","gemini-3.8-flash-lite-tts")->"gemini_speech"
        provider=="openai"&&model=="gpt-audio-1.5"->"openai_audio"
        provider=="openai"&&model in setOf("gpt-transcribe","gpt-4o-mini-transcribe","gpt-4o-transcribe")->"openai_transcription"
        provider=="groq"&&model in setOf("whisper-large-v3","whisper-large-v3-turbo")->"groq_transcription"
        provider=="groq"&&groqVoices(model).isNotEmpty()->"groq_speech"
        provider=="mistral"&&model=="voxtral-mini-tts-3-0"->"mistral_speech"
        provider=="mistral"&&model in setOf("voxtral-mini-transcribe-3","voxtral-small-transcribe-3","voxtral-small-transcribe-3-0","voxtral-mini-latest")->"mistral_transcription"
        provider=="gemini"&&model in setOf("gemini-2.5-flash-image","gemini-3-pro-image","gemini-3.1-flash-image","gemini-3.1-flash-lite-image","gemini-nano-banana-2.1","gemini-nano-banana-3")->"gemini_image"
        else->null
    }
    /** Only the dedicated image catalogue proves admission to /images.
     * Chat output modalities alone do not identify that endpoint. */
    fun openRouterImages(response:JSONObject):List<Model>{
        val rows=response.optJSONArray("data")?:error("Invalid image catalogue")
        require(rows.length()<=10000)
        return (0 until rows.length()).mapNotNull{i->
            val row=rows.optJSONObject(i)?:return@mapNotNull null
            val id=row.optString("id")
            if(!validModel(id)||!id.contains('/'))return@mapNotNull null
            val parameters=row.optJSONObject("supported_parameters")
            val reference=parameters?.optJSONObject("input_references")?.optInt("max",0)?.let{it>0}==true
            val methods=mutableSetOf<String>()
            // The dedicated image catalogue describes the union of supported
            // parameters. Forward explicit choices; OpenRouter selects a compatible endpoint.
            for((field,prefix) in listOf("resolution" to "image_resolution:","aspect_ratio" to "image_aspect:","quality" to "image_quality:")){
                val values=parameters?.optJSONObject(field)?.optJSONArray("values")?:continue
                for(j in 0 until minOf(values.length(),64)){
                    val value=values.optString(j)
                    if(value.matches(Regex("[A-Za-z0-9.:_-]{1,24}")))methods.add(prefix+value)
                }
            }
            Model(id,null,null,methods,outputModalities=setOf("image"),mediaAdapter="openrouter_image",mediaReference=reference)
        }.distinctBy{it.id}
    }
    fun openRouterVideos(response:JSONObject):List<Model>{
        val rows=response.optJSONArray("data")?:error("Invalid video catalogue")
        require(rows.length()<=10000)
        return (0 until rows.length()).mapNotNull{i->
            val row=rows.optJSONObject(i)?:return@mapNotNull null
            val id=row.optString("id")
            if(!validModel(id)||!id.contains('/'))return@mapNotNull null
            val frames=row.optJSONArray("supported_frame_images")?:JSONArray()
            val firstFrame=(0 until frames.length()).any{frames.optString(it)=="first_frame"}
            val input=row.optJSONArray("input_modalities")
            val required=row.optJSONArray("required_input_modalities")?:JSONArray()
            val tasks=row.optJSONArray("supported_tasks")
            if(tasks!=null&&(0 until tasks.length()).none{tasks.optString(it)=="generate"})return@mapNotNull null
            // Typed input descriptors are optional on the dedicated video catalogue.
            // Never admit a model that explicitly requires audio/video/image for text-only generation.
            val text=input==null||(0 until input.length()).any{input.optJSONObject(it)?.optString("type")=="text"}
            val textOnly=text&&(0 until required.length()).all{required.optString(it)=="text"}
            val reference=firstFrame&&(0 until required.length()).all{required.optString(it) in setOf("text","image")}
            if(!textOnly&&!reference)return@mapNotNull null
            val capabilities=mutableSetOf<String>()
            if(textOnly)capabilities.add("text_to_video")
            for((field,prefix) in listOf("supported_durations" to "video_duration:","supported_resolutions" to "video_resolution:","supported_aspect_ratios" to "video_aspect:")){
                val values=row.optJSONArray(field)?:continue
                for(j in 0 until minOf(values.length(),64)){
                    val value=values.optString(j)
                    if(value.matches(Regex("[A-Za-z0-9:]+")))capabilities.add(prefix+value)
                }
            }
            Model(id,null,null,capabilities,outputModalities=setOf("video"),
                mediaAdapter="openrouter_video",mediaReference=reference)
        }.distinctBy{it.id}
    }
    /** Initial speech executor accepts actual MP3 output, not raw PCM renamed as audio. */
    fun openRouterSpeech(response:JSONObject):List<Model>{
        val rows=response.optJSONArray("data")?:error("Invalid speech catalogue")
        require(rows.length()<=10000)
        return (0 until rows.length()).mapNotNull{i->
            val row=rows.optJSONObject(i)?:return@mapNotNull null
            val id=row.optString("id")
            if(!validModel(id)||!id.contains('/'))return@mapNotNull null
            val inputs=row.optJSONArray("input_modalities")?:JSONArray()
            if((0 until inputs.length()).none{inputs.optJSONObject(it)?.optString("type")=="text"})return@mapNotNull null
            val outputs=row.optJSONArray("output_modalities")?:JSONArray()
            val parameters=(0 until outputs.length()).mapNotNull{outputs.optJSONObject(it)}
                .firstOrNull{it.optString("type")=="speech"}?.optJSONObject("supported_parameters")?:return@mapNotNull null
            val formats=parameters.optJSONObject("response_format")?.optJSONArray("values")?:return@mapNotNull null
            if((0 until formats.length()).none{formats.optString(it)=="mp3"})return@mapNotNull null
            val voices=parameters.optJSONObject("voice")?.optJSONArray("values")?:JSONArray()
            val methods=setOf("speech_mp3")+(0 until minOf(voices.length(),128)).map{voices.optString(it)}
                .filter{validModel(it)}.map{"speech_voice:"+it}
            Model(id,null,null,methods,outputModalities=setOf("audio"),mediaAdapter="openrouter_speech")
        }.distinctBy{it.id}
    }
    fun openRouterTranscriptions(response:JSONObject):List<Model>{
        val rows=response.optJSONArray("data")?:error("Invalid transcription catalogue")
        require(rows.length()<=10000)
        return (0 until rows.length()).mapNotNull{i->
            val row=rows.optJSONObject(i)?:return@mapNotNull null
            val id=row.optString("id")
            if(!validModel(id)||!id.contains('/'))return@mapNotNull null
            val input=row.optJSONArray("input_modalities")?:JSONArray()
            val output=row.optJSONArray("output_modalities")?:JSONArray()
            if((0 until input.length()).none{input.optJSONObject(it)?.optString("type")=="audio"}||
                (0 until output.length()).none{output.optJSONObject(it)?.optString("type")=="transcription"})return@mapNotNull null
            Model(id,null,null,setOf("audio_to_text"),outputModalities=setOf("text"),mediaAdapter="openrouter_transcription")
        }.distinctBy{it.id}
    }
    fun mergeImageCatalogue(chat:List<Model>,images:List<Model>):List<Model>{
        val byId=chat.associateBy{it.id}.toMutableMap()
        images.forEach{image->
            val old=byId[image.id]
            byId[image.id]=old?.copy(outputModalities=old.outputModalities+image.outputModalities,
                mediaAdapter=image.mediaAdapter,mediaReference=image.mediaReference,methods=old.methods+image.methods)?:image
        }
        return byId.values.sortedBy{it.id}
    }
    private fun outputModalities(row:JSONObject):Set<String>{
        val arrays=listOfNotNull(row.optJSONArray("output_modalities"),row.optJSONArray("outputModalities"),
            row.optJSONObject("architecture")?.optJSONArray("output_modalities"))
        return arrays.flatMap{arr->(0 until minOf(arr.length(),32)).map{arr.optString(it).lowercase(java.util.Locale.ROOT)}}
            .filter{it in setOf("text","image","video","audio","embedding")}.toSet()
    }
    val providers=listOf(
        Provider("openai","OpenAI","https://api.openai.com/v1/models","bearer",InputWire("openai_chat",setOf("image","audio","file"))),
        Provider("anthropic","Anthropic Claude","https://api.anthropic.com/v1/models","anthropic",InputWire("claude_blocks",setOf("image","file"))),
        Provider("gemini","Google Gemini","https://generativelanguage.googleapis.com/v1beta/models","gemini",InputWire("native_parts",setOf("image","audio","video","file"))),
        Provider("deepseek","DeepSeek","https://api.deepseek.com/models","bearer",InputWire("chat_parts",setOf("image"))),
        Provider("openrouter","OpenRouter","https://openrouter.ai/api/v1/models","bearer",InputWire("router_parts",setOf("image","audio","video","file"))),
        Provider("groq","Groq","https://api.groq.com/openai/v1/models","bearer",InputWire("chat_parts",setOf("image"))),
        Provider("mistral","Mistral AI","https://api.mistral.ai/v1/models","bearer",InputWire("mistral_parts",setOf("image","audio","file")))
    )
    fun displayName(providerId:String,modelId:String):String=when {
        providerId=="deepseek"&&modelId=="deepseek-flash"->"DeepSeek V4.1 Flash"
        providerId=="deepseek"&&modelId=="deepseek-v4-pro"->"DeepSeek V4 Pro"
        providerId=="deepseek"&&modelId in setOf("deepseek-v4-flash","deepseek-v4-flash-vision-exp")->"DeepSeek V4.1 Flash (legacy ID)"
        else->modelId
    }
    fun provider(id:String)=providers.firstOrNull{it.id==id}?:error("Provider not supported")
    fun validKey(value:String)=value.length in 8..4096&&value.all{it.code in 33..126}
    fun validModel(value:String)=value.matches(Regex("[A-Za-z0-9._:/@+\\-]{1,200}"))
    private fun positive(row:JSONObject,vararg names:String):Int? =
        names.firstNotNullOfOrNull{n->row.optLong(n,0).takeIf{it in 1..Int.MAX_VALUE.toLong()}?.toInt()}
    fun parse(providerId:String,response:JSONObject):List<Model>{
        provider(providerId)
        val rows=response.optJSONArray(if(providerId=="gemini")"models" else "data")
            ?:error("Invalid model catalogue")
        require(rows.length()<=10000)
        return (0 until rows.length()).mapNotNull{i->
            val row=rows.optJSONObject(i)?:return@mapNotNull null
            val id=if(providerId=="gemini")row.optString("name").removePrefix("models/") else row.optString("id")
            if(!validModel(id))return@mapNotNull null
            val methods=row.optJSONArray("supportedGenerationMethods")?:JSONArray()
            val supported=(0 until minOf(methods.length(),32)).map{methods.optString(it)}.filter{it.isNotBlank()}.toSet()
            val reasoning=mutableSetOf<String>()
            var toolCalling=PersonalToolSelection.documentedSupport(providerId,id,supported)||PersonalToolSelection.documentedMcpSupport(providerId,id)
            // Apply declared function capabilities for every existing transport,
            // not only Mistral/OpenRouter. Negative evidence overrides legacy IDs.
            val caps=row.optJSONObject("capabilities")
            val explicitToolFlags=listOf("function_calling","tool_calling","supports_function_calling").flatMap{key->
                listOf(row.opt(key),caps?.opt(key),caps?.optJSONObject(key)?.opt("supported"))
            }.filterIsInstance<Boolean>()
            val parameters=row.optJSONArray("supported_parameters")
            val advertised=parameters?.let{p->(0 until minOf(p.length(),128)).map{p.optString(it)}.toSet()}.orEmpty()
            if(providerId=="openrouter"&&"reasoning" in advertised)reasoning.add("openrouter_reasoning")
            if(parameters!=null||providerId=="openrouter")toolCalling="tools" in advertised&&"tool_choice" in advertised
            if(explicitToolFlags.isNotEmpty())toolCalling=explicitToolFlags.all{it}&&
                (parameters==null&&providerId!="openrouter"||"tools" in advertised&&"tool_choice" in advertised)
            if(providerId=="anthropic"){
                val caps=row.optJSONObject("capabilities")
                if(caps?.optJSONObject("thinking")?.optJSONObject("types")?.optJSONObject("adaptive")?.optBoolean("supported")==true)
                    reasoning.add("anthropic_adaptive")
                val effort=caps?.optJSONObject("effort")
                for(level in listOf("low","medium","high"))
                    if(effort?.optJSONObject(level)?.optBoolean("supported")==true)reasoning.add("anthropic_effort_"+level)
            }
            Model(id,positive(row,"inputTokenLimit","context_length","context_window","max_context_length","max_input_tokens"),
                positive(row,"outputTokenLimit","max_output_tokens","max_completion_tokens","max_completion_length")
                    ?:row.optJSONObject("top_provider")?.let{positive(it,"max_completion_tokens")},supported,reasoning,toolCalling,
                outputModalities(row),mediaAdapter(providerId,id),mediaReference=mediaAdapter(providerId,id) in setOf("openai_image","gemini_image","gemini_video"))
        }.distinctBy{it.id}.sortedBy{it.id}
    }
}
