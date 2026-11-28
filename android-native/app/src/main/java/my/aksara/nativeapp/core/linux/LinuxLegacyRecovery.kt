package my.aksara.nativeapp.core.linux

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption

/** Non-destructive recovery copy of legacy home files; never activates old scripts or binaries. */
internal object LinuxLegacyRecovery {
    private const val maxBytes = 2L * 1024 * 1024 * 1024
    private const val maxFiles = 100_000
    fun preserve(filesDir: File): String? {
        val old = File(filesDir, "alpine-arm64")
        if (!old.isDirectory || Files.isSymbolicLink(old.toPath())) return null
        val source = File(old, "root")
        if (!source.isDirectory || Files.isSymbolicLink(source.toPath())) return "Rootfs lama dikekalkan tanpa perubahan."
        val destination = File(filesDir, "linux-legacy-recovery")
        require(!Files.isSymbolicLink(destination.toPath()))
        if (destination.isDirectory) return "Salinan pemulihan lama tersedia; rootfs asal dikekalkan."
        val stage = File(filesDir, "linux-legacy-recovery.installing")
        require(!Files.isSymbolicLink(stage.toPath()))
        if (stage.exists()) Files.walk(stage.toPath()).use { rows ->
            rows.sorted(java.util.Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
        }
        require(stage.mkdirs())
        var bytes = 0L
        var count = 0
        try {
            Files.walk(source.toPath()).use { rows ->
                rows.forEach { path ->
                    if (path == source.toPath() || Files.isSymbolicLink(path)) return@forEach
                    val target = stage.toPath().resolve(source.toPath().relativize(path)).normalize()
                    require(target.startsWith(stage.toPath()))
                    if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
                        Files.createDirectories(target)
                    } else if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                        count++; bytes += Files.size(path)
                        require(count <= maxFiles && bytes <= maxBytes && stage.usableSpace > 128L*1024*1024) { "Had backup rumah Linux lama; rootfs asal masih selamat" }
                        Files.copy(path, target, StandardCopyOption.COPY_ATTRIBUTES)
                        target.toFile().setExecutable(false, false)
                    }
                }
            }
            require(stage.renameTo(destination))
            return "Salinan pemulihan rumah Linux lama: " + count + " fail; rootfs asal dikekalkan."
        } catch (failure: Exception) {
            Files.walk(stage.toPath()).use { rows -> rows.sorted(java.util.Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) } }
            throw failure
        }
    }
}
