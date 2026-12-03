package my.aksara.nativeapp.feature.chat

import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.*

@Composable
internal fun AksaraNotificationSettingsPage(){
    val context=LocalContext.current
    val manager=context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    val channels=remember {
        if(Build.VERSION.SDK_INT>=26) manager.notificationChannels.sortedBy{it.name.toString().lowercase()}
        else emptyList()
    }
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)){
        AksaraSettingsCluster {
            AksaraText("App Notifications",Modifier.fillMaxWidth().heightIn(min=43.dp),size=12f,weight=600)
        }
        if(Build.VERSION.SDK_INT>=26){
            channels.forEach { channel ->
                AksaraSettingsCluster {
                    AksaraText(
                        channel.name.toString(),
                        Modifier.fillMaxWidth().heightIn(min=43.dp),
                        size=12.5f,
                        weight=550
                    )
                }
            }
            if(channels.isEmpty()){
                AksaraSettingsCluster {
                    AksaraText("No notification channels registered yet.",Modifier.fillMaxWidth().heightIn(min=43.dp),size=10.5f,color=AksaraUnifiedGlass.secondary)
                }
            }
        }
    }
}
