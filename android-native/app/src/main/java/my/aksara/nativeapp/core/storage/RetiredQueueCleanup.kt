package my.aksara.nativeapp.core.storage

import android.content.Context
import java.io.File
import java.nio.file.Files

/** One-time upgrade cleanup for the retired typed task queue: its queue files and its pause flag. Results stay. */
internal object RetiredQueueCleanup {
    private const val DONE="retired-queue-cleanup-v1"

    fun run(context:Context){
        val app=context.applicationContext
        val marker=app.getSharedPreferences("aksara_upgrade_v1",Context.MODE_PRIVATE)
        if(marker.getBoolean(DONE,false))return
        if(!removeFiles(app.filesDir))return
        runCatching{app.deleteSharedPreferences("autonomous_queue_pause")}
        marker.edit().putBoolean(DONE,true).apply()
    }
    /** False while something is still there, so the next start tries again. A link is removed, never followed. */
    internal fun removeFiles(folder:File):Boolean {
        val queue=File(folder,"autonomous-queues")
        if(!Files.isSymbolicLink(queue.toPath()))queue.listFiles().orEmpty().forEach(File::delete)
        return runCatching{Files.deleteIfExists(queue.toPath())}.isSuccess
    }
}
