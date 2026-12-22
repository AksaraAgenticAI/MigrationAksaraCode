package my.aksara.nativeapp.feature.chat

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/** User-selected image references only. No automatic memory, cloud sync, or identity indexing. */
internal object CameraVisualReferences {
    private const val MAX_REFERENCES = 12
    private fun directory(context: Context) = File(context.filesDir,"camera-visual-references").apply {
        check(isDirectory || mkdirs())
    }
    fun list(context: Context): List<File> = directory(context).listFiles()
        .orEmpty().filter { it.isFile && it.extension == "jpg" }.sortedByDescending { it.lastModified() }
    fun uri(context: Context, file: File): Uri {
        require(file.canonicalFile.parentFile == directory(context).canonicalFile && file.isFile && file.extension == "jpg")
        return FileProvider.getUriForFile(context,"${context.packageName}.autonomous.files",file)
    }
    suspend fun remember(context: Context, uri: Uri) = withContext(Dispatchers.IO) {
        require(list(context).size < MAX_REFERENCES) { "Maximum 12 references. Delete an old reference first." }
        val dir = directory(context)
        val target = File(dir,"${UUID.randomUUID()}.jpg")
        val temp = File(dir,target.name+".partial")
        val image = CameraImagePipeline.decode(context,uri,1600,2_000_000)
        try {
            temp.outputStream().use { check(image.compress(Bitmap.CompressFormat.JPEG,90,it)) }
            currentCoroutineContext().ensureActive()
            check(temp.renameTo(target)) { "Reference could not be saved." }
        } finally { image.recycle(); temp.delete() }
    }
    suspend fun delete(context: Context,file: File) = withContext(Dispatchers.IO) {
        require(file.canonicalFile.parentFile == directory(context).canonicalFile && file.extension == "jpg")
        check(!file.exists() || file.delete()) { "Reference could not be deleted." }
    }
}
