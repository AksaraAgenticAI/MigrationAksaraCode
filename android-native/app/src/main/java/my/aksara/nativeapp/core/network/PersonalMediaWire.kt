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
    val quality:String="",val seconds:Int=0,val recoveryId:String?=null,val edit:Boolean=false,val referenceVideo:Boolean=false,val routerVideo:Boolean=false,val speech:Boolean=false,val voice:String="",val music:Boolean=false,val transcription:Boolean=false,val renderQuality:String="default"
){
    val video get()=routerVideo||provider=="gemini"&&(model=="gemini-omni-1.2-flash"||recoveryId!=null)
    val audio get()=speech||music
    val requiresAudio get()=transcription
    val endpoint get()=when{
        provider=="openai"&&transcription->"https://api.openai.com/v1/audio/transcriptions"
        provider=="openrouter"&&transcription->"https://openrouter.ai/api/v1/audio/transcriptions"
        provider=="groq"&&transcription->"https://api.groq.com/openai/v1/audio/transcriptions"
        provider=="mistral"&&transcription->"https://api.mistral.ai/v1/audio/transcriptions"
        provider=="openai"&&speech->"https://api.openai.com/v1/chat/completions"
        provider=="openrouter"&&speech->"https://openrouter.ai/api/v1/audio/speech"
        provider=="groq"&&speech->"https://api.groq.com/openai/v1/audio/speech"
        provider=="mistral"&&speech->"https://api.mistral.ai/v1/audio/speech"
        provider=="openrouter"&&music->"https://openrouter.ai/api/v1/chat/completions"
        provider=="openrouter"&&video->"https://openrouter.ai/api/v1/videos"
        video->"https://generativelanguage.googleapis.com/v1beta/interactions"
        provider=="gemini"->"https://generativelanguage.googleapis.com/v1beta/interactions"
        provider=="openrouter"->"https://openrouter.ai/api/v1/images"
        edit->"https://api.openai.com/v1/images/edits"
        else->"https://api.openai.com/v1/images/generations"
    }
    val requiresImage get()=edit||referenceVideo
    val routerImage get()=provider=="openrouter"&&!video&&!audio&&!transcription
    val geminiImage get()=provider=="gemini"&&!video&&!audio&&!transcription
    override fun toString()="[Personal media request redacted]"
    companion object {
        fun explicitCommand(question:String):Boolean =
            Regex("""^/agent\s+run\s+(?:premiumimage|premiumedit|premiumvideo|premiumanimate|premiumspeech|premiummusic|premiumtranscribe|recovervideo)\s*:""",RegexOption.IGNORE_CASE).containsMatchIn(question.trim())

        internal fun explicitRequest(question:String):PersonalMediaRequest?{
            if(!explicitCommand(question))return null
            val q=question.trim().replaceFirst(Regex("""^/agent\s+run\s+""",RegexOption.IGNORE_CASE),"").trim()
            return runCatching{parse(q.substringBefore(':').trim().lowercase(java.util.Locale.ROOT),q.substringAfter(':').trim())}.getOrNull()
        }
        internal fun supportsRequest(profile:PersonalProviderVault.Profile,task:PersonalMediaRequest):Boolean{
            if(task.recoveryId!=null||profile.provider!=task.provider||profile.model!=task.model)return false
            val adapter=when{
                task.transcription->PersonalProviderCatalog.transcriptionAdapters
                task.speech->setOf("gemini_speech","openai_audio","openrouter_speech","groq_speech","mistral_speech")
                task.music->setOf("gemini_music","openrouter_music")
                task.video->setOf("gemini_video","openrouter_video")
                else->setOf("openai_image","gemini_image","openrouter_image")
            }
            if(profile.mediaAdapter !in adapter||task.requiresImage&&!profile.mediaReference)return false
            if(task.provider!="openrouter")return true
            return (!task.speech||("speech_mp3" in profile.mediaMethods&&("speech_voice:"+task.voice) in profile.mediaMethods))&&
                (!task.video||supportsVideoParameters(profile,task.seconds,task.size,task.quality))&&
                (!task.routerImage||supportsRouterImageParameters(profile,task.size,task.quality,task.renderQuality))&&
                (!task.video||task.referenceVideo||"text_to_video" in profile.mediaMethods)
        }
        private enum class MediaIntent { IMAGE, EDIT, VIDEO, ANIMATE, SPEECH, MUSIC, TRANSCRIBE }
        private data class RecognizedMedia(val kind:MediaIntent,val prompt:String,val voice:String="")
        /** Discovery is an account-local catalogue read, not authorization to
         * send a prompt or to generate. Recognize the operation independently
         * of model parameters; the actual contract is checked at selection. */
        private fun recognizeMedia(question:String,referenceImage:Boolean,referenceAudio:Boolean):RecognizedMedia? {
            val q=question.trim()
            if(q.length !in 1..4000||q.startsWith("/")||q.contains('\u0000'))return null
            val normalized=q.replace(Regex("\\s+")," ")
            if(Regex("""\b(?:jangan|do not|don't|tak nak|tidak mahu)\s+(?:jana|generate|buat|create|lukis|hasilkan|ubah|edit|sunting|animate|animasikan)\b""",RegexOption.IGNORE_CASE).containsMatchIn(normalized))return null
            if(referenceAudio){
                if(referenceImage)return null
                val request=Regex("""^(?:(?:tolong|please|aku nak(?: kau)?|boleh kau)\s+)*(?:transkripsikan|transkripsi|transcribe|tukar\s+(?:audio|rakaman|suara)\s+(?:ini\s+)?(?:kepada|ke)\s+teks)(?:\s+(?:audio|rakaman|suara|file|fail|recording|this|ini|attached|the))*[.!?]?$""",RegexOption.IGNORE_CASE)
                return if(request.matches(normalized))RecognizedMedia(MediaIntent.TRANSCRIBE,q)else null
            }
            val editing=Regex("""^(?:(?:tolong|please|aku nak(?: kau)?|saya mahu|can you|boleh kau)\s+)*(?:ubah|sunting|edit|modify|retouch)\s+(?:(?:the|this|attached)\s+)?(?:imej|gambar|image|photo|foto)\b.*$""",RegexOption.IGNORE_CASE).matches(normalized)
            val animation=Regex("""^(?:(?:tolong|please|aku nak(?: kau)?|saya mahu|can you|boleh kau)\s+)*(?:animasikan|animate)\s+(?:(?:the|this|attached)\s+)?(?:imej|gambar|image|photo|foto)\b.*$""",RegexOption.IGNORE_CASE).matches(normalized)
            val fromImage=Regex("""^(?:(?:tolong|please|aku nak(?: kau)?|saya mahu|can you|boleh kau)\s+)*(?:jana|hasilkan|buat(?:kan)?|generate|create|render)\s+(?:(?:satu|sebuah|an?|one)\s+)?(?:video|klip|clip)\s+(?:daripada|from|using|menggunakan)\s+(?:(?:the|this|attached)\s+)?(?:imej|gambar|image|photo|foto)\b.*$""",RegexOption.IGNORE_CASE).matches(normalized)
            if(referenceImage)return when{
                editing->RecognizedMedia(MediaIntent.EDIT,q)
                animation||fromImage->RecognizedMedia(MediaIntent.ANIMATE,q)
                else->null
            }
            if(editing||animation||fromImage)return null
            val music=Regex("""^(?:(?:tolong|please|aku nak(?: kau)?|boleh kau)\s+)*(?:jana|hasilkan|buat(?:kan)?|cipta|generate|create|compose)\s+(?:(?:satu|sebuah|an?|one)\s+)?(?:muzik|music|lagu|song|instrumental|soundtrack)(?:\s*:\s*|\s+)(.+)$""",setOf(RegexOption.IGNORE_CASE,RegexOption.DOT_MATCHES_ALL)).matchEntire(q)
            if(music!=null)return if(Regex("""^(?:prompt|tutorial|panduan|cara|how to|kod|code)\b""",RegexOption.IGNORE_CASE).containsMatchIn(music.groupValues[1]))null else RecognizedMedia(MediaIntent.MUSIC,music.groupValues[1])
            val speech=Regex("""^(?:(?:tolong|please|aku nak(?: kau)?|boleh kau)\s+)*(?:jana|hasilkan|buat(?:kan)?|generate|create|synthesize)\s+(?:audio|suara|narasi|speech|narration|voiceover)(?:\s+(?:voice|suara)\s+([A-Za-z0-9._:/@+\-]{1,200}))?\s*:\s*(.+)$""",setOf(RegexOption.IGNORE_CASE,RegexOption.DOT_MATCHES_ALL)).matchEntire(q)
            if(speech!=null)return RecognizedMedia(MediaIntent.SPEECH,speech.groupValues[2],speech.groupValues[1])
            val video=Regex("""^(?:(?:tolong|please|aku nak(?: kau)?|saya mahu|can you|boleh kau)\s+)*(?:jana|hasilkan|buat(?:kan)?|generate|create|render)\s+(?:(?:satu|sebuah|an?|one)\s+)?(?:video|klip|clip)(?:\s*:\s*|\s+)(.+)$""",RegexOption.IGNORE_CASE).matchEntire(normalized.trimEnd('?'))
            if(video!=null)return if(Regex("""^(?:prompt|tutorial|panduan|cara|how to|kod|code|skrip|script|tadi|itu|from|daripada)\b""",RegexOption.IGNORE_CASE).containsMatchIn(video.groupValues[1]))null else RecognizedMedia(MediaIntent.VIDEO,q)
            // Command grammar for a user-selected personal image model (same family as the music/speech/video forms above).
            val image=Regex("""^(?:(?:tolong|please|aku nak(?: kau)?|boleh kau)\s+)*(?:jana|hasilkan|buat(?:kan)?|generate|create)\s+(?:(?:satu|sebuah|an?|one)\s+)?(?:imej|image|gambar)(?:\s*:\s*|\s+)(.+)$""",RegexOption.IGNORE_CASE).matchEntire(normalized)
            if(image!=null)return if(Regex("""^(?:prompt|tutorial|panduan|cara|how to|kod|code|skrip|script|tadi|itu|from|daripada)\b""",RegexOption.IGNORE_CASE).containsMatchIn(image.groupValues[1]))null else RecognizedMedia(MediaIntent.IMAGE,q)
            return null
        }
        fun mayRequestMedia(question:String,referenceImage:Boolean=false,referenceAudio:Boolean=false):Boolean =
            recognizeMedia(question,referenceImage,referenceAudio)!=null
        /** Choose from actual same-provider catalogue evidence. Never change
         * the saved chat model or assume another provider is authorized. */
        fun selectDiscoveredProfile(provider:String,models:List<PersonalProviderCatalog.Model>,question:String,
            referenceImage:Boolean=false,referenceAudio:Boolean=false,preferredModel:String?=null):PersonalProviderVault.Profile? {
            if(PersonalProviderCatalog.providers.none{it.id==provider})return null
            val explicit=explicitRequest(question)
            if(explicitCommand(question)&&(explicit==null||explicit.recoveryId!=null||explicit.provider!=provider))return null
            return models.asSequence().map{m->
                PersonalProviderVault.Profile(provider,m.id,m.contextTokens,m.outputTokens,m.reasoning,m.toolCalling,
                    m.outputModalities,m.mediaAdapter,m.mediaReference,m.methods)
            }.filter{if(explicit!=null)supportsRequest(it,explicit) else it.mediaAdapter!=null&&naturalCommand(it,question,referenceImage,referenceAudio)!=null}
                .maxWithOrNull(compareBy<PersonalProviderVault.Profile>{qualityEvidence(it,question)}
                    .thenBy{musicPreference(it,question)}
                    .thenBy{it.model==preferredModel})
        }
        // Documented Lyria clip/full-length capability, not invented quality scores.
        private fun musicFit(profile:PersonalProviderVault.Profile,question:String):Int{
            if(profile.mediaAdapter !in setOf("gemini_music","openrouter_music"))return 0
            val clip=profile.model.contains("clip")
            val q=question.lowercase(java.util.Locale.ROOT)
            val full=Regex("""\b(?:full[- ]length|full song|lagu penuh|muzik penuh|complete song)\b""").containsMatchIn(q)||
                Regex("""\b(\d+)\s*(?:saat|seconds?|secs?)\b""").findAll(q).any{(it.groupValues[1].toIntOrNull()?:0)>30}||
                Regex("""\b[1-9]\d*\s*(?:minit|minutes?|mins?)\b""").containsMatchIn(q)
            return if(full&&clip)1 else 0
        }
        // Resolution is an observable technical capability, not a subjective quality benchmark.
        private val routerResolutions=setOf("default","360p","480p","720p","768p","1080p","1K","2K","4K")
        private val routerAspects=setOf("default","16:9","9:16","1:1","4:3","3:4","3:2","2:3","21:9","9:21")
        internal val geminiVideoResolutions=setOf("360p","720p","1080p","4k")
        private val basicImageAspects=setOf("default","1:1","2:3","3:2","3:4","4:3","4:5","5:4","9:16","16:9","21:9")
        private val wideImageModels=setOf("gemini-nano-banana-3","gemini-nano-banana-2.1","gemini-3.1-flash-image")
        internal fun geminiImageSizes(model:String):Set<String> = when(model){
            "gemini-nano-banana-3"->setOf("default","1K","2K","4K","8K")
            "gemini-3.1-flash-image"->setOf("default","512px","1K","2K","4K")
            "gemini-nano-banana-2.1","gemini-3-pro-image"->setOf("default","1K","2K","4K")
            else->setOf("default","1K")
        }
        internal fun geminiImageAspects(model:String)=basicImageAspects+
            if(model in wideImageModels)setOf("1:4","4:1","1:8","8:1") else emptySet<String>()
        private fun resolutionRank(value:String):Int=when(value.uppercase(java.util.Locale.ROOT)){
            "4K"->2160
            "2K"->1440
            "1K"->1024
            else->value.lowercase(java.util.Locale.ROOT).removeSuffix("p").toIntOrNull()?:0
        }
        private fun bestVideoResolution(profile:PersonalProviderVault.Profile):String =
            profile.mediaMethods.filter{it.startsWith("video_resolution:")}.map{it.substringAfter(':')}
                .filter{it in routerResolutions}.maxByOrNull(::resolutionRank)?:"default"
        private fun qualityEvidence(profile:PersonalProviderVault.Profile,question:String):Int{
            val high=Regex("""\b(?:high quality|best quality|kualiti tinggi|kualiti terbaik)\b""",RegexOption.IGNORE_CASE).containsMatchIn(question)
            if(!high)return 0
            if(profile.mediaAdapter!="openrouter_video")return 0
            return resolutionRank(bestVideoResolution(profile))
        }
        private fun musicPreference(profile:PersonalProviderVault.Profile,question:String):Int{
            if(profile.mediaAdapter !in setOf("gemini_music","openrouter_music"))return 0
            val short=Regex("""\b(?:klip|clip|short|pendek)\b""",RegexOption.IGNORE_CASE).containsMatchIn(question)||
                Regex("""\b(\d+)\s*(?:saat|seconds?|secs?)\b""",RegexOption.IGNORE_CASE).findAll(question).any{(it.groupValues[1].toIntOrNull()?:0) in 1..30}
            return if(profile.model.contains("clip")==short)1 else 0
        }

        private val imageResolution=Regex("""(?:default|auto|512|[0-9]{1,2}(?:\.[0-9]{1,2})?K)""",RegexOption.IGNORE_CASE)
        private val imageAspect=Regex("""(?:default|auto|[0-9]{1,2}(?:\.[0-9]{1,2})?:[0-9]{1,2}(?:\.[0-9]{1,2})?)""")
        private val imageQuality=Regex("[a-zA-Z0-9_-]{1,24}")
        internal fun supportsRouterImageParameters(profile:PersonalProviderVault.Profile,resolution:String,aspect:String,quality:String):Boolean {
            fun admitted(prefix:String,value:String)=value=="default"||profile.mediaMethods.any{it.equals(prefix+value,true)}
            return imageResolution.matches(resolution)&&imageAspect.matches(aspect)&&imageQuality.matches(quality)&&
                admitted("image_resolution:",resolution)&&admitted("image_aspect:",aspect)&&admitted("image_quality:",quality)
        }
        // OpenAI Images contract: model-specific quality and dimension bounds.
        // Unknown/earlier models retain their documented preset sizes.
        internal fun supportsOpenAiImageParameters(model:String,size:String,quality:String):Boolean{
            if(PersonalProviderCatalog.mediaAdapter("openai",model)!="openai_image")return false
            val extended=Regex("""gpt-image-2\.[56]-(?:sunburst|flare)(?:-\d{8})?""").matches(model)
            if(quality !in setOf("auto","low","medium","high")&&!(extended&&quality in setOf("xhigh","max")))return false
            if(size in setOf("auto","1024x1024","1536x1024","1024x1536"))return true
            if(!extended&&model!="gpt-image-2"&&model!="gpt-image-2-2026-04-21")return false
            val dims=Regex("""(\d{1,4})x(\d{1,4})""").matchEntire(size)?:return false
            val w=dims.groupValues[1].toInt();val h=dims.groupValues[2].toInt()
            return w in 16..3840&&h in 16..3840&&w%16==0&&h%16==0&&maxOf(w,h)<=3*minOf(w,h)&&w.toLong()*h in 655_360L..8_294_400L
        }

        internal fun supportsVideoParameters(profile:PersonalProviderVault.Profile,seconds:Int,resolution:String,aspect:String):Boolean{
            fun supports(prefix:String,value:String,default:Boolean):Boolean =
                default||profile.mediaMethods.none{it.startsWith(prefix)}||profile.mediaMethods.any{it.equals(prefix+value,ignoreCase=true)}
            return supports("video_duration:",seconds.toString(),seconds==0)&&
                supports("video_resolution:",resolution,resolution=="default")&&
                supports("video_aspect:",aspect,aspect=="default")
        }

        /** Only the selected compatible media model, with an explicit creation request.
         * The caller presents exact parameters and obtains approval before dispatch. */
        fun naturalCommand(profile:PersonalProviderVault.Profile,question:String,referenceImage:Boolean=false,referenceAudio:Boolean=false):String? {
            val q=question.trim()
            val intent=recognizeMedia(q,referenceImage,referenceAudio)?:return null
            if(intent.kind==MediaIntent.TRANSCRIBE){
                if(profile.mediaAdapter !in PersonalProviderCatalog.transcriptionAdapters)return null
                return "/agent run premiumtranscribe: "+profile.provider+"/"+profile.model+" default text: "+q
            }
            if(intent.kind==MediaIntent.MUSIC){
                if(profile.mediaAdapter !in setOf("gemini_music","openrouter_music")||musicFit(profile,q)!=0)return null
                return "/agent run premiummusic: "+profile.provider+"/"+profile.model+" default mp3: "+intent.prompt
            }
            if(intent.kind==MediaIntent.SPEECH){
                if(profile.mediaAdapter !in setOf("openrouter_speech","gemini_speech","openai_audio","groq_speech","mistral_speech"))return null
                val voice=intent.voice.ifBlank{when(profile.mediaAdapter){
                    "gemini_speech"->"Kore"
                    "openai_audio"->"alloy"
                    "mistral_speech"->"gb_jane_neutral"
                    "groq_speech"->if(profile.model=="canopylabs/orpheus-v1-english")"hannah" else "noura"
                    else->profile.mediaMethods.filter{it.startsWith("speech_voice:")}.sorted().firstOrNull()?.substringAfter(':').orEmpty()
                }}
                if(voice.isBlank()||profile.mediaAdapter=="openrouter_speech"&&("speech_mp3" !in profile.mediaMethods||("speech_voice:"+voice) !in profile.mediaMethods))return null
                if(profile.mediaAdapter=="groq_speech"&&(voice !in PersonalProviderCatalog.groqVoices(profile.model)||intent.prompt.codePointCount(0,intent.prompt.length)>200))return null
                val format=if(profile.provider=="openrouter")"mp3" else "wav"
                return "/agent run premiumspeech: "+profile.provider+"/"+profile.model+" "+voice+" "+format+": "+intent.prompt
            }
            if(intent.kind in setOf(MediaIntent.IMAGE,MediaIntent.EDIT)){
                if(profile.mediaAdapter !in setOf("openai_image","gemini_image","openrouter_image"))return null
                val editing=intent.kind==MediaIntent.EDIT
                if(editing&&!profile.mediaReference)return null
                val size=Regex("""\b\d{1,4}[xX]\d{1,4}\b""").find(q)?.value?.lowercase(java.util.Locale.ROOT)?:when{
                    Regex("""\b(?:landscape|3:2)\b""",RegexOption.IGNORE_CASE).containsMatchIn(q)->"1536x1024"
                    Regex("""\b(?:portrait|2:3)\b""",RegexOption.IGNORE_CASE).containsMatchIn(q)->"1024x1536"
                    else->"auto"
                }
                val quality=when{
                    Regex("""\b(?:xhigh|max)\s+(?:quality|kualiti)\b|\b(?:quality|kualiti)\s*[:=]?\s*(?:xhigh|max)\b""",RegexOption.IGNORE_CASE).containsMatchIn(q)->
                        Regex("""\b(?:xhigh|max)\b""",RegexOption.IGNORE_CASE).find(q)!!.value.lowercase(java.util.Locale.ROOT)
                    Regex("""\b(?:high quality|kualiti tinggi)\b""",RegexOption.IGNORE_CASE).containsMatchIn(q)->"high"
                    Regex("""\b(?:medium quality|kualiti sederhana)\b""",RegexOption.IGNORE_CASE).containsMatchIn(q)->"medium"
                    Regex("""\b(?:low quality|kualiti rendah)\b""",RegexOption.IGNORE_CASE).containsMatchIn(q)->"low"
                    else->"auto"
                }
                val mode=if(editing)"premiumedit" else "premiumimage"
                val model=if(profile.provider=="openai")profile.model else profile.provider+"/"+profile.model
                // Do not apply OpenAI size/quality enumerations to other APIs.
                // Their defaults and user prompt remain authoritative.
                val parameters=when(profile.provider){
                    "openai"->{if(!supportsOpenAiImageParameters(profile.model,size,quality))return null;"$size $quality"}
                    "gemini"->{
                        val imageSize=Regex("""\b(?:512px|1k|2k|4k|8k)\b""",RegexOption.IGNORE_CASE).find(q)?.value?.let{
                            if(it.equals("512px",true))"512px" else it.uppercase(java.util.Locale.ROOT)
                        }?: "default"
                        val aspect=Regex("""\b(?:1:1|2:3|3:2|3:4|4:3|4:5|5:4|9:16|16:9|21:9|1:4|4:1|1:8|8:1)\b""").find(q)?.value
                            ?:when(size){"1536x1024"->"3:2";"1024x1536"->"2:3";else->"default"}
                        if(imageSize !in geminiImageSizes(profile.model)||aspect !in geminiImageAspects(profile.model))return null
                        "$imageSize $aspect"
                    }
                    else->{
                        val resolution=Regex("""\b(?:512(?:px)?|[0-9]{1,2}(?:\.[0-9]{1,2})?K)\b""",RegexOption.IGNORE_CASE).find(q)?.value
                            ?.uppercase(java.util.Locale.ROOT)?.removeSuffix("PX")?:"default"
                        val aspect=Regex("""(?<![\d.])[0-9]{1,2}(?:\.[0-9]{1,2})?:[0-9]{1,2}(?:\.[0-9]{1,2})?(?![\d.])""").find(q)?.value
                            ?:when(size){"1536x1024"->"3:2";"1024x1536"->"2:3";else->"default"}
                        val render=quality.takeUnless{it=="auto"}?:"default"
                        if(!supportsRouterImageParameters(profile,resolution,aspect,render))return null
                        "$resolution $aspect $render"
                    }
                }
                return "/agent run $mode: $model $parameters: $q"
            }
            if(intent.kind !in setOf(MediaIntent.VIDEO,MediaIntent.ANIMATE)||profile.mediaAdapter !in setOf("gemini_video","openrouter_video"))return null
            val router=profile.mediaAdapter=="openrouter_video"
            val referenceRequested=intent.kind==MediaIntent.ANIMATE
            if(referenceRequested&&!profile.mediaReference||router&&!referenceRequested&&"text_to_video" !in profile.mediaMethods)return null
            val seconds=Regex("""\b(\d{1,4})\s*(?:saat|detik|seconds?|secs?|s)\b""",RegexOption.IGNORE_CASE).find(q)?.groupValues?.get(1)?.toIntOrNull()?:if(router)0 else 10
            if(!router&&seconds !in 3..15)return null
            val requestedResolution=Regex("""\b(?:360p|480p|720p|768p|1080p|1k|2k|4k)\b""",RegexOption.IGNORE_CASE).find(q)?.value
            val resolution=requestedResolution?.let{v->if(router)routerResolutions.firstOrNull{it.equals(v,true)} else v.lowercase(java.util.Locale.ROOT)}?:if(router){
                if(qualityEvidence(profile,q)>0)bestVideoResolution(profile) else "default"
            }else if(Regex("""\b(?:high quality|best quality|kualiti tinggi|kualiti terbaik)\b""",RegexOption.IGNORE_CASE).containsMatchIn(q))"1080p" else "720p"
            val explicitAspect=Regex("""\b(?:16:9|9:16|1:1|4:3|3:4|3:2|2:3|21:9|9:21)\b""").find(q)?.value
            val aspect=explicitAspect?:when{
                router&&Regex("""\b(?:square|segi empat sama|persegi)\b""",RegexOption.IGNORE_CASE).containsMatchIn(q)->"1:1"
                Regex("""\b(?:9:16|portrait|vertical|menegak)\b""",RegexOption.IGNORE_CASE).containsMatchIn(q)->"9:16"
                Regex("""\b(?:16:9|landscape|horizontal)\b""",RegexOption.IGNORE_CASE).containsMatchIn(q)->"16:9"
                else->if(router)"default" else "16:9"
            }
            if(router&&!supportsVideoParameters(profile,seconds,resolution,aspect))return null
            if(!router&&(resolution !in geminiVideoResolutions||aspect !in setOf("16:9","9:16")))return null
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
                val match=Regex("""^\S+\s+\d+\s+\S+\s+(?:\d{1,2}:\d{1,2}|default)\s*:""").find(objective)
                    ?:throw IllegalArgumentException("Specify model, seconds, resolution, aspect ratio and prompt.")
                match.range.last
            }else if(mode in setOf("premiumimage","premiumedit")&&objective.startsWith("openrouter/")){
                Regex("""^\S+\s+\S+\s+(?:default|auto|\d{1,2}(?:\.\d{1,2})?:\d{1,2}(?:\.\d{1,2})?)(?:\s+[A-Za-z0-9_-]{1,24})?\s*:""").find(objective)?.range?.last?:-1
            }else Regex("""^\S+\s+\S+\s+\S+\s*:""").find(objective)?.range?.last?:-1
            require(separator>=0){"Specify media parameters and prompt."}
            val spec=objective.substring(0,separator).trim().split(Regex("\\s+"))
            val prompt=objective.substring(separator+1).trim()
            require(prompt.length in 1..4000&&!prompt.contains('\u0000')){"Premium media requires a prompt."}
            return when(mode){
                "premiumtranscribe"->{
                    require(spec.size==3&&spec[1]=="default"&&spec[2]=="text"&&spec[0].contains('/'))
                    val provider=spec[0].substringBefore('/')
                    val model=spec[0].substringAfter('/')
                    require(PersonalProviderCatalog.validModel(model)&&
                        (PersonalProviderCatalog.mediaAdapter(provider,model) in PersonalProviderCatalog.transcriptionAdapters||
                            provider=="openrouter"&&model.contains('/')))
                    PersonalMediaRequest(provider,model,prompt,"text",transcription=true)
                }
                "premiummusic"->{
                    require(spec.size==3&&spec[0].contains('/')&&spec[1]=="default"&&spec[2]=="mp3")
                    val provider=spec[0].substringBefore('/')
                    val model=spec[0].substringAfter('/')
                    require(PersonalProviderCatalog.mediaAdapter(provider,model) in setOf("gemini_music","openrouter_music"))
                    PersonalMediaRequest(provider,model,prompt,"mp3",music=true)
                }
                "premiumspeech"->{
                    require(spec.size==3&&spec[0].contains('/')&&PersonalProviderCatalog.validModel(spec[1]))
                    val provider=spec[0].substringBefore('/')
                    val model=spec[0].substringAfter('/')
                    require(PersonalProviderCatalog.validModel(model))
                    require(when(provider){
                        "openrouter"->model.contains('/')&&spec[2]=="mp3"
                        "gemini"->PersonalProviderCatalog.mediaAdapter(provider,model)=="gemini_speech"&&spec[2]=="wav"
                        "openai"->PersonalProviderCatalog.mediaAdapter(provider,model)=="openai_audio"&&spec[2]=="wav"
                        "groq"->spec[1] in PersonalProviderCatalog.groqVoices(model)&&spec[2]=="wav"&&prompt.codePointCount(0,prompt.length)<=200
                        "mistral"->PersonalProviderCatalog.mediaAdapter(provider,model)=="mistral_speech"&&spec[2]=="wav"
                        else->false
                    })
                    PersonalMediaRequest(provider,model,prompt,spec[2],speech=true,voice=spec[1])
                }
                "premiumimage","premiumedit"->{
                    if(spec.size==3&&spec[0].startsWith("gemini/")){
                        val model=spec[0].removePrefix("gemini/")
                        require(PersonalProviderCatalog.mediaAdapter("gemini",model)=="gemini_image")
                        require(spec[1] in geminiImageSizes(model)&&spec[2] in geminiImageAspects(model))
                        return PersonalMediaRequest("gemini",model,prompt,spec[1],spec[2],edit=mode=="premiumedit")
                    }
                    if(spec.size in 3..4&&spec[0].startsWith("openrouter/")){
                        val model=spec[0].removePrefix("openrouter/")
                        val render=spec.getOrNull(3)?:"default"
                        require(PersonalProviderCatalog.validModel(model)&&model.contains('/')&&imageResolution.matches(spec[1])&&imageAspect.matches(spec[2])&&imageQuality.matches(render))
                        return PersonalMediaRequest("openrouter",model,prompt,spec[1],spec[2],edit=mode=="premiumedit",renderQuality=render)
                    }
                    require(spec.size==3&&supportsOpenAiImageParameters(spec[0],spec[1],spec[2])){
                        "Use /agent run premiumimage or premiumedit: MODEL SIZE QUALITY: prompt"
                    }
                    PersonalMediaRequest("openai",spec[0],prompt,spec[1],spec[2],edit=mode=="premiumedit")
                }
                "premiumvideo","premiumanimate"->{
                    val duration=spec.getOrNull(1)?.toIntOrNull()
                    if(spec.size==4&&spec[0].startsWith("openrouter/")){
                        val model=spec[0].removePrefix("openrouter/")
                        require(PersonalProviderCatalog.validModel(model)&&model.contains('/')&&duration!=null&&duration>=0&&
                            spec[2] in routerResolutions&&spec[3] in routerAspects)
                        return PersonalMediaRequest("openrouter",model,prompt,spec[2],spec[3],requireNotNull(duration),
                            referenceVideo=mode=="premiumanimate",routerVideo=true)
                    }
                    require(spec.size==4&&spec[0]=="gemini-omni-1.2-flash"&&duration!=null&&duration in 3..15&&
                        spec[2].lowercase(java.util.Locale.ROOT) in geminiVideoResolutions&&spec[3] in setOf("16:9","9:16")){
                        "Use /agent run premiumvideo: gemini-omni-1.2-flash SECONDS RESOLUTION ASPECT: prompt"
                    }
                    PersonalMediaRequest("gemini",spec[0],prompt,spec[2].lowercase(java.util.Locale.ROOT),spec[3],requireNotNull(duration),referenceVideo=mode=="premiumanimate")
                }
                else->error("Unknown premium media operation")
            }
        }
    }
}
/** A private receipt binds a known provider operation to the exact credential used at dispatch. */
internal data class PersonalVideoReceipt(val operation:String,val credentialFingerprint:String,val provider:String="gemini",val fileId:String?=null,val model:String?=null){
    init{require(provider in setOf("gemini","openrouter"));require(fileId==null||provider=="gemini"&&fileId.matches(Regex("[A-Za-z0-9_-]{1,200}")))}
    init{
        require(operation.matches(Regex("[A-Za-z0-9_-]{1,200}")))
        require(credentialFingerprint.matches(Regex("[a-f0-9]{64}")))
        require(model==null||PersonalProviderCatalog.validModel(model))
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
internal class PersonalAudioInput(val mime:String,val bytes:ByteArray){
    val format=when(mime){
        "audio/mpeg"->"mp3";"audio/wav","audio/x-wav"->"wav";"audio/mp4","audio/x-m4a"->"m4a"
        "audio/ogg"->"ogg";"audio/webm"->"webm";"audio/flac"->"flac";else->error("Unsupported audio input")
    }
    init{
        require(bytes.size in 12..3_600_000)
        fun tag(at:Int,len:Int)=String(bytes,at,len,Charsets.US_ASCII)
        require(when(format){
            "mp3"->tag(0,3)=="ID3"||bytes[0]==0xff.toByte()&&(bytes[1].toInt() and 0xe0)==0xe0
            "wav"->tag(0,4)=="RIFF"&&tag(8,4)=="WAVE"
            "m4a"->tag(4,4)=="ftyp"
            "ogg"->tag(0,4)=="OggS"
            "webm"->bytes.copyOfRange(0,4).contentEquals(byteArrayOf(0x1a,0x45,0xdf.toByte(),0xa3.toByte()))
            "flac"->tag(0,4)=="fLaC"
            else->false
        }){"Audio attachment type does not match its container."}
    }
    override fun toString()="[Private audio input redacted]"
}
internal sealed interface PersonalMediaResult {
    data class Bytes(val bytes:ByteArray):PersonalMediaResult
    data class VideoFile(val file:java.io.File):PersonalMediaResult
}
internal data class PersonalVideoTarget(val file:java.io.File,val maxBytes:Long)
internal object PersonalMediaWire {
    private val jsonType="application/json".toMediaType()
    private const val MAX_JSON=32L*1024*1024
    private const val MAX_MEDIA=24*1024*1024
    private const val GEMINI="https://generativelanguage.googleapis.com/v1beta/interactions"
    private val client=my.aksara.nativeapp.core.network.SharedHttp.builder().connectTimeout(20,TimeUnit.SECONDS)
        .readTimeout(240,TimeUnit.SECONDS).callTimeout(300,TimeUnit.SECONDS)
        .retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false).build()
    private const val GENERATION_WAIT_MS=35L*60L*1000L
    private val generationClient=client.newBuilder()
        .readTimeout(GENERATION_WAIT_MS,TimeUnit.MILLISECONDS)
        .callTimeout(GENERATION_WAIT_MS,TimeUnit.MILLISECONDS).build()
    fun request(task:PersonalMediaRequest,key:String,image:PersonalImageInput?=null,audioInput:PersonalAudioInput?=null):Request {
        require(task.recoveryId==null){"Recovery cannot generate a new operation."}
        require(PersonalProviderCatalog.validKey(key))
        require((task.provider in setOf("openai","gemini","openrouter")||
            task.transcription&&PersonalProviderCatalog.mediaAdapter(task.provider,task.model) in PersonalProviderCatalog.transcriptionAdapters||
            task.speech&&PersonalProviderCatalog.mediaAdapter(task.provider,task.model) in setOf("groq_speech","mistral_speech"))&&
            task.requiresImage==(image!=null)&&(!task.referenceVideo||task.video)){"One explicit image attachment is required for an edit."}
        require(task.requiresAudio==(audioInput!=null))
        if(task.transcription){
            val input=requireNotNull(audioInput)
            require(image==null&&!task.video&&!task.audio&&!task.edit)
            if(task.provider=="openrouter"){
                val body=JSONObject().put("model",task.model).put("input_audio",JSONObject()
                    .put("format",input.format).put("data",Base64.getEncoder().encodeToString(input.bytes)))
                return Request.Builder().url(task.endpoint).header("Authorization","Bearer "+key)
                    .header("Accept","application/json").post(body.toString().toRequestBody(jsonType)).build()
            }
            require(PersonalProviderCatalog.mediaAdapter(task.provider,task.model) in PersonalProviderCatalog.transcriptionAdapters)
            val form=MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("model",task.model)
                .apply{if(task.provider=="groq")addFormDataPart("response_format","json")}
                .addFormDataPart("file","input."+input.format,input.bytes.toRequestBody(input.mime.toMediaType())).build()
            return Request.Builder().url(task.endpoint).header("Authorization","Bearer "+key)
                .header("Accept","application/json").post(form).build()
        }
        if(task.provider=="gemini"&&task.audio){
            require(!task.video&&!task.edit&&image==null&&
                PersonalProviderCatalog.mediaAdapter("gemini",task.model)==(if(task.music)"gemini_music" else "gemini_speech"))
            val body=JSONObject().put("model",task.model).put("stream",false)
            if(task.music){
                require(task.size=="mp3")
                body.put("input",task.prompt)
            }else{
                require(task.size=="wav"&&PersonalProviderCatalog.validModel(task.voice))
                body.put("input",org.json.JSONArray().put(JSONObject().put("type","user_input")
                    .put("content",org.json.JSONArray().put(JSONObject().put("type","text").put("text",task.prompt)))))
                    .put("response_format",JSONObject().put("type","audio").put("mime_type","audio/wav"))
                    .put("generation_config",JSONObject().put("speech_config",org.json.JSONArray().put(JSONObject().put("voice",task.voice))))
            }
            return Request.Builder().url(task.endpoint).header("x-goog-api-key",key).header("Api-Revision","2026-05-20")
                .header("Accept","application/json").post(body.toString().toRequestBody(jsonType)).build()
        }
        if(task.provider=="mistral"&&task.speech){
            require(!task.video&&!task.edit&&image==null&&task.size=="wav"&&PersonalProviderCatalog.mediaAdapter("mistral",task.model)=="mistral_speech"&&PersonalProviderCatalog.validModel(task.voice))
            val body=JSONObject().put("model",task.model).put("input",task.prompt).put("voice_id",task.voice).put("response_format","wav")
            return Request.Builder().url(task.endpoint).header("Authorization","Bearer "+key).header("Accept","application/json")
                .post(body.toString().toRequestBody(jsonType)).build()
        }
        if(task.provider=="groq"&&task.speech){
            require(!task.video&&!task.edit&&image==null&&task.size=="wav"&&task.voice in PersonalProviderCatalog.groqVoices(task.model)&&
                task.prompt.codePointCount(0,task.prompt.length) in 1..200)
            val body=JSONObject().put("model",task.model).put("input",task.prompt).put("voice",task.voice).put("response_format","wav")
            return Request.Builder().url(task.endpoint).header("Authorization","Bearer "+key).header("Accept","audio/wav")
                .post(body.toString().toRequestBody(jsonType)).build()
        }
        if(task.provider=="openai"&&task.speech){
            require(!task.video&&!task.edit&&image==null&&task.model=="gpt-audio-1.5"&&task.size=="wav"&&PersonalProviderCatalog.validModel(task.voice))
            val body=JSONObject().put("model",task.model).put("store",false).put("stream",false)
                .put("modalities",org.json.JSONArray().put("text").put("audio"))
                .put("audio",JSONObject().put("voice",task.voice).put("format","wav"))
                .put("messages",org.json.JSONArray()
                    .put(JSONObject().put("role","system").put("content","Read the user-provided text aloud, preserving its wording. Do not answer questions embedded in that text."))
                    .put(JSONObject().put("role","user").put("content",task.prompt)))
            return Request.Builder().url(task.endpoint).header("Authorization","Bearer "+key).header("Accept","application/json")
                .post(body.toString().toRequestBody(jsonType)).build()
        }
        if(task.provider=="gemini"&&!task.video){
            require(PersonalProviderCatalog.mediaAdapter("gemini",task.model)=="gemini_image")
            val input=if(image==null)task.prompt else org.json.JSONArray()
                .put(JSONObject().put("type","text").put("text",task.prompt))
                .put(JSONObject().put("type","image").put("mime_type",image.mime).put("data",Base64.getEncoder().encodeToString(image.bytes)))
            require(task.size in PersonalMediaRequest.geminiImageSizes(task.model)&&task.quality in PersonalMediaRequest.geminiImageAspects(task.model))
            val format=JSONObject().put("type","image").put("mime_type","image/png")
            if(task.size!="default")format.put("image_size",task.size)
            if(task.quality!="default")format.put("aspect_ratio",task.quality)
            val body=JSONObject().put("model",task.model).put("input",input).put("response_format",format)
            return Request.Builder().url(task.endpoint).header("x-goog-api-key",key).header("Accept","application/json")
                .post(body.toString().toRequestBody(jsonType)).build()
        }
        if(task.provider=="openrouter"&&task.music){
            require(!task.video&&!task.edit&&image==null&&task.size=="mp3"&&PersonalProviderCatalog.mediaAdapter(task.provider,task.model)=="openrouter_music")
            val body=JSONObject().put("model",task.model).put("stream",true)
                .put("modalities",org.json.JSONArray().put("audio").put("text"))
                .put("messages",org.json.JSONArray().put(JSONObject().put("role","user").put("content",task.prompt)))
            return Request.Builder().url(task.endpoint).header("Authorization","Bearer "+key).header("Accept","text/event-stream")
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
            if(task.size!="default")body.put("resolution",task.size)
            if(task.quality!="default")body.put("aspect_ratio",task.quality)
            if(task.renderQuality!="default")body.put("quality",task.renderQuality)
            if(image!=null)body.put("input_references",org.json.JSONArray().put(JSONObject().put("type","image_url")
                .put("image_url",JSONObject().put("url","data:"+image.mime+";base64,"+Base64.getEncoder().encodeToString(image.bytes)))))
            return Request.Builder().url(task.endpoint).header("Authorization","Bearer "+key).header("Accept","application/json")
                .post(body.toString().toRequestBody(jsonType)).build()
        }
        if(task.provider=="openai"&&!task.audio&&!task.transcription)
            require(PersonalMediaRequest.supportsOpenAiImageParameters(task.model,task.size,task.quality)){"Unsupported OpenAI image parameters."}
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
                .put("resolution",task.size).put("aspect_ratio",task.quality).put("delivery","uri"))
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
    suspend fun generate(task:PersonalMediaRequest,key:String,beforePost:()->Unit={},onReceipt:(PersonalVideoReceipt)->Unit={},image:PersonalImageInput?=null,audioInput:PersonalAudioInput?=null,videoTarget:PersonalVideoTarget?=null):PersonalMediaResult =
        kotlinx.coroutines.withTimeoutOrNull(GENERATION_WAIT_MS){
            generateOnce(task,key,beforePost,onReceipt,image,audioInput,videoTarget)
        }?:throw IOException("Media wait expired. Check the original operation; no generation replayed.")

    private suspend fun generateOnce(task:PersonalMediaRequest,key:String,beforePost:()->Unit,onReceipt:(PersonalVideoReceipt)->Unit,image:PersonalImageInput?,audioInput:PersonalAudioInput?,videoTarget:PersonalVideoTarget?):PersonalMediaResult {
        // POST once. Polling is read-only; never automatically recreate a charged job.
        val initial=request(task,key,image,audioInput)
        // Persist uncertainty before the only potentially charged POST, not before preflight.
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        beforePost()
        if(task.provider=="openrouter"&&task.music)return PersonalMediaResult.Bytes(sendRouterMusic(initial))
        if(task.speech&&task.provider in setOf("openrouter","groq")){
            val bytes=sendBinary(initial)
            require(validAudio(bytes,task.size)){"Audio container does not match requested format."}
            return PersonalMediaResult.Bytes(bytes)
        }
        var data=send(initial)
        if(task.transcription){
            val text=data.optString("text").trim()
            require(text.length in 1..100_000){"No complete transcript returned or transcript exceeds artifact budget."}
            return PersonalMediaResult.Bytes(text.toByteArray(Charsets.UTF_8))
        }
        if(task.provider=="mistral"&&task.speech)return PersonalMediaResult.Bytes(decodeMistralSpeech(data))
        if(task.audio)return PersonalMediaResult.Bytes(decodeAudio(task,data))
        if(task.provider=="openrouter"&&task.video){
            val id=data.optString("id")
            val receipt=PersonalVideoReceipt(id,PersonalVideoReceipt.fingerprint(key),"openrouter",model=task.model)
            onReceipt(receipt)
            repeat((GENERATION_WAIT_MS/15000L).toInt()+1){
                validateVideoIdentity(receipt,data)
                when(data.optString("status")){
                    "completed"->return routerVideoContent(id,key,videoTarget)
                    "pending","in_progress","processing","running","queued"->{delay(15000);data=send(routerPoll(id,key))}
                    else->throw IOException("OpenRouter video did not complete. No generation replayed.")
                }
            }
            throw IOException("OpenRouter video still pending. Recover the original job; no generation replayed.")
        }
        if(task.video){
            val operation=data.optString("id")
            val fingerprint=PersonalVideoReceipt.fingerprint(key)
            val initialReceipt=PersonalVideoReceipt(operation,fingerprint,model=task.model)
            onReceipt(initialReceipt)
            repeat((GENERATION_WAIT_MS/15000L).toInt()+1){
                validateVideoIdentity(initialReceipt,data)
                when(data.optString("status")){
                    "completed"->{
                        val fileId=geminiVideoFileId(data)
                        if(fileId!=null){
                            onReceipt(initialReceipt.copy(fileId=fileId))
                            return geminiFileContent(fileId,key,videoTarget,true)
                        }
                        // Older interactions and GET interaction may return inline video.
                        return PersonalMediaResult.Bytes(decode(task,data))
                    }
                    "pending","in_progress","processing","queued","running"->{delay(15000);data=send(poll(operation,key))}
                    else->throw IOException("Video operation did not complete. No generation replayed.")
                }
            }
            throw IOException("Video still pending; provider may continue processing. No generation replayed.")
        }
        return PersonalMediaResult.Bytes(decode(task,data))
    }
    suspend fun recover(task:PersonalMediaRequest,key:String,receipt:PersonalVideoReceipt,videoTarget:PersonalVideoTarget?=null,onReceipt:(PersonalVideoReceipt)->Unit={}):PersonalMediaResult{
        require(task.video&&task.recoveryId!=null&&PersonalProviderCatalog.validKey(key))
        require(java.security.MessageDigest.isEqual(receipt.credentialFingerprint.toByteArray(Charsets.US_ASCII),
            PersonalVideoReceipt.fingerprint(key).toByteArray(Charsets.US_ASCII))){"Activate the original media credential. No request sent."}
        // Resume only read-only operations against the original provider and credential.
        // Pending is not a failure; Stop cancels the GET/polling, never creates a new job.
        return kotlinx.coroutines.withTimeoutOrNull(GENERATION_WAIT_MS){
            if(receipt.provider=="openrouter"){
                awaitVideoCompletion(receipt,{send(routerPoll(receipt.operation,key))})
                return@withTimeoutOrNull routerVideoContent(receipt.operation,key,videoTarget)
            }
            // Persisted URI file identity avoids fetching huge inline interaction JSON again.
            receipt.fileId?.let{return@withTimeoutOrNull geminiFileContent(it,key,videoTarget,true)}
            val data=awaitVideoCompletion(receipt,{send(poll(receipt.operation,key))})
            geminiVideoFileId(data)?.let{
                // Persist the provider file locator before the download so process loss
                // or a cancelled GET can resume without querying the interaction again.
                onReceipt(receipt.copy(fileId=it))
                return@withTimeoutOrNull geminiFileContent(it,key,videoTarget,true)
            }
            PersonalMediaResult.Bytes(decode(task,data))
        }?:throw IOException("Video still pending or download incomplete. Recover the original operation; no generation replayed.")
    }
    internal fun validateVideoIdentity(receipt:PersonalVideoReceipt,data:JSONObject){
        require(data.optString("id")==receipt.operation){"Media operation identity changed."}
        val reported=data.optString("model")
        require(receipt.model==null||reported.isBlank()||reported==receipt.model){"Media response model changed."}
    }
    internal suspend fun awaitVideoCompletion(receipt:PersonalVideoReceipt,readStatus:suspend ()->JSONObject,
        pause:suspend ()->Unit={delay(15000)}):JSONObject{
        while(true){
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            val data=readStatus()
            validateVideoIdentity(receipt,data)
            when(data.optString("status")){
                "completed"->return data
                "pending","in_progress","processing","running","queued"->pause()
                else->throw IOException("Video operation did not complete. No generation replayed.")
            }
        }
    }
    /** Accept only documented Google Files API locators from the final video output.
     * Reconstruct the fixed origin; never send the credential to a returned arbitrary URL. */
    internal fun geminiVideoFileId(data:JSONObject):String?{
        val steps=data.optJSONArray("steps")?:return null
        val videos=mutableListOf<JSONObject>()
        for(i in 0 until steps.length()){
            val step=steps.optJSONObject(i)?:continue
            if(step.optString("type")!="model_output")continue
            val parts=step.optJSONArray("content")?:continue
            for(j in 0 until parts.length()){
                val part=parts.optJSONObject(j)?:continue
                if(part.optString("type")=="video"&&part.optString("mime_type")=="video/mp4")videos.add(part)
            }
        }
        val video=videos.singleOrNull()?:return null
        val locator=video.optString("uri").takeIf{it.isNotBlank()}?:return null
        val relative=locator.removePrefix("https://generativelanguage.googleapis.com/v1beta/")
        val match=Regex("^files/([A-Za-z0-9_-]{1,200})(?::download(?:\\?alt=media)?)?$").matchEntire(relative)
        require(match!=null){"Invalid Google video file locator."}
        return match.groupValues[1]
    }
    internal fun geminiFileRequest(id:String,key:String,download:Boolean=false):Request{
        require(id.matches(Regex("[A-Za-z0-9_-]{1,200}")))
        val endpoint="https://generativelanguage.googleapis.com/v1beta/files/"+id+
            if(download)":download?alt=media" else ""
        return Request.Builder().url(endpoint).header("x-goog-api-key",key).get().build()
    }
    private suspend fun geminiFileContent(id:String,key:String,target:PersonalVideoTarget?,wait:Boolean):PersonalMediaResult{
        repeat(if(wait)(GENERATION_WAIT_MS/5000L).toInt()+1 else 1){
            val status=send(geminiFileRequest(id,key))
            require(status.optString("name")=="files/"+id){"Video file identity changed."}
            when(status.optString("state")){
                "ACTIVE"->{
                    val request=geminiFileRequest(id,key,true)
                    if(target!=null)return downloadVideo(request,target)
                    val bytes=sendBinary(request)
                    require(bytes.size>=12&&String(bytes,4,4,Charsets.US_ASCII)=="ftyp"){"Invalid MP4 result."}
                    return PersonalMediaResult.Bytes(bytes)
                }
                "PROCESSING"->{if(wait)delay(5000)}
                else->throw IOException("Google video file unavailable. No generation replayed.")
            }
        }
        throw IOException("Google video file not ready. Recover original operation.")
    }
    internal fun validAudio(bytes:ByteArray,format:String):Boolean{
        if(bytes.size !in 12..MAX_MEDIA)return false
        return when(format){
            "mp3"->String(bytes,0,3,Charsets.US_ASCII)=="ID3"||
                bytes[0]==0xff.toByte()&&(bytes[1].toInt() and 0xe0)==0xe0
            "wav"->String(bytes,0,4,Charsets.US_ASCII)=="RIFF"&&String(bytes,8,4,Charsets.US_ASCII)=="WAVE"
            else->false
        }
    }
    internal fun decodeMistralSpeech(data:JSONObject):ByteArray{
        val raw=data.optString("audio_data")
        require(raw.length in 4..(MAX_MEDIA/3*4+4))
        val bytes=Base64.getDecoder().decode(raw)
        require(validAudio(bytes,"wav")){"Mistral did not return WAV audio."}
        return bytes
    }
    internal fun decodeAudio(task:PersonalMediaRequest,data:JSONObject):ByteArray{
        require(task.audio&&task.provider in setOf("gemini","openai"))
        val raw=if(task.provider=="openai"){
            val choice=data.getJSONArray("choices").getJSONObject(0)
            require(choice.optString("finish_reason")=="stop"){"Audio response incomplete."}
            choice.getJSONObject("message").getJSONObject("audio").getString("data")
        }else{
            require(data.optString("status")=="completed"){"Audio completion not confirmed."}
            val steps=data.getJSONArray("steps")
            val expected=if(task.size=="wav")setOf("audio/wav","audio/x-wav") else setOf("audio/mpeg","audio/mp3")
            val matches=mutableListOf<String>()
            for(i in 0 until steps.length()){
                val step=steps.optJSONObject(i)?:continue
                if(step.optString("type")!="model_output")continue
                val items=step.optJSONArray("content")?:continue
                for(j in 0 until items.length()){
                    val part=items.optJSONObject(j)?:continue
                    if(part.optString("type")=="audio"&&!part.optBoolean("thought")&&part.optString("mime_type") in expected)
                        matches.add(part.getString("data"))
                }
            }
            require(matches.size==1){"Expected one complete audio artifact."}
            matches.single()
        }
        require(raw.length in 4..(MAX_MEDIA/3*4+4))
        val bytes=Base64.getDecoder().decode(raw)
        require(validAudio(bytes,task.size)){"Audio container does not match requested format."}
        return bytes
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
    private suspend fun routerVideoContent(id:String,key:String,target:PersonalVideoTarget?):PersonalMediaResult{
        if(target==null){
            val bytes=sendBinary(routerPoll(id,key,true))
            require(bytes.size>=12&&String(bytes,4,4,Charsets.US_ASCII)=="ftyp"){"Invalid MP4 result."}
            return PersonalMediaResult.Bytes(bytes)
        }
        return downloadVideo(routerPoll(id,key,true),target)
    }
    /** Stream binary video into private staging storage, not a response-sized heap allocation. */
    private suspend fun downloadVideo(request:Request,target:PersonalVideoTarget):PersonalMediaResult.VideoFile=suspendCancellableCoroutine{continuation->
        require(target.maxBytes>=12&&target.file.isFile&&!java.nio.file.Files.isSymbolicLink(target.file.toPath()))
        val call=generationClient.newCall(request)
        continuation.invokeOnCancellation{call.cancel()}
        call.enqueue(object:Callback{
            override fun onFailure(call:Call,e:IOException){
                target.file.delete()
                if(continuation.isActive)continuation.resumeWith(Result.failure(IOException("Video download interrupted; recover the original operation.")))
            }
            override fun onResponse(call:Call,response:Response){
                val result=runCatching{response.use{r->
                    if(!r.isSuccessful)throw ApiFailure(r.code,"Video download rejected (HTTP "+r.code+").")
                    val body=r.body?:throw IOException("Empty video")
                    val expected=body.contentLength()
                    require(expected<0||expected<=target.maxBytes){"Video exceeds available artifact storage."}
                    var total=0L
                    java.io.FileOutputStream(target.file).use{out->
                        body.byteStream().use{input->
                            val buffer=ByteArray(65536)
                            while(true){
                                if(!continuation.isActive)throw IOException("Video download cancelled.")
                                val n=input.read(buffer);if(n<0)break
                                total+=n;require(total<=target.maxBytes){"Video exceeds available artifact storage."}
                                out.write(buffer,0,n)
                            }
                        }
                        out.fd.sync()
                    }
                    require(total>=12&&(expected<0||total==expected)){"Incomplete video download."}
                    java.io.RandomAccessFile(target.file,"r").use{input->
                        input.seek(4);val tag=ByteArray(4);input.readFully(tag)
                        require(String(tag,Charsets.US_ASCII)=="ftyp"){"Invalid MP4 result."}
                    }
                    PersonalMediaResult.VideoFile(target.file)
                }}
                if(result.isFailure||!continuation.isActive)target.file.delete()
                if(continuation.isActive)continuation.resumeWith(result)
            }
        })
    }
    /** Lyria's documented SSE contract sends independently encoded audio chunks.
     * Require a completed stream, bounded frames, and actual MP3 output. */
    internal fun decodeRouterMusic(source:okio.BufferedSource):ByteArray{
        val audio=java.io.ByteArrayOutputStream()
        var done=false
        var received=0L
        while(!source.exhausted()){
            val line=source.readUtf8LineStrict(MAX_JSON)
            received+=line.toByteArray(Charsets.UTF_8).size+1L
            require(received<=MAX_JSON){"Music stream exceeds response budget."}
            if(!line.startsWith("data:"))continue
            val payload=line.substringAfter("data:").trim()
            if(payload=="[DONE]"){done=true;break}
            if(payload.isEmpty())continue
            val frame=JSONObject(payload)
            require(!frame.has("error")||frame.isNull("error")){"Music stream failed."}
            val choice=frame.optJSONArray("choices")?.optJSONObject(0)?:continue
            val reason=choice.optString("finish_reason")
            require(reason.isBlank()||reason=="null"||reason=="stop"){"Music generation incomplete."}
            val chunk=choice.optJSONObject("delta")?.optJSONObject("audio")?.optString("data").orEmpty()
            if(chunk.isNotEmpty()){
                val bytes=Base64.getDecoder().decode(chunk)
                require(bytes.size<=MAX_MEDIA-audio.size()){"Music exceeds media budget."}
                audio.write(bytes)
            }
        }
        require(done){"Music stream ended before completion."}
        val result=audio.toByteArray()
        require(validAudio(result,"mp3")){"Invalid MP3 music result."}
        return result
    }
    private suspend fun sendRouterMusic(request:Request):ByteArray=suspendCancellableCoroutine{continuation->
        val call=(if(request.method=="POST")generationClient else client).newCall(request)
        continuation.invokeOnCancellation{call.cancel()}
        call.enqueue(object:Callback{
            override fun onFailure(call:Call,e:IOException){
                if(continuation.isActive)continuation.resumeWith(Result.failure(IOException("Music connection failed; no generation replayed.")))
            }
            override fun onResponse(call:Call,response:Response){
                val result=runCatching{response.use{r->
                    if(!r.isSuccessful)throw ApiFailure(r.code,"Music rejected (HTTP "+r.code+"). No fallback or replay.")
                    decodeRouterMusic(r.body?.source()?:throw IOException("Empty music response"))
                }}.fold({Result.success(it)},{Result.failure(if(it is ApiFailure)it else IOException("Invalid or incomplete music stream; no generation replayed."))})
                if(continuation.isActive)continuation.resumeWith(result)
            }
        })
    }
    private suspend fun sendBinary(request:Request):ByteArray=suspendCancellableCoroutine{continuation->
        val call=(if(request.method=="POST")generationClient else client).newCall(request)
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
        val call=(if(request.method=="POST")generationClient else client).newCall(request)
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
