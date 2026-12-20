package my.aksara.nativeapp.feature.chat

import java.io.Closeable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.embedding.TextEmbeddingRuntime
import my.aksara.nativeapp.core.embedding.EmbeddingPurpose
import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.core.storage.FactStamp
import my.aksara.nativeapp.core.storage.VectorIndex
import my.aksara.nativeapp.core.storage.VectorMath
import my.aksara.engine.knowledgegraph.GraphEdge
import my.aksara.engine.knowledgegraph.GraphNode
import my.aksara.engine.knowledgegraph.GraphTraversalRequest
import my.aksara.engine.knowledgegraph.KnowledgeGraphStore
import my.aksara.engine.knowledgegraph.KnowledgeGraphTraversal
import java.security.MessageDigest
import kotlinx.coroutines.ensureActive

/**
 * Coordinates bounded conversational context with the rebuildable local semantic index.
 * The encrypted SessionStore archive remains the sole source of truth.
 */
internal class UnifiedContextEngine(
    private val vectorIndex: VectorIndex,
    private val embeddingRuntime: TextEmbeddingRuntime,
    private val modelVersion: String,
    private val graphStore: KnowledgeGraphStore? = null
) : Closeable {
    data class RetrievedContext(
        val history: List<Message>,
        val semanticMatches: List<Message>,
        val selectedMemory: String,
        val graphMatches: List<Message> = emptyList(),
        val memoryTopics:List<String> = emptyList(),
        val skillTopics:List<String> = emptyList()
    )

    // The same encrypted vector table and E5 runtime also serve canonical
    // note sources. A namespace prevents note matches crowding archive recall.
    private val canonicalNamespace="mem:"+hash(modelVersion)
    private val canonicalIndexed=mutableSetOf<String>()
    private val dreamingKnowledge by lazy { DreamingKnowledge.Extractor(embeddingRuntime) }
    suspend fun extractDreamingKnowledge(source:DreamingKnowledge.Turn,allowWork:()->Boolean):List<DreamingKnowledge.Entry> =
        withContext(Dispatchers.IO){dreamingKnowledge.extract(source,allowWork)}
    private val canonicalAssociated=mutableSetOf<String>()
    private data class Neighbor(val id:String,val score:Float)
    private val canonicalNeighbors=mutableMapOf<String,List<Neighbor>>()
    private var idleArchiveFingerprint:String?=null
    private var idleArchivePairs:List<Pair<Message,Message>> = emptyList()
    private var idleArchiveCursor=0
    init {
        require(modelVersion.matches(Regex("[A-Za-z0-9._:-]{1,100}")))
    }

    /** Rebuild derived vectors from eligible user/assistant turns; never persist message text. */
    suspend fun rebuildIndex(messages: List<Message>, memoryEnabled: Boolean,
                             factStamps: List<FactStamp> = emptyList()): Int =
        withContext(Dispatchers.IO) {
            invalidateCanonicalIndex()
            if (!memoryEnabled) {
                vectorIndex.clear()
                graphStore?.clear()
                return@withContext 0
            }
            vectorIndex.clear()
            graphStore?.clear()
            vectorIndex.retainModelVersion(modelVersion)
            var indexed = 0
            // Preserve the original adjacent user/assistant pair before any filtering.
            // The encrypted archive is canonical. Rebuild from every eligible pair so
            // semantic recall can cross session boundaries after restart.
            val eligibleIds = ContextPolicy.withoutSupersededPairs(messages, factStamps)
                .map { it.id }.toSet()
            for ((user, row) in recallPairs(messages)) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                if (user.id !in eligibleIds || row.id !in eligibleIds) continue
                val source = (user.text.take(1800) + "\n" + row.text.take(1800)).take(3600)
                val vector = embeddingRuntime.embed(source, EmbeddingPurpose.PASSAGE)
                vectorIndex.upsert(user.id, modelVersion, vector)
                indexGraphTurn(user, row)
                indexed++
            }
            indexed
        }

    /** Index one newly completed, eligible turn without rebuilding the entire archive. */
    suspend fun indexCompletedTurn(user: Message, assistant: Message, memoryEnabled: Boolean): Boolean =
        withContext(Dispatchers.IO) {
            resetIdleArchive()
            if (!memoryEnabled) {
                invalidateCanonicalIndex()
                vectorIndex.clear()
                graphStore?.clear()
                return@withContext false
            }
            if (user.role != "user" || user.incomplete || assistant.role != "assistant" || assistant.incomplete ||
                user.text.isBlank() || assistant.text.isBlank() ||
                NativeSemanticRetrieval.blocksMemory(user.text) ||
                NativeSemanticRetrieval.blocksMemory(assistant.text) ||
                NativeEpisodicMemory.request(user.text) != null ||
                NativeEpisodicMemory.cloudHistory(listOf(user, assistant)).size != 2) {
                return@withContext false
            }
            val source = (user.text.take(1800) + "\n" + assistant.text.take(1800)).take(3600)
            vectorIndex.upsert(user.id, modelVersion,
                embeddingRuntime.embed(source, EmbeddingPurpose.PASSAGE))
            indexGraphTurn(user, assistant)
            true
        }

    /** Nearest archive turns for an explicit recall topic. Reads only the existing encrypted index
     * with one query embedding; no archive text is embedded or written on this path. */
    suspend fun searchArchive(topic: String, limit: Int): List<NativeEpisodicMemory.SemanticMatch> =
        withContext(Dispatchers.Default) {
            val query = VectorMath.normalized(embeddingRuntime.embed(topic, EmbeddingPurpose.QUERY))
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            vectorIndex.search(query, modelVersion, limit).map { NativeEpisodicMemory.SemanticMatch(it.sourceIdHash, it.similarity) }
        }

    internal data class DreamingProgress(val indexed:Int,val remaining:Int)

    private fun resetIdleArchive(){
        idleArchiveFingerprint=null
        idleArchivePairs=emptyList()
        idleArchiveCursor=0
    }

    /** Same archive index as foreground recall; never restart an unchanged
     * archive just because an idle slice exhausted its time budget. */
    suspend fun prepareArchiveDreaming(messages:List<Message>,stamps:List<FactStamp>,
        fingerprint:String,allowWork:()->Boolean={true}):DreamingProgress=withContext(Dispatchers.IO){
        if(!allowWork())return@withContext DreamingProgress(0,1)
        if(idleArchiveFingerprint!=fingerprint){
            invalidateCanonicalIndex()
            vectorIndex.clear()
            graphStore?.clear()
            vectorIndex.retainModelVersion(modelVersion)
            val eligible=ContextPolicy.withoutSupersededPairs(messages,stamps).map{it.id}.toSet()
            idleArchivePairs=recallPairs(messages).filter{it.first.id in eligible&&it.second.id in eligible}
            idleArchiveFingerprint=fingerprint
        }
        val started=System.nanoTime()
        var indexed=0
        while(idleArchiveCursor<idleArchivePairs.size){
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if(!allowWork()||(indexed>0&&System.nanoTime()-started>1_200_000_000L))break
            val (user,answer)=idleArchivePairs[idleArchiveCursor]
            val source=(user.text.take(1800)+"\n"+answer.text.take(1800)).take(3600)
            val vector=embeddingRuntime.embed(source,EmbeddingPurpose.PASSAGE)
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            vectorIndex.upsert(user.id,modelVersion,vector)
            indexGraphTurn(user,answer)
            idleArchiveCursor++
            indexed++
        }
        val remaining=idleArchivePairs.size-idleArchiveCursor
        if(remaining==0)resetIdleArchive()
        DreamingProgress(indexed,remaining)
    }
    private val skillTopicPrefix="[Kemahiran Aksara] "
    private fun canonicalEntries(notes:String)=NativeMemoryIntegrity.consolidate(notes).lines().mapNotNull{line->
        if(!NativeMemoryIntegrity.eligibleNote(line)||(NativeSemanticRetrieval.blocksMemory(line)&&!AksaraMemoryProfile.isLocalWebsiteNote(line)))return@mapNotNull null
        // Keep skill relevance separate from owner fact identity. The existing
        // ledger still controls retirement, negative feedback and active versions.
        val topic=if(line.startsWith(skillTopicPrefix)){
            val subject=line.removePrefix(skillTopicPrefix).substringBefore(" => ").trim()
            if(!NativeLearningQuality.safeLesson(subject,line.substringAfter(" => ","")))return@mapNotNull null
            skillTopicPrefix+subject
        }else NativeMemoryIntegrity.revisionTopic(line)?:return@mapNotNull null
        Triple("memory:"+hash(line),topic,line)
    }

    /** E5-first Dreaming: prepare existing derived memory vectors without
     * changing any owner fact or requiring a generative model. */
    suspend fun prepareSemanticDreaming(notes:String,memoryEnabled:Boolean,
        allowWork:()->Boolean={true}):DreamingProgress=withContext(Dispatchers.IO){
        if(!memoryEnabled)return@withContext DreamingProgress(0,0)
        val entries=canonicalEntries(notes)
        val index=indexCanonicalEntries(entries,allowWork)
        if(index.remaining>0)return@withContext index
        val associated=prepareCanonicalAssociations(entries,allowWork)
        DreamingProgress(index.indexed+associated.indexed,associated.remaining)
    }

    // Must be called under the same derived-index mutex as a physical clear.
    internal fun invalidateCanonicalIndex(){
        canonicalIndexed.clear()
        canonicalAssociated.clear()
        canonicalNeighbors.clear()
        resetIdleArchive()
    }

    /** E5 neighborhoods are candidates, not equivalence or identity claims.
     * Keep only opaque live IDs and scores, never a second copy of the facts. */
    private suspend fun prepareCanonicalAssociations(entries:List<Triple<String,String,String>>,
        allowWork:()->Boolean):DreamingProgress{
        val byHash=entries.associate{hash(it.first) to it.first}
        val started=System.nanoTime()
        var processed=0
        fun link(from:String,to:String,score:Float){
            val previous=canonicalNeighbors[from].orEmpty().filterNot{it.id==to}
            canonicalNeighbors[from]=(previous+Neighbor(to,score))
                .sortedWith(compareByDescending<Neighbor>{it.score}.thenBy{it.id}).take(8)
        }
        for((id,_,line) in entries){
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if(id in canonicalAssociated)continue
            if(!allowWork()||(processed>0&&System.nanoTime()-started>1_200_000_000L))break
            val query=embeddingRuntime.embed(line,EmbeddingPurpose.QUERY)
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if(entries.size>1){
                vectorIndex.search(query,canonicalNamespace,minOf(entries.size,9)).forEach{match->
                    val other=byHash[match.sourceIdHash]
                    if(other!=null&&other!=id&&match.similarity.isFinite()&&match.similarity in 0.84f..1f){
                        link(id,other,match.similarity)
                        link(other,id,match.similarity)
                    }
                }
            }
            canonicalAssociated.add(id)
            processed++
        }
        return DreamingProgress(processed,entries.count{it.first !in canonicalAssociated})
    }

    private suspend fun indexCanonicalEntries(entries:List<Triple<String,String,String>>,
        allowWork:()->Boolean):DreamingProgress{
        val live=entries.map{it.first}.toSet()
        val removed=canonicalIndexed-live
        if(removed.isNotEmpty()){
            removed.forEach{id->vectorIndex.deleteSource(id);canonicalIndexed.remove(id)}
            // Recompute neighborhoods after removal; no stale association survives.
            canonicalAssociated.clear()
            canonicalNeighbors.clear()
        }
        val started=System.nanoTime()
        var indexed=0
        for((id,_,line) in entries){
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if(id in canonicalIndexed)continue
            // Bound work per slice, not storage. Idle slices resume only after progress.
            if(!allowWork()||System.nanoTime()-started>1_200_000_000L)break
            val vector=embeddingRuntime.embed(line,EmbeddingPurpose.PASSAGE)
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            vectorIndex.upsert(id,canonicalNamespace,vector)
            canonicalIndexed.add(id)
            indexed++
        }
        return DreamingProgress(indexed,entries.count{it.first !in canonicalIndexed})
    }

    private suspend fun canonicalTopics(notes:String,queryVector:FloatArray,budget:Int):List<String>{
        val entries=canonicalEntries(notes)
        indexCanonicalEntries(entries){true}
        if(entries.isEmpty()||canonicalIndexed.isEmpty())return emptyList()
        val byHash=entries.associate{hash(it.first) to it}
        val byId=entries.associateBy{it.first}
        val average=entries.map{it.third.length.coerceAtLeast(1).toLong()}.average().toInt().coerceAtLeast(1)
        val limit=(budget/average).coerceIn(1,entries.size)
        val seeds=vectorIndex.search(queryVector,canonicalNamespace,limit)
            .filter{it.similarity.isFinite()&&it.similarity>=MIN_SEMANTIC_SIMILARITY&&it.similarity<=1f}
            .mapNotNull{byHash[it.sourceIdHash]}.distinctBy{it.first}
        // Only extend an E5 match when a neighbor has independent subject
        // overlap. Never treat a similar value alone as the same person/fact.
        val related=seeds.flatMap{seed->
            val subject=ContextPolicy.conceptTokens(seed.second)
            canonicalNeighbors[seed.first].orEmpty().mapNotNull{neighbor->
                byId[neighbor.id]?.takeIf{other->
                    subject.intersect(ContextPolicy.conceptTokens(other.second)).isNotEmpty()
                }
            }
        }
        return (seeds+related).map{it.second}.distinct().take(limit)
    }

    suspend fun retrieve(
        messages: List<Message>,
        question: String,
        memoryNotes: String,
        memoryEnabled: Boolean,
        maxHistoryChars: Int = 28_000,
        maxHistoryTurns: Int = 24,
        semanticMessages: List<Message> = messages,
        factStamps: List<FactStamp> = emptyList(),
        semanticSessionStarts:List<String> = emptyList()
    ): RetrievedContext = withContext(Dispatchers.IO) {
        val supersededActiveIds = messages.map { it.id }.toSet() -
            ContextPolicy.withoutSupersededPairs(messages, factStamps).map { it.id }.toSet()
        val eligibleMessages = NativeEpisodicMemory.cloudHistory(messages)
            .filterNot { it.id in supersededActiveIds }
            .filter { !it.incomplete && it.text.isNotBlank() && it.role in setOf("user", "assistant") }
        // Memory OFF and privacy-filtered requests must never receive saved notes,
        // even when this engine is called directly rather than through ChatViewModel.
        val allowed=memoryEnabled&&!NativeSemanticRetrieval.blocksMemory(question)
        if(!allowed||question.length<3){
            val notes=if(allowed)ContextPolicy.selectMemory(memoryNotes,question) else ""
            return@withContext RetrievedContext(ContextPolicy.selectHistory(eligibleMessages,question,maxHistoryChars,maxHistoryTurns), emptyList(), notes, emptyList())
        }
        // Only annotate already-authorized archive hits. Never inject note text
        // or select additional history because of a provider claim.
        val invented=memoryNotes.lineSequence().mapNotNull(DreamingKnowledge::decode)
            .filter{it.kind==DreamingKnowledge.Kind.FICTION}.map{it.source}.toSet()
        fun attributed(row:Message,marker:String=""):Message {
            val scope=if(row.role=="assistant"&&row.id in invented)FICTION_MARKER+"\n" else ""
            if(scope.isEmpty()&&marker.isEmpty())return row
            val prefix=if(marker.isEmpty())"" else marker+"\n"
            return row.copy(text=prefix+scope+row.text)
        }
        val activeHistory=if(invented.isEmpty())eligibleMessages else eligibleMessages.map{attributed(it)}
        val history = ContextPolicy.selectHistory(activeHistory, question, maxHistoryChars, maxHistoryTurns, fillSpare=false)
        val vectors=semanticQueryWindows(question).map{part->
            ensureActive()
            embeddingRuntime.embed(part,EmbeddingPurpose.QUERY)
        }
        val canonicalMatches=vectors.flatMap{canonicalTopics(memoryNotes,it,maxHistoryChars)}.distinct()
        val memoryTopics=canonicalMatches.filterNot{it.startsWith(skillTopicPrefix)}
        val skillTopics=canonicalMatches.filter{it.startsWith(skillTopicPrefix)}.map{it.removePrefix(skillTopicPrefix)}
        val matches=vectors.flatMap{vectorIndex.search(it,modelVersion,8)}
            .filter{it.similarity>=MIN_SEMANTIC_SIMILARITY}
            .sortedByDescending{it.similarity}.distinctBy{it.sourceIdHash}
        // Explicit owner revisions outrank older conversational assertions. Keep
        // the archive intact for explicit historical recall, but do not promote a
        // superseded topic into the current inference context.
        val eligibleSemanticIds = ContextPolicy.withoutSupersededPairs(semanticMessages, factStamps)
            .map { it.id }.toSet()
        // A turn whose extracted fact the owner forgot is never promoted back through any derived path.
        val forgottenSources = factStamps.filter { it.forgotten && it.sourceMessageId.isNotBlank() }.mapTo(HashSet()) { it.sourceMessageId }
        val pairsBySource = recallPairs(semanticMessages).filter { it.first.id in eligibleSemanticIds && it.second.id in eligibleSemanticIds && it.first.id !in forgottenSources }
            .associateBy { hash(it.first.id) }
        val semanticPairs = matches.filter { it.similarity.isFinite() && it.similarity <= 1f }
            .sortedByDescending { it.similarity }
            .mapNotNull { match -> pairsBySource[match.sourceIdHash]?.let { listOf(it.first, it.second) } }
            .distinctBy { it.first().id }
        val semantic = semanticPairs.flatten().distinctBy { it.id }
        val graphPairs = retrieveGraphPairs(question, pairsBySource)
        val graph = graphPairs.flatten().distinctBy { it.id }
        // E5 note matches can lead back to their exact, still-eligible owner
        // sources. This is an association, not an inferred new fact or truth claim.
        val noteRanks=memoryTopics.mapIndexed{index,topic->NativeMemoryIntegrity.topicKey(topic) to index}.toMap()
        val associatedPairs=factStamps.asSequence().filter{!it.forgotten&&it.sourceMessageId.isNotBlank()}
            .mapNotNull{stamp->noteRanks[NativeMemoryIntegrity.topicKey(stamp.topic)]?.let{rank->
                pairsBySource[hash(stamp.sourceMessageId)]?.let{pair->rank to pair}
            }}.sortedBy{it.first}.map{listOf(it.second.first,it.second.second)}
            .distinctBy{it.first().id}.toList()
        val historyIds = history.mapTo(HashSet()) { it.id }
        val turnLimit = maxHistoryTurns.coerceIn(1,300)
        val budget = maxHistoryChars.coerceIn(1000, if(turnLimit>24)500_000 else 60_000)
        var remaining = (budget - history.sumOf { it.text.length }).coerceAtLeast(0)
        val attributedSemantic = mutableListOf<Message>()
        for (pair in semanticPairs) {
            val missing = pair.filterNot { it.id in historyIds || attributedSemantic.any { added -> added.id == it.id } }
            if (missing.isEmpty()) continue
            val tagged = missing.map { row ->
                attributed(row,SEMANTIC_SOURCE_MARKER)
            }
            val required = tagged.sumOf { it.text.length }
            if(turnLimit<=24&&tagged.any{it.text.length>30_000})continue
            // Keep each recalled turn paired and never exceed the caller's context budget.
            if (required <= remaining && history.size + attributedSemantic.size + tagged.size <= turnLimit) {
                attributedSemantic += tagged
                remaining -= required
            }
        }
        val attributedGraph = mutableListOf<Message>()
        for (pair in graphPairs) {
            val missing = pair.filterNot { it.id in historyIds ||
                attributedSemantic.any { added -> added.id == it.id } ||
                attributedGraph.any { added -> added.id == it.id } }
            if (missing.isEmpty()) continue
            val tagged = missing.map { row ->
                attributed(row,GRAPH_SOURCE_MARKER)
            }
            val required = tagged.sumOf { it.text.length }
            if(turnLimit<=24&&tagged.any{it.text.length>30_000})continue
            if (required <= remaining && history.size + attributedSemantic.size + attributedGraph.size + tagged.size <= turnLimit) {
                attributedGraph += tagged
                remaining -= required
            }
        }
        // Recover directly asserted attributes from eligible complete source
        // pairs even when a vector/graph index has not caught up. Rank by user
        // evidence, never by a model's repetition; reuse the existing budget.
        val queryTerms=ContextPolicy.conceptTokens(question)
        val lexicalPairs=if(queryTerms.isEmpty())emptyList() else pairsBySource.values.asSequence()
            .mapNotNull{pair->
                val overlap=ContextPolicy.conceptTokens(pair.first.text).count{it in queryTerms}
                if(overlap==0)null else pair to overlap
            }.sortedWith(compareByDescending<Pair<Pair<Message,Message>,Int>>{it.second}
                .thenByDescending{it.first.first.at}.thenBy{it.first.first.id})
            .take(turnLimit).map{listOf(it.first.first,it.first.second)}.toList()
        val directPairs=(associatedPairs+lexicalPairs).distinctBy{it.first().id}
        val attributedDirect=mutableListOf<Message>()
        for(pair in directPairs){
            val missing=pair.filterNot{row->row.id in historyIds||attributedSemantic.any{it.id==row.id}||
                attributedGraph.any{it.id==row.id}||attributedDirect.any{it.id==row.id}}
            if(missing.isEmpty())continue
            val tagged=missing.map{row->attributed(row,DIRECT_SOURCE_MARKER)}
            val required=tagged.sumOf{it.text.length}
            if(turnLimit<=24&&tagged.any{it.text.length>30_000})continue
            if(required<=remaining&&history.size+attributedSemantic.size+attributedGraph.size+attributedDirect.size+tagged.size<=turnLimit){
                attributedDirect+=tagged
                remaining-=required
            }
        }
        // Deterministic chronology beside semantic recall: the earliest retained exchange and the most recent
        // exchange from an earlier session are always candidates. This is data, not a trigger, so "first" and
        // "last" questions need no phrase detection, no tool call and no extra provider request. The same
        // eligibility, privacy and supersession filters as every other recalled turn already applied above.
        val activeIds=messages.mapTo(HashSet()){it.id}
        val chronology=pairsBySource.values.sortedBy{it.first.at}
        val attributedAnchors=mutableListOf<Message>()
        for(pair in listOfNotNull(chronology.firstOrNull(),chronology.lastOrNull{it.first.id !in activeIds}).distinctBy{it.first.id}){
            val missing=listOf(pair.first,pair.second).filterNot{row->row.id in historyIds||attributedSemantic.any{it.id==row.id}||
                attributedGraph.any{it.id==row.id}||attributedDirect.any{it.id==row.id}||attributedAnchors.any{it.id==row.id}}
            if(missing.isEmpty())continue
            val tagged=missing.map{row->attributed(row.copy(text=row.text.take(ANCHOR_TEXT_LIMIT)),ARCHIVE_ANCHOR_MARKER)}
            val required=tagged.sumOf{it.text.length}
            if(required<=remaining&&history.size+attributedSemantic.size+attributedGraph.size+attributedDirect.size+attributedAnchors.size+tagged.size<=turnLimit){
                attributedAnchors+=tagged
                remaining-=required
            }
        }
        // Resolve associations from ORIGINAL eligible user rows, not the
        // attributed transport text or assistant-generated claims.
        val recalledIds=(attributedSemantic+attributedGraph+attributedDirect).map{it.id}.toSet()
        val sourceRows=pairsBySource.values.map{it.first}.filter{it.id in recalledIds}
        val directTopics=ContextPolicy.semanticFactTopics(memoryNotes,sourceRows,factStamps)
        val relatedTopics=(memoryTopics+directTopics).distinct()
        // A nearby complete exchange can supply the original antecedent for a
        // pronoun or a later update. Preserve context, never infer an entity or
        // write a new fact from adjacency. Known session boundaries are mandatory.
        val combinedRows=(history+attributedSemantic+attributedGraph+attributedDirect+attributedAnchors).distinctBy{it.id}.toMutableList()
        if(semanticSessionStarts.isNotEmpty()&&remaining>0&&combinedRows.size<turnLimit){
            val present=combinedRows.map{it.id}.toMutableSet()
            val anchors=(semanticPairs+graphPairs+directPairs).filter{it.first().id in present}
                .map{it.first().id}.distinct()
            val neighbors=adjacentOwnerPairs(semanticMessages,semanticSessionStarts,pairsBySource.values,anchors)
            for(pair in neighbors){
                val missing=listOf(pair.first,pair.second).filterNot{it.id in present}
                val tagged=missing.map{attributed(it,ADJACENT_SOURCE_MARKER)}
                val required=tagged.sumOf{it.text.length}
                if(turnLimit<=24&&tagged.any{it.text.length>30_000})continue
                if(required<=remaining&&combinedRows.size+tagged.size<=turnLimit){
                    combinedRows.addAll(tagged)
                    present.addAll(tagged.map{it.id})
                    remaining-=required
                }
            }
        }
        val included=combinedRows.mapTo(HashSet()){it.id}
        val spare=ContextPolicy.selectHistory(activeHistory,question,maxHistoryChars,maxHistoryTurns)
        for(row in spare.asReversed()){
            if(row.id !in included && row.text.length<=remaining && combinedRows.size<turnLimit){
                combinedRows.add(row);included.add(row.id);remaining-=row.text.length
            }
        }
        val chronological = semanticMessages.withIndex().associate { it.value.id to it.index }
        val activeOrder=messages.withIndex().associate{it.value.id to it.index}
        val combined=combinedRows.sortedBy{row->chronological[row.id]?:((semanticMessages.size)+(activeOrder[row.id]?:Int.MAX_VALUE/2))}
        RetrievedContext(
            history = combined,
            semanticMatches = semantic,
            selectedMemory = ContextPolicy.selectMemory(memoryNotes,question,semanticTopics=skillTopics,semanticFactTopics=relatedTopics),
            graphMatches = graph,
            memoryTopics=relatedTopics,
            skillTopics=skillTopics
        )
    }

    private fun adjacentOwnerPairs(archive:List<Message>,starts:List<String>,
        eligible:Collection<Pair<Message,Message>>,anchors:List<String>):List<Pair<Message,Message>>{
        val boundaries=starts.toHashSet()
        val position=mutableMapOf<String,Int>()
        val sessions=mutableMapOf<String,String>()
        var session:String?=null
        archive.forEachIndexed{index,row->
            if(row.id in boundaries)session=row.id
            position[row.id]=index
            session?.let{sessions[row.id]=it}
        }
        val pairs=eligible.associateBy{it.first.id}
        return anchors.flatMap{anchor->
            val index=position[anchor]?:return@flatMap emptyList()
            val ownerSession=sessions[anchor]?:return@flatMap emptyList()
            listOf(index-2,index+2).mapNotNull{neighbor->
                val row=archive.getOrNull(neighbor)?:return@mapNotNull null
                pairs[row.id]?.takeIf{pair->
                    sessions[pair.first.id]==ownerSession&&sessions[pair.second.id]==ownerSession
                }
            }
        }.distinctBy{it.first.id}
    }

    data class DocumentRecall(
        val text: String,
        val totalChunks: Int,
        val selectedChunks: Int,
        val elapsedMs: Long
    )

    // E5 has a real 256-token sequence window. Process all query windows
    // rather than throwing away the tail or falling back to the first page.
    internal fun semanticQueryWindows(question:String):List<String>{
        val result=mutableListOf<String>()
        val clauses=question.split(Regex("""\s+(?:dan|and)\s+(?=(?:apa(?:kah)?|siapa(?:kah)?|berapa(?:kah)?|what|who|where|which|how)\b)|(?<=\?)\s+""",RegexOption.IGNORE_CASE))
        for(clause in clauses){
            var start=0
            while(start<clause.length){
                var end=minOf(start+640,clause.length)
                if(end<clause.length){
                    val split=clause.lastIndexOf(' ',end-1)
                    if(split>start+320)end=split+1
                }
                clause.substring(start,end).trim().takeIf{it.isNotBlank()}?.let(result::add)
                start=end
            }
        }
        return result.distinct()
    }

    /** On-demand local E5 ranking for an explicitly attached document. Content is not persisted. */
    suspend fun retrieveDocument(
        question: String,
        documentText: String,
        documentName: String,
        maxChars: Int = 12_000
    ): DocumentRecall = withContext(Dispatchers.IO) {
        val started = System.nanoTime()
        val safeName = documentName.filterNot { Character.isISOControl(it) }.take(120).ifBlank { "Document" }
        val chunks = DocumentTextChunker.chunk(documentText)
        if (chunks.isEmpty()) return@withContext DocumentRecall("", 0, 0, 0)
        val budget = maxChars.coerceIn(1000, 20_000)
        if (question.isBlank() || chunks.size == 1) {
            val selected = chunks.take(1)
            val text = selected.joinToString("\n\n") {
                "[Document source: " + safeName + " · " + it.location + "]\n" + it.text
            }.take(budget)
            return@withContext DocumentRecall(text, chunks.size, selected.size,
                (System.nanoTime() - started) / 1_000_000)
        }
        val queries=semanticQueryWindows(question).map{part->
            ensureActive()
            VectorMath.normalized(embeddingRuntime.embed(part,EmbeddingPurpose.QUERY))
        }
        val ranked = chunks.map { chunk ->
            ensureActive()
            val vector = VectorMath.normalized(embeddingRuntime.embed(chunk.text, EmbeddingPurpose.PASSAGE))
            chunk to queries.maxOf{query->VectorMath.cosineNormalized(query,vector)}
        }.sortedByDescending { it.second }
        val relevant = ranked.filter { it.second >= MIN_DOCUMENT_SIMILARITY }
        val selected = (if (relevant.isEmpty()) ranked.take(1) else relevant.take(MAX_DOCUMENT_RECALL_CHUNKS))
            .sortedBy { it.first.index }.map { it.first }
        val builder = StringBuilder()
        var included = 0
        for (chunk in selected) {
            val section = "[Document source: " + safeName + " · " + chunk.location + " · local semantic match]\n"
            val addition = section + chunk.text + "\n\n"
            if (builder.length + addition.length > budget) continue
            builder.append(addition)
            included++
        }
        DocumentRecall(builder.toString().trim(), chunks.size, included,
            (System.nanoTime() - started) / 1_000_000)
    }

    private fun indexGraphTurn(user: Message, assistant: Message) {
        val store = graphStore ?: return
        val sourceHash = hash(user.id)
        val now = System.currentTimeMillis()
        val turnId = "turn:$sourceHash"
        store.upsertNode(GraphNode(
            id = turnId, kind = "turn", label = "Conversation",
            normalizedLabel = sourceHash, createdAtEpochMs = now
        ))
        extractConcepts(user.text + " " + assistant.text).forEach { concept ->
            // Graph labels are opaque hashes: the relational index must not become a
            // plaintext side channel beside the encrypted canonical conversation archive.
            val conceptHash = hash(concept)
            val conceptId = "concept:$conceptHash"
            store.upsertNode(GraphNode(
                id = conceptId, kind = "concept", label = conceptHash,
                normalizedLabel = conceptHash, createdAtEpochMs = now
            ))
            store.upsertEdge(GraphEdge(
                id = "edge:" + hash("$conceptId:$turnId"),
                sourceNodeId = conceptId, targetNodeId = turnId,
                relation = "mentioned_in", weight = 0.72f,
                sourceRef = sourceHash, createdAtEpochMs = now
            ))
        }
    }

    private fun recallPairs(messages: List<Message>): List<Pair<Message, Message>> =
        NativeEpisodicMemory.completeRecallPairs(messages).filter { (user, assistant) ->
            !NativeSemanticRetrieval.blocksMemory(user.text) && !NativeSemanticRetrieval.blocksMemory(assistant.text)
        }

    private fun retrieveGraphPairs(question: String, pairsBySource: Map<String, Pair<Message, Message>>): List<List<Message>> {
        val store = graphStore ?: return emptyList()
        val traversal = KnowledgeGraphTraversal(store)
        val matches = linkedMapOf<String, MutableSet<String>>()
        for (concept in extractConcepts(question).take(MAX_GRAPH_QUERY_CONCEPTS)) {
            val seed = store.findNodeByNormalizedLabel("concept", hash(concept)) ?: continue
            val neighbors = traversal.traverse(GraphTraversalRequest(
                seedNodeId = seed.id, maxDepth = 1, maxResults = MAX_GRAPH_RESULTS,
                allowedRelations = setOf("mentioned_in")
            ))
            for (neighbor in neighbors) {
                if (neighbor.node.kind != "turn") continue
                val source = neighbor.node.normalizedLabel
                if (neighbor.edge.sourceRef != source || source !in pairsBySource) continue
                matches.getOrPut(source) { linkedSetOf() }.add(concept)
            }
        }
        // More independently matching concepts beat a single incidental term.
        // Recency breaks ties; original IDs make equal timestamps deterministic.
        return matches.entries.sortedWith(
            compareByDescending<Map.Entry<String, MutableSet<String>>> { it.value.size }
                .thenByDescending { pairsBySource.getValue(it.key).first.at }
                .thenBy { it.key }
        ).take(MAX_GRAPH_RESULTS).map { (source, _) ->
            val (user, assistant) = pairsBySource.getValue(source)
            listOf(user, assistant)
        }
    }

    private fun extractConcepts(text: String): List<String> =
        CONCEPT_PATTERN.findAll(text).map { it.value.lowercase(java.util.Locale.ROOT) }
            .filterNot { it in GRAPH_STOP_WORDS }
            .distinct().take(MAX_GRAPH_CONCEPTS).toList()

    private val brainVectors=java.util.concurrent.ConcurrentHashMap<String,FloatArray>()

    /**
     * Semantic product-knowledge selection for the Shared Brain. Section vectors are embedded once
     * (incrementally, so a timeout keeps progress) and cached for the engine lifetime; the query is
     * embedded as QUERY against PASSAGE sections. Returns no ids when E5 is not ready in time, which
     * makes the transport fall back to lexical retrieval instead of omitting knowledge.
     */
    private val brainWarmup=java.util.concurrent.atomic.AtomicBoolean(false)
    private fun brainReady(brain:my.aksara.nativeapp.core.network.AksaraBrain)=brain.sections.all{brainVectors.containsKey(it.id)}

    /** Embeds the Brain sections off the request path; the first turns after start use the core only. */
    private fun warmBrain(context:android.content.Context){
        if(!brainWarmup.compareAndSet(false,true))return
        Thread{
            try{
                val brain=my.aksara.nativeapp.core.network.AksaraBrain.load(context)
                for(section in brain.sections)if(!brainVectors.containsKey(section.id))
                    brainVectors[section.id]=VectorMath.normalized(embeddingRuntime.embed(section.title+"\n"+section.text,EmbeddingPurpose.PASSAGE))
            }catch(_:Throwable){brainWarmup.set(false)}
        }.apply{isDaemon=true;name="aksara-brain-warmup"}.start()
    }

    /**
     * Product knowledge picked by local E5. It never waits on model loading: until the section vectors
     * exist the request carries the core only, and only the short query embedding is on the path.
     */
    suspend fun selectBrainSections(context:android.content.Context,question:String,budgetMs:Long=250L):List<String> =
        kotlinx.coroutines.withTimeoutOrNull(budgetMs){
            withContext(Dispatchers.IO){
                val brain=my.aksara.nativeapp.core.network.AksaraBrain.load(context)
                if(!brainReady(brain)){warmBrain(context);return@withContext emptyList<String>()}
                val q=question.take(600).trim()
                if(q.length<3)return@withContext emptyList<String>()
                val query=VectorMath.normalized(embeddingRuntime.embed(q,EmbeddingPurpose.QUERY))
                val scored=brain.sections.map{it.id to VectorMath.cosineNormalized(query,brainVectors.getValue(it.id))}
                    .sortedByDescending{it.second}
                val best=scored.firstOrNull()?.second?:return@withContext emptyList<String>()
                if(best<BRAIN_MIN_SIMILARITY)emptyList()
                else scored.filter{it.second>=BRAIN_MIN_SIMILARITY&&it.second>=best-BRAIN_MARGIN}.take(4).map{it.first}
            }
        }.orEmpty()

    override fun close() {
        runCatching { embeddingRuntime.close() }
    }

    private fun hash(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    companion object {
        private const val MIN_SEMANTIC_SIMILARITY = 0.62f
        // Product-knowledge selection thresholds. Uncalibrated on device; see PR validation notes.
        private const val BRAIN_MIN_SIMILARITY = 0.80f
        private const val BRAIN_MARGIN = 0.04f
        private const val SEMANTIC_SOURCE_MARKER = "[Memori semantik setempat · arkib perbualan · bukan fakta runtime semasa]"
        private const val ARCHIVE_ANCHOR_MARKER = "[Anchor kronologi arkib setempat · mesej terawal atau terkini yang masih tersimpan · bukan fakta runtime semasa]"
        private const val ANCHOR_TEXT_LIMIT = 800
        private const val GRAPH_SOURCE_MARKER = "[Konteks graf pengetahuan setempat · konsep berkaitan · arkib perbualan]"
        private const val DIRECT_SOURCE_MARKER = "[Konteks sumber pengguna setempat · arkib perbualan · bukan fakta runtime semasa]"
        private const val ADJACENT_SOURCE_MARKER = "[Konteks bersebelahan dalam sesi asal · bukan pengesahan fakta baharu]"
        private const val FICTION_MARKER="[Fiksyen · rekaan, bukan bukti saintifik]"
        private val displayMarkers=listOf(FICTION_MARKER,ARCHIVE_ANCHOR_MARKER,SEMANTIC_SOURCE_MARKER,GRAPH_SOURCE_MARKER,DIRECT_SOURCE_MARKER,ADJACENT_SOURCE_MARKER)
        internal fun echoedContextMarkers(raw:String):List<String>{
            val found=mutableListOf<String>()
            var remaining=raw.trimStart()
            while(true){
                val marker=displayMarkers.firstOrNull{remaining==it||remaining.startsWith(it+"\n")||remaining.startsWith(it+"\r\n")}?:break
                found.add(marker);remaining=remaining.removePrefix(marker).trimStart()
            }
            return found.distinct()
        }
        /** Presentation only: do not expose a possible internal header while its
         * bytes are arriving. A diverging literal prefix is released unchanged.
         * Completed transcripts and provenance remain authoritative. */
        internal fun visibleAssistantText(raw:String,streaming:Boolean=false):String{
            var remaining=raw
            while(true){
                val candidate=remaining.trimStart()
                val marker=displayMarkers.firstOrNull{candidate==it||candidate.startsWith(it+"\n")||candidate.startsWith(it+"\r\n")}
                if(marker!=null){
                    remaining=candidate.removePrefix(marker).trimStart()
                    continue
                }
                if(streaming&&candidate.isNotEmpty()&&displayMarkers.any{it.startsWith(candidate)||candidate==it+"\r"})return ""
                return remaining
            }
        }
        private const val MAX_GRAPH_CONCEPTS = 8
        private const val MAX_GRAPH_QUERY_CONCEPTS = 6
        private const val MAX_GRAPH_RESULTS = 24
        private const val MAX_DOCUMENT_RECALL_CHUNKS = 6
        private const val MIN_DOCUMENT_SIMILARITY = 0.28f
        private val CONCEPT_PATTERN = Regex("""[\p{L}]{5,}""")
        private val GRAPH_STOP_WORDS = setOf(
            "adalah", "antara", "apabila", "bahawa", "belum", "boleh", "dalam",
            "dengan", "untuk", "kerana", "kepada", "daripada", "sebagai", "sudah",
            "tidak", "yang", "this", "that", "there", "their", "about", "would",
            "could", "should", "these", "those", "where", "which", "while", "after",
            "before", "from", "have", "been", "were", "will", "your", "with"
        )
    }
}


internal data class DocumentTextChunk(
    val index: Int,
    val location: String,
    val text: String
)

/** Bounded structural chunking; preserves PDF page markers and Markdown headings. */
internal object DocumentTextChunker {
    private const val CHUNK_CHARS = 1_200
    private const val OVERLAP_CHARS = 160
    private const val MAX_CHUNKS = 80

    fun chunk(input: String): List<DocumentTextChunk> {
        val source = input.replace("\u0000", "").trim()
        if (source.isBlank()) return emptyList()
        val sections = mutableListOf<Pair<String, String>>()
        var location = "Section 1"
        val body = StringBuilder()
        fun flush() {
            val value = body.toString().trim()
            if (value.isNotBlank()) sections += location to value
            body.setLength(0)
        }
        for (line in source.lines()) {
            val page = Regex("^Halaman\\s+(\\d+)\\s*:", RegexOption.IGNORE_CASE).find(line.trim())
            val heading = Regex("^#{1,3}\\s+(.+)$").find(line.trim())
            if (page != null || heading != null) {
                flush()
                location = if (page != null) "Page " + page.groupValues[1]
                    else heading?.groupValues?.get(1)?.trim()?.take(100) ?: location
            }
            body.append(line).append('\n')
        }
        flush()
        val chunks = mutableListOf<DocumentTextChunk>()
        for ((section, text) in sections) {
            var start = 0
            while (start < text.length && chunks.size < MAX_CHUNKS) {
                val end = minOf(text.length, start + CHUNK_CHARS)
                val value = text.substring(start, end).trim()
                if (value.isNotBlank()) chunks += DocumentTextChunk(chunks.size, section, value)
                if (end >= text.length) break
                start = (end - OVERLAP_CHARS).coerceAtLeast(start + 1)
            }
            if (chunks.size >= MAX_CHUNKS) break
        }
        return chunks
    }
}
