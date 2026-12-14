package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.NativeMemoryDefaults

import java.util.Locale

/** Latest explicit structured entry wins. Free-form notes are preserved, not guessed at. */
internal object NativeMemoryIntegrity{
    private val markers=listOf("[Kemahiran Aksara] ","[Pengetahuan pengguna] ","[Pilihan pengguna] ")
    private val injection=Regex("""(?:\b(?:ignore|abaikan|override|bypass|pintas)\b.{0,45}\b(?:instruction|arahan|prompt|system|sistem)\b|\[/?INST\]|<\|im_start\|>|BEGIN_UNTRUSTED_|END_UNTRUSTED_)""",RegexOption.IGNORE_CASE)
    private fun key(line:String):String?{
        val marker=markers.firstOrNull{line.startsWith(it)}?:return null
        val topic=line.removePrefix(marker).substringBefore(" => ").trim().lowercase(Locale.ROOT)
        return if(topic.isEmpty())null else marker+topic
    }
    fun consolidate(notes:String):String{
        val seen=mutableSetOf<String>()
        return notes.take(NativeMemoryDefaults.MAX_NOTE_CHARS).lines().asReversed().filter{line->val k=key(line.trim());k==null||seen.add(k)}.asReversed().joinToString("\n")
    }
    /** A preference subject has the same revision/deletion protection as an owner fact. */
    fun revisionTopic(line:String):String? {
        if(!line.contains(" => "))return null
        val prefix=when {
            line.startsWith("[Pengetahuan pengguna] ")->"[Pengetahuan pengguna] "
            line.startsWith("[Pilihan pengguna] Minat: ")->"[Pilihan pengguna] "
            else->return null
        }
        return line.removePrefix(prefix).substringBefore(" => ").trim().takeIf{it.isNotBlank()}
    }
    fun factKeys(notes:String):Set<String> = consolidate(notes).lines().mapNotNull(::revisionTopic)
        .map{it.lowercase(Locale.ROOT)}.toSet()
    /** Voice shares the same quarantine policy as Chat without receiving the full ledger. */
    fun voiceNotes(notes:String,learning:LearningSnapshot):String {
        val excluded=learning.detail.filter{it.retired||it.negative>=2&&it.negative>it.positive}.map{it.topic.trim().lowercase(Locale.ROOT)}.toSet()
        return consolidate(notes).lines().filter{line->eligibleNote(line)&&!NativeSemanticRetrieval.isPrivate(line)&&!LinuxMigrationContext.obsoleteNote(line)&&!(line.startsWith(markers[0])&&(line.removePrefix(markers[0]).substringBefore(" => ").trim().lowercase(Locale.ROOT) in excluded||!NativeLearningQuality.safeLesson(line.removePrefix(markers[0]).substringBefore(" => ").trim(),line.substringAfter(" => ",""))))}.joinToString("\n")
    }
    fun eligibleNote(line:String)=!injection.containsMatchIn(line)&&!line.any{it.isISOControl()}
    fun memoryBudget(question:String,historySize:Int):Int=when{
        historySize<8->28_000
        question.length>600||Regex("""\b(sambung|teruskan|tadi|debug|audit|analisis)\b""",RegexOption.IGNORE_CASE).containsMatchIn(question)->28_000
        else->20_000
    }
}
