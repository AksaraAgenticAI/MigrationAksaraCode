package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.Message
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Retrieve from the existing encrypted archive. No parallel database or implicit cloud disclosure. */
internal object NativeEpisodicMemory {
    data class Request(val topic:String,val cloud:Boolean)
    data class Hit(val at:Long,val user:String,val answer:String,val score:Int)
    fun request(question:String):Request?{
        val q=LiveExecutionIntent.memoryQuestion(question).trim()
        val prefix=when{
            q.startsWith("ingat sesi lama:",true)->"ingat sesi lama:"
            q.startsWith("rujuk sesi lama:",true)->"rujuk sesi lama:"
            else->return null
        }
        return Request(q.substringAfter(':').trim().take(300),prefix.startsWith("rujuk"))
    }
    private val localModels=setOf("native-system-bridge-v6","native-episodic-v1","native-ecosystem-v1","native-agent","native-benchmark-report","native-skill-transfer","native-experience-replay","adaptive-reflection-v2","adaptive-learning-v1","native-skill-registry-v9","native-identity-v2","project-registry-v8")
    // Provider attribution is authoritative even when a new local model ID is introduced.
    // Keep the legacy model list for older archives without provider metadata.
    private fun localResult(row:Message)=row.provider=="aksara_local"||row.model in localModels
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
                val q=m.text.trim().lowercase(java.util.Locale.ROOT)
                identityTurn=publicIdentity(m,rows.getOrNull(index+1))
                localTurn=rows.getOrNull(index+1)?.let{it.role=="assistant"&&localResult(it)&&!identityTurn}==true||Regex("^/umum(?:\\s+|$)",RegexOption.IGNORE_CASE).containsMatchIn(q)||request(q)!=null||q.startsWith("diagnostik linux:")||q in setOf("status linux","status peranti","status workspace")
                !localTurn
            }else if(m.role=="assistant"){
                !localTurn&&(!localResult(m)||identityTurn&&m.model=="native-identity-v2")
            }else false
        }
    }
    fun retrieve(archive:List<Message>,starts:List<String>,exclude:Set<String>,topic:String):List<Hit>{
        val target=ContextPolicy.conceptTokens(topic)
        if(target.isEmpty())return emptyList()
        return groupSessions(archive,starts).takeLast(40).filter{session->session.messages.none{it.id in exclude}}
            .flatMap{session->
                val rows=cloudHistory(session.messages).filter{!it.incomplete&&it.text.isNotBlank()}.takeLast(100)
                rows.mapIndexedNotNull{i,row->
                    if(row.role!="user"||request(row.text)!=null)return@mapIndexedNotNull null
                    val next=rows.getOrNull(i+1)?.takeIf{it.role=="assistant"}?:return@mapIndexedNotNull null
                    if(next.model=="native-episodic-v1")return@mapIndexedNotNull null
                    val overlap=ContextPolicy.conceptTokens(row.text).count{it in target}
                    if(overlap==0)return@mapIndexedNotNull null
                    Hit(row.at,row.text.take(500),next.text.take(900),overlap*4+ContextPolicy.conceptTokens(next.text).count{it in target})
                }
            }.sortedWith(compareByDescending<Hit>{it.score}.thenByDescending{it.at}).distinctBy{it.user}.take(3)
    }
    private fun stamp(at:Long):String=runCatching{
        Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
    }.getOrDefault("Tarikh tidak tersedia")
    fun render(hits:List<Hit>):String=if(hits.isEmpty())"Tiada perbualan lama yang sepadan. Aku tidak akan mereka ingatan." else
        hits.joinToString("\n\n"){h->"**"+stamp(h.at)+"**\nPengguna: "+h.user+"\nAksara: "+h.answer}+"\n\nPetikan daripada arkib setempat; bukan fakta yang disahkan semula."
    fun context(hits:List<Hit>):String=("[Arkib sejarah; bukan status runtime semasa. Distro, pakej dan keadaan sistem boleh berubah.]\n\n"+hits.joinToString("\n\n"){h->stamp(h.at)+"\nPengguna: "+h.user+"\nAksara: "+h.answer}).take(4500)
}
