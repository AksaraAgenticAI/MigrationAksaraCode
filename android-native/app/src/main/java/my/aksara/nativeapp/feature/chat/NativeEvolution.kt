package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.core.storage.SavedConversationContext
import my.aksara.nativeapp.core.network.NativeCognitivePlan
import my.aksara.nativeapp.core.network.ChatEvent

/** Hermes-inspired experience → candidate → contract checks → owner promotion → retrieval.
 * Candidates are inert text, never executable tools or trusted instructions. */
internal object NativeEvolution {
    private val templates=mapOf(
        "coding" to ("debugging" to "Asingkan simptom, bina kes minimum, semak log dan uji regresi sebelum mengubah versi stabil."),
        "math" to ("matematik" to "Nyatakan andaian dan unit, kira secara berperingkat dan semak hasil menggunakan kaedah kedua."),
        "science" to ("sains" to "Bezakan pemerhatian, hipotesis dan teori; nyatakan bukti serta batas pengukuran."),
        "literature" to ("sastera" to "Kekalkan suara penulis, semak diksi dan ritma, kemudian bezakan tafsiran daripada petikan karya."),
        "philosophy" to ("falsafah" to "Takrifkan istilah, asingkan premis dan kesimpulan, kemudian uji bantahan yang relevan.")
    )
    fun candidate(question:String,previous:List<Message>,event:ChatEvent.Done):String?{
        if(question.length !in 8..1200||event.reply.length !in 60..4500||NativeSemanticRetrieval.isPrivate(question)||NativeSemanticRetrieval.isPrivate(event.reply))return null
        if(event.nativeAudit["Format audit"]?.let{it!="No detected issue"}==true)return null
        val domain=NativeCognitivePlan.domain(NativeCognitivePlan.normalizeIntent(question))
        val pair=templates[domain]?:return null
        val repeated=NativeEpisodicMemory.cloudHistory(previous).takeLast(30).count{!it.incomplete&&it.role=="user"&&NativeCognitivePlan.domain(it.text)==domain}
        if(repeated<2)return null
        if(!NativeLearningQuality.safeLesson(pair.first,pair.second))return null
        return pair.first+" => "+pair.second
    }
    fun cultivate(s:SavedConversationContext,question:String,previous:List<Message>,event:ChatEvent.Done):SavedConversationContext{
        if(!s.memoryEnabled||s.adaptiveDrafts.size>=12)return s
        val draft=candidate(question,previous,event)?:return s
        val topic=draft.substringBefore(" => ")
        if(s.learning.skills.any{it.topic.equals(topic,true)})return s
        val checks=NativeLearningQuality.checks(topic,draft.substringAfter(" => "))
        if(checks.any{!it.second})return s
        val next=AksaraReflection.record(s,AksaraReflection.Audit("Draf prosedur berulang · kontrak setempat lulus",draft))
        if(next.adaptiveDrafts==s.adaptiveDrafts)return s
        return next.copy(learning=next.learning.copy(skillChecks=next.learning.skillChecks+checks.size,skillPasses=next.learning.skillPasses+checks.size,events=(next.learning.events+"evolution-candidate: $topic").takeLast(60)))
    }
    fun benchmark():List<Pair<String,Boolean>> = NativeLearningQuality.benchmark()+listOf(
        "Identiti aku/kau" to (NativeIdentity.answer("Siapa kau?")!=null&&NativeIdentity.answer("Siapa aku?")==null),
        "Bahasa singkatan" to (NativeCognitivePlan.normalizeIntent("cane")=="macam mana"),
        "Format tiga ayat" to (NativeCognitivePlan.format("tepat 3 ayat")=="three_sentences"),
        "Domain Kotlin" to (NativeCognitivePlan.domain("Kotlin coroutine")=="coding"),
        "Rujukan episodik setempat" to (NativeEpisodicMemory.request("ingat sesi lama: Kotlin")?.cloud==false),
        "Rujukan episodik eksplisit" to (NativeEpisodicMemory.request("rujuk sesi lama: Kotlin")?.cloud==true)
    )
    fun recommendations(m:LearningSnapshot):List<String> = buildList{
        if(m.drafts>0)add("Uji dan luluskan "+m.drafts+" draf yang menunggu.")
        m.detail.filter{!it.retired&&(it.negative>it.positive||it.stale)}.take(5).forEach{add("Semak atau undur kemahiran "+it.topic+" · v"+it.revision)}
        if(m.samples.count{it.gap}>=2)add("Ulang ujian sumber: beberapa sampel mempunyai jurang bukti.")
        if(m.samples.count{it.failed}>=2)add("Semak diagnostik provider dan sambungan sebelum menilai kognitif.")
        if(m.reviews==0)add("Belum cukup pengalaman; gunakan Aksara untuk tugasan sebenar.")
        if(isEmpty())add("Tiada keutamaan dikesan daripada sampel terhad ini.")
    }
}
