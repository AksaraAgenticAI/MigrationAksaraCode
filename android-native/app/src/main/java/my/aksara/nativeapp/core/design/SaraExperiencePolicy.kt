package my.aksara.nativeapp.core.design

/** Product experience is independent of provider, memory, workspace and theme. */
internal enum class AksaraExperience(val persistedValue:String) {
    AKSARA("aksara"), SARA("sara");

    companion object {
        fun restore(value:String?):AksaraExperience =
            entries.firstOrNull { it.persistedValue == value } ?: AKSARA
    }
}

/** Fixed founder-approved palette; wallpaper opacity is independent of image colours. */
internal data class SaraExperiencePalette(
    val primary:Long, val accent:Long, val surface:Long, val bubble:Long,
    val background:Long, val foreground:Long, val secondary:Long, val muted:Long,
    val selected:Long, val optical:Long, val content:Long, val row:Long
) {
    companion object {
        val dark = SaraExperiencePalette(
            0xFFEFA8C8, 0xFFDF8EB5, 0xFF382630, 0xFF644052, 0xFF241A22,
            0xFFFCE6F2, 0xFFE6C4D5, 0xFFD3AABD, 0xFF4A303E,
            0xFF382630, 0xFF382630, 0xFF382630
        )
        val light = SaraExperiencePalette(
            0xFFA84C78, 0xFFC66D98, 0xFFFFF0F6, 0xFFF5D5E5, 0xFFFFF8FB,
            0xFF442232, 0xFF63364F, 0xFF75475F, 0xFFF5D5E5,
            0xFFFFF0F6, 0xFFFFF0F6, 0xFFFFF0F6
        )
        val wallpaper = dark.copy(
            surface=0xB3382630, bubble=0xCC644052, selected=0x99644052,
            optical=0x66382630, content=0xB3382630, row=0x66382630
        )

        fun forTheme(theme:String):SaraExperiencePalette = when(theme) {
            "light" -> light
            "dark" -> dark
            else -> wallpaper
        }
    }
}

/** The phase ID is language-independent. Selection belongs to the local-time owner. */
internal enum class SaraDayPhase(val id:String) {
    EARLY_HOURS("early_hours"), MORNING("morning"), AFTERNOON("afternoon"),
    EVENING("evening"), NIGHT("night");

    companion object {
        fun atHour(hour:Int):SaraDayPhase {
            require(hour in 0..23)
            return when(hour) {
                in 0..4 -> EARLY_HOURS
                in 5..11 -> MORNING
                in 12..14 -> AFTERNOON
                in 15..18 -> EVENING
                else -> NIGHT
            }
        }
    }
}
