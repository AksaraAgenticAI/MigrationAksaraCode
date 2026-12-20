package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.network.NativeActionDirective
import my.aksara.nativeapp.core.network.ChatApi
import my.aksara.nativeapp.core.network.BackendRoutes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** Model selects intent; the app retains authority over typed execution and permissions. */
internal object SemanticNativeActions {
    /** Typed actions the application can execute. The provider proposes one; the app validates and runs it. */
    private val typed=listOf("studio.generate","studio.history","system.monitor","linux.inventory","explorer.list","provider.health","deep_research")

    // Advertise only capability IDs, never arguments or context. The executor still validates the
    // actual directive. Slash commands are never offered a proposal.
    fun allowedHandoffActions(question:String):List<String> =
        if(question.isBlank()||question.length>32_000||question.trimStart().startsWith("/"))emptyList()
        else (listOfNotNull(NativeToolRouter.explicit(question)?.tool?.id)+typed).distinct()

    /** A gateway handoff is a typed proposal, validated structurally; it is never free-form execution. */
    fun authorizedHandoff(action:NativeActionDirective,question:String):NativeRuntimePlanner.Plan? {
        val explicit=NativeToolRouter.explicit(question)
        if(explicit!=null&&explicit.tool.id==action.action){
            if(plan(action,question)==null)return null
            return NativeRuntimePlanner.Plan(listOf(explicit))
        }
        return plan(action,question)
    }
    fun plan(action:NativeActionDirective,question:String):NativeRuntimePlanner.Plan?{
        if(question.isBlank()||question.length>32_000||question.trimStart().startsWith("/"))return null
        val tool=when(action.action){
            "studio.generate"->NativeToolRouter.Tool.STUDIO_GENERATE
            "studio.history"->NativeToolRouter.Tool.STUDIO
            "system.monitor"->NativeToolRouter.Tool.MONITOR
            "linux.inventory"->NativeToolRouter.Tool.LINUX
            "explorer.list"->NativeToolRouter.Tool.EXPLORER
            "provider.health"->NativeToolRouter.Tool.PROVIDER_HEALTH
            "deep_research"->NativeToolRouter.Tool.RESEARCH
            else->return null
        }
        val argument=if(tool in setOf(NativeToolRouter.Tool.STUDIO_GENERATE,NativeToolRouter.Tool.RESEARCH))action.prompt else ""
        if(tool in setOf(NativeToolRouter.Tool.STUDIO_GENERATE,NativeToolRouter.Tool.RESEARCH)&&(argument.isBlank()||argument.length>850||argument.any{it.isISOControl()}))return null
        return NativeRuntimePlanner.Plan(listOf(NativeToolRouter.Request(tool,argument)))
    }
    suspend fun resolve(api:ChatApi,question:String,priorImagePrompt:String="",allowContextFallback:Boolean=false):NativeActionDirective?=try{
        withTimeoutOrNull(13_000L){
            val payload=JSONObject().put("question",question).put("nativeIntentOnly",true).put("equalProviderPool",true).put("contextFallback",allowContextFallback)
            if(priorImagePrompt.isNotBlank())payload.put("nativeIntentImageContext",priorImagePrompt.take(850))
            val result=api.post(BackendRoutes.CHAT,payload)
            if(result.optString("intentStatus")=="resolved")NativeActionDirective.parse(result.optJSONObject("nativeAction"))else null
        }
    }catch(e:CancellationException){throw e}catch(_:Exception){null}
}
