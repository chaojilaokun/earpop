package dev.earpop.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import dev.earpop.app.session.BudsSessionManager
import dev.earpop.protocol.command.NoiseMode

/** Handles the three noise-mode actions attached to the fallback notification. */
class BudsActionReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action != ACTION_NOISE) return
        val modeName = intent.getStringExtra(EXTRA_MODE) ?: return
        val mode = NoiseMode.entries.firstOrNull { it.name == modeName } ?: return
        BudsSessionManager.setNoiseMode(mode)
        NotificationManagerCompat.from(context).cancel(PopupPresenter.NOTIFICATION_ID)
    }

    companion object {
        const val ACTION_NOISE = "dev.earpop.app.action.NOISE"
        const val EXTRA_MODE = "mode"
    }
}
