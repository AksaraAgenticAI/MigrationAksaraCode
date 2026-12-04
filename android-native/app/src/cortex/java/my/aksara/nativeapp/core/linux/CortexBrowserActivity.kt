package my.aksara.nativeapp.core.linux

import my.aksara.nativeapp.feature.browser.AksaraBrowserActivity

/**
 * Compatibility activity for the Cortex terminal bridge. The browser surface and
 * WebView lifecycle are shared with Aksara Hub; Cortex still enters through its
 * terminal command and this compatibility route.
 */
class CortexBrowserActivity : AksaraBrowserActivity() {
    companion object {
        const val EXTRA_URL = AksaraBrowserActivity.EXTRA_URL
    }
}
