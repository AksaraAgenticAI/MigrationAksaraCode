package my.aksara.nativeapp.feature.browser

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.runtime.key
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.chat.ChatWallpaper

open class AksaraBrowserActivity : ComponentActivity() {
    private var activeBrowserView: WebView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        window.statusBarColor = AndroidColor.TRANSPARENT
        window.navigationBarColor = AndroidColor.TRANSPARENT
        window.isStatusBarContrastEnforced = false
        window.isNavigationBarContrastEnforced = false
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        val initialUrl = intent.getStringExtra(EXTRA_URL)?.takeIf(::isSafeWebUrl)
            ?: HOME_URL
        setContent {
            val appearance=remember { AksaraAppearanceController(this@AksaraBrowserActivity) }
            val wallpaperPhoto=rememberAksaraWallpaperPhoto(appearance)
            SideEffect {
                WindowInsetsControllerCompat(window,window.decorView).apply {
                    isAppearanceLightStatusBars=AksaraThemeState.isLight
                    isAppearanceLightNavigationBars=AksaraThemeState.isLight
                }
            }
            CompositionLocalProvider(LocalAksaraAppearance provides appearance,LocalAksaraWallpaperPhoto provides wallpaperPhoto) {
                AksaraBrowserScreen(
                    initialUrl = initialUrl,
                    onClose = { finish() },
                    onWebViewChanged = { activeBrowserView = it }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        activeBrowserView?.onResume()
    }

    override fun onPause() {
        activeBrowserView?.onPause()
        super.onPause()
    }

    companion object {
        const val EXTRA_URL = "my.aksara.nativeapp.cortex.browser.URL"
        private const val HOME_URL = "https://www.google.com"
    }
}

private const val BROWSER_HOME_URL = "https://www.google.com"

private fun isSafeWebUrl(value: String): Boolean {
    val uri = runCatching { Uri.parse(value) }.getOrNull() ?: return false
    return uri.scheme?.lowercase() in setOf("https", "http") &&
        !uri.host.isNullOrBlank() && uri.userInfo == null &&
        value.length <= 4096 && value.none { it.isISOControl() }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun AksaraBrowserScreen(
    initialUrl: String,
    onClose: () -> Unit,
    onWebViewChanged: (WebView?) -> Unit
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val haze = remember { HazeState() }
    var address by rememberSaveable { mutableStateOf(initialUrl) }
    var progress by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var pageTitle by remember { mutableStateOf("Aksara Browser") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var rendererGeneration by remember { mutableIntStateOf(0) }
    var historyRevision by remember { mutableIntStateOf(0) }

    // Only the empty/loading viewport is themed; never inject CSS into external content.
    val webBackdrop=if(AksaraThemeState.isLight)AksaraThemeState.background.toArgb() else AndroidColor.rgb(8, 14, 22)
    LaunchedEffect(webView,webBackdrop){webView?.setBackgroundColor(webBackdrop)}
    val canGoBack = remember(webView, historyRevision) { webView?.canGoBack() == true }
    val canGoForward = remember(webView, historyRevision) { webView?.canGoForward() == true }

    fun loadAddress() {
        val raw = address.trim()
        if (raw.isBlank()) return
        val candidate = when {
            raw.startsWith("https://", ignoreCase = true) ||
                raw.startsWith("http://", ignoreCase = true) -> raw
            raw.any { it.isWhitespace() } || !raw.contains('.') ->
                "https://www.google.com/search?q=${Uri.encode(raw)}"
            else -> "https://$raw"
        }
        if (!isSafeWebUrl(candidate)) {
            errorMessage = "Alamat ini bukan URL web yang sah."
            loading = false
            return
        }
        address = candidate
        errorMessage = null
        progress = 0
        loading = true
        keyboard?.hide()
        webView?.loadUrl(candidate)
    }

    fun recreateAfterRendererExit() {
        webView = null
        rendererGeneration += 1
        loading = false
    }

    BackHandler(enabled = canGoBack) {
        webView?.goBack()
        historyRevision += 1
    }

    CompositionLocalProvider(LocalBackdrop provides haze) {
        // Reserve real layout space for both chrome bars. Web content and
        // error overlays occupy only the weighted viewport, never system bars.
        Box(Modifier.fillMaxSize()) {
        ChatWallpaper(Modifier.fillMaxSize().hazeSource(haze),ocean=true)
        Column(
            Modifier.fillMaxSize()
                .safeDrawingPadding()
                .imePadding()
        ) {
            Column(
                Modifier.fillMaxWidth()
                    .padding(horizontal = 13.dp, vertical = 8.dp)
            ) {
                AksaraGlassSurface(
                    Modifier.fillMaxWidth(),
                    radius = 19.dp,
                    blur = 16.dp,
                    border = Color.Transparent,
                    role = LiquidGlassRole.Floating
                ) {
                    Row(
                        Modifier.fillMaxWidth().height(54.dp).padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AksaraIcon("globe", Modifier.size(20.dp), AksaraUnifiedGlass.primary)
                        Column(
                            Modifier.widthIn(min = 72.dp, max = 92.dp),
                            verticalArrangement = Arrangement.Center
                        ) {
                            AksaraText(
                                "AKSARA BROWSER",
                                size = 9.5f,
                                line = 12f,
                                weight = 700,
                                tracking = .45f,
                                color = AksaraUnifiedGlass.primary,
                                family = AksaraTypography.heading
                            )
                            AksaraText(
                                pageTitle,
                                size = 8f,
                                line = 10f,
                                color = AksaraUnifiedGlass.secondary,
                                readable = true,
                            )
                        }
                        AksaraIcon("search", Modifier.size(17.dp), AksaraUnifiedGlass.secondary)
                        BasicTextField(
                            value = address,
                            onValueChange = { newValue: String -> address = newValue },
                            modifier = Modifier.weight(1f).padding(vertical = 10.dp),
                            singleLine = true,
                            textStyle = AksaraTypography.style(
                                size = 11f,
                                line = 16f,
                                weight = 500,
                                color = AksaraUnifiedGlass.primary
                            ),
                            cursorBrush = SolidColor(AksaraUnifiedGlass.primary),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Uri,
                                imeAction = ImeAction.Go
                            ),
                            keyboardActions = KeyboardActions(onGo = { loadAddress() }),
                            decorationBox = { innerTextField: @Composable () -> Unit ->
                                Box {
                                    if (address.isBlank()) AksaraText(
                                        "URL atau carian",
                                        size = 10f,
                                        color = AksaraUnifiedGlass.muted
                                    )
                                    innerTextField()
                                }
                            }
                        )
                        if (loading) AksaraText(
                            "${progress.coerceIn(0, 99)}%",
                            size = 8f,
                            color = AksaraUnifiedGlass.primary
                        )
                        BrowserDockAction("Pergi", "arrow-right", { loadAddress() })
                        BrowserDockAction("Tutup browser", "close", onClose)
                    }
                }
                if (loading && progress in 1..99) {
                    androidx.compose.material3.LinearProgressIndicator(
                        progress = progress / 100f,
                        modifier = Modifier.fillMaxWidth().padding(top = 7.dp).height(2.dp).clip(CircleShape),
                        color = AksaraUnifiedGlass.primary,
                        trackColor = AksaraUnifiedGlass.primary.copy(alpha = .12f)
                    )
                }
            }

            Box(Modifier.fillMaxWidth().weight(1f)) {
                key(rendererGeneration) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { viewContext ->
                            // Default web content theme is light, independently of app chrome.
                            val lightConfiguration=android.content.res.Configuration(viewContext.resources.configuration).apply{
                                uiMode=(uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK.inv()) or
                                    android.content.res.Configuration.UI_MODE_NIGHT_NO
                            }
                            val lightContext=android.view.ContextThemeWrapper(
                                viewContext.createConfigurationContext(lightConfiguration),android.R.style.Theme_Material_Light_NoActionBar)
                            WebView(lightContext).apply {
                                setBackgroundColor(webBackdrop)
                                setLayerType(View.LAYER_TYPE_HARDWARE, null)
                                isFocusable = true
                                isFocusableInTouchMode = true
                                isVerticalScrollBarEnabled = false
                                isHorizontalScrollBarEnabled = false
    
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.databaseEnabled = false
                                settings.allowFileAccess = false
                                settings.allowContentAccess = false
                                settings.allowFileAccessFromFileURLs = false
                                settings.allowUniversalAccessFromFileURLs = false
                                settings.javaScriptCanOpenWindowsAutomatically = false
                                settings.setSupportMultipleWindows(false)
                                settings.mediaPlaybackRequiresUserGesture = true
                                settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                settings.safeBrowsingEnabled = true
                                settings.loadsImagesAutomatically = true
                                settings.cacheMode = android.webkit.WebSettings.LOAD_DEFAULT
                                settings.textZoom = 100
                                if(android.os.Build.VERSION.SDK_INT>=33)settings.isAlgorithmicDarkeningAllowed=false
    
                                CookieManager.getInstance().setAcceptCookie(true)
                                CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
    
                                webChromeClient = object : WebChromeClient() {
                                    override fun onProgressChanged(view: WebView, newProgress: Int) {
                                        progress = newProgress.coerceIn(0, 100)
                                        loading = newProgress < 100
                                    }
    
                                    override fun onReceivedTitle(view: WebView, title: String?) {
                                        if (!title.isNullOrBlank()) pageTitle = title
                                    }
                                }
    
                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(
                                        view: WebView,
                                        request: WebResourceRequest
                                    ): Boolean {
                                        val uri = request.url
                                        val scheme = uri.scheme?.lowercase()
                                        if (scheme in setOf("https", "http") &&
                                            !uri.host.isNullOrBlank() && uri.userInfo == null
                                        ) return false
    
                                        if (scheme in setOf("mailto", "tel")) {
                                            runCatching {
                                                viewContext.startActivity(Intent(Intent.ACTION_VIEW, uri))
                                            }
                                        }
                                        return true
                                    }
    
                                    override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                                        if (!url.isNullOrBlank() && isSafeWebUrl(url)) address = url
                                        errorMessage = null
                                        progress = 0
                                        loading = true
                                        historyRevision += 1
                                    }
    
                                    override fun onPageFinished(view: WebView, url: String?) {
                                        if (!url.isNullOrBlank() && isSafeWebUrl(url)) address = url
                                        pageTitle = view.title?.takeIf(String::isNotBlank) ?: "Aksara Browser"
                                        progress = 100
                                        loading = false
                                        historyRevision += 1
                                    }
    
                                    override fun onReceivedSslError(
                                        view: WebView,
                                        handler: SslErrorHandler,
                                        error: android.net.http.SslError
                                    ) {
                                        handler.cancel()
                                        errorMessage = "Sambungan selamat tidak dapat disahkan. Aksara Browser menyekat halaman ini."
                                        loading = false
                                        progress = 100
                                    }
    
                                    override fun onReceivedError(
                                        view: WebView,
                                        request: WebResourceRequest,
                                        error: WebResourceError
                                    ) {
                                        if (request.isForMainFrame) {
                                            errorMessage = error.description?.toString()
                                                ?.takeIf(String::isNotBlank)
                                                ?: "Halaman tidak dapat dicapai."
                                            loading = false
                                            progress = 100
                                        }
                                    }
    
                                    override fun onReceivedHttpError(
                                        view: WebView,
                                        request: WebResourceRequest,
                                        errorResponse: android.webkit.WebResourceResponse
                                    ) {
                                        if (request.isForMainFrame && errorResponse.statusCode >= 400) {
                                            errorMessage = "Pelayan membalas dengan kod HTTP ${errorResponse.statusCode}."
                                            loading = false
                                            progress = 100
                                        }
                                    }
    
                                    override fun onRenderProcessGone(
                                        view: WebView,
                                        detail: android.webkit.RenderProcessGoneDetail
                                    ): Boolean {
                                        errorMessage = "Enjin halaman terhenti. Muat semula untuk mulakan sesi web baharu."
                                        recreateAfterRendererExit()
                                        return true
                                    }
                                }
                            }.also {
                                webView = it
                                onWebViewChanged(it)
                            }
                        },
                        onRelease = { released ->
                            released.stopLoading()
                            released.destroy()
                            if (webView === released) {
                                webView = null
                                onWebViewChanged(null)
                            }
                        }
                    )
                }
    
                LaunchedEffect(webView, rendererGeneration) {
                    webView?.let { view ->
                        if (view.url.isNullOrBlank()) {
                            view.loadUrl(address.takeIf(::isSafeWebUrl) ?: initialUrl)
                        }
                    }
                }
    
                if (errorMessage != null) {
                    Box(
                        Modifier.fillMaxSize()
                            .background(AksaraThemeState.background.copy(alpha=.85f)),
                        contentAlignment = Alignment.Center
                    ) {
                        AksaraGlassSurface(
                            Modifier.fillMaxWidth().padding(horizontal = 26.dp),
                            radius = 25.dp,
                            blur = 18.dp,
                            brush = Brush.verticalGradient(
                                listOf(AksaraThemeState.background.copy(alpha = .85f), AksaraThemeState.background)
                            ),
                            border = AksaraUnifiedGlass.primary.copy(alpha = .18f),
                            role = LiquidGlassRole.Modal
                        ) {
                            Column(
                                Modifier.fillMaxWidth().padding(22.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                AksaraIcon("network", Modifier.size(32.dp), AksaraUnifiedGlass.primary)
                                AksaraText(
                                    "Halaman tak dapat dibuka",
                                    size = 17f,
                                    weight = 650,
                                    color = AksaraUnifiedGlass.primary
                                )
                                AksaraText(
                                    "Semak sambungan atau alamat web, kemudian cuba sekali lagi.",
                                    size = 12f,
                                    line = 18f,
                                    color = AksaraUnifiedGlass.secondary
                                )
                                AksaraText(
                                    errorMessage.orEmpty(),
                                    size = 10f,
                                    line = 15f,
                                    color = AksaraUnifiedGlass.muted
                                )
                                AksaraButton(
                                    "Cuba Lagi",
                                    onClick = {
                                        errorMessage = null
                                        if (webView == null) {
                                            rendererGeneration += 1
                                        } else {
                                            webView?.reload()
                                        }
                                        loading = true
                                        progress = 0
                                    },
                                    Modifier.fillMaxWidth(),
                                    icon = "refresh",
                                    height = 42.dp
                                )
                            }
                        }
                    }
                }
            }

            AksaraGlassSurface(
                Modifier.align(Alignment.CenterHorizontally)
                    .padding(horizontal = 18.dp, vertical = 9.dp),
                radius = 999.dp,
                blur = 17.dp,
                border = Color.Transparent,
                role = LiquidGlassRole.Floating
            ) {
                Row(
                    Modifier.height(54.dp).padding(horizontal = 9.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BrowserDockAction("Kembali", "arrow-left", {
                        webView?.goBack()
                        historyRevision += 1
                    }, enabled = canGoBack)
                    BrowserDockAction("Ke hadapan", "arrow-right", {
                        webView?.goForward()
                        historyRevision += 1
                    }, enabled = canGoForward)
                    BrowserDockAction("Laman utama", "home", {
                        address = BROWSER_HOME_URL
                        errorMessage = null
                        webView?.loadUrl(BROWSER_HOME_URL)
                    })
                    BrowserDockAction("Muat semula", "refresh", {
                        errorMessage = null
                        webView?.reload()
                    })
                    BrowserDockAction("Tutup browser", "close", onClose)
                }
            }
        }
        }
    }
}

@Composable
private fun BrowserDockAction(
    label: String,
    icon: String,
    onClick: () -> Unit,
    enabled: Boolean = true
) {
    Box(
        Modifier.size(40.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center
    ) {
        AksaraIcon(
            icon,
            Modifier.size(19.dp),
            if (enabled) AksaraUnifiedGlass.primary else AksaraUnifiedGlass.muted.copy(alpha = .35f)
        )
    }
}
