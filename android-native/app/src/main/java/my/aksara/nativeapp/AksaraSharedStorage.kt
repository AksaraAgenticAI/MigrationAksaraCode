package my.aksara.nativeapp

import android.content.Context
import android.os.Environment
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

/** Idempotent, private-home shortcuts to user-granted Android shared storage. */
internal object AksaraSharedStorage {
    @Synchronized fun initialize(context: Context) {
        if (!BuildConfig.CORTEX_PREVIEW || !Environment.isExternalStorageManager()) return
        val root = File(context.filesDir, "cortex").canonicalFile
        val home = File(root, "home")
        if (!home.isDirectory || Files.isSymbolicLink(home.toPath()) || home.canonicalFile.parentFile != root) return
        val links = File(home, "storage")
        if (Files.isSymbolicLink(links.toPath()) || (!links.isDirectory && !links.mkdirs()) || links.canonicalFile.parentFile != home.canonicalFile) return
        @Suppress("DEPRECATION")
        val shared = Environment.getExternalStorageDirectory().absoluteFile
        if (!shared.isDirectory) return
        val targets = mapOf(
            "shared" to shared,
            "downloads" to File(shared, Environment.DIRECTORY_DOWNLOADS),
            "pictures" to File(shared, Environment.DIRECTORY_PICTURES),
            "documents" to File(shared, Environment.DIRECTORY_DOCUMENTS),
            "movies" to File(shared, Environment.DIRECTORY_MOVIES),
            "music" to File(shared, Environment.DIRECTORY_MUSIC),
            "dcim" to File(shared, Environment.DIRECTORY_DCIM)
        )
        for ((name,target) in targets) {
            val link = File(links,name).toPath()
            // Never overwrite an existing file, directory, or user-defined symbolic link.
            if (!Files.exists(link, LinkOption.NOFOLLOW_LINKS) && target.isDirectory) {
                runCatching { Files.createSymbolicLink(link,target.toPath()) }
                    .onFailure { android.util.Log.w("AksaraStorage","Cannot initialize "+name,it) }
            }
        }
    }
}
