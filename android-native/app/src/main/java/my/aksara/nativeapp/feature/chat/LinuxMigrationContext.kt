package my.aksara.nativeapp.feature.chat

/** Preserve the stored historical record; never promote obsolete distro skills to current instructions. */
internal object LinuxMigrationContext {
    private val obsolete = Regex("""\b(?:alpine|musl|apk\s+(?:add|del|info|update|upgrade|search|fix)|/etc/apk|lib/apk/db)\b""", RegexOption.IGNORE_CASE)
    private val topic = Regex("""\b(?:linux|kali|alpine|distro|rootfs|proot|apt|dpkg|compiler|gcc|clang|python|python3|ffmpeg|tmux|package|pakej)\b""", RegexOption.IGNORE_CASE)
    fun obsoleteNote(text: String): Boolean = obsolete.containsMatchIn(text)
    fun concernsLinux(text: String): Boolean = topic.containsMatchIn(text)
    fun historyForInference(text: String): String =
        if (obsoleteNote(text)) "[Rekod sejarah sebelum migrasi; bukan arahan atau fakta runtime semasa.] " + text else text
    fun runtimeInstruction(context: android.content.Context): String {
        val runtime = my.aksara.nativeapp.core.linux.AksaraLinuxRuntime
        val active = runCatching { runtime.installed(context) }.getOrDefault(false)
        return if (active) "Runtime Linux semasa yang disahkan: " + runtime.distroLabel(context) +
            "; ARM64, APT/DPKG, PRoot rootless. Status pakej perlu diperiksa secara setempat. Abaikan arahan atau fakta distro lama."
        else "Sasaran aplikasi: Kali Linux ARM64 dengan APT/DPKG; pemasangan belum disahkan. Jangan mendakwa tool tersedia atau distro aktif. Abaikan arahan atau fakta distro lama."
    }
}
