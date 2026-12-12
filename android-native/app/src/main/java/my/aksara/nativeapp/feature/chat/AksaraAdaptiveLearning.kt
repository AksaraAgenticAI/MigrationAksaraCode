package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.NativeMemoryDefaults

/** Owner-confirmed procedural learning, stored in the existing encrypted opt-in
 * memory. Never learns from assistant output, attachments or retrieved web pages. */
internal object AksaraAdaptiveLearning {
    private const val marker = "[Kemahiran Aksara] "
    data class Result(val reply:String,val notes:String?=null)
    private fun isSkill(line:String)=line.startsWith(marker)
    private fun topic(line:String)=line.removePrefix(marker).substringBefore(" => ").trim()

    fun command(question:String,enabled:Boolean,notes:String):Result? {
        val q=question.trim()
        val teach=q.startsWith("belajar:",ignoreCase=true)||q.startsWith("pembetulan kekal:",ignoreCase=true)
        val list=q.equals("kemahiran tersimpan",ignoreCase=true)
        val forget=q.startsWith("lupakan kemahiran:",ignoreCase=true)
        val clear=q.equals("lupakan semua kemahiran",ignoreCase=true)
        if(!teach&&!list&&!forget&&!clear)return null
        if(!enabled)return Result("Pembelajaran merentas sesi dimatikan. Aktifkan memori peribadi dalam Settings terlebih dahulu.")
        val lines=notes.lines()
        if(list){
            val skills=lines.filter(::isSkill)
            return Result(if(skills.isEmpty())"Belum ada kemahiran tersimpan." else skills.joinToString("\n"){it.removePrefix(marker)})
        }
        if(clear)return Result("Semua kemahiran Aksara dipadam daripada memori setempat.",lines.filterNot(::isSkill).joinToString("\n"))
        if(forget){
            val key=q.substringAfter(':').trim()
            if(key.isBlank())return Result("Nyatakan topik: lupakan kemahiran: topik")
            val next=lines.filterNot{isSkill(it)&&topic(it).equals(key,ignoreCase=true)}
            return if(next.size==lines.size)Result("Tiada kemahiran untuk topik itu.") else Result("Kemahiran untuk topik itu dipadam.",next.joinToString("\n"))
        }
        val raw=q.substringAfter(':').trim()
        val key=raw.substringBefore("=>").trim()
        val lesson=raw.substringAfter("=>","").trim()
        if(key.length !in 2..80||lesson.length !in 3..500||raw.contains('\n')||raw.contains('\r'))
            return Result("Format: belajar: topik => pelajaran (topik 2–80 aksara, pelajaran 3–500 aksara, satu baris).")
        if(!NativeLearningQuality.safeLesson(key,lesson)||!NativeMemoryIntegrity.eligibleNote("$key $lesson"))
            return Result("Kemahiran tidak melepasi penapis keselamatan. Jangan simpan rahsia atau arahan untuk memintas polisi.")
        val previous=lines.filterNot{isSkill(it)&&topic(it).equals(key,ignoreCase=true)}
        val next=(previous.filter{it.isNotBlank()}+("$marker$key => $lesson")).joinToString("\n")
        if(next.length>NativeMemoryDefaults.MAX_NOTE_CHARS||!AksaraContinuousLearning.canRepresentNotes(next))
            return Result("Memori penuh. Padam kemahiran lama sebelum menyimpan yang baharu.")
        return Result("Kemahiran untuk $key disimpan. Aksara boleh menggunakannya sebagai konteks dalam sesi akan datang; pelajaran pengguna bukan fakta yang disahkan secara automatik.",next)
    }
}
