package my.aksara.nativeapp.feature.chat

import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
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
            NotificationCenteredLabel("App Notifications",12f,FontWeight.SemiBold)
        }
        if(Build.VERSION.SDK_INT>=26){
            channels.forEach { channel ->
                AksaraSettingsCluster {
                    NotificationCenteredLabel(channel.name.toString(),12.5f,FontWeight.Medium)
                }
            }
            if(channels.isEmpty()){
                AksaraSettingsCluster {
                    NotificationCenteredLabel("No notification channels registered yet.",10.5f,FontWeight.Normal,AksaraUnifiedGlass.secondary)
                }
            }
        }
    }
}


@Composable
private fun NotificationCenteredLabel(
    value:String,
    size:Float,
    weight:FontWeight,
    color:androidx.compose.ui.graphics.Color=AksaraUnifiedGlass.primary
){
    Box(Modifier.fillMaxWidth().heightIn(min=43.dp),contentAlignment=Alignment.Center){
        androidx.compose.material3.Text(
            text=value,
            modifier=Modifier.fillMaxWidth().padding(horizontal=8.dp),
            style=AksaraTypography.style(size,size*1.45f,color=color).copy(
                fontFamily=FluidityTypography.body,
                fontWeight=weight
            ),
            textAlign=TextAlign.Center,
            maxLines=2
        )
    }
}
