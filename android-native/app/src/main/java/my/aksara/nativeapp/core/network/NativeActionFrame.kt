package my.aksara.nativeapp.core.network

import org.json.JSONObject

/**
 * One typed action vocabulary for every inference route. The selected model decides whether the turn needs
 * an action; the application validates the typed proposal (schema, bounds, owner switches, consent) and
 * executes it. No wording of the user's message is inspected here.
 */
internal object NativeActionSchema {
    val all=setOf("chat","studio.generate","studio.history","system.monitor","system.registry","linux.inventory","linux.probe","explorer.list",
        "provider.health","deep_research","today.crypto","today.github","web.read","web.crawl","web.search","live.weather","live.prayer",
        "media.generate","task.run")
    val mediaKinds=listOf("image","edit","video","animate","speech","music","transcribe")
    /** `/agent` modes a model may propose: ones the grammar runs without an explicit `run` confirmation. */
    val taskModes=listOf("auto","pdf","docx","report","code","text","video","image","csv","json","html","xlsx","pptx","project")
    val cryptoSymbols=listOf("BTC","ETH","SOL")
    val linuxPackages=listOf("gcc","g++","clang","python","python3","ffmpeg","tmux","git","node","nodejs","rustc","go")
    val probeBinaries=listOf("gcc","python","python3","clang","ffmpeg","tmux")
    private fun text(prompt:String,max:Int,required:Boolean)=(!required||prompt.isNotBlank())&&prompt.length<=max

    /** Argument grammar per typed action. Values are closed sets or bounded text; never a command line. */
    fun validPrompt(action:String,prompt:String):Boolean {
        if(action !in all||prompt.any{it.isISOControl()&&it!='\n'})return false
        return when(action){
            "studio.generate","deep_research"->text(prompt,850,true)
            "media.generate"->text(prompt,2000,true)
            "task.run"->text(prompt,4000,true)
            "web.search"->text(prompt,800,false)&&!prompt.contains("://")
            "live.weather","live.prayer"->text(prompt,55,false)&&!prompt.contains("://")&&'\n' !in prompt
            "today.crypto"->prompt.isEmpty()||prompt.split(',').map{it.trim()}.let{it.isNotEmpty()&&it.all{s->s in cryptoSymbols}}
            "today.github"->prompt in setOf("","gateway")
            "linux.inventory"->prompt in setOf("","all","agents:opencode","agents:hermes","agents:all")||prompt in linuxPackages
            "linux.probe"->prompt in probeBinaries
            "provider.health"->prompt.isEmpty()||prompt=="full"||prompt.matches(Regex("[a-z0-9_-]{1,40}"))
            else->prompt.isEmpty()
        }
    }
    private fun choice(o:JSONObject,key:String,allowed:Collection<String>,required:Boolean):String? {
        if(!o.has(key)||o.isNull(key))return if(required)null else ""
        val v=o.opt(key) as? String?:return null
        return if(v in allowed||(!required&&v.isEmpty()))v else null
    }
    private fun bounded(o:JSONObject,key:String,max:Int):String? {
        if(!o.has(key)||o.isNull(key))return ""
        val v=(o.opt(key) as? String)?.trim()?:return null
        return if(v.length<=max&&v.none{it.isISOControl()})v else null
    }
    /** Typed arguments; unknown keys, wrong types or out-of-range values reject the whole proposal. */
    fun args(action:String,json:JSONObject):JSONObject?{
        val known=setOf("action","prompt","provider","model","uncertain")
        val extra=json.keys().asSequence().filter{it !in known}.toSet()
        val out=JSONObject()
        val allowed:Set<String> = when(action){
            "live.weather","live.prayer"->setOf("when","prayer")
            "media.generate"->setOf("kind","size","quality","aspect","seconds","resolution","voice")
            "task.run"->setOf("mode")
            else->emptySet()
        }
        if(!allowed.containsAll(extra))return null
        when(action){
            "live.weather"->{
                out.put("when",choice(json,"when",listOf("today","tomorrow","current"),true)?:return null)
                if(json.has("prayer")&&json.optString("prayer").isNotEmpty())return null
            }
            "live.prayer"->{
                out.put("when",choice(json,"when",listOf("today","tomorrow"),true)?:return null)
                out.put("prayer",choice(json,"prayer",listOf("subuh","zohor","asar","maghrib","isyak"),false)?:return null)
            }
            "media.generate"->{
                out.put("kind",choice(json,"kind",mediaKinds,true)?:return null)
                for((key,max) in listOf("size" to 12,"quality" to 8,"aspect" to 9,"resolution" to 8,"voice" to 200))
                    out.put(key,bounded(json,key,max)?:return null)
                if(json.has("seconds")&&!json.isNull("seconds")){
                    val seconds=(json.opt("seconds") as? Number)?.toDouble()?:return null
                    if(seconds%1.0!=0.0||seconds.toInt() !in 1..600)return null
                    out.put("seconds",seconds.toInt())
                }
            }
            "task.run"->out.put("mode",choice(json,"mode",taskModes,true)?:return null)
        }
        return out
    }
    fun describe(actions:Collection<String>):String = actions.filter{it in all&&it!="chat"}.joinToString("; "){a->when(a){
        "studio.generate"->"studio.generate (prompt: faithful English visual prompt for a NEW Studio image)"
        "deep_research"->"deep_research (prompt: research topic from the user's request)"
        "web.search"->"web.search (prompt: standalone public search query; never private data)"
        "live.weather"->"live.weather (Malaysian weather; prompt: place named by the user, empty for the owner's authorized device location; when: today|tomorrow|current)"
        "live.prayer"->"live.prayer (JAKIM prayer times; prompt: place or empty for the authorized device location; when: today|tomorrow; prayer: subuh|zohor|asar|maghrib|isyak or empty)"
        "media.generate"->"media.generate (with the owner's personal media provider; kind: "+mediaKinds.joinToString("|")+"; prompt: complete faithful generation prompt that carries forward the details of any earlier generated asset the user refers to, changing only what they asked; edit, animate and transcribe use the attached file; optional size (WxH), quality (low|medium|high|xhigh|max), aspect (W:H), seconds, resolution, voice only when the user stated them)"
        "task.run"->"task.run (autonomous multi-step task or file artifact; mode: "+taskModes.joinToString("|")+"; prompt: the user's complete objective)"
        "today.crypto"->"today.crypto (live crypto price; prompt: comma list of "+cryptoSymbols.joinToString(",")+" or empty for all)"
        "today.github"->"today.github (latest Aksara development commits; prompt: empty, or gateway)"
        "linux.inventory"->"linux.inventory (installed Linux tools; prompt: empty, all, one package ("+linuxPackages.joinToString(",")+"), or agents:opencode|agents:hermes|agents:all)"
        "linux.probe"->"linux.probe (run a binary's version check; prompt: one of "+probeBinaries.joinToString(",")+")"
        "provider.health"->"provider.health (Adaptive provider diagnostics; prompt: empty, full, or one provider id)"
        "system.monitor"->"system.monitor (device RAM, battery, storage, thermal; prompt empty)"
        "system.registry"->"system.registry (native capability registry; prompt empty)"
        "studio.history"->"studio.history (recent Studio images; prompt empty)"
        "explorer.list"->"explorer.list (workspace files; prompt empty)"
        else->"$a (prompt empty)"
    }}
}

/**
 * Hidden typed proposal inside an ordinary text stream, for routes without a native function-calling stream
 * (personal providers, local inference). Text streams normally; only a reply that begins with the per-turn
 * marker is held back and parsed as one typed proposal. The unpredictable marker is never rendered.
 */
internal class NativeActionFrame(private val actions:Collection<String>,nonce:String=java.util.UUID.randomUUID().toString().replace("-","")) {
    private val marker="[[AKSARA_ACTION_"+nonce+"]]"
    private val held=StringBuilder()
    private var mode=0 // 0 undecided, 1 text, 2 proposal
    val offered:Boolean get()=actions.any{it!="chat"}

    fun instruction():String = "Application actions available this turn: "+NativeActionSchema.describe(actions)+
        ". Answer ordinary requests normally. Only when the user's current request genuinely needs one of these actions, reply with nothing except "+marker+
        " immediately followed by one JSON object {\"action\":...,\"prompt\":...} plus only that action's listed fields. Understand any language, informal wording and follow-ups from context. "+
        "A proposal is validated and may need the owner's approval; never claim it ran. If uncertain, answer or ask."

    /** Returns the text that may be shown now. */
    fun delta(text:String):String {
        if(mode==1)return text
        held.append(text)
        if(mode==2)return ""
        val lead=held.toString().trimStart()
        if(lead.isEmpty()||marker.startsWith(lead))return ""
        if(lead.startsWith(marker)){mode=2;return ""}
        mode=1
        val out=held.toString();held.setLength(0);return out
    }
    /** Text still held at the end that was not a proposal. */
    fun tail():String = if(mode==2)"" else held.toString().also{held.setLength(0)}
    val proposed:Boolean get()=mode==2

    /** Parse the complete reply (streamed or buffered). Null when the reply is ordinary text. */
    fun finish(reply:String,provider:String,model:String):Result {
        val lead=reply.trimStart()
        if(!lead.startsWith(marker))return Result.Text
        val body=lead.removePrefix(marker).trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val json=try{JSONObject(body)}catch(_:Exception){return Result.Invalid}
        if(body.length>6000)return Result.Invalid
        val directive=NativeActionDirective.parse(json.put("provider",provider).put("model",model))?:return Result.Invalid
        return if(directive.action=="chat"||directive.action !in actions)Result.Invalid else Result.Action(directive)
    }
    sealed interface Result { object Text:Result; object Invalid:Result; data class Action(val directive:NativeActionDirective):Result }
}
