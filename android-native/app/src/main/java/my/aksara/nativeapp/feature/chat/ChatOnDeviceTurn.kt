package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.update
import my.aksara.nativeapp.core.network.*
import my.aksara.nativeapp.core.storage.*

/**
 * Answers a turn with the model installed on this device. Nothing here creates a transport or a session: no cloud
 * summary, connector, reflection, or public search can follow from it.
 */
internal class ChatOnDeviceTurn(private val host: ChatTurnHost) {
    private val app get() = host.app
    private val mutable get() = host.state
    private val derivedContext get() = host.derivedContext
    private val contextReadable get() = host.contextReadable
    private val savedContext get() = host.savedContext

    suspend fun answer(turn: ChatTurn, stream: ChatTurnStream) {
        val localQuestion=LocalChatRoute.question(turn.question)
        val previous=turn.previous
        val pending=stream.text
        var notes=ContextPolicy.selectMemory(savedContext.memoryNotes, localQuestion,
            savedContext.learning, enabled = savedContext.memoryEnabled && contextReadable,localOnly=true,earlier=MemoryPeople.asked(previous,onDevice=true))
        var localHistory = previous
        if (savedContext.memoryEnabled && contextReadable && host.storageReadable &&
            ContextPolicy.canRankHistory(localQuestion, mutable.value.archive.size, savedContext.memoryNotes) &&
            NativeResourceGovernor.allowEmbeddingWork(app)) {
            try {
                val engine = derivedContext.readyEngine()
                val corpus = mutable.value.archive.filterNot{it.id==turn.user.id||it.id==turn.assistant.id}
                val retrieval = engine?.let{derivedContext.retrieveReady(it,previous,corpus,localQuestion,
                    16_000,24,savedContext.learning.factStamps,savedContext.memoryNotes,mutable.value.sessionStarts)}
                if(retrieval!=null){
                    localHistory = retrieval.history
                    notes=ContextPolicy.selectMemory(savedContext.memoryNotes,localQuestion,savedContext.learning,
                        enabled=savedContext.memoryEnabled&&contextReadable,
                        semanticFactTopics=(retrieval.memoryTopics+ContextPolicy.semanticFactTopics(savedContext.memoryNotes,retrieval.semanticMatches,savedContext.learning.factStamps)).distinct(),localOnly=true,earlier=MemoryPeople.asked(previous,onDevice=true))
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { derivedContext.resetEngine() }
            catch (_: LinkageError) { derivedContext.resetEngine() }
        }
        val promptHistory=ContextPolicy.withoutSupersededPairs(localHistory,savedContext.learning.factStamps)
        val promptMemoryEnabled=savedContext.memoryEnabled&&contextReadable
        var admittedNotes=""
        val (productBrain,productIds)=host.productKnowledge(localQuestion,localHistory)
        val persona=my.aksara.nativeapp.feature.core.PersonaProfile.read(app)
        val promptForContext:(Int)->String={ tokens->
            if(promptMemoryEnabled)admittedNotes=LocalChatRoute.fittedNotes(notes,localQuestion,tokens,persona)
            val localProduct=productBrain.localExcerpt(productIds,LocalChatRoute.productBudget(localQuestion,tokens,persona))
            LocalChatRoute.prompt(localQuestion,promptHistory,notes,promptMemoryEnabled,contextTokens=tokens,product=localProduct,persona=persona)
        }
        stream.begin()
        mutable.update{it.copy(responsePhase="local_preparing",lastProvider="aksara_local",lastModel=LocalChatRoute.MODEL)}
        var localFirstTokenMs:Long?=null
        val result=pumpDeltas(
            deliver={delta->if(turn.isCurrent){
                if(localFirstTokenMs==null&&delta.isNotEmpty())
                    localFirstTokenMs=(AksaraMonotonicClock.nowMillis()-turn.acceptedAtMs).coerceAtLeast(0L)
                pending.append(delta)
                mutable.update{it.copy(responsePhase="streaming")}
            }},
            salvage={delta->if(turn.isCurrent)pending.append(delta)}
        ){emit->
            NativeInferenceScheduler.run {
                LocalChatRuntime.generate(app,promptForContext,onPhase={phase->
                    if(turn.isCurrent)mutable.update{it.copy(responsePhase=phase)}
                }){delta->emit(delta)}
            }
        }
        pending.flush()
        currentCoroutineContext().ensureActive()
        if(!turn.isCurrent)return
        val answer=result.answer
        if(answer==null){
            mutable.update{v->v.copy(error=result.error?:"Local inference failed.",failedRequests=v.failedRequests+1,
                responsePhase="finalizing",messages=v.messages.map{row->
                    if(row.id==turn.assistant.id)row.copy(failureClass="local_inference")else row
                })}
            NativeRuntimeBus.publishNotice(WorkspaceNoticeKind.RESPONSE_INTERRUPTED)
        }else{
            val durationMs=(AksaraMonotonicClock.nowMillis()-turn.acceptedAtMs).coerceAtLeast(0L)
            val firstTokenMs=LocalChatRoute.validFirstTokenMs(localFirstTokenMs,durationMs)
            mutable.update{v->v.copy(messages=v.messages.map{if(it.id==turn.assistant.id)
                it.copy(text=answer,incomplete=false,provider="aksara_local",model=result.modelId?:LocalChatRoute.MODEL,
                     firstTokenMs=firstTokenMs,durationMs=durationMs,routingMode="On-device",fallbackUsed=false,
                     evidenceLevel="no_external_evidence")else it},
                lastProvider="aksara_local",lastModel=result.modelId?:LocalChatRoute.MODEL,
                lastFirstTokenMs=firstTokenMs,lastRequestMs=durationMs,lastEvidenceLevel="no_external_evidence",completedRequests=v.completedRequests+1,responsePhase="finalizing")}
            if (answer.isNotBlank()) {
                host.noteMemoryUsed(turn,admittedNotes)
                host.maintenance.recordUsage(LocalChatRoute.selectedNotes(admittedNotes))
                host.maintenance.reviewLocal(localQuestion, answer, previous, turn.user, turn.assistant)
            }
        }
    }
}
