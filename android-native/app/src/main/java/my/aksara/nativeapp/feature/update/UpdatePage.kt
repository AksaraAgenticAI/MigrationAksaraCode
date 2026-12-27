package my.aksara.nativeapp.feature.update

import android.text.format.Formatter
import androidx.compose.foundation.Image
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import my.aksara.nativeapp.BuildConfig
import my.aksara.nativeapp.R
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.chat.*
import my.aksara.nativeapp.feature.today.TodayCommit
import my.aksara.nativeapp.feature.today.TodayRepository

internal class UpdateActions(val check:()->Unit={},val downloadAndInstall:()->Unit={},val cancel:()->Unit={},val confirm:()->Unit={},val allowInstalls:()->Unit={})

/** The one Update screen, opened from Main Chat Settings and from Cortex Settings. */
@Composable internal fun UpdatePage(onClose:()->Unit){
    val context=LocalContext.current
    val state by UpdateCenter.state.collectAsStateWithLifecycle()
    val current by UpdateCenter.current.collectAsStateWithLifecycle()
    var latest by remember{mutableStateOf<TodayCommit?>(null)}
    LaunchedEffect(Unit){UpdateCenter.open(context)}
    LaunchedEffect(Unit){latest=TodayRepository(context).github().value}
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME){UpdateCenter.resumed()}
    val actions=remember(context){UpdateActions({UpdateCenter.check(context)},{UpdateCenter.downloadAndInstall(context)},UpdateCenter::cancel,
        {UpdateCenter.confirm(context)},{UpdateCenter.allowInstalls(context)})}
    UpdateScreen(state,actions,latest,current,onClose)
}

/** The same page for any [state]; it owns nothing. */
@Composable internal fun UpdateScreen(state:UpdateState,actions:UpdateActions,latest:TodayCommit?=null,current:UpdateRelease?=null,onClose:()->Unit){
    val back=fluidityBackProgress(enabled=true,animated=aksaraMotionAllowed(),closes={true},onBack=onClose)
    CompositionLocalProvider(LocalFluidityBackProgress provides back){
        AksaraGlassModal(onClose=onClose,preferredHeight=Dp.Unspecified,open=true){
            Column(Modifier.fillMaxWidth().padding(horizontal=10.dp)){
                AksaraDialogHeader("Update",onClose)
                Spacer(Modifier.height(10.dp))
                AksaraModalPages(Modifier.weight(1f,fill=false).fillMaxWidth().testTag("update-page"),Arrangement.spacedBy(AksaraSpacing.pageGroupGap)){
                    UpdateBody(state,actions,current)
                    if(latest!=null&&!state.running)LatestChange(latest)
                    Spacer(Modifier.height(10.dp))
                }
            }
        }
    }
}

/** While these are shown, the card tells what is happening and nothing else is offered. */
private val UpdateState.running get()=this is UpdateState.Downloading||this is UpdateState.Verifying||this is UpdateState.Installing

/** The logo, one title and one line; the bar is part of it. */
@Composable private fun Hero(title:String,line:String,progress:(@Composable ()->Unit)?=null){
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=30.dp,border=Color.Transparent,refractionScale=.7f,readable=true){
        Column(Modifier.fillMaxWidth().padding(horizontal=20.dp,vertical=26.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(4.dp)){
            Image(painterResource(if(AksaraThemeState.theme=="dark")R.drawable.aksara_logo_dark else R.drawable.aksara_icon_transparent),
                contentDescription=ReleaseIdentity.wordmark,modifier=Modifier.size(84.dp),contentScale=ContentScale.Fit)
            Spacer(Modifier.height(8.dp))
            AksaraText(title,size=24f,line=30f,weight=700,color=AksaraColors.foregroundInk,textAlign=TextAlign.Center)
            AksaraText(line,Modifier.semantics{liveRegion=LiveRegionMode.Polite},size=14f,line=20f,color=AksaraColors.foregroundInk,textAlign=TextAlign.Center,tabularNums=true)
            if(progress!=null){Spacer(Modifier.height(14.dp));progress()}
        }
    }
}
/** The version in use: the title of a page with nothing newer, and a quiet line under one that has. */
@Composable private fun currentRelease()=withBuild(uiLabel("Current release","Keluaran semasa"),ReleaseIdentity.build)
@Composable private fun availableRelease(release:UpdateRelease)=withBuild(uiLabel("Available release","Keluaran tersedia"),release.build)

@Composable private fun UpdateBody(state:UpdateState,actions:UpdateActions,current:UpdateRelease?){
    val context=LocalContext.current
    val checkLabel=uiLabel("Check for Updates","Semak Kemas Kini")
    val cancel=uiLabel("Cancel","Batal")
    val release=state.release
    fun size(bytes:Long)=Formatter.formatShortFileSize(context,bytes)
    if(state.running&&release!=null){
        Running(state,release)
        if(state is UpdateState.Installing&&state.awaitingUser)UpdateAction(uiLabel("Open Android's confirmation","Buka pengesahan Android"),actions.confirm)
        UpdateAction(cancel,actions.cancel)
        return
    }
    val offered=release!=null&&state !is UpdateState.UpToDate
    if(offered)Hero(release!!.name,availableRelease(release)+" · "+size(release.bytes))
    else Hero(ReleaseIdentity.name,currentRelease(),if(state==UpdateState.Checking){{Progress(null)}} else null)
    when(state){
        UpdateState.Idle->UpdateAction(checkLabel,actions.check)
        is UpdateState.Unsupported->Message(if(state.development)
            uiLabel("This is a development build. It is a separate app from the official release and cannot be updated here.","Ini binaan pembangunan. Ia aplikasi berasingan daripada keluaran rasmi dan tidak boleh dikemas kini di sini.")
            else uiLabel("This is a test build without the official signature. Android cannot replace it with the official release, so it cannot be updated here.","Ini binaan ujian tanpa tandatangan rasmi. Android tidak boleh menggantikannya dengan keluaran rasmi, jadi ia tidak boleh dikemas kini di sini."))
        UpdateState.Checking->Message(uiLabel("Checking…","Menyemak…"))
        UpdateState.NoRelease->{Message(uiLabel("No official release is available yet.","Belum ada keluaran rasmi."));UpdateAction(checkLabel,actions.check)}
        is UpdateState.UpToDate->{Message(uiLabel("Aksara is up to date.","Aksara sudah terkini."));UpdateAction(checkLabel,actions.check)}
        is UpdateState.Available->{
            if(state.cancelled)Message(uiLabel("Cancelled. Nothing was installed.","Dibatalkan. Tiada apa-apa dipasang."))
            UpdateAction("Download & Install",actions.downloadAndInstall)
        }
        is UpdateState.NeedsPermission->{
            Message(uiLabel("The download is verified. Android needs your permission for Aksara to install it. If Aksara restarts, open Update again to continue.",
                "Muat turun telah disahkan. Android memerlukan kebenaran anda untuk Aksara memasangnya. Jika Aksara bermula semula, buka Update sekali lagi untuk menyambung."))
            UpdateAction(uiLabel("Allow Installation","Benarkan Pemasangan"),actions.allowInstalls)
            UpdateAction(cancel,actions.cancel)
        }
        is UpdateState.Installed->Message(uiLabel("Installed. Restart Aksara to use it.","Telah dipasang. Mulakan semula Aksara untuk menggunakannya."))
        is UpdateState.Failed->{
            Message(problemText(state.problem,state.retryAtMillis?.let{android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(it))}))
            state.reason?.let{Message("Android: $it")}
            if(release!=null)UpdateAction(uiLabel("Try Again","Cuba Lagi"),actions.downloadAndInstall) else UpdateAction(checkLabel,actions.check)
        }
        is UpdateState.Downloading,is UpdateState.Verifying,is UpdateState.Installing->Unit
    }
    if(offered){ReleaseNotes(release!!);AksaraText(currentRelease(),Modifier.fillMaxWidth(),size=13f,line=18f,textAlign=TextAlign.Center)}
    else if(current!=null)ReleaseNotes(current)
}

/** Download, check and installation in one card, with each finished step staying in sight. */
@Composable private fun Running(state:UpdateState,release:UpdateRelease){
    val context=LocalContext.current
    fun size(bytes:Long)=Formatter.formatShortFileSize(context,bytes)
    val number=release.build?.let{uiLabel("Build $it","Binaan $it")}?:release.name
    val step=when(state){is UpdateState.Downloading->0;is UpdateState.Verifying->1;else->2}
    val total=size(release.bytes)
    when(state){
        is UpdateState.Downloading->{
            val received=size(state.received)
            val speed=if(state.bytesPerSecond>0)" · "+size(state.bytesPerSecond)+uiLabel("/s","/saat") else ""
            Hero(uiLabel("Downloading ","Memuat turun ")+number,uiLabel("$received of $total","$received daripada $total")+speed){Progress(state.fraction)}
        }
        is UpdateState.Verifying->Hero(uiLabel("Checking ","Mengesahkan ")+number,uiLabel("Making sure it is a genuine Aksara release","Memastikan ia keluaran Aksara yang tulen")){Progress(null)}
        else->if((state as? UpdateState.Installing)?.awaitingUser==true)Hero(uiLabel("Android is asking","Android bertanya"),uiLabel("This phone wants a confirmation of its own. Aksara closes while it is replaced; your data stays.","Telefon ini mahu pengesahannya sendiri. Aksara ditutup ketika digantikan; data anda kekal."))
            else Hero(uiLabel("Installing ","Memasang ")+number,uiLabel("Aksara will close. Your data stays.","Aksara akan tertutup. Data anda kekal.")){Progress(null)}
    }
    AksaraSettingsCluster(readable=true){
        Step(uiLabel("Downloaded","Dimuat turun"),uiLabel("Download","Muat turun"),total,0,step)
        Step(uiLabel("Verified","Disahkan"),uiLabel("Verification","Pengesahan"),uiLabel("Signed by Aksara","Ditandatangani Aksara"),1,step)
        Step(uiLabel("Installed","Dipasang"),uiLabel("Installation","Pemasangan"),uiLabel("A notification opens Aksara again","Notifikasi membuka Aksara semula"),2,step)
    }
}
@Composable private fun Step(done:String,name:String,note:String,index:Int,current:Int)=
    AksaraSettingsLine(if(index<current)done else name,if(index<current)"success" else if(index==current)"download" else "clock",note)

/** What was last merged on GitHub, and whether an APK of it exists. */
@Composable private fun LatestChange(commit:TodayCommit){
    val pull=commit.pullRequest
    val status=when{
        BuildConfig.SOURCE_COMMIT_SHA.equals(commit.sha,ignoreCase=true)->uiLabel("Installed","Dipasang")
        commit.releaseApk=="Lulus"->uiLabel("Released","Dikeluarkan")
        else->uiLabel("Not released yet","Belum dikeluarkan")
    }
    Box(Modifier.testTag("update-latest-change")){
        AksaraSettingsCluster(readable=true){
            AksaraSettingsLine(uiLabel("Latest on GitHub","Terkini di GitHub"),"git-branch",
                (if(pull==null)commit.message.lineSequence().first() else "PR #${pull.number}"+pull.title.let{if(it.isBlank())"" else " · $it"})+"\n"+status)
        }
    }
}

@Composable private fun ReleaseNotes(release:UpdateRelease){
    AksaraSettingsCluster(readable=true){
        Column(Modifier.fillMaxWidth().padding(vertical=10.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            for((heading,lines) in releaseNoteSections(release.notes)){
                AksaraText(heading,size=16f,line=21f,weight=650,color=AksaraColors.foregroundInk)
                lines.forEach{AksaraText(it,size=14f,line=20f,color=AksaraUnifiedGlass.primary)}
            }
            if(release.notes.isEmpty())AksaraText(uiLabel("No release notes were provided.","Tiada nota keluaran diberikan."),size=14f,line=20f)
        }
    }
}

/** Releases share a name, so the build number is what tells two of them apart. */
@Composable private fun withBuild(label:String,build:Long?)=if(build==null)label else label+" · "+uiLabel("Build $build","Binaan $build")
@Composable private fun Message(text:String)=AksaraText(text,Modifier.fillMaxWidth().padding(horizontal=12.dp).semantics{liveRegion=LiveRegionMode.Polite},size=14f,line=20f,textAlign=TextAlign.Center)
@Composable private fun UpdateAction(label:String,onClick:()->Unit)=AksaraButton(label,onClick,Modifier.fillMaxWidth().testTag("update-action"),size=15f,height=52.dp)
@Composable private fun Progress(value:Float?){
    val bar=Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50));val track=AksaraUnifiedGlass.muted.copy(alpha=.22f)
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
    UpdateProblem.INSTALL_BLOCKED->uiLabel("Android, Play Protect or a device policy blocked the installation. The installed version is unchanged.","Android, Play Protect atau polisi peranti menyekat pemasangan. Versi yang dipasang tidak berubah.")
    UpdateProblem.INSTALL_FAILED->uiLabel("Android could not install the release. The installed version is unchanged.","Android tidak dapat memasang keluaran ini. Versi yang dipasang tidak berubah.")
}
