package my.aksara.nativeapp.core.linux

/** Safe names for files a user brings into the Linux workspace. */
internal object LinuxFileNames {
    fun safeName(displayName: String?): String {
        val leaf = displayName.orEmpty().replace('\\', '/').substringAfterLast('/')
        val clean = leaf.map { char ->
            when {
                char.isLetterOrDigit() || char in "._-() " -> char
                else -> '_'
            }
        }.joinToString("").trim(' ', '.').take(96).trimEnd(' ', '.')
        return clean.ifEmpty { "imported-file" }
    }

    fun numbered(name: String, index: Int): String {
        require(index >= 0)
        if (index == 0) return name
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val extension = if (dot > 0) name.substring(dot) else ""
        return base.take(80) + "-" + index + extension
    }
}

/** Which workspace paths may enter an archive: relative, inside the root, and never credentials. */
internal object LinuxVaultPaths {
    private val blocked = setOf(".ssh", ".gnupg", ".aws", ".kube",
        ".npmrc", ".env", ".git-credentials", "credentials", "id_rsa",
        "id_ed25519", "id_ecdsa")

    fun safeRelative(relative: String): Boolean {
        if (relative.isBlank() || relative.startsWith("/") ||
            relative.contains('\\') || relative.contains('\u0000')) return false
        val segments = relative.split('/')
        if (segments.any { it.isEmpty() || it == "." || it == ".." }) return false
        return true
    }

    fun includeInBackup(relative: String): Boolean {
        if (!safeRelative(relative)) return false
        val parts = relative.lowercase().split('/')
        return parts.none { part ->
            part in blocked || part.startsWith(".env.") ||
                part.endsWith(".pem") || part.endsWith(".p12") ||
                part.endsWith(".key")
        } && !(parts.size >= 3 && parts.take(2) == listOf(".config", "gh"))
    }
}
