package my.aksara.nativeapp.core.storage

import android.app.NotificationManager
import android.content.Context
import java.io.File

/**
 * One-time upgrade cleanup for the retired map of Today: its offline map packs, its last saved route, its
 * settings and its navigation notification channel. Nothing reads them any more, and a pack can hold tens of MB.
 */
internal object RetiredMapCleanup {
    private const val DONE="retired-map-cleanup-v1"
    internal const val CHANNEL="aksara_navigation"
    internal fun owned(name:String)=name.startsWith("mbgl-offline.db")||name.startsWith("aksara_navigation_last_route.json")

    fun run(context:Context){
        val app=context.applicationContext
        val marker=app.getSharedPreferences("aksara_upgrade_v1",Context.MODE_PRIVATE)
        if(marker.getBoolean(DONE,false))return
        if(!removeFiles(app.filesDir))return
        runCatching{app.deleteSharedPreferences("MapboxSharedPreferences")}
        runCatching{app.getSystemService(NotificationManager::class.java)?.deleteNotificationChannel(CHANNEL)}
        marker.edit().putBoolean(DONE,true).apply()
    }
    /** False while a file is still there, so the next start tries again. */
    internal fun removeFiles(folder:File)=folder.listFiles().orEmpty().filter{it.isFile&&owned(it.name)}.map(File::delete).all{it}
}
