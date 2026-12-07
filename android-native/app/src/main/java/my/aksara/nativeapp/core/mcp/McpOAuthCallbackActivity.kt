package my.aksara.nativeapp.core.mcp

import android.app.Activity
import android.os.Bundle
import android.widget.Toast
import kotlinx.coroutines.*

/** Only the exact callback path and a live single-use state can complete authorization. */
class McpOAuthCallbackActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val callback = intent?.data
        if (callback == null) { finish(); return }
        scope.launch {
            val notice = try { McpOAuth.finish(applicationContext, callback) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { "MCP OAuth authorization failed or expired." }
            Toast.makeText(applicationContext, notice, Toast.LENGTH_LONG).show()
            finish()
        }
    }
    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
