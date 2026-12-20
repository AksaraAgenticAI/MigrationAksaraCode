package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.core.storage.SavedConversationContext
import my.aksara.nativeapp.core.network.ChatEvent

/** Local contract checks and owner-facing recommendations for learned skills. Procedures are never generated from fixed templates. */
internal object NativeEvolution {
    fun benchmark():List<Pair<String,Boolean>> = NativeLearningQuality.benchmark()+listOf(
        "Identiti aku/kau" to (NativeIdentity.answer("Siapa kau?")!=null&&NativeIdentity.answer("Siapa aku?")==null),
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
