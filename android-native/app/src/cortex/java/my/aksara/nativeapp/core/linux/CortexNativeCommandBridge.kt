package my.aksara.nativeapp.core.linux

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Environment as AndroidEnvironment
import androidx.core.content.ContextCompat
import my.aksara.nativeapp.R
import org.cortex.terminal.runtime.Environment
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.util.UUID

/**
 * Narrow file-backed IPC from the Ubuntu guest to Android APIs.
 * The guest can request only allowlisted operations; it never supplies intents,
 * component names, notification IDs, paths or shell fragments.
 */
internal object CortexNativeCommandBridge {
    private const val REQUEST = "tmp/aksara-native-request.json"
    private const val RESPONSE = "tmp/aksara-native-response.json"
    private const val LOCK = "tmp/.aksara-native.lock"
    /** 4096 characters as JSON: up to six bytes each when escaped, plus the envelope. */
    private const val MAX_REQUEST = 32L * 1024
    private const val MAX_VALUE = 4096
    private val requestId = Regex("[a-f0-9-]{36}")
    private const val CHANNEL = "aksara_native_terminal"

    internal fun validWebUrl(value: String): Boolean = runCatching {
        val uri = java.net.URI(value)
        uri.scheme in setOf("http", "https") && !uri.host.isNullOrBlank() &&
            uri.rawUserInfo == null && value.length <= 2048 &&
            value.none { it.isISOControl() }
    }.getOrDefault(false)

    internal fun supportedActions() = setOf(
        "status", "battery", "storage", "clipboard-get", "clipboard-set",
        "notify", "open", "share", "notification-settings", "storage-settings"
    )

    /** Why a request is not carried out, or null when it is allowed. */
    internal fun refusal(action: String, value: String): String? = when {
        action !in supportedActions() -> "Unsupported native operation"
        value.length > MAX_VALUE -> "Text is longer than $MAX_VALUE characters"
        value.any { it == '\u0000' } -> "Text contains a null character"
        action=="open" && !validWebUrl(value) -> "Only valid HTTP(S) URLs are allowed"
        action in setOf("share","notify") && value.isBlank() -> "Text is empty"
        else -> null
    }

    internal class Pending internal constructor(
        val id: String, val action: String, val value: String, internal val root: File,
        internal val gate: CortexNativeRequestGate,
    )

    private fun safeRoot(context: Context): File? {
        val root = Environment.getCortexRoot(context).canonicalFile
        val tmp = File(root,"tmp")
        return root.takeIf { !Files.isSymbolicLink(tmp.toPath()) && tmp.isDirectory && tmp.canonicalFile.parentFile == root }
    }

    private fun callerWaiting(root: File, id: String): Boolean = runCatching {
        val lock=File(root,LOCK)
        !Files.isSymbolicLink(lock.toPath()) && lock.isFile && lock.length() in 1..80 &&
            lock.canonicalFile.parentFile == File(root,"tmp").canonicalFile &&
            Files.newInputStream(lock.toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS).use {
                val bytes=it.readNBytes(81)
                bytes.size<=80 && bytes.toString(Charsets.UTF_8).trim()==id
            }
    }.getOrDefault(false)

    /** Consume a guest request exactly once. Only harmless metadata executes here; the rest
     * must pass the local owner's visible approval. No untrusted file can carry that approval. */
    fun poll(context: Context, owner:Any): Pending? {
        val root = safeRoot(context) ?: return null
        val request = File(root, REQUEST)
        if (!request.isFile || Files.isSymbolicLink(request.toPath()) ||
            !request.canonicalPath.startsWith(root.path + File.separator)) return null
        val payload = if (request.length() !in 1L..MAX_REQUEST) null
            else runCatching {
                Files.newInputStream(request.toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS).use {
                    val bytes=it.readNBytes((MAX_REQUEST+1).toInt())
                    if(bytes.size.toLong() in 1L..MAX_REQUEST) JSONObject(bytes.toString(Charsets.UTF_8)) else null
                }
            }.getOrNull()
        if (!request.delete()) return null
        val id = payload?.optString("id").orEmpty()
        if (payload == null || !id.matches(requestId)) return null
        val action = payload.optString("action")
        val value = payload.optString("value")
        val problem=refusal(action,value)
        if(problem!=null){ respond(root,id,Result.failure(IllegalArgumentException(problem)));return null }
        if(!CortexNativeRequestGate.requiresOwner(action)) {
            respond(root,id,runCatching { execute(context,action,value) })
            return null
        }
        if(!callerWaiting(root,id)) {
            respond(root,id,Result.failure(IllegalStateException("Guest request expired or is not waiting; retry from the terminal.")))
            return null
        }
        return Pending(id,action,value,root,CortexNativeRequestGate(owner,android.os.SystemClock.elapsedRealtime()))
    }

    fun current(context:Context,pending:Pending,owner:Any,foreground:Boolean):Boolean =
        safeRoot(context)==pending.root && pending.gate.current(owner,android.os.SystemClock.elapsedRealtime(),
            foreground,callerWaiting(pending.root,pending.id))

    /** The UI supplies the exact request object, not a caller-supplied action or payload. */
    fun approve(context:Context,pending:Pending,owner:Any,foreground:Boolean):Boolean {
        if(safeRoot(context)!=pending.root ||
            !pending.gate.approve(owner,android.os.SystemClock.elapsedRealtime(),foreground,callerWaiting(pending.root,pending.id))) {
            deny(pending,"Request expired or terminal changed. Retry.")
            return false
        }
        // Claim before executing; cancellation/timeout/double tap cannot replay an admitted side effect.
        if(!callerWaiting(pending.root,pending.id))return false
        val result=runCatching { execute(context,pending.action,pending.value) }
        return callerWaiting(pending.root,pending.id) && respond(pending.root,pending.id,result)
    }

    fun deny(pending:Pending, reason:String="The owner declined this Android request."):Boolean {
        if(!pending.gate.cancel() || !callerWaiting(pending.root,pending.id))return false
        return respond(pending.root,pending.id,Result.failure(IllegalStateException(reason)))
    }

    private fun respond(root:File,id:String,outcome:Result<String>):Boolean {
        val result=outcome.fold(
            onSuccess={JSONObject().put("id",id).put("ok",true).put("result",it)},
            onFailure={JSONObject().put("id",id).put("ok",false).put("error",(it.message?:"Native operation failed").take(300))}
        )
        val tmp=File(root,"tmp")
        if(Files.isSymbolicLink(tmp.toPath()) || !tmp.isDirectory || tmp.canonicalFile.parentFile!=root)return false
        val response=File(root,RESPONSE)
        if(Files.isSymbolicLink(response.toPath()) || !response.canonicalPath.startsWith(root.path+File.separator))return false
        val temp=File(root,"tmp/.aksara-native-response-"+UUID.randomUUID())
        return try {
            Files.newOutputStream(temp.toPath(),java.nio.file.StandardOpenOption.CREATE_NEW,
                java.nio.file.StandardOpenOption.WRITE).use { it.write(result.toString().toByteArray(Charsets.UTF_8)) }
            try {
                Files.move(temp.toPath(),response.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE)
            } catch(_:java.nio.file.AtomicMoveNotSupportedException) {
                Files.move(temp.toPath(),response.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            }
            true
        } catch(_:Exception) {
            temp.delete()
            false
        }
    }

    private fun execute(context: Context, action: String, value: String): String = when (action) {
        "status" -> {
            val storageState = when {
                AndroidEnvironment.isExternalStorageManager() -> "all_files_granted"
                else -> "saf_or_permission_required"
            }
            "clipboard=user_confirmation_required;notifications=" +
                (if (notificationsAllowed(context)) "available" else "permission_required") +
                ";storage=" + storageState +
                ";battery=available;share=user_confirmation_required;open=user_confirmation_required;settings=user_confirmation_required;notify=user_confirmation_required"
        }
        "battery" -> {
            val manager = context.getSystemService(BatteryManager::class.java)
                ?: error("Battery service unavailable")
            val level = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            val status = context.registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                ?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            "level=" + (if (level in 0..100) "$level%" else "unknown") +
                ";charging=" + (status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == BatteryManager.BATTERY_STATUS_FULL)
        }
        "storage" -> {
            val shared = AndroidEnvironment.getExternalStorageDirectory()
            "app_free_bytes=" + context.filesDir.usableSpace +
                ";shared_storage=" + (if (shared.isDirectory) shared.absolutePath else "unavailable") +
                ";all_files_access=" + AndroidEnvironment.isExternalStorageManager()
        }
        "clipboard-get" -> {
            val clipboard = context.getSystemService(ClipboardManager::class.java)
                ?: error("Clipboard service unavailable")
            val clip = clipboard.primaryClip
            if (clip == null) "empty" else {
                val item = clip.getItemAt(0)
                // Read the approved text/link only; never dereference an arbitrary clipboard ContentProvider.
                (item.text?.toString() ?: item.uri?.toString() ?: "").take(4096)
            }
        }
        "clipboard-set" -> {
            val clipboard = context.getSystemService(ClipboardManager::class.java)
                ?: error("Clipboard service unavailable")
            clipboard.setPrimaryClip(ClipData.newPlainText("Aksara Ubuntu", value))
            "copied"
        }
        "notify" -> {
            require(value.isNotBlank()) { "Notification text is empty" }
            check(notificationsAllowed(context)) { "POST_NOTIFICATIONS permission required; enable Aksara notifications in Android settings" }
            val manager = context.getSystemService(NotificationManager::class.java)
                ?: error("Notification service unavailable")
            if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "Aksara Ubuntu", NotificationManager.IMPORTANCE_DEFAULT)
                    .apply { setShowBadge(false) })
            val notification = Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.aksara_runtime_status)
                .setContentTitle("Aksara Ubuntu")
                .setContentText(value.take(180))
                .setAutoCancel(true)
                .build()
            manager.notify(7401, notification)
            "notification_sent"
        }
        "open" -> {
            require(validWebUrl(value)) { "Only valid HTTP(S) URLs are allowed" }
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(value))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            "browser_opened"
        }
        "share" -> {
            require(value.isNotBlank()) { "Share text is empty" }
            val intent = Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, value.take(4096))
            context.startActivity(Intent.createChooser(intent, "Share from Aksara Ubuntu")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            "share_sheet_opened"
        }
        "notification-settings" -> {
            val intent = if (Build.VERSION.SDK_INT >= 26) {
                Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
            } else {
                Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + context.packageName))
            }
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            "notification_settings_opened"
        }
        "storage-settings" -> {
            val intent = if (Build.VERSION.SDK_INT >= 30) {
                Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:" + context.packageName))
            } else {
                Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + context.packageName))
            }
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            "storage_settings_opened"
        }
        else -> error("Unsupported native operation")
    }

    private fun notificationsAllowed(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
}
