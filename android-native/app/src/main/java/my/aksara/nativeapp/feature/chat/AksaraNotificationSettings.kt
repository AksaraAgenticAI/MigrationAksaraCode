package my.aksara.nativeapp.feature.chat

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import my.aksara.nativeapp.core.design.*

/** Which of Aksara's apps a channel belongs to. The channels themselves are what each app registered with Android. */
internal fun notificationOwner(id:String):String=when {
    id.startsWith("newpipe") -> "Stream"
    id.startsWith("mochy") -> "Mochy"
    id.startsWith("aksara") -> "Aksara"
    else -> OTHER_NOTIFICATIONS
}
internal const val OTHER_NOTIFICATIONS="other"

/** Android owns these switches, so every row opens the very page where Android keeps it. */
@Composable internal fun AksaraNotificationSettingsPage() {
    val context=LocalContext.current
    val manager=remember(context){context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager}
    fun read()=manager.areNotificationsEnabled() to manager.notificationChannels.sortedBy{it.name.toString().lowercase()}
    var state by remember{mutableStateOf(read())}
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME){state=read()}
    val (allowed,channels)=state
    fun open(intent:Intent)=runCatching{context.startActivity(intent.putExtra(Settings.EXTRA_APP_PACKAGE,context.packageName))}
    val off=uiLabel("Off","Mati")
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(AksaraSpacing.pageGroupGap)) {
        AksaraSettingsCluster {
            AksaraSettingsRow(uiLabel("Aksara notifications","Notifikasi Aksara"),"notification",{open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS))},
                if(allowed)uiLabel("Allowed on this phone","Dibenarkan pada telefon ini") else uiLabel("Turned off on this phone","Dimatikan pada telefon ini"))
        }
        val groups=channels.groupBy{notificationOwner(it.id)}
        for(owner in listOf("Aksara","Stream","Mochy",OTHER_NOTIFICATIONS))groups[owner]?.let{rows->
            AksaraGroupLabel(if(owner==OTHER_NOTIFICATIONS)uiLabel("Other","Lain-lain") else owner)
            AksaraSettingsCluster {
                rows.forEach{channel->
                    AksaraSettingsRow(channel.name.toString(),notificationIcon(channel,owner),
                        {open(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_CHANNEL_ID,channel.id))},
                        off.takeIf{!allowed||channel.importance==NotificationManager.IMPORTANCE_NONE})
                }
            }
        }
    }
}

private fun notificationIcon(channel:NotificationChannel,owner:String):String {
    val id=channel.id.lowercase()
    return when {
        owner=="Mochy" -> "music"
        owner=="Stream" -> "video"
        "prayer" in id -> "prayer-times"
        "update" in id||"download" in id||"model" in id -> "download"
        "runtime" in id||"cortex" in id||"terminal" in id -> "terminal"
        "listen" in id||"read" in id -> "reading-mode"
        "voice" in id -> "voice"
        "chat" in id||"reply" in id -> "chat-module"
        else -> "notification"
    }
}
