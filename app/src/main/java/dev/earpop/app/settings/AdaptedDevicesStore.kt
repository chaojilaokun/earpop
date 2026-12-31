package dev.earpop.app.settings

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * Tracks which full-control models have been adapted on this phone. The home page only shows a
 * HUAWEI FreeBuds 6i tile after that earbud has actually connected once (persisted across
 * restarts) — a fresh install shows no pre-filled device.
 */
object AdaptedDevicesStore {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val freeBudsAdapted = MutableStateFlow(false)
    private var loaded = false

    fun init(context: Context) {
        if (loaded) return
        loaded = true
        val app = context.applicationContext
        scope.launch {
            runCatching { SettingsStore.freeBudsAdapted(app) }.getOrDefault(false).let { value ->
                if (value) freeBudsAdapted.value = true
            }
        }
    }

    fun markFreeBudsAdapted(context: Context) {
        if (freeBudsAdapted.value) return
        freeBudsAdapted.value = true
        val app = context.applicationContext
        scope.launch { runCatching { SettingsStore.setFreeBudsAdapted(app, true) } }
    }
}
