package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.layout.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import kotlin.math.roundToInt
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import my.aksara.nativeapp.BuildConfig
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.core.network.ChatApi
import my.aksara.nativeapp.core.network.ChatTransportBudget

/** One look at ILMU, shared by a page and the refresh control in its header. What was seen last stays until the next answer. */
@Stable internal class IlmuCheck{
    var asked by mutableIntStateOf(0)
        private set
    var connection by mutableStateOf<IlmuConnection?>(null)
    var checking by mutableStateOf(false)
    fun again(){if(!checking)asked++}
}

/** What is left of ILMU's limits. AI Models → ILMU and Settings → Usage both show this page. The gateway holds the API key and
 * counts for everybody, so this device has nothing to set up. */
@Composable internal fun IlmuUsageContent(check:IlmuCheck){
    val context=LocalContext.current.applicationContext
    LaunchedEffect(check.asked){
        check.checking=true
        // Lists models, which costs nothing.
        try{
            val connection=IlmuConnection.check(ChatApi(BuildConfig.API_ORIGIN))
            check.connection=connection
            if(ChatTransportBudget.previewGatewayEnabled&&connection.connected)
                AdaptiveContextSharing.engine(context).previewAdmissionVerified()
        }
        catch(e:CancellationException){throw e}
        catch(_:Exception){check.connection=IlmuConnection.UNREACHABLE}
        finally{check.checking=false}
    }
    IlmuUsageBars(check.connection)
}

/** [connection] is null until the first answer. */
@Composable internal fun IlmuUsageBars(connection:IlmuConnection?){
    AksaraSettingsCluster(readable=true){
        Column(Modifier.fillMaxWidth().padding(vertical=10.dp),verticalArrangement=Arrangement.spacedBy(18.dp)){
            val notice=if(connection==null)uiLabel("Checking","Menyemak") else connection.notice()
            if(notice!=null)AksaraText(notice,size=13f,line=18f,color=AksaraUnifiedGlass.secondary)
            connection?.usage?.let{usage->
                UsageRow(uiLabel("Today","Hari Ini"),usage.today.left,usage.today.resets())
                usage.week?.let{UsageRow(uiLabel("This Week","Minggu Ini"),it.left,it.resets())}
                UsageRow(uiLabel("This Month","Bulan Ini"),usage.month.left,usage.month.resets())
                usage.plan?.let{UsageRow("Claw Free",it,null)}
            }
        }
    }
}

@Composable private fun UsageRow(name:String,left:Int,resets:String?){
    val motion=aksaraMotionAllowed()
    val count=remember { Animatable(if(motion)0f else left.toFloat()) }
    LaunchedEffect(left,motion) {
        if(motion) count.animateTo(left.toFloat(),tween(420)) else count.snapTo(left.toFloat())
    }
    // Zero is a status ("Used up"), never an intermediate percentage.
    val shown=if(!motion || left==0) left else count.value.roundToInt().coerceIn(1,100)
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants=true){},verticalArrangement=Arrangement.spacedBy(7.dp)){
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically){
            AksaraText(name,Modifier.weight(1f),size=15f,line=20f,weight=650)
            AksaraText(IlmuUsage.leftLabel(shown),if(shown==left) Modifier else Modifier.clearAndSetSemantics {
                contentDescription=IlmuUsage.leftLabel(left)
            },tabularNums=true,size=13f,line=18f,color=AksaraUnifiedGlass.secondary)
        }
        IslandProgressBar(shown/100f,null,height=6.dp,ink=if(left<=IlmuUsage.LOW)AksaraSemanticColour.failure else AksaraUnifiedGlass.primary)
        if(resets!=null)AksaraText(resets,size=12f,line=16f,color=AksaraUnifiedGlass.secondary)
    }
}
