package my.aksara.nativeapp

import android.os.Bundle
import android.content.Intent
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.delay
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.view.animation.DecelerateInterpolator
import androidx.metrics.performance.JankStats
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import my.aksara.nativeapp.feature.chat.AksaraApp
import androidx.compose.foundation.layout.*
import my.aksara.nativeapp.core.apps.AppPresence
import my.aksara.nativeapp.core.apps.AppWarmUp
import my.aksara.nativeapp.core.design.*
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import androidx.activity.compose.ReportDrawn
import androidx.activity.compose.ReportDrawnWhen
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val launchRequest = MutableStateFlow<NativeLaunch?>(null)
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        my.aksara.nativeapp.feature.chat.AutonomousMediaService.openFromIntent(intent)
        launchRequest.value=runCatching{NativeEntry.parse(intent)}.getOrNull()
    }
    // Aksara asks for nothing at launch. Features request their own permission through this host.
    private var chatReady=false
    @Suppress("unused") private val permissionHost=AksaraPermissionHost(this){!vaultLocked.value}
    private fun initializeStorage() {
        if (!android.os.Environment.isExternalStorageManager()) return
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { runCatching { AksaraSharedStorage.initialize(applicationContext) }.onFailure { android.util.Log.w("AksaraStorage","Initialization failed",it) } }
        }
    }
    private val vaultLocked=MutableStateFlow(false)
    private val vaultEnabled=MutableStateFlow(false)
    private val vaultStatus=MutableStateFlow("")
    private var backgroundAt=0L
    private var authentication:android.os.CancellationSignal?=null
    private fun vaultPrefs()=getSharedPreferences(AksaraIdentity.PREFERENCES,MODE_PRIVATE)
    private val captureOwners=mutableSetOf<Any>()
    internal val vaultEnabledState:kotlinx.coroutines.flow.StateFlow<Boolean> get()=vaultEnabled
    internal val vaultNoticeState:kotlinx.coroutines.flow.StateFlow<String> get()=vaultStatus
    private val vaultAuthentication=MutableStateFlow(false)
    internal val vaultAuthenticationState:kotlinx.coroutines.flow.StateFlow<Boolean> get()=vaultAuthentication
    private fun refreshCapturePolicy(){
        val protected=VaultCapturePolicy.blocks(vaultLocked.value,vaultAuthentication.value,captureOwners.isNotEmpty(),vaultEnabled.value&&backgroundAt>0L)
        if(protected)window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        if(android.os.Build.VERSION.SDK_INT>=33)setRecentsScreenshotEnabled(!vaultEnabled.value&&!protected)
    }
    internal fun protectSensitiveCapture(owner:Any,protected:Boolean){
        if(protected)captureOwners.add(owner) else captureOwners.remove(owner)
        refreshCapturePolicy()
    }
    private fun setVaultLocked(locked:Boolean){
        // Secure the window before exposing a lock transition.
        if(locked){
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            if(my.aksara.nativeapp.feature.dive.DiveRuntime.state.value.session.isActive)
                my.aksara.nativeapp.feature.dive.DiveIslandRuntime.stop(this)
        }
        vaultLocked.value=locked
        refreshCapturePolicy()
    }
    private fun applyVault(enabled:Boolean, persist:Boolean=true){
        if(persist) vaultPrefs().edit().putBoolean("enabled",enabled).apply()
        vaultEnabled.value=enabled
        refreshCapturePolicy()
    }
    internal fun setVaultEnabled(next:Boolean){
        if(next==vaultEnabled.value||vaultAuthentication.value||vaultLocked.value)return
        authenticateVault {
            applyVault(next)
            setVaultLocked(false)
            vaultStatus.value=""
        }
    }
    internal fun lockVault(){if(vaultEnabled.value){
        chatReady=false
        setVaultLocked(true);vaultStatus.value=""
    }}
    private fun authenticateVault(success:()->Unit){
        if(authentication!=null)return
        if(!AksaraIdentity.available(this)){
            vaultStatus.value="Biometrics or a screen lock is not available on this device."
            android.widget.Toast.makeText(this,vaultStatus.value,android.widget.Toast.LENGTH_LONG).show()
            return
        }
        val signal=android.os.CancellationSignal()
        authentication=signal
        vaultAuthentication.value=true;refreshCapturePolicy()
        try{
            AksaraIdentity.confirm(this,signal,{
                if(authentication===signal){authentication=null;vaultAuthentication.value=false;vaultStatus.value="";success();refreshCapturePolicy()}
            },{message->
                if(authentication===signal){authentication=null;vaultAuthentication.value=false;vaultStatus.value=message;refreshCapturePolicy()}
            })
        }catch(e:Exception){authentication=null;vaultAuthentication.value=false;vaultStatus.value="Authentication is unavailable.";refreshCapturePolicy()}
    }
    /** With an app of the Dashboard below it, closing Aksara would show that app. Back leaves the task instead, as it does without one. */
    private val leaveAppsBehind=object:androidx.activity.OnBackPressedCallback(false){override fun handleOnBackPressed(){moveTaskToBack(true)}}
    private companion object{val open=mutableSetOf<MainActivity>();const val SPLASH_WAIT_MS=600L;const val SPLASH_FADE_MS=360L}
    private var perfStats: JankStats? = null
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Aksara and the apps of its Dashboard are windows of one task. Its icon brings the task back as it was left;
        // some launchers ask for a new window as well, and the one that is open would then be hidden behind it.
        if(savedInstanceState==null&&!isTaskRoot&&intent?.action==Intent.ACTION_MAIN&&open.any{!it.isFinishing}){finish();return}
        open.add(this)
        onBackPressedDispatcher.addCallback(this,leaveAppsBehind)
        lifecycleScope.launch(Dispatchers.Default) { runCatching { FluidityTypography.warm(applicationContext) } }
        my.aksara.nativeapp.core.network.InstallationToken.install(applicationContext)
        my.aksara.nativeapp.core.network.InstallationToken.refreshAsync()
        my.aksara.nativeapp.feature.chat.AmbientAppEntry.install(application)
        my.aksara.nativeapp.feature.chat.AutonomousMediaService.openFromIntent(intent)
        // The wallpaper is read while Android's splash is up and before anything is composed.
        val wallpaper=lifecycleScope.launch{my.aksara.nativeapp.feature.chat.warmLiveWallpaper(applicationContext)}
        // Android's splash stays until the first frame of Aksara is ready. It then waits only for what is nearly done, the
        // quill and the wallpaper, and dissolves over the same logo. The frame below it is not held.
        splashScreen.setOnExitAnimationListener{splash->
            lifecycleScope.launch{
                val began=splash.iconAnimationStart?.toEpochMilli();val length=splash.iconAnimationDuration?.toMillis()?:0L
                if(aksaraAnimationsEnabled())kotlinx.coroutines.withTimeoutOrNull(SPLASH_WAIT_MS){
                    if(began!=null)delay((began+length-System.currentTimeMillis()).coerceIn(0L,length))
                    wallpaper.join()
                }
                my.aksara.nativeapp.feature.splash.LaunchWelcome.splashLeaves()
                // The icon may lie on a surface of its own, which does not fade with its parent.
                splash.iconView?.animate()?.alpha(0f)?.setStartDelay(SPLASH_FADE_MS/2)?.setDuration(SPLASH_FADE_MS/2)?.start()
                splash.animate().alpha(0f).setDuration(SPLASH_FADE_MS).setInterpolator(DecelerateInterpolator())
                    .withEndAction{splash.remove()}.start()
            }
        }
        setTheme(R.style.Theme_Aksara)
        enableEdgeToEdge()
        WindowCompat.getInsetsController(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        val enabled=vaultPrefs().getBoolean("enabled",false)
        setVaultLocked(enabled)
        applyVault(enabled,persist=false)
        if(savedInstanceState==null) launchRequest.value=runCatching{NativeEntry.parse(intent)}.getOrNull()
        my.aksara.nativeapp.feature.splash.LaunchWelcome.begin(plain=savedInstanceState==null&&!enabled&&launchRequest.value==null&&intent?.action==Intent.ACTION_MAIN)
        // Shortcut registration uses Binder and is independent of vault/first-frame readiness.
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching { NativeEntry.shortcuts(applicationContext) }
        }
        setContent {
            val request by launchRequest.collectAsStateWithLifecycle()
            val locked by vaultLocked.collectAsStateWithLifecycle()
            val notice by vaultStatus.collectAsStateWithLifecycle()
            if(locked) {
                my.aksara.nativeapp.feature.chat.AksaraVaultGate(notice){authenticateVault{setVaultLocked(false)}}
                ReportDrawn()
            } else {
                val model=remember{my.aksara.nativeapp.feature.chat.ChatRuntimeOwner.model(application)}
                val storageReady by remember(model){model.state.map{it.loaded}.distinctUntilChanged()}
                    .collectAsStateWithLifecycle(initialValue=model.state.value.loaded)
                // TTFD is actual restored chat readiness, not a fixed splash delay.
                ReportDrawnWhen { storageReady }
                AksaraApp(vm=model,nativeRequest=request,
                    onNativeConsumed={ id -> if(launchRequest.value?.id==id)launchRequest.value=null })
                LaunchedEffect(Unit){
                    // Let Chat and its wallpaper complete composition and first draw.
                    withFrameNanos{}
                    withFrameNanos{}
                    delay(650L)
                    chatReady=true
                    my.aksara.nativeapp.feature.chat.AksaraRuntimeService.start(this@MainActivity)
                }
                // One owner for optional process preparation. Cancel its binding when
                // a chat starts, the vault locks, or this activity loses foreground.
                LaunchedEffect(model) {
                    lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                        val chatIdle=model.state.map { it.loaded && !it.busy }.distinctUntilChanged()
                        val nativeIdle=my.aksara.nativeapp.feature.chat.NativeRuntimeBus.state.map { snapshot ->
                            snapshot.latest.values.none { signal ->
                                signal.startedAtElapsedMs>0L && (signal.module.startsWith("voice.") || signal.module.startsWith("dive.") ||
                                    signal.module=="dreaming.memory" || signal.module.startsWith("cortex.agent.") ||
                                    signal.module.startsWith("execution.headless."))
                            }
                        }.distinctUntilChanged()
                        combine(chatIdle,nativeIdle){chat,native->chat&&native}.distinctUntilChanged().collectLatest { idle ->
                            if (idle) {
                                delay(1_500L)
                                AppWarmUp.start(applicationContext)
                            }
                        }
                    }
                }
            }
        }
        // Debug-only, explicit opt-in. Never record personal content or location.
        if (BuildConfig.DEBUG && intent?.getBooleanExtra("aksara_perf_trace", false) == true) {
            perfStats = JankStats.createAndTrack(window) { frame ->
                AksaraPerfFrames.accept(frame.isJank, frame.frameDurationUiNanos)
            }
        }
    }

    override fun onUserInteraction(){super.onUserInteraction();AppWarmUp.interacted()}

    override fun onResume(){super.onResume();leaveAppsBehind.isEnabled=!isTaskRoot;initializeStorage();if(chatReady && !vaultLocked.value) my.aksara.nativeapp.feature.chat.AksaraRuntimeService.start(this)}
    override fun onStop() {
        backgroundAt=android.os.SystemClock.elapsedRealtime()
        refreshCapturePolicy()
        perfStats?.isTrackingEnabled = false
        super.onStop()
    }

    override fun onDestroy(){open.remove(this);authentication?.cancel();authentication=null;super.onDestroy()}

    override fun onStart() {
        super.onStart()
        if(vaultEnabled.value && backgroundAt>0L && AppPresence.away(AppPresence.read(applicationContext),backgroundAt,android.os.SystemClock.elapsedRealtime()))lockVault()
        backgroundAt=0L
        refreshCapturePolicy()
        perfStats?.isTrackingEnabled = true
    }
}
