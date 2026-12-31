package dev.earpop.app.service

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import dev.earpop.app.diagnostics.DiagnosticsLog
import dev.earpop.app.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * Single entry point for starting/stopping the listener. "开始" persists the user's intent so
 * the service can be resumed after app updates and boots; "停止" is the only way to opt out.
 */
object ListenerControl {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** In-memory listener state for the home screen (set by the service itself). */
    val running = MutableStateFlow(false)

    fun setRunning(value: Boolean) {
        running.value = value
    }

    fun hasPermissions(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val connect =
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
                    PackageManager.PERMISSION_GRANTED
            val scan =
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) ==
                    PackageManager.PERMISSION_GRANTED
            if (!connect || !scan) return false
        }
        val notifications =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        return notifications
    }

    /** User-initiated "开启监听" (or after the permission grant): remember the intent and start. */
    fun start(context: Context) {
        val app = context.applicationContext
        scope.launch {
            SettingsStore.setListeningEnabled(app, true)
            startNow(app)
        }
    }

    /** Starts without touching the persisted preference (used by receivers that already checked it). */
    fun startNow(context: Context) {
        if (!hasPermissions(context)) {
            DiagnosticsLog.log("listener start skipped: missing permissions")
            return
        }
        runCatching {
            ContextCompat.startForegroundService(
                context,
                Intent(context, BudsListenerService::class.java),
            )
        }.onFailure {
            DiagnosticsLog.log("listener start failed: ${it.javaClass.simpleName}: ${it.message}")
        }
    }

    /** User-initiated "停止监听": persist opt-out first, then stop the service. */
    fun stop(context: Context) {
        val app = context.applicationContext
        scope.launch {
            SettingsStore.setListeningEnabled(app, false)
            app.stopService(Intent(app, BudsListenerService::class.java))
        }
    }
}
