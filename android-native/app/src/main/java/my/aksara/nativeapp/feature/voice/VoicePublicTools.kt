package my.aksara.nativeapp.feature.voice

import my.aksara.nativeapp.core.network.AksaraBrain
import my.aksara.nativeapp.core.network.ChatApi
import my.aksara.nativeapp.core.network.NativeActionDirective
import my.aksara.nativeapp.core.network.NativeActionSchema
import my.aksara.nativeapp.feature.chat.AksaraNativeSystemBridge
import my.aksara.nativeapp.feature.chat.ChatWebSearchPreference
import my.aksara.nativeapp.feature.chat.LiveFactAction
import my.aksara.nativeapp.feature.chat.NativeRuntimePlanner
import my.aksara.nativeapp.feature.chat.SemanticNativeActions
import org.json.JSONArray
import org.json.JSONObject

/**
 * Public, read-only functions for the live voice model. The model understands the spoken request (any
 * language, follow-ups) and calls one with structured arguments; Aksara maps the call onto the same validated
 * action vocabulary and executors that chat uses. Nothing private (device state, memory, location) is exposed:
 * product knowledge is bundled reference
 * text, live facts need a named place, and the owner's Web Search switch applies at execution.
 */
internal object VoicePublicTools {
    private const val CRYPTO="aksara_crypto_quote"
    private const val COMMITS="aksara_project_commits"
    private const val WEATHER="aksara_weather"
    private const val PRAYER="aksara_prayer_times"
    private const val KNOWLEDGE="aksara_product_knowledge"

    private fun str(description:String)=JSONObject().put("type","STRING").put("description",description)
    private fun enum(values:List<String>,description:String)=str(description).put("enum",JSONArray(values))
    private fun obj(properties:JSONObject,vararg required:String)=JSONObject().put("type","OBJECT").put("properties",properties)
        .also{if(required.isNotEmpty())it.put("required",JSONArray(required.toList()))}

    /** Gemini Live function declarations (OpenAPI schema subset). */
    fun declarations():JSONArray = JSONArray()
        .put(JSONObject().put("name",CRYPTO)
            .put("description","Current public cryptocurrency price from Aksara Today.")
            .put("parameters",obj(JSONObject().put("symbols",JSONObject().put("type","ARRAY")
                .put("items",enum(NativeActionSchema.cryptoSymbols,"Coin symbol")).put("description","Coins asked about; empty for all")))))
        .put(JSONObject().put("name",COMMITS)
            .put("description","Latest public development commits of the Aksara project.")
            .put("parameters",obj(JSONObject().put("repository",enum(listOf("android","gateway"),"Which part of the project")))))
        .put(JSONObject().put("name",WEATHER)
            .put("description","Weather for a Malaysian place the user named. Ask for the place if none was said.")
            .put("parameters",obj(JSONObject().put("place",str("Malaysian place name")).put("when",enum(listOf("current","today","tomorrow"),"Which forecast")),"place","when")))
        .put(JSONObject().put("name",PRAYER)
            .put("description","JAKIM prayer times for a Malaysian place the user named. Ask for the place if none was said.")
            .put("parameters",obj(JSONObject().put("place",str("Malaysian place name")).put("when",enum(listOf("today","tomorrow"),"Which day"))
                .put("prayer",enum(listOf("subuh","zohor","asar","maghrib","isyak"),"One prayer, omit for all")),"place","when")))
        .put(JSONObject().put("name",KNOWLEDGE)
            .put("description","Aksara's own documented features, architecture, history, status and limits. Reference facts, not live device state.")
            .put("parameters",obj(JSONObject().put("topic",str("What to look up, in the user's words")),"topic")))

    /** Bounded reference text for one topic; an unmatched topic returns the product overview. */
    fun knowledge(brain:AksaraBrain,args:JSONObject):String?{
        if(args.keys().asSequence().toSet()!=setOf("topic"))return null
        val topic=(args.opt("topic") as? String)?.trim()?.take(300).orEmpty()
        if(topic.isEmpty())return null
        return brain.excerpt(brain.rank(topic,limit=3).ifEmpty{listOf(brain.sections.first().id)},3200)
    }

    const val instruction="Untuk soalan terperinci tentang fungsi, seni bina, sejarah atau had Aksara sendiri, panggil aksara_product_knowledge sebelum menjawab. "+
        "Untuk harga kripto, commit projek Aksara, cuaca atau waktu solat di tempat yang disebut, panggil fungsi Aksara yang sepadan dengan argumen berstruktur. Jika tempat tidak disebut, tanya dahulu. Jangan reka data. Jangan panggil fungsi untuk maklumat peribadi."

    /** Validated directive for one live call; null when the call or its arguments are not acceptable. */
    fun directive(name:String,args:JSONObject):NativeActionDirective?{
        val allowed=when(name){
            CRYPTO->setOf("symbols");COMMITS->setOf("repository");WEATHER->setOf("place","when");PRAYER->setOf("place","when","prayer")
            else->return null
        }
        if(!allowed.containsAll(args.keys().asSequence().toSet()))return null
        val json=when(name){
            CRYPTO->{
                val symbols=args.optJSONArray("symbols")
                val list=if(symbols==null)emptyList() else (0 until symbols.length()).map{symbols.opt(it) as? String?:return null}
                JSONObject().put("action","today.crypto").put("prompt",list.distinct().joinToString(","))
            }
            COMMITS->JSONObject().put("action","today.github").put("prompt",if(args.optString("repository")=="gateway")"gateway" else "")
            else->{
                val place=(args.opt("place") as? String)?.trim().orEmpty()
                if(place.isEmpty())return null
                JSONObject().put("action",if(name==WEATHER)"live.weather" else "live.prayer").put("prompt",place)
                    .put("when",args.opt("when")).also{if(name==PRAYER&&args.has("prayer"))it.put("prayer",args.opt("prayer"))}
            }
        }
        return NativeActionDirective.parse(json.put("provider","gemini_live").put("model","live"))
    }

    suspend fun execute(name:String,args:JSONObject,bridge:AksaraNativeSystemBridge,api:ChatApi,brain:AksaraBrain,webSearchEnabled:Boolean=ChatWebSearchPreference.enabled()):String {
        if(name==KNOWLEDGE)return knowledge(brain,args)?:"Nyatakan topik tentang Aksara yang ingin diketahui."
        val d=directive(name,args)?:return "Permintaan tidak lengkap atau tidak disokong. Untuk cuaca dan waktu solat, nyatakan nama tempat."
        if(d.action.startsWith("live."))return LiveFactAction.fetch(api,d,webSearchEnabled).reply
        val request=SemanticNativeActions.request(d)?:return "Alat tidak tersedia untuk permintaan ini."
        return bridge.executePlan(NativeRuntimePlanner.Plan(listOf(request))).reply
    }
}
