package my.aksara.nativeapp.feature.chat

import android.app.Application
import my.aksara.nativeapp.feature.voice.VoiceCaptureOwner
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import my.aksara.nativeapp.BuildConfig
import my.aksara.nativeapp.core.network.*
import my.aksara.nativeapp.core.storage.*
import org.json.JSONObject

/** Summary and learning maintenance for the canonical chat context. No duplicate memory. */
internal class ChatContextMaintenance(
    private val app: Application,
    private val mutable: MutableStateFlow<ChatState>,
    private val readContext: () -> SavedConversationContext,
    private val writeContext: (SavedConversationContext) -> Unit,
    private val persistContext: suspend () -> Unit,
    private val commitOwnerMemory: suspend (SavedConversationContext,SavedConversationContext) -> Unit
) {
    private var savedContext: SavedConversationContext
        get() = readContext()
        set(value) = writeContext(value)

    suspend fun summarizeLegacy(api: ChatApi, completed: List<Message>, window: IntRange) {
        if(!savedContext.memoryEnabled||!AdaptivePoolConsent.allowed(app))return
        val original=savedContext
        val segment = completed.slice(window)
        if (segment.size >= 4) {
            try {
                val body = WebBrainBridge.summaryPayload(segment, savedContext.summary)
                val response = withTimeout(28_000) { api.post(BackendRoutes.CHAT, body) }
                val next = response.optString("summary").trim().take(4000)
                if (next.isNotBlank()&&savedContext==original&&savedContext.memoryEnabled) {
                    val beforeSummary=savedContext
                    savedContext = savedContext.copy(summary = next, summarizedThrough = window.last + 1)
                    try { persistContext() } catch(e:Exception) { savedContext=beforeSummary;throw e }
                    mutable.update { it.copy(summaryStatus = "saved") }
                } else mutable.update { it.copy(summaryStatus = "unavailable") }
            } catch (_: TimeoutCancellationException) {
                mutable.update { it.copy(summaryStatus = "unavailable") }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { mutable.update { it.copy(summaryStatus = "unavailable") } }
        }
    }

    suspend fun summarizeNative(api: ChatApi, completed: List<Message>, window: IntRange, isCurrentRequest: () -> Boolean) {
        if(!savedContext.memoryEnabled||!AdaptivePoolConsent.allowed(app)||!isCurrentRequest())return
        val original=savedContext
        val segment=completed.slice(window)
        if(segment.size>=4) {
            try {
                val next=withTimeoutOrNull(4_000L){api.post(BackendRoutes.CHAT,WebBrainBridge.summaryPayload(segment,savedContext.summary).put("maintenancePool",true)).optString("summary").trim().take(4000)}
                if(!next.isNullOrBlank() && isCurrentRequest()&&savedContext==original&&savedContext.memoryEnabled){
                    val before=savedContext
                    commitOwnerMemory(before,before.copy(summary=next,summarizedThrough=window.last+1))
                    if(isCurrentRequest())mutable.update{it.copy(summaryStatus="saved")}
                }else mutable.update{it.copy(summaryStatus="unavailable")}
            }catch(e:CancellationException){throw e}catch(_:Exception){mutable.update{it.copy(summaryStatus="unavailable")}}
        }
    }

    /** Reuse the optional local runtime and canonical memory transaction.
     * No additional provider request, model download, or separate store. */
    suspend fun synthesizeOwnerFact(question:String,sourceAt:Long,sourceMessageId:String,
                            providerProposal:(suspend (String)->String?)?=null,isCurrentRequest:()->Boolean):Boolean {
        val before=savedContext
        if(!before.memoryEnabled||!isCurrentRequest())return false
        val slices=AksaraMemoryProfile.synthesisSlices(question)
        if(slices.isEmpty())return false
        val proposals=mutableListOf<String>()
        for(slice in slices){
            if(savedContext!=before||!isCurrentRequest())return false
            val prompt=AksaraMemoryProfile.synthesisPrompt(slice)
            if(prompt==null)return false
            // Prefer already-authorized generative intelligence, with local
            // inference as an optional fallback rather than a prerequisite.
            val remote=try{withTimeoutOrNull(25_000L){providerProposal?.invoke(prompt)}}
                catch(e:CancellationException){throw e}catch(_:Exception){null}
            if(savedContext!=before||!isCurrentRequest())return false
            val proposal=remote?.takeIf{AksaraMemoryProfile.groundedProposal(slice,it)}
                ?:if(NativeResourceGovernor.allowExtraWork(app))try{
                    withTimeoutOrNull(4000L){LocalChatRuntime.memoryProposal(app,prompt)}
                }catch(e:CancellationException){throw e}catch(_:Exception){null}catch(_:LinkageError){null} else null
            if(savedContext!=before||!isCurrentRequest())return false
            if(proposal.isNullOrBlank()||!AksaraMemoryProfile.groundedProposal(slice,proposal))return false
            proposals.add(proposal)
        }
        // A multi-slice source is a single transaction. A failed later slice
        // must not resolve the pending ID or report an explicit save as complete.
        val merged=AksaraMemoryProfile.completeSourceProposal(slices,proposals)?:return false
        val next=applyDeferredProposal(before,question,sourceAt,sourceMessageId,merged)
        if(next==before||savedContext!=before||!isCurrentRequest())return false
        return try{
            commitOwnerMemory(before,next)
            next.memoryNotes!=before.memoryNotes
        }catch(e:CancellationException){throw e}
        catch(_:Exception){false}
    }

    /** Prepare deferred work from explicitly queued, still-present source rows only.
     * No history backfill, assistant facts, duplicate store or automatic cloud transfer. */
    suspend fun prepareDeferredMemory(archive:List<Message>,
        providerProposal:(suspend (String,String,Message)->String?)?=null,
        isCurrent:()->Boolean):Pair<SavedConversationContext,SavedConversationContext>? {
        val before=savedContext
        if(!before.memoryEnabled||before.learning.pendingMemorySources.isEmpty()||!isCurrent())return null
        val byId=archive.associateBy{it.id}
        // Old assistant IDs may still be queued. Their actual responses already
        // live in the encrypted archive; only owner sources can enrich this summary.
        val eligible=before.learning.pendingMemorySources.mapNotNull{id->
            val row=byId[id]?.takeIf{it.role=="user"&&!it.incomplete&&it.researchStatus!="mcp_private_request"&&
                !it.text.contains("[Lampiran:")}?:return@mapNotNull null
            val q=LocalChatRoute.question(SaraPersonalAssistant.request(row.text))
            if(AksaraMemoryProfile.synthesisPrompt(q)==null)null else row.copy(text=q)
        }.sortedBy{it.at}
        var next=before.copy(learning=before.learning.copy(pendingMemorySources=eligible.map{it.id}))
        // Retry the existing deterministic extractor against queued user sources
        // even when no generative model is available. Only additive, current
        // facts may enter memory; tombstones and newer revisions always win.
        for(row in eligible){
            if(!isCurrent()||savedContext!=before)return null
            val blocked=next.learning.factStamps.filter{it.forgotten||it.at>row.at||it.at==row.at&&it.sourceMessageId!=row.id}
                .map{NativeMemoryIntegrity.topicKey(it.topic)}.toSet()
            val known=NativeMemoryIntegrity.factKeys(next.memoryNotes)
            val additions=AksaraMemoryProfile.learn("",row.text).lines().filter{entry->
                val topic=NativeMemoryIntegrity.revisionTopic(entry)?.let(NativeMemoryIntegrity::topicKey)
                topic!=null&&topic !in known&&topic !in blocked
            }
            if(additions.isNotEmpty()){
                val learned=(next.memoryNotes.lines().filter{it.isNotBlank()}+additions).joinToString("\n")
                next=AksaraContinuousLearning.sync(AksaraContinuousLearning.stampFactChanges(next,learned,row.at,row.id,AksaraMemoryProfile.revisionKind(row.text)),"owner")
            }
        }
        // Use only queued, completed ordinary user turns that are eligible
        // for cloud history. Explicit local/private turns never leave Android.
        val cloudPairs=NativeEpisodicMemory.completeRecallPairs(archive).filter{(u,a)->
            !LocalChatRoute.localUser(u)&&LocalChatRoute.cloudSafeHistory(listOf(u,a)).size==2&&
                NativeEpisodicMemory.cloudHistory(listOf(u,a)).size==2
        }.associate{it.first.id to it.second}
        val cloudEligible=if(providerProposal!=null)eligible.filter{it.id in cloudPairs} else emptyList()
        // One queued source per idle slice; only another slice on verified
        // progress. No repeated paid polling or additional memory store.
        val source=cloudEligible.firstOrNull()
        if(source!=null&&providerProposal!=null){
            val proposals=mutableListOf<String>()
            val slices=AksaraMemoryProfile.synthesisSlices(source.text)
            val completed=try{withTimeoutOrNull(30_000L){
                for(slice in slices){
                    if(!isCurrent()||savedContext!=before)return@withTimeoutOrNull false
                    val prompt=AksaraMemoryProfile.synthesisPrompt(slice)?:return@withTimeoutOrNull false
                    val proposal=providerProposal(slice,prompt,cloudPairs.getValue(source.id))
                    if(proposal==null||!AksaraMemoryProfile.groundedProposal(slice,proposal))return@withTimeoutOrNull false
                    proposals.add(proposal)
                }
                slices.isNotEmpty()
            }}catch(e:CancellationException){throw e}catch(_:Exception){null}
            if(!isCurrent()||savedContext!=before)return null
            // An incomplete multi-slice extraction leaves the original queue
            // entry intact; apply only a completed source transaction.
            if(completed==true){
                AksaraMemoryProfile.completeSourceProposal(slices,proposals)?.let{proposal->
                    next=applyDeferredProposal(next,source.text,source.at,source.id,proposal)
                }
            }
        }
        val remaining=eligible.filter{it.id in next.learning.pendingMemorySources}
        if(remaining.isNotEmpty()&&NativeResourceGovernor.allowExtraWork(app)){
            val result=try{withTimeoutOrNull(30_000L){
                LocalChatRuntime.memoryBatchProposal(app,remaining.map{it.id to it.text})
            }}catch(e:CancellationException){throw e}catch(_:Exception){null}catch(_:LinkageError){null}
            if(!isCurrent()||savedContext!=before)return null
            if(result!=null){
                val proposals=AksaraMemoryProfile.deferredResults(result.second,result.first.toSet())
                remaining.forEach{row->proposals[row.id]?.let{proposal->
                    if(AksaraMemoryProfile.groundedProposal(row.text,proposal)&&
                        (row.id !in cloudPairs||providerProposal==null||AksaraMemoryProfile.proposalHasFacts(proposal)))
                        next=applyDeferredProposal(next,row.text,row.at,row.id,proposal)
                }}
            }
        }
        return (before to next).takeIf{next!=before&&savedContext==before&&isCurrent()}
    }

    /** Assistant evidence uses its own IDs, a local-only interpreter and the
     * same canonical transaction. It never enters the owner fact ledger. */
    suspend fun prepareDreamingKnowledge(archive:List<Message>,
        extract:suspend (DreamingKnowledge.Turn)->List<DreamingKnowledge.Entry>?,isCurrent:()->Boolean
    ):Pair<SavedConversationContext,SavedConversationContext>? {
        val before=savedContext
        if(!before.memoryEnabled||before.learning.pendingDreamingAnswers.isEmpty()||!isCurrent())return null
        val pending=before.learning.pendingDreamingAnswers
        val rows=withContext(Dispatchers.Default){
            val wanted=pending.toSet()
            archive.indices.filter{archive[it].id in wanted&&DreamingKnowledge.eligible(archive[it])}
                .associateBy{archive[it].id}
        }
        val live=pending.filter{it in rows}
        val index=live.firstOrNull()?.let(rows::get)
        val records=if(index==null)emptyList() else {
            val source=archive[index]
            val question=archive.getOrNull(index-1)?.takeIf{it.role=="user"&&!it.incomplete}?.text.orEmpty()
            val extracted=extract(DreamingKnowledge.Turn(source,question,before.memoryNotes))?:return null
            if(!isCurrent()||savedContext!=before)return null
            // A selected local interpreter can refine ambiguous spans. It cannot
            // replace better coverage or write data on a skipped recall turn.
            val proposal=if(extracted.any{it.slot.isBlank()&&it.kind!=DreamingKnowledge.Kind.FICTION}&&
                !VoiceCaptureOwner.lease.active&&NativeResourceGovernor.allowExtraWork(app))try{
                withContext(Dispatchers.Default){
                    withTimeoutOrNull(2_500L){
                        if(!LocalChatRuntime.legacyMemorySelected(app))return@withTimeoutOrNull null
                        val prompt=DreamingKnowledge.proposalPrompt(source)
                        if(prompt.isBlank())return@withTimeoutOrNull null
                        LocalChatRuntime.memoryProposal(app,prompt)?.let{DreamingKnowledge.parseProposal(source,it)}
                    }
                }
            }catch(e:CancellationException){throw e}catch(_:Exception){null}catch(_:LinkageError){null} else null
            DreamingKnowledge.refine(extracted,proposal.orEmpty())
        }
        if(!isCurrent()||savedContext!=before)return null
        val remaining=live.drop(1)
        val notes=withContext(Dispatchers.Default){
            DreamingKnowledge.merge(before.memoryNotes,records,before.learning.forgottenDreamingKnowledge.toSet())
        }
        if(!isCurrent()||savedContext!=before)return null
        val next=before.copy(memoryNotes=notes,learning=before.learning.copy(pendingDreamingAnswers=remaining))
        return (before to next).takeIf{next!=before}
    }

    /** Accept a completed inline result using the same source-grounded transaction.
     * Even a valid empty result resolves the queued source, avoiding another call. */
    suspend fun commitInlineOwnerFact(question:String,sourceAt:Long,sourceId:String,proposal:String,
        isCurrent:()->Boolean):Boolean{
        val before=savedContext
        if(!before.memoryEnabled||!isCurrent()||sourceId !in before.learning.pendingMemorySources||
            AksaraMemoryProfile.synthesisPrompt(question)==null||!AksaraMemoryProfile.groundedProposal(question,proposal))return false
        val rows=AksaraMemoryProfile.decodeProposal(proposal)?.optJSONArray("facts")?:return false
        if((0 until rows.length()).any{rows.optJSONObject(it)?.optString("evidence").isNullOrBlank()})return false
        val next=applyDeferredProposal(before,question,sourceAt,sourceId,proposal)
        if(savedContext!=before||!isCurrent())return false
        return try{
            commitOwnerMemory(before,next)
            true
        }catch(e:CancellationException){throw e}catch(_:Exception){false}
    }

    private fun applyDeferredProposal(before:SavedConversationContext,question:String,sourceAt:Long,sourceId:String,proposal:String):SavedConversationContext {
        val blocked=before.learning.factStamps.filter{it.forgotten||it.at>sourceAt||it.at==sourceAt&&it.sourceMessageId!=sourceId}
            .map{NativeMemoryIntegrity.topicKey(it.topic)}.toSet()
        val sourceTopics=before.learning.factStamps.filter{!it.forgotten&&it.sourceMessageId==sourceId&&it.at<=sourceAt}
            .map{NativeMemoryIntegrity.topicKey(it.topic)}.toSet()
        val alreadyCaptured=sourceTopics.isNotEmpty()
        val learned=AksaraMemoryProfile.mergeSynthesis(before.memoryNotes,question,proposal,blocked,
            preserveExisting=alreadyCaptured,sameSourceTopics=sourceTopics)
        val next=if(learned==before.memoryNotes)before else AksaraContinuousLearning.sync(
            AksaraContinuousLearning.stampFactChanges(before,learned,sourceAt,sourceId,AksaraMemoryProfile.revisionKind(question)),"owner")
        return next.copy(learning=next.learning.copy(pendingMemorySources=next.learning.pendingMemorySources.filterNot{it==sourceId}))
    }

    /** General edit proposal via the already installed local model. The model
     * never writes memory, and unsupported inference never becomes a receipt. */
    suspend fun proposeManagement(question:String,before:SavedConversationContext,
        providerProposal:(suspend (String)->String?)?,isCurrent:()->Boolean):String? {
        if(!before.memoryEnabled||!isCurrent())return null
        val prompt=AksaraMemoryProfile.managementPrompt(before.memoryNotes,question)?:return null
        val proposal=if(NativeResourceGovernor.allowExtraWork(app))try{
            withTimeoutOrNull(8000L){LocalChatRuntime.memoryProposal(app,prompt)}
        }catch(e:CancellationException){throw e}catch(_:Exception){null}catch(_:LinkageError){null} else null
        if(savedContext!=before||!isCurrent())return null
        val local=proposal?.let{AksaraMemoryProfile.applyManagement(before.memoryNotes,question,it)}
        if(local!=null)return local
        // Optional local inference must not be a mandatory dependency. Only
        // the explicit command is passed to the already selected chat route.
        val commandPrompt=AksaraMemoryProfile.managementCommandPrompt(question)?:return null
        val remote=try{withTimeoutOrNull(25_000L){providerProposal?.invoke(commandPrompt)}}
            catch(e:CancellationException){throw e}catch(_:Exception){null}
        if(remote.isNullOrBlank()||savedContext!=before||!isCurrent())return null
        return AksaraMemoryProfile.applyCommandProposal(before.memoryNotes,question,remote)
    }

    suspend fun recordUsage(delivered: String) {
        val old = savedContext
        val next = AksaraContinuousLearning.recordUsage(old, delivered)
        if (next === old) return
        savedContext = next
        try {
            persistContext()
            mutable.update { it.copy(learning = AksaraContinuousLearning.snapshot(savedContext)) }
        } catch (e: CancellationException) {
            if (savedContext === next) savedContext = old
            throw e
        } catch (_: Exception) {
            if (savedContext === next) savedContext = old
        }
    }

    /** Complete the deterministic learning lifecycle for local and voice turns.
     * This path never asks a provider for a reflection proposal. */
    suspend fun reviewLocal(
        question: String,
        reply: String,
        previous: List<Message>,
        user: Message,
        assistant: Message
    ) {
        if (!savedContext.memoryEnabled || question.isBlank() || reply.isBlank()) return
        val contextAtStart = savedContext
        val finished = ChatEvent.Done(reply, "aksara_local", emptyList(), model = assistant.model ?: "aksara_local")
        val prepared = withContext(Dispatchers.Default) {
            val audit = AksaraReflection.audit(question, finished)
            var candidate = AksaraReflection.record(contextAtStart, audit)
            if (BuildConfig.NATIVE_CORE_ENABLED) {
                val experience = (mutable.value.archive.takeLast(100) + previous).distinctBy { it.id }
                    .filter { it.id != user.id && it.id != assistant.id }
                candidate = NativeEvolution.cultivate(candidate, question, experience, finished)
            }
            audit to candidate
        }
        if (savedContext != contextAtStart) return
        val audit = prepared.first
        val old = savedContext
        savedContext = AksaraContinuousLearning.reviewed(
            prepared.second, "", false,
            audit.draft != null || finished.nativeAudit["Format audit"]?.let { it != "No detected issue" } == true,
            contextChars = reply.length
        )
        try {
            persistContext()
            mutable.update { it.copy(learning = AksaraContinuousLearning.snapshot(savedContext)) }
        } catch (e: CancellationException) {
            savedContext = old
            throw e
        } catch (_: Exception) {
            savedContext = old
        }
    }

    suspend fun review(
        api: ChatApi, question: String, finished: ChatEvent.Done,
        previous: List<Message>, user: Message, assistant: Message,
        payload: JSONObject, hasPersonalSession: Boolean,
        isCurrentRequest: () -> Boolean
    ) {
        // Review is separate from the answer: no replacement of a successful reply.
        val contextAtStart=savedContext
        val archiveAtStart=mutable.value.archive
        val prepared=withContext(Dispatchers.Default) {
            val audit=AksaraReflection.audit(question,finished)
            var candidate=AksaraReflection.record(contextAtStart,audit)
            if(BuildConfig.NATIVE_CORE_ENABLED){
                val experience=(archiveAtStart.takeLast(100)+previous).distinctBy{it.id}.filter{it.id!=user.id&&it.id!=assistant.id}
                candidate=NativeEvolution.cultivate(candidate,question,experience,finished)
            }
            audit to candidate
        }
        // The existing request owner still controls persistence. A suspended
        // preparation must not overwrite context changed by another operation.
        if(!isCurrentRequest() || savedContext != contextAtStart)return
        val audit=prepared.first
        var updated=prepared.second
        var proposed=false
        if(!hasPersonalSession&&AdaptivePoolConsent.allowed(app)&&AksaraReflection.eligible(question,finished)&&AksaraContinuousLearning.canReview(updated)&&NativeResourceGovernor.allowExtraWork(app)){
            updated=AksaraContinuousLearning.attempted(updated)
            if(mutable.value.busy)mutable.update{it.copy(responsePhase="reflecting")}
            try {
                val proposal=withTimeoutOrNull(8_000L){
                    val result=api.post(BackendRoutes.CHAT,AksaraReflection.payload(question,finished.reply).put("maintenancePool",BuildConfig.NATIVE_CORE_ENABLED))
                    AksaraReflection.parseProposal(result.optString("reply"))
                }
                if(proposal!=null){
                    val before=updated.adaptiveDrafts
                    updated=AksaraReflection.record(updated,AksaraReflection.Audit(audit.summary+" · Draf model dijana",proposal))
                    proposed=updated.adaptiveDrafts!=before
                }
            }catch(e:CancellationException){throw e}catch(_:Exception){ /* Review failure never changes the original answer. */ }
        }
        if(savedContext.memoryEnabled && isCurrentRequest() && savedContext == contextAtStart){
            val old=savedContext
            val next=AksaraContinuousLearning.reviewed(updated,payload.optString("memoryNotes"),proposed,audit.draft!=null||finished.nativeAudit["Format audit"]?.let{it!="No detected issue"}==true,
                mutable.value.lastRequestMs?:0L,payload.optJSONArray("history")?.let{rows->(0 until rows.length()).sumOf{rows.optJSONObject(it)?.optString("content")?.length?:0}}?:0,finished.reviewApplied==true,
                if(payload.optString("memoryNotes").isBlank()&&payload.optJSONArray("history")?.length()==0&&!NativeSemanticRetrieval.isPrivate(question))finished.sources else emptyList(),finished.evidenceLevel)
            try{commitOwnerMemory(old,next)}catch(e:CancellationException){throw e}catch(_:Exception){/* stale/failed review is optional */}
        }
    }
}
