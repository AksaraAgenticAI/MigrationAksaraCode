package my.aksara.nativeapp.feature.update

import android.text.format.Formatter
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import my.aksara.nativeapp.BuildConfig
import my.aksara.nativeapp.R
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.chat.AksaraDialogHeader
import my.aksara.nativeapp.feature.chat.AksaraGlassModal
import my.aksara.nativeapp.feature.chat.AksaraModalPages
import my.aksara.nativeapp.feature.today.TodayCommit
import my.aksara.nativeapp.feature.today.TodayRepository

internal class UpdateActions(val check:()->Unit={},val downloadAndInstall:()->Unit={},val cancel:()->Unit={},val confirm:()->Unit={},val allowInstalls:()->Unit={})

/** The one Update screen, opened from Main Chat Settings and from Cortex Settings. */
@Composable internal fun UpdatePage(onClose:()->Unit){
    val context=LocalContext.current
    val state by UpdateCenter.state.collectAsStateWithLifecycle()
    var latest by remember{mutableStateOf<TodayCommit?>(null)}
    LaunchedEffect(Unit){UpdateCenter.open(context)}
    LaunchedEffect(Unit){latest=TodayRepository(context).github().value}
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME){UpdateCenter.resumed()}
    val actions=remember(context){UpdateActions({UpdateCenter.check(context)},{UpdateCenter.downloadAndInstall(context)},UpdateCenter::cancel,
        {UpdateCenter.confirm(context)},{UpdateCenter.allowInstalls(context)})}
    UpdateScreen(state,actions,latest,onClose)
}

/** The same page for any [state]; it owns nothing. */
@Composable internal fun UpdateScreen(state:UpdateState,actions:UpdateActions,latest:TodayCommit?=null,onClose:()->Unit){
    val back=fluidityBackProgress(enabled=true,animated=aksaraMotionAllowed(),onBack=onClose)
    CompositionLocalProvider(LocalFluidityBackProgress provides back){
        AksaraGlassModal(onClose=onClose,preferredHeight=Dp.Unspecified,refinedWallpaperOptics=true){
            Column(Modifier.fillMaxWidth().padding(AksaraSpacing.dialogPadding)){
                AksaraDialogHeader("Update",onClose)
                Spacer(Modifier.height(10.dp))
                AksaraModalPages(Modifier.weight(1f,fill=false).fillMaxWidth().testTag("update-page"),Arrangement.spacedBy(14.dp)){
                    CurrentRelease()
                    Box(Modifier.fillMaxWidth().height(1.dp).background(AksaraUnifiedGlass.muted.copy(alpha=.22f)))
                    UpdateBody(state,actions)
                    if(latest!=null)LatestChange(latest)
                }
            }
        }
    }
}

@Composable private fun CurrentRelease(){
    Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(4.dp)){
        Image(painterResource(if(AksaraThemeState.theme=="dark")R.drawable.aksara_logo_dark else R.drawable.aksara_icon_transparent),
            contentDescription=null,modifier=Modifier.size(52.dp),contentScale=ContentScale.Fit)
        Spacer(Modifier.height(4.dp))
        AksaraText(ReleaseIdentity.wordmark,size=19f,weight=750,family=AksaraTypography.heading,color=AksaraColors.foregroundInk)
        AksaraText(ReleaseIdentity.name,size=15f,weight=600,color=AksaraColors.foregroundInk)
        AksaraText(withBuild(uiLabel("Current release","Keluaran semasa"),ReleaseIdentity.build),size=11f,color=AksaraColors.muted)
    }
}

@Composable private fun UpdateBody(state:UpdateState,actions:UpdateActions){
    val context=LocalContext.current
    val checkLabel=uiLabel("Check for Updates","Semak Kemas Kini")
    val cancel=uiLabel("Cancel","Batal")
    val release=state.release
    if(release!=null&&state !is UpdateState.UpToDate)AvailableRelease(release)
    when(state){
        UpdateState.Idle->UpdateAction(checkLabel,actions.check)
        is UpdateState.Unsupported->Message(if(state.development)
            uiLabel("This is a development build. It is a separate app from the official release and cannot be updated here.","Ini binaan pembangunan. Ia aplikasi berasingan daripada keluaran rasmi dan tidak boleh dikemas kini di sini.")
            else uiLabel("This is a test build without the official signature. Android cannot replace it with the official release, so it cannot be updated here.","Ini binaan ujian tanpa tandatangan rasmi. Android tidak boleh menggantikannya dengan keluaran rasmi, jadi ia tidak boleh dikemas kini di sini."))
        UpdateState.Checking->{Message(uiLabel("Checking…","Menyemak…"));Progress(null)}
        UpdateState.NoRelease->{Message(uiLabel("No official release is available yet.","Belum ada keluaran rasmi."));UpdateAction(checkLabel,actions.check)}
        is UpdateState.UpToDate->{Message(uiLabel("Aksara is up to date.","Aksara sudah terkini."));UpdateAction(checkLabel,actions.check)}
        is UpdateState.Available->{
            if(state.cancelled)Message(uiLabel("Cancelled. Nothing was installed.","Dibatalkan. Tiada apa-apa dipasang."))
            UpdateAction("Download & Install",actions.downloadAndInstall)
        }
        is UpdateState.Downloading->{
            Progress(state.fraction)
            val received=Formatter.formatShortFileSize(context,state.received);val total=Formatter.formatShortFileSize(context,state.total)
            val remaining=Formatter.formatShortFileSize(context,state.remaining)
            Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally){
                AksaraText(uiLabel("$received of $total","$received daripada $total"),size=12f,color=AksaraColors.foregroundInk,tabularNums=true)
                AksaraText(uiLabel("$remaining remaining","Baki $remaining")+if(state.bytesPerSecond>0)" · "+Formatter.formatShortFileSize(context,state.bytesPerSecond)+uiLabel("/s","/saat") else "",
                    size=11f,color=AksaraColors.muted,tabularNums=true)
            }
            UpdateAction(cancel,actions.cancel)
        }
        is UpdateState.Verifying->{Message(uiLabel("Verifying…","Mengesahkan…"));Progress(null);UpdateAction(cancel,actions.cancel)}
        is UpdateState.NeedsPermission->{
            Message(uiLabel("The download is verified. Android needs your permission for Aksara to install it. If Aksara restarts, open Update again to continue.",
                "Muat turun telah disahkan. Android memerlukan kebenaran anda untuk Aksara memasangnya. Jika Aksara bermula semula, buka Update sekali lagi untuk menyambung."))
            UpdateAction(uiLabel("Allow Installation","Benarkan Pemasangan"),actions.allowInstalls)
            UpdateAction(cancel,actions.cancel)
        }
        is UpdateState.Installing->if(state.awaitingUser){
            Message(uiLabel("Confirm the installation in Android's dialog. Aksara closes while it is replaced; your data stays.","Sahkan pemasangan dalam dialog Android. Aksara ditutup ketika digantikan; data anda kekal."))
            UpdateAction(uiLabel("Continue","Teruskan"),actions.confirm)
            UpdateAction(cancel,actions.cancel)
        }else{Message(uiLabel("Preparing installation…","Menyediakan pemasangan…"));Progress(null);UpdateAction(cancel,actions.cancel)}
        is UpdateState.Installed->Message(uiLabel("Installed. Restart Aksara to use it.","Telah dipasang. Mulakan semula Aksara untuk menggunakannya."))
        is UpdateState.Failed->{
            Message(problemText(state.problem,state.retryAtMillis?.let{android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(it))}))
            if(release!=null)UpdateAction(uiLabel("Try Again","Cuba Lagi"),actions.downloadAndInstall) else UpdateAction(checkLabel,actions.check)
        }
    }
}

/** What was last merged on GitHub, and whether an APK of it exists. */
@Composable private fun LatestChange(commit:TodayCommit){
    val pull=commit.pullRequest
    val status=when{
        BuildConfig.SOURCE_COMMIT_SHA.equals(commit.sha,ignoreCase=true)->uiLabel("Installed","Dipasang")
        commit.releaseApk=="Lulus"->uiLabel("Released","Dikeluarkan")
        else->uiLabel("Not released yet","Belum dikeluarkan")
    }
    AksaraGlassSurface(Modifier.fillMaxWidth().testTag("update-latest-change"),radius=16.dp,role=LiquidGlassRole.Row,border=Color.Transparent){
        Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                AksaraText(uiLabel("Latest on GitHub","Terkini di GitHub"),Modifier.weight(1f),size=11f,line=15f,color=AksaraColors.muted)
                AksaraText(status,size=11f,line=15f,weight=600,color=AksaraColors.foregroundInk)
            }
            AksaraText(if(pull==null)commit.message else "PR #${pull.number}"+pull.title.let{if(it.isBlank())"" else " · $it"},
                size=12f,line=17f,weight=600,color=AksaraColors.foregroundInk,maxLines=2,overflow=TextOverflow.Ellipsis)
        }
    }
}

@Composable private fun AvailableRelease(release:UpdateRelease){
    Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(4.dp)){
        AksaraText(withBuild(uiLabel("Available release","Keluaran tersedia"),release.build),size=11f,color=AksaraColors.muted)
        AksaraText(release.name,size=15f,weight=600,color=AksaraColors.foregroundInk)
    }
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(5.dp)){
        for((heading,lines) in releaseNoteSections(release.notes)){
            AksaraText(heading,size=13f,weight=600,color=AksaraColors.foregroundInk)
            lines.forEach{AksaraText(it,size=12f,line=17f,color=AksaraUnifiedGlass.secondary)}
        }
        if(release.notes.isEmpty())AksaraText(uiLabel("No release notes were provided.","Tiada nota keluaran diberikan."),size=12f,line=17f,color=AksaraUnifiedGlass.secondary)
    }
}

/** Releases share a name, so the build number is what tells two of them apart. */
@Composable private fun withBuild(label:String,build:Long?)=if(build==null)label else label+" · "+uiLabel("Build $build","Binaan $build")
@Composable private fun Message(text:String)=AksaraText(text,Modifier.fillMaxWidth().semantics{liveRegion=LiveRegionMode.Polite},size=12f,line=18f,color=AksaraUnifiedGlass.secondary,textAlign=TextAlign.Center)
@Composable private fun UpdateAction(label:String,onClick:()->Unit)=AksaraButton(label,onClick,Modifier.fillMaxWidth().testTag("update-action"),size=13f,height=46.dp)
@Composable private fun Progress(value:Float?){
    val bar=Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50));val track=AksaraUnifiedGlass.muted.copy(alpha=.22f)
    if(value==null&&!aksaraMotionAllowed())return
    if(value!=null)LinearProgressIndicator(progress={value},modifier=bar,color=uiAccent(),trackColor=track,drawStopIndicator={})
    else LinearProgressIndicator(modifier=bar,color=uiAccent(),trackColor=track)
}

@Composable private fun problemText(problem:UpdateProblem,retryAt:String?):String=when(problem){
    UpdateProblem.NETWORK->uiLabel("The connection was interrupted. Check the internet and try again; a download continues where it stopped.","Sambungan terputus. Semak internet dan cuba lagi; muat turun disambung dari tempat ia berhenti.")
    UpdateProblem.RATE_LIMITED->if(retryAt!=null)uiLabel("GitHub is limiting requests. Try again after $retryAt.","GitHub sedang mengehadkan permintaan. Cuba lagi selepas $retryAt.")
        else uiLabel("GitHub is limiting requests. Try again later.","GitHub sedang mengehadkan permintaan. Cuba lagi kemudian.")
    UpdateProblem.SERVER->uiLabel("GitHub did not answer correctly. Try again later.","GitHub tidak menjawab dengan betul. Cuba lagi kemudian.")
    UpdateProblem.UNSAFE_SOURCE->uiLabel("The download led to an address outside the official source and was stopped.","Muat turun menuju ke alamat di luar sumber rasmi dan telah dihentikan.")
    UpdateProblem.MALFORMED,UpdateProblem.MISSING_ASSET->uiLabel("The latest official release is incomplete, so it cannot be offered yet. Check again later.","Keluaran rasmi terkini tidak lengkap, jadi ia belum boleh ditawarkan. Semak semula kemudian.")
    UpdateProblem.INCOMPATIBLE->uiLabel("The latest official release does not support this device.","Keluaran rasmi terkini tidak menyokong peranti ini.")
    UpdateProblem.STORAGE->uiLabel("There is not enough free storage. Free some space and try again.","Ruang storan tidak mencukupi. Kosongkan ruang dan cuba lagi.")
    UpdateProblem.DAMAGED->uiLabel("The download was damaged and has been removed.","Muat turun rosak dan telah dibuang.")
    UpdateProblem.WRONG_PACKAGE,UpdateProblem.WRONG_CERTIFICATE,UpdateProblem.VERSION_MISMATCH->uiLabel("The file is not a genuine Aksara release. It was removed and nothing was installed.","Fail ini bukan keluaran Aksara yang tulen. Ia telah dibuang dan tiada apa-apa dipasang.")
    UpdateProblem.NOT_NEWER->uiLabel("This release is not newer than the installed one. Nothing was installed.","Keluaran ini tidak lebih baharu daripada yang dipasang. Tiada apa-apa dipasang.")
    UpdateProblem.INSTALL_BLOCKED->uiLabel("Android or a device policy blocked the installation.","Android atau polisi peranti menyekat pemasangan.")
    UpdateProblem.INSTALL_FAILED->uiLabel("Android could not install the release. The installed version is unchanged.","Android tidak dapat memasang keluaran ini. Versi yang dipasang tidak berubah.")
}
