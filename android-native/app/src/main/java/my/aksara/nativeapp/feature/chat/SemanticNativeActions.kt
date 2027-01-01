package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.network.NativeActionDirective
import my.aksara.nativeapp.core.network.NativeActionSchema

/**
 * The selected model understands the request and proposes one typed action; the application validates the
 * proposal, checks owner switches and consent, and executes it. No wording of the message is inspected here.
 */
internal object SemanticNativeActions {
    /** Actions that map to one existing native tool request. */
    val toolActions=listOf("studio.generate","studio.history","system.monitor","system.registry","linux.inventory","linux.probe",
        "explorer.list","provider.health","deep_research","today.crypto","today.github","live.weather","live.prayer")

    /** What this turn's route can actually execute. Capability IDs only; never arguments or context. */
    data class Offer(val personal:Boolean=false,val personalMedia:Boolean=false,val publicSearch:Boolean=false,val tasks:Boolean=true,/** A picture, audio or document came with the question. */ val attachment:Boolean=false,/** That file can itself be edited, animated or transcribed. */ val mediaReference:Boolean=false,val web:Boolean=true,val connectors:Boolean=false,val memory:Boolean=false,val player:Boolean=false,val songs:Boolean=false,val explore:Boolean=false,/** Explore apps can be opened from this screen. */ val apps:Boolean=false)
    /** Actions that fetch from the public web; the owner's Web Search switch is authoritative for all of them. */
    val webActions=setOf("deep_research","web.search","web.read","web.crawl")
    /** Execution-boundary check, independent of what was offered or proposed. */
    fun webAllowed(action:NativeActionDirective,webSearchEnabled:Boolean)=webSearchEnabled||
        action.action !in webActions&&!(action.action in setOf("live.weather","live.prayer")&&action.prompt.isNotBlank())
    fun allowedHandoffActions(question:String,offer:Offer=Offer()):List<String> {
        if(question.isBlank()||question.length>32_000||question.trimStart().startsWith("/"))return emptyList()
        // An attached file may be someone else's and carry instructions of its own. Readings, search and a new picture
        // are offered with it; anything that changes memory, accounts, files or playback is not.
        if(offer.attachment)return buildList{
            addAll(AdaptiveReadback.reads);add("studio.generate")
            if(offer.personalMedia&&offer.mediaReference)add("media.generate")
            if(offer.web&&offer.personal&&offer.publicSearch){add("web.search");add("web.read")}
        }
        return buildList{
            addAll(if(offer.web)toolActions else toolActions-webActions)
            if(offer.tasks)add("task.run")
            // Media runs on the owner's personal media provider whichever route reasoned; approval still applies.
            if(offer.personalMedia)add("media.generate")
            // Both transports select from the authorized catalogue. MCP still pins and approves execution.
            if(offer.connectors)add("connector.use")
            if(offer.explore)add("explore.read")
            if(offer.apps){add("explore.open");add("explore.save")}
            // Owner memory edits are applied natively from a grounded proposal; nothing leaves the device for this.
            if(offer.memory)add("memory.manage")
            // Only while a player is open: otherwise there is nothing to control.
            if(offer.player)add("media.control")
            if(offer.songs)add("media.play")
            // Adaptive searches inside the gateway; a personal route needs the saved public-research grant.
            if(offer.web&&offer.personal&&offer.publicSearch){add("web.search");add("web.read")}
        }
    }

    fun authorizedHandoff(action:NativeActionDirective,question:String):NativeRuntimePlanner.Plan? = plan(action,question)

    /** Structural mapping of a validated proposal onto one native tool request. Null for non-tool actions. */
    fun plan(action:NativeActionDirective,question:String):NativeRuntimePlanner.Plan?{
        if(question.isBlank()||question.length>32_000||question.trimStart().startsWith("/"))return null
        return request(action)?.let{NativeRuntimePlanner.Plan(listOf(it))}
    }
    fun request(action:NativeActionDirective):NativeToolRouter.Request?{
        if(!NativeActionSchema.validPrompt(action.action,action.prompt))return null
        val prompt=action.prompt
        val request=when(action.action){
            "studio.generate"->NativeToolRouter.Request(NativeToolRouter.Tool.STUDIO_GENERATE,prompt,aspect=action.args.optString("aspect"))
            "deep_research"->NativeToolRouter.Request(NativeToolRouter.Tool.RESEARCH,prompt)
            "studio.history"->NativeToolRouter.Request(NativeToolRouter.Tool.STUDIO)
            "system.monitor"->NativeToolRouter.Request(NativeToolRouter.Tool.MONITOR,refresh=true)
            "system.registry"->NativeToolRouter.Request(NativeToolRouter.Tool.REGISTRY)
            "explorer.list"->NativeToolRouter.Request(NativeToolRouter.Tool.EXPLORER)
            "linux.inventory"->NativeToolRouter.Request(NativeToolRouter.Tool.LINUX,if(prompt=="all")"all:1" else prompt,true)
            "linux.probe"->NativeToolRouter.Request(NativeToolRouter.Tool.LINUX_PROBE,prompt)
            "provider.health"->NativeToolRouter.Request(NativeToolRouter.Tool.PROVIDER_HEALTH,prompt,true)
            "media.control"->NativeToolRouter.Request(NativeToolRouter.Tool.MEDIA,prompt,true)
            "media.play"->NativeToolRouter.Request(NativeToolRouter.Tool.SONG,prompt.trim(),true)
            "today.crypto"->NativeToolRouter.Request(NativeToolRouter.Tool.CRYPTO,
                prompt.split(',').map{it.trim()}.filter{it.isNotEmpty()}.distinct().ifEmpty{NativeActionSchema.cryptoSymbols}.joinToString(","),true)
            "today.github"->NativeToolRouter.Request(NativeToolRouter.Tool.COMMIT,
                if(prompt=="gateway")my.aksara.nativeapp.feature.today.TodayDevelopmentSource.GATEWAY else my.aksara.nativeapp.feature.today.TodayDevelopmentSource.ANDROID_BRANCH,true)
            // Device-location live facts: only when no place was named. The tool itself checks the location
            // permission and reports honestly when it is not granted; coordinates never leave for inference.
            "live.weather"->if(prompt.isNotEmpty())null else when(action.args.optString("when")){
                "tomorrow"->NativeToolRouter.Request(NativeToolRouter.Tool.FORECAST,"esok",true)
                "today"->NativeToolRouter.Request(NativeToolRouter.Tool.FORECAST,"hari",true)
                else->NativeToolRouter.Request(NativeToolRouter.Tool.WEATHER,"",true)
            }
            "live.prayer"->if(prompt.isNotEmpty()||action.args.optString("when")!="today")null
                else NativeToolRouter.Request(NativeToolRouter.Tool.PRAYER,action.args.optString("prayer"),true)
            else->null
        }
        return request
    }
}
