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
            AksaraText("App Notifications",size=12f,weight=600)
        }
        if(Build.VERSION.SDK_INT>=26){
            channels.forEach { channel ->
                AksaraSettingsCluster {
                    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(3.dp)){
                        AksaraText(channel.name.toString(),size=11.5f,weight=550)
                        if(channel.importance==NotificationManager.IMPORTANCE_NONE)
                            AksaraText("Disabled",size=9.5f,color=AksaraUnifiedGlass.secondary)
                        else AksaraText(importanceLabel(channel.importance),size=9.5f,color=AksaraUnifiedGlass.secondary)
                    }
                }
            }
            if(channels.isEmpty()){
                AksaraText("No notification channels registered yet.",size=10f,color=AksaraUnifiedGlass.secondary)
            }
        }
    }
}

private fun importanceLabel(value:Int)=when(value){
    NotificationManager.IMPORTANCE_HIGH->"High"
    NotificationManager.IMPORTANCE_DEFAULT->"Default"
    NotificationManager.IMPORTANCE_LOW->"Low"
    NotificationManager.IMPORTANCE_MIN->"Min"
    else->"None"
}
