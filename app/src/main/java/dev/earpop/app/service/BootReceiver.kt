package dev.earpop.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.earpop.app.diagnostics.DiagnosticsLog
import dev.earpop.app.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Restores the listener after a reboot or an app update (the two situations that otherwise
 * leave the app without a running service until the user opens it).
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val pending = goAsync()
        val app = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                if (SettingsStore.listeningEnabled(app)) {
                    DiagnosticsLog.log("boot restore listening ($action)")
                    ListenerControl.startNow(app)
                }
            } finally {
                pending.finish()
            }
        }
    }
}

/** Alarm-driven restart after the task is swiped away (HyperOS otherwise kills the process). */
class ListenerRestartReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action != ACTION_RESTART) return
        val pending = goAsync()
        val app = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                if (SettingsStore.listeningEnabled(app)) {
                    DiagnosticsLog.log("alarm restart listening")
                    ListenerControl.startNow(app)
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_RESTART = "dev.earpop.app.action.RESTART_LISTENER"
    }
}
