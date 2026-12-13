package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.PersonalGoal

/** Explicit, read-only goal projection. Never sends the owner's records to a provider. */
internal object SaraGoalQuery {
    const val MODEL="sara-local-goals-v1"
    private fun normalized(text:String)=text.trim().trimEnd('?','!','.').trim().lowercase(java.util.Locale.ROOT)
    private val english=setOf("show my goals","what are my goals","list my goals","my goal progress")
    private val malay=setOf("/goals","matlamat saya","senaraikan matlamat saya","status matlamat saya","kemajuan matlamat saya","matlamat aku","status matlamat aku")
    fun matches(text:String)=normalized(text) in english || normalized(text) in malay
    fun render(text:String,enabled:Boolean,goals:List<PersonalGoal>):String {
        val en=normalized(text) in english
        if(!enabled)return if(en)"Your local goals are unavailable while memory is disabled or unreadable." else "Matlamat setempat awak tidak tersedia apabila memori dimatikan atau tidak dapat dibaca."
        if(goals.isEmpty())return if(en)"You haven't saved any goals yet. You can add one in Sara Home." else "Awak belum menyimpan matlamat. Awak boleh menambahnya di Sara Home."
        return buildString {
            append(if(en)"Your saved goals:" else "Matlamat yang awak simpan:")
            goals.forEachIndexed { index,goal ->
                append("\n").append(index+1).append(". ").append(goal.title.replace('\n',' ').replace('\r',' ')).append(" · ").append(goal.progress).append("%")
                if(goal.reviewDate.isNotBlank())append(if(en)" · Review: " else " · Semak: ").append(goal.reviewDate)
                if(goal.completedAt!=null&&goal.evidence.isNotBlank())append(if(en)" · Completion recorded by you" else " · Penyiapan direkodkan oleh awak")
            }
            append(if(en)"\nThis is your recorded progress, not independently verified task completion." else "\nIni kemajuan yang awak rekodkan, bukan pengesahan bebas bahawa tugasan telah selesai.")
        }
    }
}
