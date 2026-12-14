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

    /** Called only while the terminal UI is resumed and the guest process is active. */
    fun process(context: Context): Boolean {
        val root = Environment.getCortexRoot(context).canonicalFile
        val tmp = File(root, "tmp")
        if (Files.isSymbolicLink(tmp.toPath()) || !tmp.isDirectory ||
            tmp.canonicalFile.parentFile != root) return false
        val request = File(root, REQUEST)
        if (!request.isFile || Files.isSymbolicLink(request.toPath()) ||
            !request.canonicalPath.startsWith(root.path + File.separator) ||
            request.length() !in 1L..8192L) return false

        val payload = runCatching { JSONObject(request.readText()) }.getOrNull() ?: run {
            request.delete()
            return false
        }
        val id = payload.optString("id")
        val action = payload.optString("action")
        val value = payload.optString("value")
        if (!id.matches(Regex("[a-f0-9-]{36}")) || action !in supportedActions() ||
            value.length > 4096 || value.any { it == '\u0000' }) {
            request.delete()
            return false
        }
        // Consume before dispatch to prevent replay after activity recreation.
        if (!request.delete()) return false

        val result = runCatching { execute(context, action, value) }
            .fold(
                onSuccess = { JSONObject().put("id", id).put("ok", true).put("result", it) },
                onFailure = { JSONObject().put("id", id).put("ok", false)
                    .put("error", (it.message ?: "Native operation failed").take(300)) }
            )
        val response = File(root, RESPONSE)
        if (Files.isSymbolicLink(response.toPath()) ||
            !response.canonicalPath.startsWith(root.path + File.separator)) return false
        val temp = File(root, "tmp/.aksara-native-response-" + UUID.randomUUID())
        return try {
            temp.writeText(result.toString())
            try {
                Files.move(temp.toPath(), response.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE)
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                Files.move(temp.toPath(), response.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            }
            true
        } catch (_: Exception) {
            temp.delete()
            false
        }
    }

    private fun execute(context: Context, action: String, value: String): String = when (action) {
        "status" -> {
            val storageState = when {
                AndroidEnvironment.isExternalStorageManager() -> "all_files_granted"
                LinuxAdvancedStorage.connectedName(context) != null -> "saf_tree_connected"
                else -> "saf_or_permission_required"
            }
            "clipboard=available;notifications=" +
                (if (notificationsAllowed(context)) "available" else "permission_required") +
                ";storage=" + storageState +
                ";battery=available;share=user_confirmation_required;open=user_confirmation_required"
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
                (item.coerceToText(context)?.toString() ?: "").take(4096)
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
                .setSmallIcon(R.drawable.sara_notification_status)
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
