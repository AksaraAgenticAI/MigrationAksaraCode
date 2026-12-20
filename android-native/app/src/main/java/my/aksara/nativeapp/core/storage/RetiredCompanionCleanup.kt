package my.aksara.nativeapp.core.storage

import android.app.NotificationManager
import android.content.Context

/**
 * One-time upgrade cleanup for the retired companion experience. Installs that ran an earlier build keep its
 * notification channel (visible in Android's app notification settings) and its own preference keys; nothing reads
 * them any more. Only keys that belonged exclusively to that experience are removed: shared Aksara preferences in
 * the same files (ambient sentence history, wallpaper, accent) stay untouched, and no conversation or memory data
 * is changed.
 */
internal object RetiredCompanionCleanup {
    private const val DONE="retired-companion-cleanup-v1"
    internal const val CHANNEL="sara_day"
    internal val ambientPrefixes=listOf("sara-day-","sara-notify-","sara-calendar-")
    internal val appearanceKeys=setOf("sara_mascot_visibility","experience_mode")

    internal fun retiredAmbientKeys(keys:Collection<String>)=keys.filter{k->ambientPrefixes.any{k.startsWith(it)}}

    fun run(context:Context){
        val app=context.applicationContext
        val marker=app.getSharedPreferences("aksara_upgrade_v1",Context.MODE_PRIVATE)
        if(marker.getBoolean(DONE,false))return
        // Deleting the channel also withdraws any notification still posted to it.
        runCatching{app.getSystemService(NotificationManager::class.java)?.deleteNotificationChannel(CHANNEL)}
        val ambient=app.getSharedPreferences("aksara_ambient_ids",Context.MODE_PRIVATE)
        ambient.edit().apply{retiredAmbientKeys(ambient.all.keys).forEach{remove(it)}}.apply()
        app.getSharedPreferences("aksara_appearance_v1",Context.MODE_PRIVATE).edit().apply{appearanceKeys.forEach{remove(it)}}.apply()
        marker.edit().putBoolean(DONE,true).apply()
    }
}
