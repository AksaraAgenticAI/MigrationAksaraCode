package my.aksara.nativeapp.feature.voice

import android.content.Context
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collect
import my.aksara.engine.voice.VoiceContextTurn
import my.aksara.engine.voice.VoiceTurnAnswer
import my.aksara.nativeapp.core.network.AksaraBrain
import my.aksara.nativeapp.core.network.ChatEvent
import my.aksara.nativeapp.core.network.NativeActionFrame
import my.aksara.nativeapp.core.storage.FactStamp
import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.feature.chat.*
import my.aksara.nativeapp.feature.core.PersonaProfile
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/** The same native text inference, routing, context consent and memory selection used by Chat.
 * The speech recognizer only supplies the current user words; it cannot choose a provider or action. */
internal class VoiceChatTurnAdapter(private val context:Context) {
    private val api=OneQuestion.api(context)
    private val bridge=AksaraNativeSystemBridge(context.applicationContext,api)
    private val brain=AksaraBrain.load(context)

    suspend fun answer(question:String,history:List<Message>,recent:List<VoiceContextTurn>,mode:String,
        language:String,memoryEnabled:Boolean,memoryNotes:String,factStamps:List<FactStamp>,
        onText:(String)->Unit,onCommittedText:(String)->Unit={}):VoiceTurnAnswer {
        val sharing=AdaptiveContextSharing.allowed(context)
        val payload=payload(question,history,recent,mode,language,sharing,memoryEnabled,memoryNotes,factStamps,
            PersonaProfile.customForInference(context,sharing))
            .put("knowledgeIds",JSONArray(brain.select(question)))
        var terminal:ChatEvent.Done?=null
        val visible=StringBuilder()
        var lastCaptionAt=0L
        var speechCommitted=false
        val spoken=StringBuilder()
        val committedFrame=NativeActionFrame(emptyList()) // presentation scanner only; no control metadata is spoken
        api.chat(payload,transportAudit=true).collect{event->
            when(event){
                is ChatEvent.Delta->{
                    visible.append(event.text)
                    if(speechCommitted){
                        committedFrame.delta(event.text).takeIf{it.isNotEmpty()}?.let{spoken.append(it);onCommittedText(it)}
                        if(committedFrame.proposed)speechCommitted=false
                    }
                    val now=System.nanoTime()
                    if(now-lastCaptionAt>=80_000_000L){
                        lastCaptionAt=now
                        onText(NativeActionFrame.stripControl(visible.toString()).takeLast(300))
                    }
                }
                is ChatEvent.Done->terminal=event
                is ChatEvent.Stage->{
                    if(event.phase=="voice_text_committed"&&visible.isBlank())speechCommitted=true
                    else if(event.refused!=null&&visible.isBlank())speechCommitted=false
                }
            }
        }
        currentCoroutineContext().ensureActive()
        val done=terminal?:throw IOException("The voice answer ended without a terminal receipt.")
        fun metric(key:String)=done.nativeAudit[key]?.toLongOrNull()?.takeIf{it in 0..1_840_000L}
        fun answerOf(text:String,provider:String,model:String,partial:Boolean)=VoiceTurnAnswer(text,provider,model,partial,metric("Gateway admission ms"),
            metric("Provider first text ms"),metric("Provider completion ms"),metric("Provider dispatch count")?.toInt())
        val proposals=done.actionTurn?.calls?.mapNotNull{it.directive}?:listOfNotNull(done.nativeAction)
        if(proposals.isNotEmpty()&&!done.partial){
            val receipts=mutableListOf<ChatEvent.Done>()
            // No side effects or private device observations. Identical proposals execute once in this turn.
            for(action in proposals.distinctBy{Triple(it.action,it.prompt,it.args.toString())}){
                currentCoroutineContext().ensureActive()
                VoicePublicTools.execute(action,bridge,api)?.let{receipts.add(it)}
            }
            val text=receipts.joinToString("\n\n"){it.reply}.ifBlank{
                when(language){
                    "en"->"Please name a place or ask your question in Chat. This action was not executed."
                    "zh"->"请说明地点，或在聊天中提出问题。此操作尚未执行。"
                    else->"Nyatakan tempat atau minta tindakan dalam Chat. Tindakan ini tidak dijalankan."
                }
            }
            // Receipt is an actual local/native result, not an invented GLM answer.
            return answerOf(afterSpoken(spoken.toString(),text),"aksara_local","native-action-v1",receipts.any{it.partial})
        }
        val text=NativeActionFrame.stripControl(done.reply)
        return answerOf(text,done.provider,done.model,done.partial)
    }
    companion object {
        /** What was spoken cannot be taken back, so an action result continues it. The gateway commits text early only on this promise. */
        internal fun afterSpoken(spoken:String,result:String)=if(spoken.isBlank())result else spoken.trimEnd()+"\n\n"+result
        internal fun payload(question:String,history:List<Message>,recent:List<VoiceContextTurn>,mode:String,
            language:String,sharing:Boolean,memoryEnabled:Boolean,memoryNotes:String,
            factStamps:List<FactStamp>,personaMarkdown:String?=null):JSONObject {
            // A just-completed voice pair may already have entered ChatState; merge by the longest
            // overlapping suffix, not by globally removing repeated legitimate questions.
            val saved=NativeEpisodicMemory.cloudHistory(ContextPolicy.withoutSupersededPairs(history,factStamps))
                .filterNot{it.incomplete}.map{if(it.role=="assistant")it.copy(text=NativeActionFrame.stripControl(it.text))else it}
            val recentMessages=NativeEpisodicMemory.cloudHistory(
                ContextPolicy.withoutSupersededPairs(recent.mapIndexed{i,row->Message("voice-recent-$i",row.role,row.content,provider=row.provider,model=row.model)},factStamps))
            val overlap=(minOf(saved.size,recentMessages.size) downTo 1).firstOrNull{n->
                saved.takeLast(n).zip(recentMessages.take(n)).all{(a,b)->a.role==b.role&&a.text==b.text}
            }?:0
            val completed=if(sharing)saved+recentMessages.drop(overlap)else emptyList()
            val allowed=if(sharing&&ChatWebSearchPreference.enabled())VoicePublicTools.actions else
                VoicePublicTools.actions.filterNot{it.startsWith("live.")}
            return ChatPayload.chatPayload(question,completed,mode,"",sharing&&memoryEnabled,if(sharing)memoryNotes else "",emptyList())
                .put("question",question) // Spoken text is not a command or a hidden rewritten prompt.
                .put("equalProviderPool",true).put("contextFallback",sharing)
                .put("voiceTurn",true).put("voiceLanguage",language.takeIf{it in setOf("ms","en","id","zh","yue","auto")}?: "auto")
                .put("nativeIntentRouting",true).put("nativeLifecycleEvents",true).put("voicePrefaceKept",true)
                .put("allowedNativeHandoffActions",JSONArray(allowed))
                .put("webSearchEnabled",ChatWebSearchPreference.enabled())
                .apply{if(sharing&&personaMarkdown!=null&&PersonaProfile.valid(personaMarkdown))put("personaMarkdown",personaMarkdown)}
        }
    }
}
