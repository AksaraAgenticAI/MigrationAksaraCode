package my.aksara.nativeapp

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import my.aksara.nativeapp.core.design.backgroundUiLabel

/** Every runtime permission Aksara can ask for. Each is requested by the feature that uses it, never at launch. */
internal enum class AksaraPermission(val permissions:List<String>,private val minSdk:Int=1,private val any:Boolean=false) {
    MICROPHONE(listOf(Manifest.permission.RECORD_AUDIO)),
    CAMERA(listOf(Manifest.permission.CAMERA)),
    /** Approximate location is enough for weather and prayer times. */
    LOCATION(listOf(Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.ACCESS_FINE_LOCATION),any=true),
    PRECISE_LOCATION(listOf(Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.ACCESS_FINE_LOCATION)),
    BLUETOOTH(listOf(Manifest.permission.BLUETOOTH_CONNECT)),
    NOTIFICATIONS(listOf(Manifest.permission.POST_NOTIFICATIONS),minSdk=33);

    fun granted(sdk:Int,check:(String)->Boolean):Boolean =
        sdk<minSdk||if(any)permissions.any(check) else permissions.all(check)
}

/**
 * One request at a time for the whole app. Android rejects a second dialog while one is open, so callers queue.
 * A queued caller that waited behind a refusal of the same permission is refused without a second dialog.
 */
internal class AksaraPermissionRequests(
    private val granted:(AksaraPermission)->Boolean,
    private val denials:Denials,
    private val clock:()->Long
) {
    interface Denials {
        fun has(permission:AksaraPermission):Boolean
        fun set(permission:AksaraPermission,denied:Boolean)
    }
    interface Host {
        /** True once Aksara is in the foreground and unlocked. False means nobody is there to answer. */
        suspend fun ready():Boolean
        fun rationale(permission:AksaraPermission):Boolean
        /** False when the dialog was interrupted before the user answered. */
        suspend fun prompt(permission:AksaraPermission):Boolean
        fun openSettings(permission:AksaraPermission)
    }
    private val lock=Mutex()
    private val refusals=mutableMapOf<AksaraPermission,Int>()
    var host:Host?=null

    /** [explicit]: the user pressed a control for this permission, so a permanent denial may open Android Settings. */
    suspend fun request(permission:AksaraPermission,explicit:Boolean):Boolean {
        if(granted(permission))return true
        val seen=refusals[permission]
        return lock.withLock {
            if(granted(permission))return true
            if(refusals[permission]!=seen)return false
            val current=host?:return false
            if(!current.ready())return false
            val before=current.rationale(permission)
            val previously=denials.has(permission)
            val started=clock()
            if(!current.prompt(permission))return false
            if(granted(permission)){
                denials.set(permission,false)
                // Results arrive before onResume. Resume the pending action only when its screen is visible again.
                return current.ready()
            }
            refusals[permission]=(refusals[permission]?:0)+1
            denials.set(permission,true)
            // Android answers a permanently denied permission at once and shows nothing.
            val silent=previously&&!before&&!current.rationale(permission)&&clock()-started<SILENT_MS
            if(silent&&explicit)current.openSettings(permission)
            false
        }
    }
    /** For permissions that improve a feature without being required by it. Never repeated after a refusal. */
    suspend fun offer(permission:AksaraPermission) {
        if(!granted(permission)&&!denials.has(permission))request(permission,explicit=false)
    }
    private companion object { const val SILENT_MS=600L }
}

internal object AksaraPermissions {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    @Volatile private var requests:AksaraPermissionRequests?=null

    fun granted(context:Context,permission:AksaraPermission):Boolean =
        permission.granted(Build.VERSION.SDK_INT){context.checkSelfPermission(it)==PackageManager.PERMISSION_GRANTED}

    private fun requests(context:Context):AksaraPermissionRequests = requests?:synchronized(this){
        requests?:create(context.applicationContext).also{requests=it}
    }
    private fun create(app:Context):AksaraPermissionRequests {
        val store=app.getSharedPreferences("aksara_permission_state",Context.MODE_PRIVATE)
        return AksaraPermissionRequests({granted(app,it)},object:AksaraPermissionRequests.Denials {
            override fun has(permission:AksaraPermission)=store.getBoolean(permission.name,false)
            override fun set(permission:AksaraPermission,denied:Boolean){
                store.edit().apply{if(denied)putBoolean(permission.name,true) else remove(permission.name)}.apply()
            }
        },android.os.SystemClock::elapsedRealtime)
    }
    suspend fun request(context:Context,permission:AksaraPermission,explicit:Boolean=false):Boolean =
        granted(context,permission)||withContext(Dispatchers.Main.immediate){requests(context).request(permission,explicit)}

    /** Work continues whatever the answer is: Android still runs it, only its notification stays hidden. */
    fun offerNotifications(context:Context) {
        val app=context.applicationContext
        scope.launch{requests(app).offer(AksaraPermission.NOTIFICATIONS)}
    }
    fun attach(context:Context,host:AksaraPermissionRequests.Host){requests(context).host=host}
    fun detach(context:Context,host:AksaraPermissionRequests.Host){requests(context).let{if(it.host===host)it.host=null}}
}

/** Create as an Activity property: Android requires the launcher before onStart. */
internal class AksaraPermissionHost(private val activity:ComponentActivity,private val unlocked:()->Boolean):AksaraPermissionRequests.Host {
    private var pending:CompletableDeferred<Boolean>?=null
    private val launcher=activity.registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){result->
        // After Activity recreation no caller is waiting: state refreshes on resume and nothing is replayed.
        // Android reports an interrupted dialog as an empty result.
        pending?.complete(result.isNotEmpty())
        pending=null
    }
    init {
        activity.lifecycle.addObserver(LifecycleEventObserver{_,event->
            when(event){
                Lifecycle.Event.ON_CREATE->AksaraPermissions.attach(activity,this)
                Lifecycle.Event.ON_DESTROY->{
                    AksaraPermissions.detach(activity,this)
                    pending?.complete(false)
                    pending=null
                }
                else->Unit
            }
        })
    }
    override suspend fun ready():Boolean =
        withTimeoutOrNull(3_000L){activity.lifecycle.currentStateFlow.first{it==Lifecycle.State.RESUMED}}!=null&&unlocked()
    override fun rationale(permission:AksaraPermission)=permission.permissions.any(activity::shouldShowRequestPermissionRationale)
    override suspend fun prompt(permission:AksaraPermission):Boolean {
        pending?.await()
        val answer=CompletableDeferred<Boolean>()
        pending=answer
        runCatching{launcher.launch(permission.permissions.toTypedArray())}.onFailure{
            pending=null
            android.util.Log.w("AksaraPermissions","Permission request could not start",it)
            return false
        }
        return answer.await()
    }
    override fun openSettings(permission:AksaraPermission){activity.openPermissionSettings()}
}

internal fun Activity.openPermissionSettings() {
    runCatching{startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:$packageName")))}
    Toast.makeText(this,backgroundUiLabel(this,"Allow this permission in Android Settings.","Benarkan kebenaran ini dalam Tetapan Android."),Toast.LENGTH_LONG).show()
}

internal class AksaraPermissionState(val granted:Boolean,
    /** The result callback is dropped when the requesting screen leaves composition. */
    val request:(explicit:Boolean,onResult:(Boolean)->Unit)->Unit)

/** Live permission state plus a contextual request, shared by every Compose feature. */
@Composable
internal fun rememberAksaraPermission(permission:AksaraPermission):AksaraPermissionState {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    var granted by remember(permission){mutableStateOf(AksaraPermissions.granted(context,permission))}
    DisposableEffect(lifecycle,permission){
        // Covers a return from Android Settings and a revocation while Aksara was in the background.
        val observer=LifecycleEventObserver{_,event->if(event==Lifecycle.Event.ON_RESUME)granted=AksaraPermissions.granted(context,permission)}
        lifecycle.addObserver(observer)
        onDispose{lifecycle.removeObserver(observer)}
    }
    val pending=remember(permission){arrayOfNulls<Job>(1)}
    val request:(Boolean,(Boolean)->Unit)->Unit=remember(permission){{explicit,onResult->
        if(AksaraPermissions.granted(context,permission)){granted=true;onResult(true)}
        else if(pending[0]?.isActive!=true)pending[0]=scope.launch{
            val allowed=AksaraPermissions.request(context,permission,explicit)
            granted=AksaraPermissions.granted(context,permission)
            onResult(allowed)
        }
    }}
    return AksaraPermissionState(granted,request)
}
