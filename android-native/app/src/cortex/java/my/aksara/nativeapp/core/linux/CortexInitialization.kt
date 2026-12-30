package my.aksara.nativeapp.core.linux

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import my.aksara.nativeapp.core.design.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*

@Composable
internal fun CortexInitialization(status:String,install:CortexInstallTracker.View?,issue:String,modifier:Modifier=Modifier,onAgree:()->Unit,onRetry:()->Unit,onCancel:()->Unit) {
    val context=LocalContext.current
    val english=uiLabel("en","ms")=="en"
    val notice=remember(context,english){CortexPreviewRuntime.installationNotice(context,english)}
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(10.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Text("Cortex",color=uiTextColor(AksaraUnifiedGlass.primary),fontFamily=FluidityTypography.heading,fontSize=18.sp,fontWeight=FontWeight(AksaraVisualPolicy.opticalWeight(600)))
        Text("Ubuntu 26.04 ARM64 · Native ELF Loader",color=uiTextColor(AksaraUnifiedGlass.secondary),fontSize=12.sp)
        if(install==null) {
            if(issue.isNotBlank())Text(issue,color=uiTextColor(AksaraUnifiedGlass.secondary),fontSize=12.sp)
            if(notice.isNotBlank())Text(notice,color=uiTextColor(AksaraUnifiedGlass.secondary),fontSize=12.sp)
            CortexModalAction(uiLabel("Install Ubuntu","Pasang Ubuntu"),"download",onAgree)
            return@Column
        }
        HorizontalDivider(color=AksaraUnifiedGlass.edge)
        val labels=mapOf(
            CortexInstallStage.DOWNLOAD to uiLabel("Downloading Ubuntu","Memuat turun Ubuntu"),
            CortexInstallStage.EXTRACT to uiLabel("Extracting filesystem","Mengekstrak sistem fail"),
            CortexInstallStage.CONFIGURE to uiLabel("Configuring environment","Mengkonfigurasi persekitaran"),
            CortexInstallStage.VERIFY to uiLabel("Verifying runtime","Mengesahkan runtime"),
            CortexInstallStage.PREPARE to uiLabel("Preparing workspace","Menyediakan ruang kerja"))
        install.stages.forEach{stage->
            val value=when(stage.status){
                CortexInstallTracker.Status.PENDING->"Pending"
                CortexInstallTracker.Status.RUNNING->"Running"
                CortexInstallTracker.Status.COMPLETED->"Completed"
                CortexInstallTracker.Status.FAILED->"Failed"
                CortexInstallTracker.Status.BUNDLED->"Completed"
            }
            val shown=uiStatusLabel(value)+if(stage.status==CortexInstallTracker.Status.BUNDLED)" · "+uiLabel("bundled","disertakan") else ""
            CortexStatusLine(labels.getValue(stage.stage),shown,if(stage.status==CortexInstallTracker.Status.FAILED)AksaraSemanticColour.error else if(stage.status==CortexInstallTracker.Status.RUNNING)uiTextColor(AksaraUnifiedGlass.primary) else AksaraUnifiedGlass.secondary)
        }
        if(!install.failed&&!install.finished){
            // Measured progress only: the current stage's own fraction, otherwise an indeterminate indicator.
            val fraction=install.fraction
            if(fraction!=null)LinearProgressIndicator(progress={fraction},modifier=Modifier.fillMaxWidth(),color=uiTextColor(AksaraUnifiedGlass.primary),trackColor=uiTextColor(AksaraUnifiedGlass.muted).copy(alpha=.22f))
            else LinearProgressIndicator(modifier=Modifier.fillMaxWidth(),color=uiTextColor(AksaraUnifiedGlass.primary),trackColor=uiTextColor(AksaraUnifiedGlass.muted).copy(alpha=.22f))
            val facts=listOfNotNull(
                install.bytesDone?.let{done->install.bytesTotal?.let{total->cortexBytes(done)+" / "+cortexBytes(total)}?:cortexBytes(done)},
                install.bytesPerSecond?.let{cortexBytes(it)+"/s"},
                cortexElapsedLabel(install.elapsedMs)+" "+uiLabel("elapsed","berlalu"),
                install.etaMs?.let{"≈ "+cortexElapsedLabel(it)+" "+uiLabel("left in this stage (estimate)","lagi bagi peringkat ini (anggaran)")})
            Text(facts.joinToString(" · "),color=uiTextColor(AksaraUnifiedGlass.secondary),fontSize=12.sp,fontWeight=FontWeight(AksaraVisualPolicy.opticalWeight(500)))
            if(status=="Installing")CortexModalAction(uiLabel("Cancel installation","Batalkan pemasangan"),"close",onCancel)
        }
        if(install.failed){
            if(issue.isNotBlank())Text(issue,color=AksaraSemanticColour.error,fontSize=12.sp)
            if(status=="Error")CortexModalAction(uiLabel("Retry","Cuba semula"),"refresh",onRetry)
        }
    }
}

private fun cortexBytes(bytes:Long):String=when{
    bytes>=1L shl 30->String.format(java.util.Locale.US,"%.2f GiB",bytes/1073741824.0)
    bytes>=1L shl 20->String.format(java.util.Locale.US,"%.1f MiB",bytes/1048576.0)
    else->String.format(java.util.Locale.US,"%d KiB",bytes/1024)
}
