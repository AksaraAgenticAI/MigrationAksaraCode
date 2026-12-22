package my.aksara.nativeapp.feature.chat

/** The answer to an explicit "remember this". It confirms only what was read back from storage. */
internal object OwnerMemoryReply {
    const val MODEL = "native-profile-capture-v1"

    fun text(available: Boolean, failed: Boolean, saved: Boolean, management: Boolean, entries: List<String>): String = when {
        !available -> "Memori tidak tersedia atau dimatikan. Tiada maklumat disimpan."
        failed -> "Aku belum dapat mengesahkan perubahan memori ini. Tiada pengesahan simpanan diberikan. Semak Memory Summary atau cuba semula."
        saved && management -> "Perubahan memori disahkan dalam Memory Summary."
        saved -> "Disimpan dalam memori Aksara:\n" + entries.joinToString("\n") { it.substringAfter("] ").replace(" => ", ": ") } +
            "\nButiran ini disahkan dalam memori setempat."
        else -> "Maklumat ini belum disimpan. Gunakan arahan ingatan yang jelas dan maklumat bukan sensitif; maklumat yang tidak disokong tidak disimpan secara automatik."
    }
}
