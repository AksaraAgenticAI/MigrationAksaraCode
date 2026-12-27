package my.aksara.nativeapp.feature.update

import java.io.File
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal sealed interface UpdateState {
    /** The release this state is about, when there is one. */
    val release:UpdateRelease? get()=null
    data object Idle:UpdateState
    /** A development or test build: Android will not replace it with the official APK. */
    data class Unsupported(val development:Boolean):UpdateState
    data object Checking:UpdateState
    /** GitHub was reached and has no stable release. */
    data object NoRelease:UpdateState
    data class UpToDate(override val release:UpdateRelease):UpdateState
    data class Available(override val release:UpdateRelease,val downloaded:Long=0,val cancelled:Boolean=false):UpdateState
    data class Downloading(override val release:UpdateRelease,val received:Long,val bytesPerSecond:Long=0):UpdateState {
        val total get()=release.bytes
        val remaining get()=(total-received).coerceAtLeast(0)
        val fraction get()=(received.toDouble()/total).toFloat().coerceIn(0f,1f)
    }
    data class Verifying(override val release:UpdateRelease):UpdateState
    /** Verified. Android's "install unknown apps" switch for Aksara is still off. */
    data class NeedsPermission(override val release:UpdateRelease):UpdateState
    /** [awaitingUser]: Android's own confirmation has been requested and nothing is installed before it is accepted. */
    data class Installing(override val release:UpdateRelease,val awaitingUser:Boolean=false):UpdateState
    data class Installed(override val release:UpdateRelease):UpdateState
    /** With a [release] the same download can be retried; without one only a new check helps. */
    data class Failed(val problem:UpdateProblem,override val release:UpdateRelease?=null,val retryAtMillis:Long?=null,
        /** Android's own words about a refused installation. */ val reason:String?=null):UpdateState

    /** Work is running or Android is waiting for an answer. */
    val active get()=this is Checking||transferring||this is Installing
    /** Work that must continue while the app is in the background. */
    val transferring get()=this is Downloading||this is Verifying||this is Installing&&!awaitingUser
}

internal enum class InstallOutcome{CONFIRM,SUCCESS,/** Ended without an installation: by the person, or by Android itself. */ABORTED,BLOCKED,DAMAGED,CERTIFICATE,INCOMPATIBLE,STORAGE,FAILED}

/** The Android side of an update. Calls may block and run off the main thread. */
internal interface UpdateDevice {
    val sdk:Int
    val abis:List<String>
    fun installed():PackageFacts
    fun inspect(apk:File):PackageFacts?
    fun mayInstall():Boolean
    /** Streams the APK into an install session through [copyVerified] and commits only if that succeeded. [handing] is told its number just before.
     *  With [ask] Android always shows its own question; without it Android may replace Aksara at once. */
    fun install(apk:File,release:UpdateRelease,ask:Boolean,check:()->Unit,handing:(Int)->Unit)
    /** Whether Android still holds this session, given to it by an earlier process. */
    fun waiting(session:Int):Boolean
    /** Drops every session of this app that Android has not finished. */
    fun abandon()
}

/** Owns the only update operation of the process. Screens observe [state]; leaving or rotating them changes nothing. */
internal class UpdateEngine(
    private val transport:UpdateTransport,private val files:UpdateFiles,private val device:UpdateDevice,
    private val applicationId:String,private val certificate:String,
    private val scope:CoroutineScope,private val io:CoroutineDispatcher=Dispatchers.IO,private val clock:()->Long=System::nanoTime,
    private val report:(Exception)->Unit={}
) {
    private val mutable=MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state:StateFlow<UpdateState> =mutable.asStateFlow()
    private val own=MutableStateFlow<UpdateRelease?>(null)
    /** The release in use, once its notes are known on this phone. */
    val current:StateFlow<UpdateRelease?> =own.asStateFlow()
    private var turn=0
    private var job:Job?=null
    private var opened=false
    /** This phone refused an installation without its own question, so it is asked for one from now on. */
    @Volatile private var ask=false

    /** Reads what an earlier process left behind. Contacts nobody. */
    @Synchronized fun open(){
        if(opened)return
        opened=true
        start(UpdateState.Idle){
            val installed=device.installed()
            asking(installed)?.let{return@start it}
            val pending=files.pending()?.takeIf{it.versionCode>installed.versionCode}
            // A session that Android no longer holds may have been answered a moment ago, with the answer still on its way
            // here. Its number stays until that answer, a new installation or a new release replaces it.
            device.abandon()
            if(pending==null)files.clear()
            own.value=files.current
            unsupported(installed)?:pending?.let{UpdateState.Available(it,files.downloaded)}?:UpdateState.Idle
        }
    }
    /** Android may still be asking. Dropping its session would take the question away under the person's finger. */
    private fun asking(installed:PackageFacts):UpdateState? {
        val pending=files.pending()?.takeIf{it.versionCode>installed.versionCode}?:return null
        return if(unsupported(installed)==null&&files.session?.let(device::waiting)==true)UpdateState.Installing(pending,awaitingUser=true) else null
    }
    private fun abandon(){files.session=null;device.abandon()}
    /** Android answered about [session]. False when that is not the session this app is waiting for. */
    @Synchronized fun installResult(session:Int,outcome:InstallOutcome,reason:String?=null):Boolean {
        if(session!=files.session)return false
        if(state.value !is UpdateState.Installing){
            // The process that asked is gone. Its answer belongs to the release that it had verified. A check only looks
            // for news and gives way; a download is a newer request of the person.
            if(state.value.active&&state.value !is UpdateState.Checking)return false
            val release=files.pending()?:return false
            opened=true;turn++;job?.cancel()
            mutable.value=UpdateState.Installing(release)
            // A quiet refusal is told here instead of being tried again: this process may have no screen to ask on. The
            // next press goes through Android's question.
            if(!files.asked)ask=true
        }
        installResult(outcome,reason)
        return true
    }
    /** Asks again after the first question was lost with its process: Android gives its question only once. */
    @Synchronized fun askAgain(){
        val release=(state.value as? UpdateState.Installing)?.takeIf{it.awaitingUser}?.release?:return
        mutable.value=UpdateState.Available(release,files.downloaded)
        downloadAndInstall()
    }
    @Synchronized fun check(){
        if(state.value.active)return
        opened=true
        start(UpdateState.Checking){
            val installed=device.installed()
            unsupported(installed)?.let{return@start it}
            asking(installed)?.let{return@start it}
            val release=transport.latest(installed.versionCode,device.sdk,device.abis)
            when{
                release==null->{files.clear();UpdateState.NoRelease}
                release.versionCode<=installed.versionCode->{
                    files.clear();files.keepCurrent(release);own.value=files.current
                    UpdateState.UpToDate(release)
                }
                else->{files.prepare(release);UpdateState.Available(release,files.downloaded)}
            }
        }
    }
    @Synchronized fun downloadAndInstall(){
        val current=state.value
        val release=current.release?:return
        if(current !is UpdateState.Available&&current !is UpdateState.Failed&&current !is UpdateState.NeedsPermission)return
        install(release,if(current is UpdateState.NeedsPermission)UpdateState.Verifying(release) else UpdateState.Downloading(release,files.downloaded))
    }
    private fun install(release:UpdateRelease,first:UpdateState)=
        start(first){
            val installed=device.installed()
            unsupported(installed)?.let{return@start it}
            files.prepare(release)
            if(files.downloaded<release.bytes){
                // Android keeps its own copy of the APK while it installs.
                if(files.free<requiredBytes(release,files.downloaded))throw UpdateException(UpdateProblem.STORAGE)
                transport.download(release,files,meter(release,turnOf()))
            }
            publish(turnOf(),UpdateState.Verifying(release))
            val alive=coroutineContext
            try{
                files.apk.inputStream().use{copyVerified(it,release,{alive.ensureActive()})}
                UpdateTrust.rejection(device.inspect(files.apk),release,installed,certificate,device.sdk)?.let{throw UpdateException(it)}
                if(!device.mayInstall())return@start UpdateState.NeedsPermission(release)
                publish(turnOf(),UpdateState.Installing(release))
                files.session=null
                device.install(files.apk,release,ask,{alive.ensureActive()}){files.session=it}
            }catch(e:UpdateException){
                // Whatever failed verification is never offered to the installer again.
                if(e.problem in REJECTED)files.clear()
                throw e
            }
            null
        }
    /** The user came back, perhaps from Android's permission screen. */
    fun resumed(){
        if(state.value !is UpdateState.NeedsPermission)return
        scope.launch{if(withContext(io){device.mayInstall()}&&state.value is UpdateState.NeedsPermission)downloadAndInstall()}
    }
    /** Stops at once. The partial file stays for the next attempt. */
    @Synchronized fun cancel(){
        val current=state.value
        val release=current.release
        if(release==null||!current.transferring&&current !is UpdateState.Installing&&current !is UpdateState.NeedsPermission)return
        val stopped=job
        start(UpdateState.Available(release,files.downloaded,cancelled=true)){abandon();UpdateState.Available(release,files.downloaded,cancelled=true)}
        stopped?.cancel()
    }
    @Synchronized fun installResult(outcome:InstallOutcome,reason:String?=null){
        val current=state.value as? UpdateState.Installing?:return
        val release=current.release
        val asked=files.asked
        if(outcome==InstallOutcome.CONFIRM)files.questioned() else files.session=null
        // Nobody was asked, so nobody cancelled: Android, Play Protect or the maker of the phone does not accept a quiet
        // replacement. Android's usual question is the way that is left, and it is tried once.
        if(!asked&&!ask&&outcome in QUIETLY_REFUSED){ask=true;install(release,UpdateState.Verifying(release));return}
        mutable.value=when(outcome){
            InstallOutcome.CONFIRM->UpdateState.Installing(release,awaitingUser=true)
            // Android closes the app it replaces, so its answer usually reaches the new version, which has nothing left to do.
            InstallOutcome.SUCCESS->{files.clear();own.value=files.current;if(release.versionCode<=files.running)UpdateState.Idle else UpdateState.Installed(release)}
            InstallOutcome.ABORTED->if(asked)UpdateState.Available(release,files.downloaded,cancelled=true)
                else UpdateState.Failed(UpdateProblem.INSTALL_BLOCKED,release,reason=reason)
            InstallOutcome.DAMAGED->{files.clear();UpdateState.Failed(UpdateProblem.DAMAGED,release)}
            InstallOutcome.CERTIFICATE->{files.clear();UpdateState.Failed(UpdateProblem.WRONG_CERTIFICATE)}
            InstallOutcome.INCOMPATIBLE->UpdateState.Failed(UpdateProblem.INCOMPATIBLE,reason=reason)
            InstallOutcome.BLOCKED->UpdateState.Failed(UpdateProblem.INSTALL_BLOCKED,release,reason=reason)
            InstallOutcome.STORAGE->UpdateState.Failed(UpdateProblem.STORAGE,release)
            InstallOutcome.FAILED->UpdateState.Failed(UpdateProblem.INSTALL_FAILED,release,reason=reason)
        }
    }

    private fun unsupported(installed:PackageFacts):UpdateState? =
        if(UpdateTrust.updatable(installed,applicationId,certificate))null else UpdateState.Unsupported(installed.packageName!=applicationId)

    private class Turn(val number:Int):AbstractCoroutineContextElement(Turn){companion object Key:CoroutineContext.Key<Turn>}
    private suspend fun turnOf()=coroutineContext[Turn]!!.number
    @Synchronized private fun publish(number:Int,next:UpdateState){if(number==turn)mutable.value=next}

    /** Replaces the current operation. Its predecessor has left the files before [work] touches them. */
    private fun start(first:UpdateState,work:suspend CoroutineScope.()->UpdateState?){
        val previous=job
        val number=++turn
        mutable.value=first
        job=scope.launch(Turn(number)){
            previous?.join()
            val next=try{withContext(io,work)}
                catch(e:CancellationException){throw e}
                catch(e:UpdateException){UpdateState.Failed(e.problem,first.release.takeIf{e.problem !in FINAL},e.retryAtMillis)}
                catch(e:Exception){
                    report(e)
                    UpdateState.Failed(if(first.release==null)UpdateProblem.SERVER else UpdateProblem.INSTALL_FAILED,first.release)
                }
            next?.let{publish(number,it)}
        }
    }
    private fun meter(release:UpdateRelease,number:Int):(Long)->Unit {
        var at=clock();var from=-1L;var speed=0L
        return{received->
            if(from<0)from=received
            val now=clock();val elapsed=now-at
            if(elapsed>=250_000_000L||received==release.bytes){
                if(elapsed>0){
                    val measured=((received-from)*1e9/elapsed).toLong()
                    speed=if(speed==0L)measured else (speed*7+measured*3)/10
                }
                at=now;from=received
                publish(number,UpdateState.Downloading(release,received,speed))
            }
        }
    }
    companion object {
        const val MARGIN=128L*1024*1024
        fun requiredBytes(release:UpdateRelease,downloaded:Long)=release.bytes-downloaded+release.bytes+MARGIN
        /** A new download of the same release cannot change these. */
        private val FINAL=setOf(UpdateProblem.WRONG_PACKAGE,UpdateProblem.WRONG_CERTIFICATE,UpdateProblem.VERSION_MISMATCH,UpdateProblem.NOT_NEWER,UpdateProblem.INCOMPATIBLE)
        private val QUIETLY_REFUSED=setOf(InstallOutcome.ABORTED,InstallOutcome.BLOCKED,InstallOutcome.FAILED)
        private val REJECTED=FINAL+UpdateProblem.DAMAGED
    }
}
