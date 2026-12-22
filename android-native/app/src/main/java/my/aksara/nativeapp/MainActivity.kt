package my.aksara.nativeapp

import android.os.Bundle
import android.content.Intent
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.delay
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.os.Build
import android.view.animation.DecelerateInterpolator
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.view.View
import androidx.metrics.performance.JankStats
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import my.aksara.nativeapp.feature.chat.AksaraApp
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import androidx.activity.compose.BackHandler
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import my.aksara.nativeapp.core.design.*
import androidx.lifecycle.lifecycleScope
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
    private fun refreshForeground(){
        my.aksara.nativeapp.feature.chat.DeviceLinkForeground.active.value=!vaultLocked.value&&lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
    }
    private fun initializeStorage() {
        if (!BuildConfig.CORTEX_PREVIEW || !android.os.Environment.isExternalStorageManager()) return
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { runCatching { AksaraSharedStorage.initialize(applicationContext) }.onFailure { android.util.Log.w("AksaraStorage","Initialization failed",it) } }
        }
    }
    private val vaultLocked=MutableStateFlow(false)
    private val vaultEnabled=MutableStateFlow(false)
    private val vaultStatus=MutableStateFlow("")
    private var backgroundAt=0L
    private var authentication:android.os.CancellationSignal?=null
    private fun vaultPrefs()=getSharedPreferences("aksara_vault_gate",MODE_PRIVATE)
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
        if(locked)window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        vaultLocked.value=locked
        refreshCapturePolicy()
    }
    private fun applyVault(enabled:Boolean, persist:Boolean=true){
        if(persist) vaultPrefs().edit().putBoolean("enabled",enabled).apply()
        vaultEnabled.value=enabled
        refreshCapturePolicy()
    }
    internal fun vaultActive()=vaultEnabled.value
    internal fun setVaultEnabled(next:Boolean){
        if(next==vaultEnabled.value||vaultAuthentication.value||vaultLocked.value)return
        authenticateVault {
            applyVault(next)
            setVaultLocked(false)
            vaultStatus.value=""
        }
    }
    internal fun toggleVault()=setVaultEnabled(!vaultEnabled.value)
    internal fun lockVault(){if(vaultEnabled.value){
        chatReady=false
        my.aksara.nativeapp.feature.chat.DeviceLinkForeground.active.value=false;setVaultLocked(true);vaultStatus.value=""
    }}
    private fun authenticateVault(success:()->Unit){
        if(authentication!=null)return
        val manager=getSystemService(android.hardware.biometrics.BiometricManager::class.java)
        val methods=android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG or
            android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if(manager==null||manager.canAuthenticate(methods)!=android.hardware.biometrics.BiometricManager.BIOMETRIC_SUCCESS){
            vaultStatus.value="Biometrik atau kunci skrin peranti tidak tersedia."
            android.widget.Toast.makeText(this,vaultStatus.value,android.widget.Toast.LENGTH_LONG).show()
            return
        }
        val signal=android.os.CancellationSignal()
        authentication=signal
        vaultAuthentication.value=true;refreshCapturePolicy()
        try{
            android.hardware.biometrics.BiometricPrompt.Builder(this)
                .setTitle("Aksara · Sahkan identiti").setSubtitle("Biometrik atau kunci skrin")
                .setAllowedAuthenticators(methods).build().authenticate(signal,mainExecutor,
                    object:android.hardware.biometrics.BiometricPrompt.AuthenticationCallback(){
                        override fun onAuthenticationSucceeded(result:android.hardware.biometrics.BiometricPrompt.AuthenticationResult){
                            if(authentication!==signal)return
                            authentication=null;vaultAuthentication.value=false;vaultStatus.value="";success();refreshCapturePolicy()
                        }
                        override fun onAuthenticationError(errorCode:Int,errString:CharSequence){
                            if(authentication!==signal)return
                            authentication=null;vaultAuthentication.value=false;vaultStatus.value=errString.toString().take(120);refreshCapturePolicy()
                        }
                    })
        }catch(e:Exception){authentication=null;vaultAuthentication.value=false;vaultStatus.value="Pengesahan tidak tersedia.";refreshCapturePolicy()}
    }
    private var perfStats: JankStats? = null
    // One-shot platform splash pulse; never hold the first application frame.
    private var startupPulse: AnimatorSet? = null
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        my.aksara.nativeapp.core.network.InstallationToken.install(applicationContext)
        my.aksara.nativeapp.core.network.InstallationToken.refreshAsync()
        my.aksara.nativeapp.feature.chat.AmbientAppEntry.install(application)
        my.aksara.nativeapp.feature.chat.CameraVisionDiagnostics.install(this)
        my.aksara.nativeapp.feature.chat.AutonomousMediaService.openFromIntent(intent)
        // The platform splash remains visible until the first app frame is ready.
        // Animate its exit, not a second artificial loading screen.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            splashScreen.setOnExitAnimationListener { provider ->
                val splash = provider
                val icon = provider.iconView
                if (icon != null) {
                    val pulseX = ObjectAnimator.ofFloat(icon, View.SCALE_X, 0.97f, 1.055f, 1.0f)
                    val pulseY = ObjectAnimator.ofFloat(icon, View.SCALE_Y, 0.94f, 1.10f, 1.0f)
                    val pulseAlpha = ObjectAnimator.ofFloat(icon, View.ALPHA, 0.86f, 1.0f, 1.0f)
                    startupPulse = AnimatorSet().apply {
                        playTogether(pulseX, pulseY, pulseAlpha)
                        duration = 410L
                        interpolator = DecelerateInterpolator()
                        start()
                    }
                }
                splash.animate().alpha(0f).setStartDelay(170L).setDuration(390L)
                    .setInterpolator(DecelerateInterpolator())
                    .withEndAction {
                        startupPulse?.cancel()
                        startupPulse = null
                        provider.remove()
                    }.start()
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
        // Shortcut registration uses Binder and is independent of vault/first-frame readiness.
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching { NativeEntry.shortcuts(applicationContext) }
        }
        refreshForeground()
        setContent {
            val request by launchRequest.collectAsStateWithLifecycle()
            val locked by vaultLocked.collectAsStateWithLifecycle()
            val notice by vaultStatus.collectAsStateWithLifecycle()
            if(locked) my.aksara.nativeapp.feature.chat.AksaraVaultGate(notice){authenticateVault{setVaultLocked(false);refreshForeground()}}
            else {
                AksaraApp(vm=my.aksara.nativeapp.feature.chat.ChatRuntimeOwner.model(application),nativeRequest=request,
                    onNativeConsumed={ id -> if(launchRequest.value?.id==id)launchRequest.value=null })
                LaunchedEffect(Unit){
                    // Let Chat and its wallpaper complete composition and first draw.
                    withFrameNanos{}
                    withFrameNanos{}
                    delay(650L)
                    chatReady=true
                    if (BuildConfig.CORTEX_PREVIEW) my.aksara.nativeapp.feature.chat.AksaraRuntimeService.start(this@MainActivity)
                    refreshForeground()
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

    override fun onResume(){super.onResume();initializeStorage();refreshForeground();if(chatReady && !vaultLocked.value && BuildConfig.CORTEX_PREVIEW) my.aksara.nativeapp.feature.chat.AksaraRuntimeService.start(this)}
    override fun onPause(){my.aksara.nativeapp.feature.chat.DeviceLinkForeground.active.value=false;super.onPause()}
    override fun onStop() {
        backgroundAt=android.os.SystemClock.elapsedRealtime()
        refreshCapturePolicy()
        perfStats?.isTrackingEnabled = false
        super.onStop()
    }

    override fun onDestroy(){authentication?.cancel();authentication=null;super.onDestroy()}

    override fun onStart() {
        super.onStart()
        if(vaultEnabled.value && backgroundAt>0L && android.os.SystemClock.elapsedRealtime()-backgroundAt>=60_000L)lockVault()
        backgroundAt=0L
        refreshCapturePolicy()
        perfStats?.isTrackingEnabled = true
    }
}
