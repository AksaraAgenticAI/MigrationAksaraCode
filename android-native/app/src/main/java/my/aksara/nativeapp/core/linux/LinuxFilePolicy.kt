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
