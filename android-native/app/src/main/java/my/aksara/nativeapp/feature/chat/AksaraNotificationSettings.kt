package my.aksara.nativeapp.feature.chat

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.*

@Composable
internal fun AksaraNotificationSettingsPage(){
    val context=LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    val manager=context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    val enabled=remember(refresh){manager.areNotificationsEnabled()}
    val channels=remember(refresh){
        if(Build.VERSION.SDK_INT>=26) manager.notificationChannels.sortedBy{it.name.toString().lowercase()}
        else emptyList()
    }
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)){
        AksaraSettingsCluster {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){
                    AksaraText("App Notifications",size=12f,weight=600)
                    AksaraText(if(enabled)"Enabled" else "Disabled",size=10f,color=if(enabled)AksaraColors.gold else AksaraColors.muted)
                }
                AksaraButton("Manage",{openAppNotificationSettings(context)},height=32.dp,size=9.5f)
            }
        }
        if(Build.VERSION.SDK_INT>=26){
            channels.forEach { channel ->
                AksaraSettingsCluster {
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){
                            AksaraText(channel.name.toString(),size=11.5f,weight=550)
                            AksaraText(if(channel.importance==NotificationManager.IMPORTANCE_NONE)"Disabled" else "Enabled · "+importanceLabel(channel.importance),size=9.5f,color=AksaraUnifiedGlass.secondary)
                        }
                        AksaraButton("Manage",{openChannelNotificationSettings(context,channel.id)},height=31.dp,size=9f)
                    }
                }
            }
            if(channels.isEmpty()){
                AksaraText("No notification channels registered yet.",size=10f,color=AksaraUnifiedGlass.secondary)
            }
        }
        AksaraButton("Refresh",{refresh++},Modifier.fillMaxWidth(),height=34.dp,size=9.5f)
    }
}

private fun importanceLabel(value:Int)=when(value){
    NotificationManager.IMPORTANCE_HIGH->"High"
    NotificationManager.IMPORTANCE_DEFAULT->"Default"
    NotificationManager.IMPORTANCE_LOW->"Low"
    NotificationManager.IMPORTANCE_MIN->"Min"
    else->"None"
}
private fun openAppNotificationSettings(context:Context){
    val intent=if(Build.VERSION.SDK_INT>=26) Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,context.packageName)
        else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).setData(android.net.Uri.parse("package:"+context.packageName))
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
}
private fun openChannelNotificationSettings(context:Context,id:String){
    if(Build.VERSION.SDK_INT>=26){
        val intent=Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE,context.packageName)
            .putExtra(Settings.EXTRA_CHANNEL_ID,id)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }else openAppNotificationSettings(context)
}
