package my.aksara.nativeapp.core.network

import org.json.JSONObject

/**
 * Which Adaptive requests a device-contacted endpoint can serve. Every request that stays on the Native Gateway
 * does so for a named reason, so a restriction can be questioned one at a time. Requests that only differ in
 * purpose (summaries, reflections, memory proposals, research synthesis, tasks, a shared earlier session) are
 * served like chat and carry no reason here.
 */
internal object PublicInferenceAdmission{
    enum class Kind{PROTOCOL,PRIVACY}
    enum class GatewayOnly(val kind:Kind){
        /** The gateway itself searches and reads pages, and returns verified sources with the answer. */
        GATEWAY_RESEARCH(Kind.PROTOCOL),
        /** The picture is described and then searched for inside one gateway request. */
        CAMERA_SEARCH(Kind.PROTOCOL),
        /** The answer is a deterministic receipt computed by the gateway, not by a model. */
        CALCULATOR_RECEIPT(Kind.PROTOCOL),
        /** The reply is the gateway's intent record, which has no meaning in the chat completion protocol. */
        INTENT_RECORD(Kind.PROTOCOL),
        /** Results or a handoff that belong to a conversation one gateway recipient already holds. */
        GATEWAY_CONTINUATION(Kind.PROTOCOL),
        /** Files held by the gateway under an upload receipt; the device no longer has their content in the request. */
        GATEWAY_UPLOAD(Kind.PROTOCOL),
        /** Slash commands are answered by the gateway, not by a model. */
        GATEWAY_COMMAND(Kind.PROTOCOL),
        /** A task stays on the gateway model it started with, so that it can resume. */
        TASK_BOUND_TO_GATEWAY(Kind.PROTOCOL),
        /** Coordinates are shared with the gateway for one purpose and with nobody else. */
        LOCATION(Kind.PRIVACY),
        /** Context or an attachment without its approval, or a request made for one named recipient. */
        NOT_SHARED_WITH_POOL(Kind.PRIVACY),
        /** A password, key, identity number or similar is in the request. */
        PROTECTED_MATERIAL(Kind.PRIVACY),
        NOTHING_TO_ANSWER(Kind.PROTOCOL)
    }
    /** What kind of work it is. Anything but chat is the owner's own material and never reaches a standalone-only endpoint. */
    enum class Work{CHAT,SYNTHESIS,TASK,MAINTENANCE}

    fun work(prepared:JSONObject):Work=when{
        prepared.optBoolean("adaptiveTaskInference")->Work.TASK
        prepared.optBoolean("maintenancePool")||prepared.optBoolean("memoryProposalPool")->Work.MAINTENANCE
        prepared.optBoolean("nativeSynthesis")->Work.SYNTHESIS
        else->Work.CHAT
    }
    fun taskRoute(prepared:JSONObject):TaskInferenceRoute?=prepared.optJSONObject("adaptiveTaskRoute")?.let{runCatching{TaskInferenceRoute.decode(it)}.getOrNull()}

    /** Null when a direct endpoint may be asked. [prepared] is a request after [NativeRequestPolicy.prepare]. */
    fun gatewayOnly(prepared:JSONObject):GatewayOnly?{
        val plan=prepared.getJSONObject("nativePlan")
        fun has(key:String)=prepared.has(key)&&!prepared.isNull(key)
        if(plan.optBoolean("visionSearch")||prepared.optBoolean("cameraVisionSearch"))return GatewayOnly.CAMERA_SEARCH
        if(plan.optBoolean("search")||plan.optBoolean("url")||prepared.optBoolean("publicEvidence"))return GatewayOnly.GATEWAY_RESEARCH
        if(prepared.optBoolean("calculatorOnly"))return GatewayOnly.CALCULATOR_RECEIPT
        if(prepared.optBoolean("nativeIntentOnly")||prepared.optString("nativeIntentImageContext").isNotBlank())return GatewayOnly.INTENT_RECORD
        if(listOf("nativeResults","nativeMcpProtocol","nativeAction").any(::has))return GatewayOnly.GATEWAY_CONTINUATION
        if((prepared.optJSONArray("fileUploads")?.length()?:0)>0)return GatewayOnly.GATEWAY_UPLOAD
        if(has("coarseLocation"))return GatewayOnly.LOCATION
        val work=work(prepared)
        if(has("adaptiveTaskRoute")&&(work!=Work.TASK||taskRoute(prepared)?.direct!=true))return GatewayOnly.TASK_BOUND_TO_GATEWAY
        val purpose=plan.optString("purpose")
        val shared=(plan.optJSONArray("providers")?.length()?:0)>0&&when(work){
            Work.CHAT,Work.TASK->purpose=="chat"&&plan.optBoolean("equalProviderPool")
            Work.MAINTENANCE->plan.optBoolean("maintenancePool")||plan.optBoolean("memoryProposalPool")
            // Without a pool grant only material the policy itself found to be public is shared.
            Work.SYNTHESIS->purpose=="chat"&&!plan.optBoolean("private")
        }
        if(!shared)return GatewayOnly.NOT_SHARED_WITH_POOL
        val question=prepared.optString("question")
        if(purpose!="summary"){
            if(question.isBlank())return GatewayOnly.NOTHING_TO_ANSWER
            if(question.trimStart().startsWith("/"))return GatewayOnly.GATEWAY_COMMAND
        }
        // Consent to share a conversation is not consent to publish a credential that happens to be in it.
        val context=listOf("memoryNotes","summary","documentText","skillContext","episodicContext").map{prepared.optString(it)}+
            prepared.optJSONArray("history")?.let{h->(0 until h.length()).map{h.optJSONObject(it)?.optString("content").orEmpty()}}.orEmpty()
        if(NativeSensitiveInput.blocksOrdinaryInference(question)||context.any(NativeSensitiveInput::protectedMaterial))return GatewayOnly.PROTECTED_MATERIAL
        return null
    }
    /** Conversation the device kept: sharing it can be switched off at any moment. */
    fun remembered(prepared:JSONObject)=listOf("memoryNotes","summary","episodicContext").any{prepared.optString(it).isNotBlank()}||
        listOf("history","thoughtLedger").any{(prepared.optJSONArray(it)?.length()?:0)>0}
}

/** What a public endpoint may be told about an action this device ran for it. */
internal object ActionDisclosure{
    /** Published facts anyone could look up. Everything else describes this device, its owner or their work. */
    private val published=setOf("today.crypto","web.search")
    /** Published facts too, when the place was named in the question; otherwise the answer reveals where the device is. */
    private val placed=setOf("live.weather","live.prayer")
    fun published(directive:NativeActionDirective?)=directive!=null&&
        (directive.action in published||directive.action in placed&&directive.prompt.isNotBlank())
    /**
     * The result as it may leave the device. An endpoint limited to standalone questions gets published facts
     * only, however far into a conversation the action came.
     */
    fun result(standaloneOnly:Boolean,directive:NativeActionDirective?,o:NativeActionTurn.Observation):NativeActionTurn.Observation=when{
        // The device's own "not executed" note says nothing about the owner.
        directive==null->o
        standaloneOnly&&!published(directive)||NativeSensitiveInput.protectedMaterial(o.content)->withheld(o)
        else->o
    }
    fun withheld(o:NativeActionTurn.Observation)=NativeActionTurn.Observation(o.id,o.name,if(o.error)"Not completed. Details stay on the device."
        else "Completed on the device. The result is shown to the user and is not included here.",o.error)
}
