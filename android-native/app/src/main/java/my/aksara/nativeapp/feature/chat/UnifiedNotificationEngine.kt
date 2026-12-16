package my.aksara.nativeapp.feature.chat

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.os.Build

/** Shared presentation policy for Android-owned foreground and task notifications. */
internal object UnifiedNotificationEngine {
    enum class Identity { AKSARA, CORTEX, SARA }
    enum class Kind { STATUS, PROGRESS, RESULT, NAVIGATION, RECOVERY }

    data class Progress(val current: Int, val total: Int) {
        val boundedTotal get() = total.coerceAtLeast(1)
        val boundedCurrent get() = current.coerceIn(0, boundedTotal)
        val percent get() = (boundedCurrent * 100 / boundedTotal).coerceIn(0, 100)
    }
    data class Action(val icon: Int, val label: String, val intent: PendingIntent)

    fun ensureChannel(context: Context, id: String, name: String, importance: Int,
                      description: String = "", privateContent: Boolean = true) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(id, name, importance).apply {
            if (description.isNotBlank()) this.description = description
            lockscreenVisibility = if (privateContent) Notification.VISIBILITY_PRIVATE else Notification.VISIBILITY_PUBLIC
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    fun build(context: Context, channelId: String, smallIcon: Int, title: String, message: String,
              identity: Identity = Identity.AKSARA, kind: Kind = Kind.STATUS,
              progress: Progress? = null, indeterminate: Boolean = false, ongoing: Boolean = false, autoCancel: Boolean = !ongoing,
              open: PendingIntent? = null, actions: List<Action> = emptyList(), subText: String? = null,
              immediate: Boolean = false, startedAtWallTimeMillis: Long? = null, timeoutMs:Long?=null): Notification {
        val category = when (kind) {
            Kind.PROGRESS -> Notification.CATEGORY_PROGRESS
            Kind.NAVIGATION -> Notification.CATEGORY_NAVIGATION
            Kind.RECOVERY -> Notification.CATEGORY_ERROR
            Kind.RESULT -> Notification.CATEGORY_STATUS
            Kind.STATUS -> Notification.CATEGORY_SERVICE
        }
        val builder = Notification.Builder(context, channelId)
            .setSmallIcon(my.aksara.nativeapp.R.drawable.sara_notification_status)
            .setContentTitle(title)
            .setContentText(message.take(220))
            .setStyle(Notification.BigTextStyle().bigText(message.take(700)))
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setOnlyAlertOnce(true)
            .setOngoing(ongoing)
            .setAutoCancel(autoCancel)
            .setCategory(category)
            .setShowWhen(startedAtWallTimeMillis != null)
        timeoutMs?.takeIf{it>0L}?.let{builder.setTimeoutAfter(it)}
        open?.let(builder::setContentIntent)
        startedAtWallTimeMillis?.takeIf{it>0L}?.let{builder.setWhen(it).setUsesChronometer(true)}
        subText?.takeIf(String::isNotBlank)?.let(builder::setSubText)
        progress?.let { builder.setProgress(it.boundedTotal, it.boundedCurrent, false) }
        if (indeterminate) builder.setProgress(0, 0, true)
        actions.forEach { action ->
            val artwork = when(action.icon) {
                android.R.drawable.ic_menu_view -> my.aksara.nativeapp.R.drawable.humanistic_activity
                android.R.drawable.ic_menu_close_clear_cancel -> my.aksara.nativeapp.R.drawable.humanistic_stop
                android.R.drawable.ic_media_pause -> my.aksara.nativeapp.R.drawable.humanistic_pause
                else -> action.icon
            }
            builder.addAction(Notification.Action.Builder(artwork, action.label, action.intent).build())
        }
        // Android owns notification tint and contrast. Keep the shared monochrome
        // Sara silhouette; never project in-app mascot colors into system UI.
        builder.setColor(Notification.COLOR_DEFAULT)
        if (immediate && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        }
        return builder.build()
    }

    fun notify(context: Context, id: Int, notification: Notification) {
        val manager=context.getSystemService(NotificationManager::class.java)?:return
        if(!manager.areNotificationsEnabled())return
        if(Build.VERSION.SDK_INT>=33&&context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)return
        manager.notify(id, notification)
    }

    fun cancel(context: Context,id:Int) {
        context.getSystemService(NotificationManager::class.java)?.cancel(id)
    }
}
