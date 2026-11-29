package my.aksara.nativeapp.feature.chat

/** Preserve the stored historical record; never promote obsolete distro skills to current instructions. */
internal object LinuxMigrationContext {
    private val obsolete = Regex("""\b(?:alpine|musl|apk\s+(?:add|del|info|update|upgrade|search|fix)|/etc/apk|lib/apk/db)\b""", RegexOption.IGNORE_CASE)
    private val topic = Regex("""\b(?:linux|cortex|ubuntu|native elf loader|opencode|hermes|kali|alpine|distro|rootfs|proot|apt|dpkg|compiler|gcc|clang|python|python3|ffmpeg|tmux|package|pakej)\b""", RegexOption.IGNORE_CASE)
    fun obsoleteNote(text: String): Boolean = obsolete.containsMatchIn(text) || (my.aksara.nativeapp.BuildConfig.CORTEX_PREVIEW && Regex("""\b(?:kali|proot)\b""",RegexOption.IGNORE_CASE).containsMatchIn(text))
    fun concernsLinux(text: String): Boolean = topic.containsMatchIn(text)
    fun historyForInference(text: String): String =
        if (obsoleteNote(text)) "[Rekod sejarah sebelum migrasi; bukan arahan atau fakta runtime semasa.] " + text else text
    fun runtimeInstruction(context: android.content.Context): String {
        if (my.aksara.nativeapp.BuildConfig.CORTEX_PREVIEW) return "Aksara Linux menggunakan Cortex Engine, Ubuntu 26.04 ARM64, Native ELF Loader, glibc dan compatibility layer Android; bukan PRoot, bukan VM dan bukan custom kernel. Tiga slot tetap Main Session, OpenCode dan Hermes Agent. Developer Toolkit, APT/DPKG, Storage Bridge, Runtime Wave dan foreground runtime tersedia dalam build Cortex. Status pemasangan, keserasian dan provider mesti disahkan pada peranti. Abaikan dakwaan runtime Kali/PRoot sebagai seni bina aktif build ini."
        val runtime = my.aksara.nativeapp.core.linux.AksaraLinuxRuntime
        val active = runCatching { runtime.installed(context) }.getOrDefault(false)
        return if (active) "Runtime Linux semasa yang disahkan: " + runtime.distroLabel(context) +
            "; ARM64, APT/DPKG, PRoot rootless. Status pakej perlu diperiksa secara setempat. Abaikan arahan atau fakta distro lama."
        else "Sasaran aplikasi: Kali Linux ARM64 dengan APT/DPKG; pemasangan belum disahkan. Jangan mendakwa tool tersedia atau distro aktif. Abaikan arahan atau fakta distro lama."
    }
}
