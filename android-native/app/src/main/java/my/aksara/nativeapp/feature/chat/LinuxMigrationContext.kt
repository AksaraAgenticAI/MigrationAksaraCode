package my.aksara.nativeapp.feature.chat

/** Preserve the stored historical record; never promote obsolete distro skills to current instructions. */
internal object LinuxMigrationContext {
    private val obsolete = Regex("""\b(?:alpine|musl|apk\s+(?:add|del|info|update|upgrade|search|fix)|/etc/apk|lib/apk/db)\b""", RegexOption.IGNORE_CASE)
    fun obsoleteNote(text: String): Boolean = obsolete.containsMatchIn(text) || (my.aksara.nativeapp.BuildConfig.CORTEX_PREVIEW && Regex("""\b(?:kali|proot)\b""",RegexOption.IGNORE_CASE).containsMatchIn(text))
    fun historyForInference(text: String): String =
        if (obsoleteNote(text)) "[Rekod sejarah sebelum migrasi; bukan arahan atau fakta runtime semasa.] " + text else text
}
