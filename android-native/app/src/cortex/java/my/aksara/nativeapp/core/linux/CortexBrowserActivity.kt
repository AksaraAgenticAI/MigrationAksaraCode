package my.aksara.nativeapp.core.linux

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Bundle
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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

class CortexBrowserActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val initialUrl = intent.getStringExtra(EXTRA_URL)?.takeIf(::isSafeWebUrl)
            ?: "https://github.com"
        setContent { CortexBrowserScreen(initialUrl = initialUrl, onClose = { finish() }) }
    }

    companion object {
        const val EXTRA_URL = "my.aksara.nativeapp.cortex.browser.URL"
    }
}

private fun isSafeWebUrl(value: String): Boolean {
    val uri = runCatching { Uri.parse(value) }.getOrNull() ?: return false
    return uri.scheme in setOf("https", "http") && !uri.host.isNullOrBlank() &&
        uri.userInfo == null && value.length <= 4096 && value.none { it.isISOControl() }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun CortexBrowserScreen(initialUrl: String, onClose: () -> Unit) {
    val context = LocalContext.current
    var address by rememberSaveable { mutableStateOf(initialUrl) }
    var progress by remember { mutableIntStateOf(0) }
    var webView by remember { mutableStateOf<WebView?>(null) }

    fun loadAddress() {
        val raw = address.trim()
        val candidate = if (raw.contains("://")) raw else "https://$raw"
        if (isSafeWebUrl(candidate)) {
            address = candidate
            webView?.loadUrl(candidate)
        }
    }

    BackHandler(enabled = webView?.canGoBack() == true) { webView?.goBack() }
    DisposableEffect(webView) {
        onDispose {
            webView?.stopLoading()
            webView?.destroy()
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF0A111A)) {
        Column(Modifier.fillMaxSize().background(Color(0xFF0A111A))) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text("CORTEX BROWSER", color = Color(0xFFE8D4A8), fontSize = 13.sp)
                    Text("Private WebView session", color = Color(0xFF9EABB9), fontSize = 11.sp)
                }
                TextButton(onClick = onClose) { Text("Close", color = Color(0xFFE8D4A8)) }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    label = { Text("Address or URL") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { loadAddress() })
                )
                Button(onClick = { loadAddress() }, modifier = Modifier.padding(start = 8.dp)) {
                    Text("Go")
                }
            }
            if (progress in 1..99) {
                androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            AndroidView(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                factory = { viewContext ->
                    WebView(viewContext).apply {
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
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView, newProgress: Int) {
                                progress = newProgress
                            }
                        }
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                val uri = request.url
                                if (uri.scheme in setOf("https", "http") && !uri.host.isNullOrBlank() && uri.userInfo == null) {
                                    return false
                                }
                                if (uri.scheme in setOf("mailto", "tel")) {
                                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                                }
                                return true
                            }

                            override fun onPageFinished(view: WebView, url: String?) {
                                if (!url.isNullOrBlank() && isSafeWebUrl(url)) address = url
                                progress = 100
                            }

                            override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: android.net.http.SslError) {
                                handler.cancel()
                            }

                            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                                if (request.isForMainFrame) progress = 100
                            }

                            override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                                progress = 100
                                return true
                            }
                        }
                        if (isSafeWebUrl(initialUrl)) loadUrl(initialUrl)
                        webView = this
                    }
                }
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = { webView?.takeIf { it.canGoBack() }?.goBack() }) { Text("‹ Back", color = Color(0xFFE8D4A8)) }
                TextButton(onClick = { webView?.takeIf { it.canGoForward() }?.goForward() }) { Text("Forward ›", color = Color(0xFFE8D4A8)) }
                TextButton(onClick = { webView?.reload() }) { Text("Reload", color = Color(0xFFE8D4A8)) }
            }
        }
    }
}
