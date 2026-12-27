package my.aksara.nativeapp.feature.update

import my.aksara.nativeapp.core.storage.hex
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import my.aksara.nativeapp.BuildConfig
import my.aksara.nativeapp.feature.chat.UnifiedNotificationEngine

/**
 * The process-wide updater. Main Chat, Cortex and the Dynamic Island observe the same [state].
 * It works only after a tap: nothing is checked, downloaded or installed by itself.
 */
internal object UpdateCenter {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val mutable=MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state:StateFlow<UpdateState> =mutable.asStateFlow()
    private val own=MutableStateFlow<UpdateRelease?>(null)
    /** The release in use, for its What's New. */
    val current:StateFlow<UpdateRelease?> =own.asStateFlow()
    @Volatile private var engine:UpdateEngine?=null
    @Volatile private var device:AndroidUpdateDevice?=null

    fun directory(context:Context)=File(context.noBackupFilesDir,"aksara-update")

    fun files(context:Context)=UpdateFiles(directory(context),BuildConfig.VERSION_CODE.toLong())

    private fun engine(context:Context):UpdateEngine=engine?:synchronized(this){
        engine?:run{
            val app=context.applicationContext
            val phone=AndroidUpdateDevice(app).also{device=it}
            UpdateEngine(UpdateTransport(),files(app),phone,BuildConfig.RELEASE_APPLICATION_ID,
                BuildConfig.RELEASE_CERTIFICATE_SHA256,scope,report={android.util.Log.w("AksaraUpdate","Update step failed",it)}).also{created->
                engine=created
                scope.launch{created.state.collect{mutable.value=it}}
                scope.launch{created.current.collect{own.value=it}}
            }
        }
    }
    fun open(context:Context)=engine(context).open()
    fun check(context:Context)=engine(context).check()
    fun downloadAndInstall(context:Context){
        engine(context).downloadAndInstall()
        if(engine(context).state.value.transferring){
            UpdateDownloadService.start(context.applicationContext)
            my.aksara.nativeapp.AksaraPermissions.offerNotifications(context)
        }
    }
    fun cancel(){engine?.cancel()}
    fun resumed(){engine?.resumed()}
    /** Shows Android's own confirmation again, for a dialog that was closed or arrived while Aksara was hidden. */
    fun confirm(context:Context){
        val intent=device?.confirmation
        if(intent==null){engine(context).askAgain();return}
        runCatching{context.startActivity(Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))}
    }
    fun allowInstalls(context:Context){
        runCatching{context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+context.packageName)))}
            .recoverCatching{context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES))}
    }
    internal fun installResult(context:Context,session:Int,status:Int,confirmation:Intent?,message:String?){
        val outcome=installOutcome(status,message)
        if(outcome!=InstallOutcome.CONFIRM&&outcome!=InstallOutcome.SUCCESS)android.util.Log.w("AksaraUpdate","Android ended the installation: $status $message")
        // Android may answer to a new process, after the one that asked was closed.
        if(!engine(context).installResult(session,if(outcome==InstallOutcome.CONFIRM&&confirmation==null)InstallOutcome.FAILED else outcome,installReason(message)))return
        device?.confirmation=confirmation.takeIf{outcome==InstallOutcome.CONFIRM}
        if(confirmation!=null&&outcome==InstallOutcome.CONFIRM)confirm(context)
    }
}

/** Android's words for the page: one short line, without the numbers of its session. */
internal fun installReason(message:String?):String? =message?.lineSequence()?.firstOrNull()?.trim()?.take(160)?.ifEmpty{null}

/** Android reports a refusal of its package verifier, such as Play Protect, with the same status as a press on Cancel. */
internal fun installOutcome(status:Int,message:String?=null):InstallOutcome=when(status){
    PackageInstaller.STATUS_PENDING_USER_ACTION->InstallOutcome.CONFIRM
    PackageInstaller.STATUS_SUCCESS->InstallOutcome.SUCCESS
    PackageInstaller.STATUS_FAILURE_ABORTED->if(message?.contains("VERIFICATION")==true)InstallOutcome.BLOCKED else InstallOutcome.ABORTED
    PackageInstaller.STATUS_FAILURE_BLOCKED->InstallOutcome.BLOCKED
    PackageInstaller.STATUS_FAILURE_INVALID->InstallOutcome.DAMAGED
    PackageInstaller.STATUS_FAILURE_CONFLICT->InstallOutcome.CERTIFICATE
    PackageInstaller.STATUS_FAILURE_INCOMPATIBLE->InstallOutcome.INCOMPATIBLE
    PackageInstaller.STATUS_FAILURE_STORAGE->InstallOutcome.STORAGE
    else->InstallOutcome.FAILED
}

private class AndroidUpdateDevice(private val app:Context):UpdateDevice {
    @Volatile var confirmation:Intent?=null
    override val sdk get()=Build.VERSION.SDK_INT
    override val abis:List<String> get()=Build.SUPPORTED_ABIS.toList()
    private val installer get()=app.packageManager.packageInstaller

    override fun installed()=facts(app.packageManager.getPackageInfo(app.packageName,PackageManager.GET_SIGNING_CERTIFICATES))
        ?:error("The installed signature cannot be read")
    /** Android verifies the APK signature itself while it collects these certificates. */
    override fun inspect(apk:File)=app.packageManager.getPackageArchiveInfo(apk.path,PackageManager.GET_SIGNING_CERTIFICATES)?.let(::facts)
    override fun mayInstall()=app.packageManager.canRequestPackageInstalls()

    private fun facts(info:PackageInfo):PackageFacts? {
        val signing=info.signingInfo?:return null
        val current=signing.apkContentsSigners.orEmpty().map{it.sha256()}.toSet()
        val lineage=if(signing.hasMultipleSigners())current else signing.signingCertificateHistory.orEmpty().map{it.sha256()}.toSet()+current
        return PackageFacts(info.packageName,info.longVersionCode,PackageSigners(current,lineage),
            info.applicationInfo?.minSdkVersion?:1,(info.applicationInfo?.flags?:0) and ApplicationInfo.FLAG_DEBUGGABLE!=0)
    }
    private fun android.content.pm.Signature.sha256()=MessageDigest.getInstance("SHA-256").digest(toByteArray()).hex()

    override fun abandon(){
        confirmation=null
        installer.mySessions.forEach{runCatching{installer.abandonSession(it.sessionId)}}
    }

    override fun waiting(session:Int)=installer.getSessionInfo(session)!=null
    // Android fills in the result, so the intent has to be mutable; it names this app's own receiver.
    @SuppressLint("RequestInstallPackagesPolicy")
    override fun install(apk:File,release:UpdateRelease,ask:Boolean,check:()->Unit,handing:(Int)->Unit){
        abandon()
        val parameters=PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply{
            setAppPackageName(release.applicationId)
            setSize(release.bytes)
            setInstallReason(PackageManager.INSTALL_REASON_USER)
            // The press on Download & Install is the consent. Android lets an app replace itself without asking again,
            // but the decision stays Android's: when it does ask, STATUS_PENDING_USER_ACTION shows its question.
            setRequireUserAction(if(ask)PackageInstaller.SessionParams.USER_ACTION_REQUIRED else PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id=try{installer.createSession(parameters)}catch(e:IOException){throw UpdateException(UpdateProblem.STORAGE,cause=e)}
        try{
            installer.openSession(id).use{opened->
                try{
                    opened.openWrite("aksara",0,release.bytes).use{output->
                        // The installer receives the very bytes that are hashed here, so a file changed after verification is refused.
                        apk.inputStream().use{input->copyVerified(input,release,check){buffer,count->output.write(buffer,0,count)}}
                        opened.fsync(output)
                    }
                }catch(e:IOException){throw UpdateException(UpdateProblem.STORAGE,cause=e)}
                check()
                handing(id)
                val result=PendingIntent.getBroadcast(app,id,Intent(app,UpdateReceiver::class.java).setAction(UpdateReceiver.RESULT),
                    PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                opened.commit(result.intentSender)
            }
        }catch(e:Throwable){
            runCatching{installer.abandonSession(id)}
            throw e
        }
    }
}

/** Not exported: receives this app's own install results, and Android's notice that the app was replaced. */
class UpdateReceiver:BroadcastReceiver(){
    override fun onReceive(context:Context,intent:Intent){
        when(intent.action){
            RESULT->{
                @Suppress("DEPRECATION")
                val confirmation=intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                UpdateCenter.installResult(context,intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID,0),
                    intent.getIntExtra(PackageInstaller.EXTRA_STATUS,PackageInstaller.STATUS_FAILURE),confirmation,intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
            }
            // The installed version no longer needs its own download.
            Intent.ACTION_MY_PACKAGE_REPLACED->{
                updated(context)
                val pending=goAsync()
                Thread{try{UpdateCenter.files(context).clear()}finally{pending.finish()}}.start()
            }
        }
    }
    /** Android closes an app that it replaces; this is the way back in. */
    private fun updated(context:Context){
        fun say(english:String,malay:String)=my.aksara.nativeapp.core.design.backgroundUiLabel(context,english,malay)
        UnifiedNotificationEngine.ensureChannel(context,"aksara_updated","Aksara · "+say("Updated","Telah dikemas kini"),android.app.NotificationManager.IMPORTANCE_DEFAULT)
        val open=PendingIntent.getActivity(context,75,my.aksara.nativeapp.NativeEntry.intent(context,"chat"),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val build=ReleaseIdentity.build
        UnifiedNotificationEngine.notify(context,7430,UnifiedNotificationEngine.build(context,"aksara_updated",0,say("Aksara is updated","Aksara telah dikemas kini"),
            if(build==null)say("Tap to open.","Tekan untuk buka.") else say("Build $build is ready. Tap to open.","Binaan $build sedia. Tekan untuk buka."),
            kind=UnifiedNotificationEngine.Kind.RESULT,open=open))
    }
    internal companion object{const val RESULT="my.aksara.nativeapp.UPDATE_RESULT"}
}
