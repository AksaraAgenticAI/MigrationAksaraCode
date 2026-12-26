package my.aksara.nativeapp.feature.chat

/** The answer to an explicit "remember this". It confirms only what was read back from storage. */
internal object OwnerMemoryReply {
    const val MODEL = "native-profile-capture-v1"

    fun text(available: Boolean, failed: Boolean, saved: Boolean, management: Boolean, entries: List<String>,
        label: (english: String, malay: String) -> String): String = when {
        !available -> label("Memory is unavailable or off. Nothing was saved.", "Memori tidak tersedia atau dimatikan. Tiada maklumat disimpan.")
        failed -> label("I could not confirm this memory change. Check Dreaming Memory or try again.",
            "Aku belum dapat mengesahkan perubahan memori ini. Tiada pengesahan simpanan diberikan. Semak Dreaming Memory atau cuba semula.")
        saved && management -> label("The memory change is confirmed in Dreaming Memory.", "Perubahan memori disahkan dalam Dreaming Memory.")
        saved -> label("Saved in Aksara's memory:\n", "Disimpan dalam memori Aksara:\n") + entries.joinToString("\n") { it.substringAfter("] ").replace(" => ", ": ") } +
            label("\nConfirmed in the memory on this device.", "\nButiran ini disahkan dalam memori setempat.")
        else -> label("This is not saved. Say clearly what to remember, and leave out sensitive details.",
            "Maklumat ini belum disimpan. Gunakan arahan ingatan yang jelas dan maklumat bukan sensitif; maklumat yang tidak disokong tidak disimpan secara automatik.")
    }
}
