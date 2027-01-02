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
        val skillTopics:List<String> = emptyList(),
        /** Notes from earlier answers that are about the question, nearest first. Null when that could not be told. */
        val answerNotes:List<String>? = null,
        val rankingPerformed:Boolean = true
    )

    // The same encrypted vector table and E5 runtime also serve canonical
    // note sources. A namespace prevents note matches crowding archive recall.
    private val canonicalNamespace="mem:"+hash(modelVersion)
    private val meaningNamespace="meaning:"+hash(modelVersion)
    private val subjectNamespace="subject:"+hash(modelVersion)
    private val meaning=MemoryMeaning(embeddingRuntime,{vectorIndex.vector("subject:"+hash(it),subjectNamespace)},
        {question,vector->vectorIndex.upsert("subject:"+hash(question),subjectNamespace,vector)})
    /** The subject of every note that was read, empty when it has none. */
    private val meaningsIndexed=mutableMapOf<String,String>()
    private val canonicalIndexed=mutableSetOf<String>()
    /** Hashes of the note rows on disk, null until read. A note is stored under the digest of its own words, so a
     * readable row of an earlier process is exactly the vector that would be made again. */
    private var canonicalStored:MutableSet<String>?=null
    /** Archive rows that this process wrote or has read back. */
    private val readableRows=mutableSetOf<String>()
    private val dreamingKnowledge by lazy { DreamingKnowledge.Extractor(embeddingRuntime) }
    suspend fun extractDreamingKnowledge(source:DreamingKnowledge.Turn,allowWork:()->Boolean):List<DreamingKnowledge.Entry> =
        withContext(Dispatchers.IO){
            // Without it an idea could not be told from a request, and the message is read only once.
            if(source.asked!=null&&!meaning.prepare(allowWork))throw InterruptedException("Dreaming yielded to foreground work")
            dreamingKnowledge.extract(source,allowWork)+source.asked?.let{DreamingKnowledge.ideas(it,meaning::isIdea)}.orEmpty()
        }
    private val canonicalAssociated=mutableSetOf<String>()
    private data class Neighbor(val id:String,val score:Float)
    private val canonicalNeighbors=mutableMapOf<String,List<Neighbor>>()
    private var idleArchiveFingerprint:String?=null
    private var idleArchivePairs:List<Pair<Message,Message>> = emptyList()
    /** Those of [idleArchivePairs] whose row is on disk and unchanged, but was not read back yet. */
    private var idleArchiveStored:Set<String> = emptySet()
    private var idleArchiveCursor=0
    init {
        require(modelVersion.matches(Regex("[A-Za-z0-9._:-]{1,100}")))
    }

    /** Rebuild derived vectors from eligible user/assistant turns; never persist message text. */
    suspend fun rebuildIndex(messages: List<Message>, memoryEnabled: Boolean,
                             factStamps: List<FactStamp> = emptyList()): Int =
        withContext(Dispatchers.IO) {
            invalidateCanonicalIndex()
            vectorIndex.clear()
            graphStore?.clear()
            if (!memoryEnabled) return@withContext 0
            var indexed = 0
            do {
                val slice = prepareArchiveDreaming(messages, factStamps, "rebuild")
                indexed += slice.indexed
            } while (slice.remaining > 0)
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
                NativeSemanticRetrieval.isPrivate(user.text) ||
                NativeSemanticRetrieval.isPrivate(assistant.text) ||
                NativeEpisodicMemory.request(user.text) != null ||
                NativeEpisodicMemory.cloudHistory(listOf(user, assistant)).size != 2) {
                return@withContext false
            }
            indexTurn(user, assistant)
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

    /** [checked] counts stored rows that were read back instead of embedded: progress as well, but not new work. */
    internal data class DreamingProgress(val indexed:Int,val remaining:Int,val checked:Int=0)

    private fun resetIdleArchive(){
        idleArchiveFingerprint=null
        idleArchivePairs=emptyList()
        idleArchiveStored=emptySet()
        idleArchiveCursor=0
    }

    /** Same archive index as foreground recall; never restart an unchanged
     * archive just because an idle slice exhausted its time budget. */
    suspend fun prepareArchiveDreaming(messages:List<Message>,stamps:List<FactStamp>,
        fingerprint:String,allowWork:()->Boolean={true}):DreamingProgress=withContext(Dispatchers.IO){
        if(!allowWork())return@withContext DreamingProgress(0,1)
        if(idleArchiveFingerprint!=fingerprint){
            resetIdleArchive()
            // The encrypted archive is canonical. Pairs are formed before any filtering, so semantic recall
            // can cross session boundaries without joining a question to an unrelated answer.
            val eligible=ContextPolicy.withoutSupersededPairs(messages,stamps).map{it.id}.toSet()
            idleArchivePairs=missingFromIndex(recallPairs(messages).filter{it.first.id in eligible&&it.second.id in eligible})
            idleArchiveFingerprint=fingerprint
        }
        val started=System.nanoTime()
        var indexed=0
        var checked=0
        while(idleArchiveCursor<idleArchivePairs.size){
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if(indexed+checked>0&&System.nanoTime()-started>1_200_000_000L)break
            val (user,answer)=idleArchivePairs[idleArchiveCursor]
            val source=hash(user.id)
            val stored=source in idleArchiveStored
            // Reading a row back is cheap beside an embedding, and beside asking Android whether there is time for it.
            if((!stored||checked%16==0)&&!allowWork())break
            if(stored&&!vectorIndex.damaged(source,modelVersion))checked++
            else{indexTurn(user,answer);indexed++}
            readableRows+=source
            idleArchiveCursor++
        }
        val remaining=idleArchivePairs.size-idleArchiveCursor
        if(remaining==0)resetIdleArchive()
        DreamingProgress(indexed,remaining,checked)
    }

    /** Digest of exactly what the derived rows of a turn were made from. The random message id keeps it opaque. */
    private fun contentHash(user:Message,answer:Message)=hash("1|"+user.id+"\u0000"+user.text+"\u0000"+answer.text)

    /** The graph is written first: a stored vector therefore proves that the whole turn is indexed. */
    private suspend fun indexTurn(user:Message,answer:Message){
        val source=(user.text.take(1800)+"\n"+answer.text.take(1800)).take(3600)
        val vector=embeddingRuntime.embed(source,EmbeddingPurpose.PASSAGE)
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        indexGraphTurn(user,answer)
        vectorIndex.upsert(user.id,modelVersion,vector,contentHash(user,answer))
    }

    /**
     * Keeps every stored turn that still says the same, removes the ones that changed or are gone, and returns
     * what is left to do. The index outlives the process, so an unchanged history costs no inference at all: its rows
     * are only read back once, because a digest beside a vector does not prove that the vector itself is still usable.
     */
    private fun missingFromIndex(pairs:List<Pair<Message,Message>>):List<Pair<Message,Message>>{
        val stored=vectorIndex.contents(modelVersion)
        vectorIndex.retainModelVersions(setOf(modelVersion,canonicalNamespace,meaningNamespace,subjectNamespace))
        if(stored.isEmpty()){
            readableRows.clear()
            graphStore?.clear()
            return pairs
        }
        val wanted=pairs.associate{(user,answer)->hash(user.id) to contentHash(user,answer)}
        val stale=stored.keys.filter{wanted[it]!=stored[it]}
        if(stale.isNotEmpty()){
            graphStore?.removeNodes(stale.map{TURN_NODE+it})
            vectorIndex.deleteHashes(stale)
            readableRows-=stale.toSet()
        }
        val kept=stored.keys-stale.toSet()
        idleArchiveStored=kept-readableRows
        return pairs.filter{(user,_)->hash(user.id).let{it !in kept||it in idleArchiveStored}}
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

    /** Everything that is known, each with the message it came from: what the owner said and what earlier answers said. */
    private data class Known(val id:String,val ref:String,val text:String,val source:String,val answer:Boolean)
    private fun known(notes:String,sources:Map<String,String>)=MemoryBook.entries(notes).mapNotNull{entry->
        val text=if(entry.dream!=null)entry.text else entry.line.substringAfter("] ")
        val topic=NativeMemoryIntegrity.topicKey(entry.topic)
        if(!NativeMemoryIntegrity.eligibleNote(text)||NativeSemanticRetrieval.blocksMemory(text))null
        else Known("meaning:"+hash(entry.line.takeIf{entry.dream==null}?:(entry.dream!!.source+"\u0000"+text)),MemoryBook.subjectRef(entry),text,
            entry.dream?.source?:sources[topic].orEmpty(),entry.dream!=null)
    }

    /** The meaning of each note, read together with the words it came from. [asked] has those words by message id: the
     * question before an answer, or the owner's own message. [sources] has the message of each owner fact. */
    suspend fun prepareMeanings(notes:String,asked:Map<String,String>,sources:Map<String,String> = emptyMap(),
        allowWork:()->Boolean={true}):DreamingProgress=withContext(Dispatchers.IO){
        val started=System.nanoTime()
        fun time()=allowWork()&&System.nanoTime()-started<1_200_000_000L
        if(!meaning.ready&&!meaning.prepare(::time))return@withContext DreamingProgress(1,1)
        val entries=known(notes,sources)
        val live=entries.associateBy{hash(it.id)}
        meaningsIndexed.keys.retainAll(live.keys)
        val stored=vectorIndex.contents(meaningNamespace).keys
        // A note that was changed or forgotten leaves no vector behind.
        stored.filterNot{it in live}.takeIf{it.isNotEmpty()}?.let(vectorIndex::deleteHashes)
        var indexed=0
        for((row,entry) in live){
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if(row in meaningsIndexed)continue
            if(!time())break
            val vector=(if(row in stored)vectorIndex.vector(entry.id,meaningNamespace) else null)
                ?:meaning.of(entry.text,asked[entry.source].orEmpty()).also{vectorIndex.upsert(entry.id,meaningNamespace,it)}
            meaningsIndexed[row]=meaning.subject(vector)?.id.orEmpty()
            indexed++
        }
        DreamingProgress(indexed,live.keys.count{it !in meaningsIndexed})
    }

    /** What each note is plainly about, by its reference in [MemoryBook]. Null until every note was read; a note that is not
     * plainly about one subject is not in it. */
    fun subjects(notes:String):Map<String,String>?{
        val entries=known(notes,emptyMap())
        if(!meaning.ready||entries.any{hash(it.id) !in meaningsIndexed})return null
        return entries.mapNotNull{entry->meaningsIndexed[hash(entry.id)]?.takeIf{it.isNotEmpty()}?.let{entry.ref to it}}.toMap()
    }

    /** Notes that are close in meaning, each pair once with how close. Nearness is no evidence that one follows from the other. */
    suspend fun close(notes:String):List<Triple<String,String,Float>> {
        val entries=known(notes,emptyMap()).mapNotNull{entry->vectorIndex.vector(entry.id,meaningNamespace)?.let{entry.ref to it}}
        val context=kotlinx.coroutines.currentCoroutineContext()
        return MemoryMeaning.close(entries,subjects(notes).orEmpty()){context.ensureActive()}
    }

    /** Null until the meanings are ready, so that the words alone decide meanwhile. */
    private fun nearAnswerNotes(notes:String,questions:List<FloatArray>):List<String>?{
        if(!meaning.ready||meaningsIndexed.isEmpty())return null
        val entries=known(notes,emptyMap()).filter{it.answer}.associate{hash(it.id) to it.text}
        if(entries.isEmpty())return emptyList()
        val best=HashMap<String,Float>()
        for(question in questions)vectorIndex.search(meaning.of(question),meaningNamespace,meaningsIndexed.size)
            .filter{it.similarity.isFinite()&&it.similarity>=MemoryMeaning.ANSWERS}.forEach{best.merge(it.sourceIdHash,it.similarity,::maxOf)}
        return best.entries.sortedWith(compareByDescending<Map.Entry<String,Float>>{it.value}.thenBy{it.key}).mapNotNull{entries[it.key]}
    }

    // Must be called under the same derived-index mutex as a physical clear.
    internal fun invalidateCanonicalIndex(){
        canonicalIndexed.clear()
        canonicalStored=null
        readableRows.clear()
        canonicalAssociated.clear()
        canonicalNeighbors.clear()
        meaningsIndexed.clear()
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
        val liveRows=live.map(::hash).toSet()
        val stored=canonicalStored?:vectorIndex.contents(canonicalNamespace).keys.toMutableSet().also{canonicalStored=it}
        // A note that was changed or forgotten leaves no vector behind, also one that an earlier process had written.
        val gone=stored-liveRows
        if(gone.isNotEmpty()){vectorIndex.deleteHashes(gone);stored-=gone}
        val removed=canonicalIndexed-live
        if(removed.isNotEmpty()){
            canonicalIndexed-=removed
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
            val row=hash(id)
            if(row in stored&&!vectorIndex.damaged(row,canonicalNamespace)){canonicalIndexed.add(id);continue}
            val vector=embeddingRuntime.embed(line,EmbeddingPurpose.PASSAGE)
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            vectorIndex.upsert(id,canonicalNamespace,vector)
            stored+=row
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
        // Best first. E5 tells which fact fits a question better, not reliably that one does not fit at all: every level
        // that left out half of the facts also lost needed ones. So this orders the facts, and the room for memory decides.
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
        val allowed=memoryEnabled&&!NativeSemanticRetrieval.isPrivate(question)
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
        // Explicit owner revisions outrank older conversational assertions. Keep
        // the archive intact for explicit historical recall, but do not promote a
        // superseded topic into the current inference context.
        val eligibleSemanticIds = ContextPolicy.withoutSupersededPairs(semanticMessages, factStamps)
            .map { it.id }.toSet()
        // A turn whose extracted fact the owner forgot is never promoted back through any derived path.
        val forgottenSources = factStamps.filter { it.forgotten && it.sourceMessageId.isNotBlank() }.mapTo(HashSet()) { it.sourceMessageId }
        val pairsBySource = recallPairs(semanticMessages).filter { it.first.id in eligibleSemanticIds && it.second.id in eligibleSemanticIds && it.first.id !in forgottenSources }
            .associateBy { hash(it.first.id) }
        // Empty or fully excluded history is normal for a fresh chat. No graph,
        // vector or encoder call can recover an eligible source when there are
        // no complete eligible pairs or canonical notes/skills.
        if(pairsBySource.isEmpty()&&canonicalEntries(memoryNotes).isEmpty()&&meaningsIndexed.isEmpty()){
            return@withContext RetrievedContext(ContextPolicy.selectHistory(activeHistory,question,maxHistoryChars,maxHistoryTurns),
                emptyList(),ContextPolicy.selectMemory(memoryNotes,question),rankingPerformed=false)
        }
        val vectors=semanticQueryWindows(question).map{part->
            ensureActive()
            embeddingRuntime.embed(part,EmbeddingPurpose.QUERY)
        }
        // A note is written in full words. A question in short forms is also asked in full, first; nothing that the
        // question as typed finds is lost. The archive keeps the typed words, because its turns were typed the same way.
        val spelled=MalaySlang.spelled(question)
        val noteVectors=if(spelled==question)vectors else semanticQueryWindows(spelled).map{part->
            ensureActive()
            embeddingRuntime.embed(part,EmbeddingPurpose.QUERY)
        }+vectors
        val canonicalMatches=noteVectors.flatMap{canonicalTopics(memoryNotes,it,maxHistoryChars)}.distinct()
        val memoryTopics=canonicalMatches.filterNot{it.startsWith(skillTopicPrefix)}
        val skillTopics=canonicalMatches.filter{it.startsWith(skillTopicPrefix)}.map{it.removePrefix(skillTopicPrefix)}
        val answers=nearAnswerNotes(memoryNotes,noteVectors)
        val matches=vectors.flatMap{vectorIndex.search(it,modelVersion,8)}
            .filter{it.similarity>=MIN_SEMANTIC_SIMILARITY}
            .sortedByDescending{it.similarity}.distinctBy{it.sourceIdHash}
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
            skillTopics=skillTopics,
            answerNotes=answers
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

    /**
     * On-demand local E5 ranking for a document too long to be sent whole. Content is not persisted.
     * As many of the best parts as fit are returned, in the order of the document.
     */
    suspend fun retrieveDocument(
        question: String,
        documentText: String,
        documentName: String,
        maxChars: Int = DocumentTextChunker.WHOLE_CHARS
    ): DocumentRecall = withContext(Dispatchers.IO) {
        val started = System.nanoTime()
        val all = DocumentTextChunker.chunk(documentText)
        fun recall(ranked: List<DocumentTextChunk>) =
            DocumentTextChunker.render(ranked, all.size, documentName, maxChars, (System.nanoTime() - started) / 1_000_000)
        if (question.isBlank() || all.size <= 1) return@withContext recall(all)
        val queries=semanticQueryWindows(question).map{part->
            ensureActive()
            VectorMath.normalized(embeddingRuntime.embed(part,EmbeddingPurpose.QUERY))
        }
        val candidates = DocumentTextChunker.candidates(question, all)
        val ranked = candidates.map { chunk ->
            ensureActive()
            val vector = VectorMath.normalized(embeddingRuntime.embed(chunk.text, EmbeddingPurpose.PASSAGE))
            chunk to queries.maxOf{query->VectorMath.cosineNormalized(query,vector)}
        }.sortedByDescending { it.second }
        // Parts that were never compared fill the room that is left; they were not found irrelevant.
        recall(ranked.filter { it.second >= MIN_DOCUMENT_SIMILARITY }.ifEmpty { ranked.take(1) }.map { it.first } + (all - candidates.toSet()))
    }

    private fun indexGraphTurn(user: Message, assistant: Message) {
        val store = graphStore ?: return
        val sourceHash = hash(user.id)
        val now = System.currentTimeMillis()
        val turnId = TURN_NODE + sourceHash
        store.batch {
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
    }

    private fun recallPairs(messages: List<Message>): List<Pair<Message, Message>> =
        NativeEpisodicMemory.completeRecallPairs(messages).filter { (user, assistant) ->
            !NativeSemanticRetrieval.isPrivate(user.text) && !NativeSemanticRetrieval.isPrivate(assistant.text)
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
     * embedded as QUERY against PASSAGE sections. Returns no ids when E5 is not ready in time;
     * AksaraBrain.select then relies on its lexical ranking instead of omitting knowledge.
     */
    private val brainWarmup=java.util.concurrent.atomic.AtomicBoolean(false)
    private fun brainReady(brain:my.aksara.nativeapp.core.network.AksaraBrain)=brain.sections.all{brainVectors.containsKey(it.id)}

    /** Embeds the Brain sections off the request path; until then selection is lexical. */
    private fun warmBrain(context:android.content.Context){
        if(!brainWarmup.compareAndSet(false,true))return
        Thread{
            try{
                val brain=my.aksara.nativeapp.core.network.AksaraBrain.load(context)
                for(section in brain.sections)if(!brainVectors.containsKey(section.id))
                    brainVectors[section.id]=VectorMath.normalized(embeddingRuntime.embed(section.passage,EmbeddingPurpose.PASSAGE))
            }catch(_:Throwable){brainWarmup.set(false)}
        }.apply{isDaemon=true;name="aksara-brain-warmup"}.start()
    }

    /**
     * Product knowledge picked by local E5. It never waits on model loading: until the section vectors
     * exist it returns nothing, and only the short query embedding is on the path.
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
                leadingSections(scored)
            }
        }.orEmpty()

    override fun close() {
        runCatching { embeddingRuntime.close() }
    }

    private fun hash(value: String): String = VectorMath.sourceHash(value)

    companion object {
        private const val TURN_NODE = "turn:"
        private const val MIN_SEMANTIC_SIMILARITY = 0.62f
        // E5 scores any two short texts between about 0.77 and 0.85, so a fixed level admits everything, also for a
        // greeting. What tells a related section apart is how far it leads the median section for the same question. The
        // sections are the same for everyone, so this level does not move with what a user has saved.
        private const val BRAIN_LEAD = 0.03f
        /** The sections, given best first with their similarity, that a question is about. */
        internal fun leadingSections(scored:List<Pair<String,Float>>):List<String>{
            if(scored.isEmpty())return emptyList()
            val level=maxOf(scored[scored.size/2].second+BRAIN_LEAD,scored.first().second-BRAIN_MARGIN)
            return scored.takeWhile{it.second>=level}.map{it.first}
        }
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

/** Structural chunking of the whole document; preserves PDF page markers and Markdown headings. */
internal object DocumentTextChunker {
    /** The most document text one request carries, as the gateway accepts it. A document within it is sent as it is. */
    const val WHOLE_CHARS = 40_000
    private const val CHUNK_CHARS = 1_200
    private const val OVERLAP_CHARS = 160
    /** Each candidate costs one embedding on the phone while the person waits. */
    private const val MAX_CANDIDATES = 80
    private val pageMarker = Regex("^Halaman\\s+(\\d+)\\s*:", RegexOption.IGNORE_CASE)
    private val headingMarker = Regex("^#{1,3}\\s+(.+)$")
    private val word = Regex("[\\p{L}\\p{N}]{3,}")

    /** The parts worth ranking: those that share words with the question, then parts spread over the whole document. */
    fun candidates(question: String, all: List<DocumentTextChunk>): List<DocumentTextChunk> {
        if (all.size <= MAX_CANDIDATES) return all
        val asked = words(question)
        val matching = all.map { it to words(it.text).count(asked::contains) }.filter { it.second > 0 }
            .sortedByDescending { it.second }.take(MAX_CANDIDATES / 2).map { it.first.index }
        val chosen = matching.toMutableSet()
        val spread = MAX_CANDIDATES - chosen.size
        repeat(spread) { chosen += (it.toLong() * all.size / spread).toInt() }
        return all.filter { it.index in chosen }
    }
    private fun words(text: String) = word.findAll(text.lowercase(java.util.Locale.ROOT)).map { it.value }.toSet()

    /** The best parts first, when no embedding is available on this phone. */
    fun lexical(question: String, documentText: String, documentName: String, maxChars: Int = WHOLE_CHARS): UnifiedContextEngine.DocumentRecall {
        val all = chunk(documentText)
        val asked = words(question)
        return render(all.sortedByDescending { words(it.text).count(asked::contains) }, all.size, documentName, maxChars, 0)
    }

    /** The first of [ranked] that fit in [maxChars], in the order of the document. Says so when parts are missing. */
    fun render(ranked: List<DocumentTextChunk>, total: Int, documentName: String, maxChars: Int, elapsedMs: Long): UnifiedContextEngine.DocumentRecall {
        if (ranked.isEmpty()) return UnifiedContextEngine.DocumentRecall("", 0, 0, 0)
        val name = documentName.filterNot { Character.isISOControl(it) }.take(120).ifBlank { "Document" }
        fun section(chunk: DocumentTextChunk) = "[Document source: " + name + " · " + chunk.location + "]\n" + chunk.text + "\n\n"
        var room = maxChars - NOTE_CHARS
        val chosen = ranked.filter { chunk -> (section(chunk).length <= room).also { if (it) room -= section(chunk).length } }.sortedBy { it.index }
        val note = if (chosen.size < total) "[Excerpts: " + chosen.size + " of " + total + " parts of the document. The other parts are not included.]\n\n" else ""
        return UnifiedContextEngine.DocumentRecall((note + chosen.joinToString("") { section(it) }).trim(), total, chosen.size, elapsedMs)
    }
    private const val NOTE_CHARS = 120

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
            val page = pageMarker.find(line.trim())
            val heading = headingMarker.find(line.trim())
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
            while (start < text.length) {
                val end = minOf(text.length, start + CHUNK_CHARS)
                val value = text.substring(start, end).trim()
                if (value.isNotBlank()) chunks += DocumentTextChunk(chunks.size, section, value)
                if (end >= text.length) break
                start = (end - OVERLAP_CHARS).coerceAtLeast(start + 1)
            }
        }
        return chunks
    }
}
