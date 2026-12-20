package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.core.storage.FactStamp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Retrieve from the existing encrypted archive. No parallel database or implicit cloud disclosure. */
internal object NativeEpisodicMemory {
    data class Request(val topic:String,val cloud:Boolean)
    data class Hit(val at:Long,val user:String,val answer:String,val score:Int)
    fun request(question:String,newSession:Boolean=false):Request?{
        val q=LiveExecutionIntent.memoryQuestion(question).trim()
        val prefix=when{
            q.startsWith("ingat sesi lama:",true)->"ingat sesi lama:"
            q.startsWith("rujuk sesi lama:",true)->"rujuk sesi lama:"
            else->{
                // Natural, explicitly historical recall remains local, just like "ingat sesi lama".
                // No cloud disclosure is implied by asking about a prior chat.
                val match=Regex("""^(?:apa|apakah|what is|what was)\s+(.{3,120}?)\s+(?:yang\s+(?:aku|saya)\s+(?:minta\s+kau\s+ingat|berikan|sebut|beritahu)\s+(?:dalam\s+)?(?:perbualan|sesi|chat)\s+(?:sebelum ini|sebelum ni|terdahulu|lepas)|(?:i told you|i asked you to remember) in (?:a |the )?(?:previous|earlier) (?:chat|conversation|session))[?.! ]*$""",RegexOption.IGNORE_CASE).matchEntire(q)
                if(match!=null)return Request(match.groupValues[1].trim(),false)
                val topic=Regex("""^(?:ingat(?:\s+lagi|\s+semula)?|recall|remember)\s+(?:apa\s+yang\s+)?(?:kita\s+(?:bincang(?:kan)?|sembang|discussed)\s+(?:tentang\s+|pasal\s+|about\s+)?)?(.{3,120}?)\s+(?:dalam\s+)?(?:sesi|chat|perbualan|conversation)\s+(?:lepas|lama|sebelum ini|sebelum ni|terdahulu|ago|before)[?.! ]*$""",RegexOption.IGNORE_CASE).matchEntire(q)
                if(topic!=null)return Request(topic.groupValues[1].trim(),false)
                val discussion=Regex("""^(?:apa|apakah)\s+yang\s+kita\s+(?:bincang(?:kan)?|sembang|sebut)\s+(?:tentang|pasal|mengenai)\s+(.{3,120}?)\s+(?:dalam\s+)?(?:sesi|chat|perbualan)\s+(?:lepas|lama|sebelum ini|sebelum ni|terdahulu)[?.! ]*$""",RegexOption.IGNORE_CASE).matchEntire(q)
                if(discussion!=null)return Request(discussion.groupValues[1].trim(),false)
                if(!newSession)return null
                val implicit=Regex("""^(?:apa|apakah)\s+(.{3,120}?)\s+yang\s+(?:aku|saya)\s+(?:minta\s+kau\s+ingat|berikan|sebut|beritahu)\s+tadi[?.! ]*$""",RegexOption.IGNORE_CASE).matchEntire(q)
                return implicit?.groupValues?.get(1)?.trim()?.let{Request(it,false)}
            }
        }
        return Request(q.substringAfter(':').trim().take(300),prefix.startsWith("rujuk"))
    }

    /** Opportunistic local-only recall when a normal owner question has no
     * relevant saved fact or active turn. Never changes explicit route parsing. */
    fun implicitRequest(question:String):Request? {
        val q=question.trim()
        if(q.length !in 6..400||q.startsWith("/")||NativeSemanticRetrieval.blocksMemory(q))return null
        val owner=Regex("""\b(?:aku|saya|my|mine|i|kita|we|our)\b""",RegexOption.IGNORE_CASE)
        val asking=Regex("""^(?:apa(?:kah)?|siapa(?:kah)?|berapa(?:kah)?|mana|bila|what|who|where|when|which|how many|ingat|remember)\b""",RegexOption.IGNORE_CASE)
        if(!owner.containsMatchIn(q)||(!asking.containsMatchIn(q)&&!q.endsWith("?")))return null
        val target=implicitTokens(q)
        return if(target.isEmpty())null else Request(target.joinToString(" "),false)
    }

    fun implicitTokens(question:String):Set<String> = ContextPolicy.conceptTokens(question).filterNot{
        it in setOf("apakah","berapa","siapa","what","which","where","when","mine","ingat","remember","kita","our","nama","name","many","was","were","the","does","did","tadi","dulu","sebelum","last","earlier","tell","told","about","sebut","beritahu","know","sesi","session","chat")
    }.toSet()

    enum class ArchiveBoundary { FIRST, LAST }

    private val archiveBoundaryMs = Regex("""^(?:apa|apakah|ingat semula)\s+(?:mesej|soalan|pesanan)\s+(pertama|terawal|terakhir|terkini)(?:\s+(?:aku|saya|ku))?\s+(?:dalam\s+(?:semua sesi|semua chat|seluruh arkib|seluruh sejarah)|(?:di|dalam|sejak mula guna) (?:aplikasi aksara|aksara app|app aksara)|merentas sesi|sejak mula)$""", RegexOption.IGNORE_CASE)
    private val archiveBoundaryEn = Regex("""^what (?:was|is) my (first|earliest|last|latest) (?:message|question) (?:across (?:all )?(?:sessions|chats|conversations)|in (?:my )?(?:entire|full) (?:chat )?history)$""", RegexOption.IGNORE_CASE)
    private val firstBoundaryTerms = setOf("pertama", "terawal", "first", "earliest")
    private val localStatusQuestions = setOf("status linux", "status peranti", "status workspace")
    private val publicOnlyPrefix = Regex("^/umum(?:\\s+|$)", RegexOption.IGNORE_CASE)

    /** Explicit whole-history scope only. Unqualified first/last remains session-local. */
    fun archiveBoundary(question: String): ArchiveBoundary? {
        val q = question.trim().trimEnd('?', '.', '!').trim()
        val term = (archiveBoundaryMs.matchEntire(q) ?: archiveBoundaryEn.matchEntire(q))?.groupValues?.get(1)
            ?.lowercase(java.util.Locale.ROOT) ?: return null
        return if (term in firstBoundaryTerms) ArchiveBoundary.FIRST else ArchiveBoundary.LAST
    }

    /** Exact text from the retained canonical archive, never model-generated or uploaded. */
    fun recallArchiveBoundary(
        archive: List<Message>, previous: List<Message>, exclude: Set<String>,
        boundary: ArchiveBoundary
    ): String {
        val rows = mergeSessionArchive(archive, previous).filter {
            it.id !in exclude && it.role == "user" && !it.incomplete && it.text.isNotBlank()
        }
        val match = when (boundary) {
            ArchiveBoundary.FIRST -> rows.minByOrNull { it.at }
            ArchiveBoundary.LAST -> rows.asReversed().maxByOrNull { it.at }
        } ?: return "Tiada mesej pengguna terdahulu yang masih tersimpan dalam arkib setempat."
        val label = if (boundary == ArchiveBoundary.FIRST) "Mesej pengguna terawal yang masih tersimpan"
            else "Mesej pengguna terakhir yang masih tersimpan"
        return "$label (" + stamp(match.at) + "):\n\n" + match.text
    }

    /** Preserve original adjacency before filtering, so an orphan answer cannot be attached
     * to an earlier user after incomplete or local-only rows have been removed. */
    internal fun completeRecallPairs(rows: List<Message>): List<Pair<Message, Message>> =
        rows.zipWithNext().mapNotNull { (user, answer) ->
            if (user.role != "user" || answer.role != "assistant" ||
                user.incomplete || answer.incomplete || user.text.isBlank() || answer.text.isBlank() ||
                cloudHistory(listOf(user, answer)).size != 2) null else user to answer
        }

    private val localModels=setOf("native-system-bridge-v6","native-episodic-v1","native-archive-boundary-v1","native-profile-recall-v1","native-profile-capture-v1","native-ecosystem-v1","native-agent","native-benchmark-report","native-skill-transfer","native-experience-replay","adaptive-reflection-v2","adaptive-learning-v1","native-skill-registry-v9","native-identity-v2","project-registry-v8")
    // Provider attribution is authoritative even when a new local model ID is introduced.
    // Keep the legacy model list for older archives without provider metadata.
    private fun localResult(row:Message)=row.provider=="aksara_local"||row.model in localModels||McpChatTools.privateHistoryRow(row)
    // Only a verifiable, static public identity exchange may cross the local boundary.
    // Unknown local models, device observations, recalled messages and workspace data remain excluded.
    private fun publicIdentity(user:Message,answer:Message?):Boolean =
        answer?.role=="assistant"&&answer.model=="native-identity-v2"&&!answer.incomplete&&
            NativeIdentity.answer(user.text)?.let{it==answer.text}==true
    /** Remove recalled excerpts and local device diagnostics before later cloud/voice context. */
    fun cloudHistory(rows:List<Message>):List<Message>{
        var localTurn=false
        var identityTurn=false
        return rows.filterIndexed{index,m->
            if(m.role=="user"){
                val q=SaraPersonalAssistant.request(m.text).trim().lowercase(java.util.Locale.ROOT)
                identityTurn=publicIdentity(m,rows.getOrNull(index+1))
                localTurn=rows.getOrNull(index+1)?.let{it.role=="assistant"&&localResult(it)&&!identityTurn}==true||publicOnlyPrefix.containsMatchIn(q)||LocalChatRoute.localUser(m)||McpChatTools.privateHistoryRow(m)||request(q)!=null||archiveBoundary(q)!=null||AksaraMemoryProfile.isExplicitRecall(q)||AksaraMemoryProfile.isSavedFactRecall(q)||AksaraMemoryProfile.isExplicitSave(q)||AdaptiveDiagnosticIntent.matches(q)||q.startsWith("diagnostik linux:")||q in localStatusQuestions
                !localTurn
            }else if(m.role=="assistant"){
                !localTurn&&(!localResult(m)||identityTurn&&m.model=="native-identity-v2")
            }else false
        }
    }
    /**
     * Search retained sessions, not only the latest 40 sessions/100 messages.
     * Keep a bounded shortlist in memory; no extra persistent index or network.
     * The caller checks cancellation between candidates during long local scans.
     */
    fun retrieve(archive:List<Message>,starts:List<String>,exclude:Set<String>,topic:String,
                 cloud:Boolean=false,limit:Int=3,checkCancelled:()->Unit={},
                 factStamps:List<FactStamp> = emptyList()):List<Hit>{
        val target=ContextPolicy.conceptTokens(topic)
        if(target.isEmpty())return emptyList()
        val rank=compareByDescending<Hit>{it.score}.thenByDescending{it.at}
        val best=mutableListOf<Hit>()
        val currentIds=if(factStamps.isEmpty())null else
            ContextPolicy.withoutSupersededPairs(archive,factStamps).map{it.id}.toSet()
        for(session in groupSessions(archive,starts)){
            checkCancelled()
            if(session.messages.any{it.id in exclude})continue
            for((row,next) in session.messages.asSequence().zipWithNext()){
                checkCancelled()
                if(row.role!="user"||next.role!="assistant"||row.incomplete||next.incomplete||
                    row.text.isBlank()||next.text.isBlank())continue
                if(currentIds!=null&&(row.id !in currentIds||next.id !in currentIds))continue
                // Cloud excerpts still require a match in the owner's question. Explicit
                // local searches can also find a term first introduced in the reply.
                val overlap=ContextPolicy.conceptTokens(row.text).count{it in target}
                if(cloud && overlap==0)continue
                val answerOverlap=ContextPolicy.conceptTokens(next.text).count{it in target}
                if(overlap==0 && answerOverlap==0)continue
                if(cloudHistory(listOf(row,next)).size!=2)continue
                if(cloud&&(NativeSemanticRetrieval.blocksMemory(row.text)||NativeSemanticRetrieval.blocksMemory(next.text)))continue
                val hit=Hit(row.at,row.text.take(500),next.text.take(900),
                    overlap*4+answerOverlap)
                val duplicate=best.indexOfFirst{it.user==hit.user}
                if(duplicate>=0){
                    if(rank.compare(hit,best[duplicate])>=0)continue
                    best.removeAt(duplicate)
                }
                best.add(hit)
                best.sortWith(rank)
                if(best.size>limit.coerceIn(1,8))best.removeAt(best.lastIndex)
            }
        }
        return best
    }
    /** One nearest-neighbour result from the encrypted derived index: the SHA-256 of the user
     * message id (the index never stores ids or text) and its cosine similarity to the topic. */
    data class SemanticMatch(val sourceIdHash:String,val similarity:Float)
    internal const val MIN_SEMANTIC_SIMILARITY=0.62f
    internal const val SEMANTIC_CANDIDATES=16

    /** Complete user/assistant turns that may be recalled at all. The canonical archive is the
     * only source: a deleted, superseded, incomplete, private or excluded turn is not a pair here,
     * so no derived index entry can bring it back. */
    private fun eligiblePairs(archive:List<Message>,starts:List<String>,exclude:Set<String>,cloud:Boolean,
                              checkCancelled:()->Unit,factStamps:List<FactStamp>):List<Pair<Message,Message>>{
        val currentIds=if(factStamps.isEmpty())null else
            ContextPolicy.withoutSupersededPairs(archive,factStamps).map{it.id}.toSet()
        val pairs=ArrayList<Pair<Message,Message>>()
        for(session in groupSessions(archive,starts)){
            checkCancelled()
            if(session.messages.any{it.id in exclude})continue
            for((row,next) in session.messages.asSequence().zipWithNext()){
                if(row.role!="user"||next.role!="assistant"||row.incomplete||next.incomplete||
                    row.text.isBlank()||next.text.isBlank())continue
                if(currentIds!=null&&(row.id !in currentIds||next.id !in currentIds))continue
                if(cloudHistory(listOf(row,next)).size!=2)continue
                if(cloud&&(NativeSemanticRetrieval.blocksMemory(row.text)||NativeSemanticRetrieval.blocksMemory(next.text)))continue
                pairs+=row to next
            }
        }
        return pairs
    }

    /**
     * E5-first recall. Candidates come from the semantic index (nearest neighbours of the topic),
     * mapped back onto live archive turns; lexical overlap fills any remaining places and is the
     * whole answer when the index is unavailable, cold, empty or still being built. Nothing here
     * writes, embeds archive text, or sends anything off-device.
     */
    suspend fun ranked(
        archive: List<Message>, starts: List<String>, exclude: Set<String>, request: Request,
        checkCancelled: () -> Unit, factStamps: List<FactStamp> = emptyList(),
        semantic: suspend (topic: String, limit: Int) -> List<SemanticMatch>?
    ): List<Hit> {
        val sensitive = NativeSemanticRetrieval.blocksMemory(request.topic)
        if (request.cloud && sensitive) return emptyList()
        fun lexical() = retrieve(archive, starts, exclude, request.topic, request.cloud, 3, checkCancelled, factStamps)
        if (sensitive) return lexical()
        val matches = try {
            semantic(request.topic, SEMANTIC_CANDIDATES)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } catch (_: LinkageError) {
            null
        }?.filter { it.similarity.isFinite() && it.similarity <= 1f && it.similarity >= MIN_SEMANTIC_SIMILARITY }
        if (matches.isNullOrEmpty()) return lexical()
        val bySource = HashMap<String, Pair<Message, Message>>()
        for (pair in eligiblePairs(archive, starts, exclude, request.cloud, checkCancelled, factStamps))
            bySource[my.aksara.nativeapp.core.storage.VectorMath.sourceHash(pair.first.id)] = pair
        val semanticHits = matches.sortedByDescending { it.similarity }.mapNotNull { match ->
            bySource[match.sourceIdHash]?.let { (user, answer) ->
                Hit(user.at, user.text.take(500), answer.text.take(900), (match.similarity * 100f).toInt())
            }
        }.distinctBy { it.user }
        if (semanticHits.size >= 3) return semanticHits.take(3)
        // Lexical fills only what the (possibly partial) semantic index did not supply.
        return (semanticHits + lexical().filter { l -> semanticHits.none { it.user == l.user } }).take(3)
    }

    private fun stamp(at:Long):String=runCatching{
        Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
    }.getOrDefault("Tarikh tidak tersedia")
    fun render(hits:List<Hit>):String=if(hits.isEmpty())"Tiada perbualan lama yang sepadan. Aku tidak akan mereka ingatan." else
        hits.joinToString("\n\n"){h->"**"+stamp(h.at)+"**\nPengguna: "+h.user+"\nAksara: "+h.answer}+"\n\nPetikan daripada arkib setempat; bukan fakta yang disahkan semula."
    fun context(hits:List<Hit>):String=("[Arkib sejarah; bukan status runtime semasa. Distro, pakej dan keadaan sistem boleh berubah.]\n\n"+hits.joinToString("\n\n"){h->stamp(h.at)+"\nPengguna: "+h.user+"\nAksara: "+h.answer}).take(4500)
}
