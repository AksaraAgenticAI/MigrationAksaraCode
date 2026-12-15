package my.aksara.nativeapp.core.network

import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.Base64
import java.util.concurrent.TimeUnit

/** Explicit, single-generation media requests; never constructed by a model plan. */
internal data class PersonalMediaRequest(
    val provider:String,val model:String,val prompt:String,val size:String,
    val quality:String="",val seconds:Int=0,val recoveryId:String?=null,val edit:Boolean=false,val referenceVideo:Boolean=false,val routerVideo:Boolean=false,val speech:Boolean=false,val voice:String=""
){
    val video get()=routerVideo||provider=="gemini"&&(model=="gemini-omni-1.2-flash"||recoveryId!=null)
    val endpoint get()=when{
        provider=="openrouter"&&speech->"https://openrouter.ai/api/v1/audio/speech"
        provider=="openrouter"&&video->"https://openrouter.ai/api/v1/videos"
        video->"https://generativelanguage.googleapis.com/v1beta/interactions"
        provider=="gemini"->"https://generativelanguage.googleapis.com/v1beta/interactions"
        provider=="openrouter"->"https://openrouter.ai/api/v1/images"
        edit->"https://api.openai.com/v1/images/edits"
        else->"https://api.openai.com/v1/images/generations"
    }
    val requiresImage get()=edit||referenceVideo
    override fun toString()="[Personal media request redacted]"
    companion object {
        fun explicitCommand(question:String):Boolean =
            Regex("""^/agent\s+run\s+(?:premiumimage|premiumedit|premiumvideo|premiumanimate|premiumspeech|recovervideo)\s*:""",RegexOption.IGNORE_CASE).containsMatchIn(question.trim())

        /** A local intent probe is not a model discovery or a dispatch. The
         * placeholder profiles below are never used as request recipients.
         * Reuse existing operation recognition for catalogue admission. */
        fun mayRequestMedia(question:String,referenceImage:Boolean=false):Boolean{
            val probes=listOf(
                PersonalProviderVault.Profile("openai","gpt-image-1"),
                PersonalProviderVault.Profile("openrouter","intent-probe/video",outputModalities=setOf("video"),
                    discoveredMediaAdapter="openrouter_video",discoveredMediaReference=true,mediaMethods=setOf("text_to_video")),
                PersonalProviderVault.Profile("openrouter","intent-probe/speech",outputModalities=setOf("audio"),
                    discoveredMediaAdapter="openrouter_speech",mediaMethods=setOf("speech_mp3","speech_voice:default"))
            )
            return probes.any{naturalCommand(it,question,referenceImage)!=null}
        }
        /** Choose from actual same-provider catalogue evidence. Never change
         * the saved chat model or assume another provider is authorized. */
        fun selectDiscoveredProfile(provider:String,models:List<PersonalProviderCatalog.Model>,question:String,
            referenceImage:Boolean=false):PersonalProviderVault.Profile? {
            if(provider !in setOf("openai","gemini","openrouter"))return null
            return models.asSequence().map{m->
                PersonalProviderVault.Profile(provider,m.id,m.contextTokens,m.outputTokens,m.reasoning,m.toolCalling,
                    m.outputModalities,m.mediaAdapter,m.mediaReference,m.methods)
            }.filter{it.mediaAdapter!=null&&naturalCommand(it,question,referenceImage)!=null}
                .sortedBy{it.model}.firstOrNull()
        }

        /** Only the selected compatible media model, with an explicit creation request.
         * The caller presents exact parameters and obtains approval before dispatch. */
        fun naturalCommand(profile:PersonalProviderVault.Profile,question:String,referenceImage:Boolean=false):String? {
            val q=question.trim()
            if(q.length !in 1..4000||q.startsWith("/")||q.contains('\u0000'))return null
            val normalized=q.replace(Regex("\\s+")," ")
            if(Regex("""\b(?:jangan|do not|don't|tak nak|tidak mahu)\s+(?:jana|generate|buat|create|lukis|hasilkan|ubah|edit|sunting|animate|animasikan)\b""",RegexOption.IGNORE_CASE).containsMatchIn(normalized))return null
            if(profile.mediaAdapter=="openrouter_speech"){
                if(referenceImage)return null
                val request=Regex("""^(?:(?:tolong|please|aku nak(?: kau)?|boleh kau)\s+)*(?:jana|hasilkan|buat(?:kan)?|generate|create|synthesize)\s+(?:audio|suara|narasi|speech|narration|voiceover)(?:\s+(?:voice|suara)\s+([A-Za-z0-9._:/@+\-]{1,200}))?\s*:\s*(.+)$""",setOf(RegexOption.IGNORE_CASE,RegexOption.DOT_MATCHES_ALL)).matchEntire(q)?:return null
                val voice=request.groupValues[1].ifBlank{profile.mediaMethods.filter{it.startsWith("speech_voice:")}.sorted().firstOrNull()?.substringAfter(':').orEmpty()}
                if(voice.isBlank()||"speech_mp3" !in profile.mediaMethods)return null
                return "/agent run premiumspeech: openrouter/"+profile.model+" "+voice+" mp3: "+request.groupValues[2]
            }
            if(profile.mediaAdapter in setOf("openai_image","gemini_image","openrouter_image")){
                val editing=Regex("""^(?:(?:tolong|please|aku nak(?: kau)?|saya mahu|can you|boleh kau)\s+)*(?:ubah|sunting|edit|modify|retouch)\s+(?:(?:the|this|attached)\s+)?(?:imej|gambar|image|photo|foto)\b.*$""",RegexOption.IGNORE_CASE).matches(normalized)
                if(referenceImage&&!editing||!referenceImage&&editing||editing&&!profile.mediaReference)return null
                if(!editing&&my.aksara.nativeapp.feature.chat.StudioIntent.prompt(normalized,4000)==null)return null
                val size=when{
                    Regex("""\b(?:1536x1024|landscape|3:2)\b""",RegexOption.IGNORE_CASE).containsMatchIn(q)->"1536x1024"
                    Regex("""\b(?:1024x1536|portrait|2:3)\b""",RegexOption.IGNORE_CASE).containsMatchIn(q)->"1024x1536"
                    else->"1024x1024"
                }
                val quality=when{
                    Regex("""\b(?:high quality|kualiti tinggi)\b""",RegexOption.IGNORE_CASE).containsMatchIn(q)->"high"
                    Regex("""\b(?:medium quality|kualiti sederhana)\b""",RegexOption.IGNORE_CASE).containsMatchIn(q)->"medium"
                    else->"low"
                }
                val mode=if(editing)"premiumedit" else "premiumimage"
                val model=if(profile.provider=="openai")profile.model else profile.provider+"/"+profile.model
                // Do not apply OpenAI size/quality enumerations to other APIs.
                // Their defaults and user prompt remain authoritative.
                val parameters=if(profile.provider=="openai")"$size $quality" else "default default"
                return "/agent run $mode: $model $parameters: $q"
            }
            if(profile.mediaAdapter !in setOf("gemini_video","openrouter_video"))return null
            val router=profile.mediaAdapter=="openrouter_video"
            val animation=Regex("""^(?:(?:tolong|please|aku nak(?: kau)?|saya mahu|can you|boleh kau)\s+)*(?:animasikan|animate)\s+(?:(?:the|this|attached)\s+)?(?:imej|gambar|image|photo|foto)\b.*$""",RegexOption.IGNORE_CASE).matches(normalized)
            val fromImage=Regex("""^(?:(?:tolong|please|aku nak(?: kau)?|saya mahu|can you|boleh kau)\s+)*(?:jana|hasilkan|buat(?:kan)?|generate|create|render)\s+(?:(?:satu|sebuah|an?|one)\s+)?(?:video|klip|clip)\s+(?:daripada|from|using|menggunakan)\s+(?:(?:the|this|attached)\s+)?(?:imej|gambar|image|photo|foto)\b.*$""",RegexOption.IGNORE_CASE).matches(normalized)
            val referenceRequested=animation||fromImage
            if(referenceImage!=referenceRequested||referenceRequested&&!profile.mediaReference||
                router&&!referenceRequested&&"text_to_video" !in profile.mediaMethods)return null
            if(!referenceRequested){
                val intent=Regex("""^(?:(?:tolong|please|aku nak(?: kau)?|saya mahu|can you|boleh kau)\s+)*(?:jana|hasilkan|buat(?:kan)?|generate|create|render)\s+(?:(?:satu|sebuah|an?|one)\s+)?(?:video|klip|clip)(?:\s*:\s*|\s+)(.+)$""",RegexOption.IGNORE_CASE).matchEntire(normalized.trimEnd('?'))?:return null
                if(Regex("""^(?:prompt|tutorial|panduan|cara|how to|kod|code|skrip|script|tadi|itu|from|daripada)\b""",RegexOption.IGNORE_CASE).containsMatchIn(intent.groupValues[1]))return null
            }
            val seconds=Regex("""\b(\d{1,4})\s*(?:saat|detik|seconds?|secs?|s)\b""",RegexOption.IGNORE_CASE).find(q)?.groupValues?.get(1)?.toIntOrNull()?:if(router)0 else 3
            if(!router&&seconds !in 3..15)return null
            val resolution=Regex("""\b(?:360p|480p|720p|1080p|4k)\b""",RegexOption.IGNORE_CASE).find(q)?.value?.lowercase(java.util.Locale.ROOT)?.let{if(it=="4k")"4K" else it}?:if(router)"default" else "360p"
            val aspect=when{
                Regex("""\b(?:9:16|portrait|vertical|menegak)\b""",RegexOption.IGNORE_CASE).containsMatchIn(q)->"9:16"
                Regex("""\b(?:16:9|landscape|horizontal)\b""",RegexOption.IGNORE_CASE).containsMatchIn(q)->"16:9"
                else->if(router)"default" else "16:9"
            }
            val mode=if(referenceRequested)"premiumanimate" else "premiumvideo"
            val model=if(router)"openrouter/"+profile.model else profile.model
            return "/agent run $mode: $model $seconds $resolution $aspect: $q"
        }

        fun parse(mode:String,objective:String):PersonalMediaRequest {
            if(mode=="recovervideo"){
                val id=objective.trim()
                require(runCatching{java.util.UUID.fromString(id).toString()==id}.getOrDefault(false)){"Specify the original local task UUID."}
                return PersonalMediaRequest("gemini","gemini-omni-1.2-flash","","",recoveryId=id)
            }
            val separator=if(mode in setOf("premiumvideo","premiumanimate")){
                val match=Regex("""^\S+\s+\d+\s+\S+\s+(?:16:9|9:16|default)\s*:""").find(objective)
                    ?:throw IllegalArgumentException("Specify model, seconds, resolution, aspect ratio and prompt.")
                match.range.last
            }else Regex("""^\S+\s+\S+\s+\S+\s*:""").find(objective)?.range?.last?:-1
            require(separator>=0){"Specify media parameters and prompt."}
            val spec=objective.substring(0,separator).trim().split(Regex("\\s+"))
            val prompt=objective.substring(separator+1).trim()
            require(prompt.length in 1..4000&&!prompt.contains('\u0000')){"Premium media requires a prompt."}
            return when(mode){
                "premiumspeech"->{
                    require(spec.size==3&&spec[0].startsWith("openrouter/")&&spec[2]=="mp3")
                    val model=spec[0].removePrefix("openrouter/")
                    require(PersonalProviderCatalog.validModel(model)&&model.contains('/')&&PersonalProviderCatalog.validModel(spec[1]))
                    PersonalMediaRequest("openrouter",model,prompt,"mp3",speech=true,voice=spec[1])
                }
                "premiumimage","premiumedit"->{
                    if(spec.size==3&&spec[0].startsWith("gemini/")&&spec[1]=="default"&&spec[2]=="default"){
                        val model=spec[0].removePrefix("gemini/")
                        require(PersonalProviderCatalog.mediaAdapter("gemini",model)=="gemini_image")
                        return PersonalMediaRequest("gemini",model,prompt,"default","default",edit=mode=="premiumedit")
                    }
                    if(spec.size==3&&spec[0].startsWith("openrouter/")&&spec[1]=="default"&&spec[2]=="default"){
                        val model=spec[0].removePrefix("openrouter/")
                        require(PersonalProviderCatalog.validModel(model)&&model.contains('/'))
                        return PersonalMediaRequest("openrouter",model,prompt,"default","default",edit=mode=="premiumedit")
                    }
                    require(spec.size==3&&spec[0].matches(Regex("gpt-image-[A-Za-z0-9.-]{1,100}"))&&
                        spec[1] in setOf("1024x1024","1536x1024","1024x1536")&&spec[2] in setOf("low","medium","high")){
                        "Use /agent run premiumimage or premiumedit: MODEL SIZE QUALITY: prompt"
                    }
                    PersonalMediaRequest("openai",spec[0],prompt,spec[1],spec[2],edit=mode=="premiumedit")
                }
                "premiumvideo","premiumanimate"->{
                    val duration=spec.getOrNull(1)?.toIntOrNull()
                    if(spec.size==4&&spec[0].startsWith("openrouter/")){
                        val model=spec[0].removePrefix("openrouter/")
                        require(PersonalProviderCatalog.validModel(model)&&model.contains('/')&&duration!=null&&duration>=0&&
                            spec[2] in setOf("default","360p","480p","720p","1080p","4K")&&spec[3] in setOf("default","16:9","9:16"))
                        return PersonalMediaRequest("openrouter",model,prompt,spec[2],spec[3],requireNotNull(duration),
                            referenceVideo=mode=="premiumanimate",routerVideo=true)
                    }
                    require(spec.size==4&&spec[0]=="gemini-omni-1.2-flash"&&duration!=null&&duration in 3..15&&
                        spec[2] in setOf("360p","720p","1080p")&&spec[3] in setOf("16:9","9:16")){
                        "Use /agent run premiumvideo: gemini-omni-1.2-flash SECONDS RESOLUTION ASPECT: prompt"
                    }
                    PersonalMediaRequest("gemini",spec[0],prompt,spec[2],spec[3],requireNotNull(duration),referenceVideo=mode=="premiumanimate")
                }
                else->error("Unknown premium media operation")
            }
        }
    }
}
/** A private receipt binds a known provider operation to the exact credential used at dispatch. */
internal data class PersonalVideoReceipt(val operation:String,val credentialFingerprint:String,val provider:String="gemini"){
    init{require(provider in setOf("gemini","openrouter"))}
    init{
        require(operation.matches(Regex("[A-Za-z0-9_-]{1,200}")))
        require(credentialFingerprint.matches(Regex("[a-f0-9]{64}")))
    }
    override fun toString()="[Private video receipt redacted]"
    companion object{
        fun fingerprint(key:String):String=java.security.MessageDigest.getInstance("SHA-256")
            .digest(key.toByteArray(Charsets.UTF_8)).joinToString(""){(it.toInt() and 255).toString(16).padStart(2,'0')}
    }
}
internal class PersonalImageInput(val mime:String,val bytes:ByteArray){
    init{
        require(bytes.size in 12..3_600_000)
        val png=bytes.copyOfRange(0,8).contentEquals(byteArrayOf(0x89.toByte(),0x50,0x4e,0x47,0x0d,0x0a,0x1a,0x0a))
        val jpeg=bytes[0]==0xff.toByte()&&bytes[1]==0xd8.toByte()&&bytes[2]==0xff.toByte()
        val webp=String(bytes,0,4,Charsets.US_ASCII)=="RIFF"&&String(bytes,8,4,Charsets.US_ASCII)=="WEBP"
        require(when(mime){"image/png"->png;"image/jpeg"->jpeg;"image/webp"->webp;else->false}){"Image attachment type does not match its signature."}
    }
    override fun toString()="[Private edit image redacted]"
}
internal object PersonalMediaWire {
    private val jsonType="application/json".toMediaType()
    private const val MAX_JSON=32L*1024*1024
    private const val MAX_MEDIA=24*1024*1024
    private const val GEMINI="https://generativelanguage.googleapis.com/v1beta/interactions"
    private val client=OkHttpClient.Builder().connectTimeout(20,TimeUnit.SECONDS)
        .readTimeout(240,TimeUnit.SECONDS).callTimeout(300,TimeUnit.SECONDS)
        .retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false).build()
    fun request(task:PersonalMediaRequest,key:String,image:PersonalImageInput?=null):Request {
        require(task.recoveryId==null){"Recovery cannot generate a new operation."}
        require(PersonalProviderCatalog.validKey(key))
        require(task.provider in setOf("openai","gemini","openrouter")&&task.requiresImage==(image!=null)&&(!task.referenceVideo||task.video)){"One explicit image attachment is required for an edit."}
        if(task.provider=="gemini"&&!task.video){
            require(PersonalProviderCatalog.mediaAdapter("gemini",task.model)=="gemini_image")
            val input=if(image==null)task.prompt else org.json.JSONArray()
                .put(JSONObject().put("type","text").put("text",task.prompt))
                .put(JSONObject().put("type","image").put("mime_type",image.mime).put("data",Base64.getEncoder().encodeToString(image.bytes)))
            val body=JSONObject().put("model",task.model).put("input",input)
            return Request.Builder().url(task.endpoint).header("x-goog-api-key",key).header("Accept","application/json")
                .post(body.toString().toRequestBody(jsonType)).build()
        }
        if(task.provider=="openrouter"&&task.speech){
            require(!task.video&&!task.edit&&image==null&&PersonalProviderCatalog.validModel(task.model)&&
                PersonalProviderCatalog.validModel(task.voice)&&task.size=="mp3")
            val body=JSONObject().put("model",task.model).put("input",task.prompt).put("voice",task.voice).put("response_format","mp3")
            return Request.Builder().url(task.endpoint).header("Authorization","Bearer "+key).header("Accept","audio/mpeg")
                .post(body.toString().toRequestBody(jsonType)).build()
        }
        if(task.provider=="openrouter"&&task.video){
            require(PersonalProviderCatalog.validModel(task.model)&&task.model.contains('/')&&!task.edit)
            val body=JSONObject().put("model",task.model).put("prompt",task.prompt)
            if(task.seconds>0)body.put("duration",task.seconds)
            if(task.size!="default")body.put("resolution",task.size)
            if(task.quality!="default")body.put("aspect_ratio",task.quality)
            if(image!=null)body.put("frame_images",org.json.JSONArray().put(JSONObject().put("frame_type","first_frame")
                .put("image_url",JSONObject().put("url","data:"+image.mime+";base64,"+Base64.getEncoder().encodeToString(image.bytes)))))
            return Request.Builder().url(task.endpoint).header("Authorization","Bearer "+key).header("Accept","application/json")
                .post(body.toString().toRequestBody(jsonType)).build()
        }
        if(task.provider=="openrouter"){
            require(PersonalProviderCatalog.validModel(task.model)&&task.model.contains('/')&&!task.video)
            val body=JSONObject().put("model",task.model).put("prompt",task.prompt)
            if(image!=null)body.put("input_references",org.json.JSONArray().put(JSONObject().put("type","image_url")
                .put("image_url",JSONObject().put("url","data:"+image.mime+";base64,"+Base64.getEncoder().encodeToString(image.bytes)))))
            return Request.Builder().url(task.endpoint).header("Authorization","Bearer "+key).header("Accept","application/json")
                .post(body.toString().toRequestBody(jsonType)).build()
        }
        if(task.edit&&image!=null){
            val extension=when(image.mime){"image/png"->"png";"image/jpeg"->"jpg";else->"webp"}
            val form=MultipartBody.Builder().setType(MultipartBody.FORM)
                .addFormDataPart("model",task.model).addFormDataPart("prompt",task.prompt)
                .addFormDataPart("size",task.size).addFormDataPart("quality",task.quality)
                .addFormDataPart("n","1").addFormDataPart("output_format","png").addFormDataPart("stream","false")
                .addFormDataPart("image","input."+extension,image.bytes.toRequestBody(image.mime.toMediaType())).build()
            return Request.Builder().url("https://api.openai.com/v1/images/edits").header("Authorization","Bearer "+key).header("Accept","application/json").post(form).build()
        }
        val body=if(task.video)JSONObject().put("model",task.model).put("input",if(image==null)task.prompt else org.json.JSONArray()
            .put(JSONObject().put("type","image").put("mime_type",image.mime).put("data",Base64.getEncoder().encodeToString(image.bytes)))
            .put(JSONObject().put("type","text").put("text",task.prompt)))
            .put("response_format",JSONObject().put("type","video").put("duration",task.seconds.toString()+"s")
                .put("resolution",task.size).put("aspect_ratio",task.quality))
        else JSONObject().put("model",task.model).put("prompt",task.prompt).put("size",task.size)
            .put("quality",task.quality).put("n",1).put("output_format","png").put("stream",false)
        return Request.Builder().url(if(task.video)GEMINI else "https://api.openai.com/v1/images/generations")
            .header("Accept","application/json")
            .apply{if(task.video)header("x-goog-api-key",key)else header("Authorization","Bearer "+key)}
            .post(body.toString().toRequestBody(jsonType)).build()
    }
    private fun poll(id:String,key:String):Request{
        require(id.matches(Regex("[A-Za-z0-9_-]{1,200}"))){"Invalid media operation identifier."}
        return Request.Builder().url(GEMINI+"/"+id).header("x-goog-api-key",key)
            .header("Accept","application/json").get().build()
    }
    suspend fun generate(task:PersonalMediaRequest,key:String,beforePost:()->Unit={},onReceipt:(PersonalVideoReceipt)->Unit={},image:PersonalImageInput?=null):ByteArray {
        // POST once. Polling is read-only; never automatically recreate a charged job.
        val initial=request(task,key,image)
        // Persist uncertainty before the only potentially charged POST, not before preflight.
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        beforePost()
        if(task.speech){
            val bytes=sendBinary(initial)
            require(bytes.size>=12&&(String(bytes,0,3,Charsets.US_ASCII)=="ID3"||
                bytes[0]==0xff.toByte()&&(bytes[1].toInt() and 0xe0)==0xe0)){"Invalid MP3 audio result."}
            return bytes
        }
        var data=send(initial)
        if(task.provider=="openrouter"&&task.video){
            val id=data.optString("id")
            val receipt=PersonalVideoReceipt(id,PersonalVideoReceipt.fingerprint(key),"openrouter")
            onReceipt(receipt)
            repeat(40){
                require(data.optString("id")==id){"Media operation identity changed."}
                when(data.optString("status")){
                    "completed"->return routerVideoContent(id,key)
                    "pending","in_progress","processing","running","queued"->{delay(15000);data=send(routerPoll(id,key))}
                    else->throw IOException("OpenRouter video did not complete. No generation replayed.")
                }
            }
            throw IOException("OpenRouter video still pending. Recover the original job; no generation replayed.")
        }
        if(task.video){
            val operation=data.optString("id")
            if(operation.matches(Regex("[A-Za-z0-9_-]{1,200}")))onReceipt(PersonalVideoReceipt(operation,PersonalVideoReceipt.fingerprint(key)))
        }
        if(task.video&&data.optString("status") in setOf("pending","in_progress","queued")){
            val id=data.optString("id")
            val statusRequest=poll(id,key)
            repeat(60){
                delay(5000)
                data=send(statusRequest)
                require(data.optString("id")==id){"Media operation identity changed."}
                if(data.optString("status")=="completed")return decode(task,data)
                if(data.optString("status") !in setOf("pending","in_progress","queued"))
                    throw IOException("Video operation did not complete. No generation replayed.")
            }
            throw IOException("Video still pending; provider may continue processing. No generation replayed.")
        }
        return decode(task,data)
    }
    suspend fun recover(task:PersonalMediaRequest,key:String,receipt:PersonalVideoReceipt):ByteArray{
        require(task.video&&task.recoveryId!=null&&PersonalProviderCatalog.validKey(key))
        require(java.security.MessageDigest.isEqual(receipt.credentialFingerprint.toByteArray(Charsets.US_ASCII),
            PersonalVideoReceipt.fingerprint(key).toByteArray(Charsets.US_ASCII))){"Activate the original media credential. No request sent."}
        if(receipt.provider=="openrouter"){
            val data=send(routerPoll(receipt.operation,key))
            require(data.optString("id")==receipt.operation&&data.optString("status")=="completed"){"Video completion not confirmed."}
            return routerVideoContent(receipt.operation,key)
        }
        // Exactly one read-only GET, never POST or automatic retry. Provider may still be processing.
        val data=send(poll(receipt.operation,key))
        require(data.optString("id")==receipt.operation){"Media operation identity changed."}
        require(data.optString("status")=="completed"){"Video completion not confirmed. Check the original task again later."}
        return decode(task,data)
    }
    internal fun decode(task:PersonalMediaRequest,data:JSONObject):ByteArray {
        val raw=if(task.video){
            require(data.optString("status")=="completed"){"Video completion not confirmed."}
            val steps=data.optJSONArray("steps")?:error("No media output")
            val matches=mutableListOf<String>()
            for(i in 0 until steps.length()){
                val step=steps.optJSONObject(i)?:continue
                if(step.optString("type")!="model_output")continue
                val items=step.optJSONArray("content")?:continue
                for(j in 0 until items.length()){
                    val part=items.optJSONObject(j)?:continue
                    if(part.optString("type")=="video"&&part.optString("mime_type")=="video/mp4")
                        matches.add(part.optString("data"))
                }
            }
            require(matches.size==1){"Expected one inline video output."}
            matches.single()
        }else if(task.provider=="gemini"){
            require(data.optString("status")=="completed"){"Image completion not confirmed."}
            val steps=data.optJSONArray("steps")?:error("No image output")
            val matches=mutableListOf<String>()
            for(i in 0 until steps.length()){
                val step=steps.optJSONObject(i)?:continue
                if(step.optString("type")!="model_output")continue
                val items=step.optJSONArray("content")?:continue
                for(j in 0 until items.length()){
                    val part=items.optJSONObject(j)?:continue
                    if(part.optString("type")=="image"&&!part.optBoolean("thought")&&
                        part.optString("mime_type") in setOf("image/png","image/jpeg","image/webp"))matches.add(part.optString("data"))
                }
            }
            require(matches.size==1){"Expected one final inline image."}
            matches.single()
        }else{
            val rows=data.optJSONArray("data")?:error("No image output")
            require(rows.length()==1){"Expected one image output."}
            rows.getJSONObject(0).optString("b64_json")
        }
        require(raw.length in 4..(MAX_MEDIA/3*4+4)){"Missing or oversized inline media."}
        val bytes=try{Base64.getDecoder().decode(raw)}catch(_:IllegalArgumentException){throw IOException("Invalid media encoding.")}
        require(bytes.size in 12..MAX_MEDIA){"Media exceeds device response budget."}
        val valid=if(task.video)String(bytes,4,4,Charsets.US_ASCII)=="ftyp"
            else {
                val png=bytes.copyOfRange(0,8).contentEquals(byteArrayOf(0x89.toByte(),0x50,0x4e,0x47,0x0d,0x0a,0x1a,0x0a))
                val jpeg=bytes[0]==0xff.toByte()&&bytes[1]==0xd8.toByte()&&bytes[2]==0xff.toByte()
                val webp=String(bytes,0,4,Charsets.US_ASCII)=="RIFF"&&String(bytes,8,4,Charsets.US_ASCII)=="WEBP"
                png||task.provider!="openai"&&(jpeg||webp)
            }
        require(valid){"Media container does not match requested format."}
        return bytes
    }
    internal fun routerPoll(id:String,key:String,content:Boolean=false):Request{
        require(id.matches(Regex("[A-Za-z0-9_-]{1,200}")))
        return Request.Builder().url("https://openrouter.ai/api/v1/videos/"+id+if(content)"/content?index=0" else "")
            .header("Authorization","Bearer "+key).get().build()
    }
    private suspend fun routerVideoContent(id:String,key:String):ByteArray{
        val bytes=sendBinary(routerPoll(id,key,true))
        require(bytes.size>=12&&String(bytes,4,4,Charsets.US_ASCII)=="ftyp"){"Invalid MP4 result."}
        return bytes
    }
    private suspend fun sendBinary(request:Request):ByteArray=suspendCancellableCoroutine{continuation->
        val call=client.newCall(request)
        continuation.invokeOnCancellation{call.cancel()}
        call.enqueue(object:Callback{
            override fun onFailure(call:Call,e:IOException){
                if(continuation.isActive)continuation.resumeWith(Result.failure(IOException("Media download unavailable; no generation replayed.")))
            }
            override fun onResponse(call:Call,response:Response){
                val result=runCatching{response.use{r->
                    if(!r.isSuccessful)throw ApiFailure(r.code,"Media content unavailable (HTTP "+r.code+").")
                    val source=r.body?.source()?:throw IOException("Empty media")
                    if(source.request(MAX_MEDIA.toLong()+1))throw IOException("Media exceeds device response budget")
                    source.readByteArray()
                }}
                if(continuation.isActive)continuation.resumeWith(result)
            }
        })
    }
    private suspend fun send(request:Request):JSONObject=suspendCancellableCoroutine{continuation->
        val call=client.newCall(request)
        continuation.invokeOnCancellation{call.cancel()}
        call.enqueue(object:Callback{
            override fun onFailure(call:Call,e:IOException){
                if(continuation.isActive)continuation.resumeWith(Result.failure(IOException("Premium media connection failed. Provider may charge or continue work; no request replayed.")))
            }
            override fun onResponse(call:Call,response:Response){
                val result=runCatching{
                    response.use{r->
                        if(!r.isSuccessful)throw ApiFailure(r.code,"Premium media rejected (HTTP "+r.code+"). No fallback or replay.")
                        val source=r.body?.source()?:throw IOException("Empty response")
                        if(source.request(MAX_JSON+1))throw IOException("Media response exceeds device budget")
                        JSONObject(source.readUtf8())
                    }
                }.fold({Result.success(it)},{Result.failure(if(it is ApiFailure)it else IOException("Invalid or oversized premium media response; no replay."))})
                if(continuation.isActive)continuation.resumeWith(result)
            }
        })
    }
}
