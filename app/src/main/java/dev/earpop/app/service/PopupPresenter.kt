package dev.earpop.app.service

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import dev.earpop.app.MainActivity
import dev.earpop.app.generic.GenericHeadphone
import dev.earpop.app.generic.GenericHeadphonesStore
import dev.earpop.app.session.BudsSessionManager
import dev.earpop.app.settings.CardAppearanceStore
import dev.earpop.app.ui.BudsPopupCard
import dev.earpop.app.ui.GenericPopupCard
import dev.earpop.app.ui.PopupViewOwner
import dev.earpop.app.ui.theme.EarpopTheme
import dev.earpop.protocol.command.NoiseMode
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Decides how the popup card is shown: an overlay WindowManager Compose card when the overlay
 * permission is granted and the device is not locked; otherwise a notification with the three
 * battery levels and three noise-mode actions.
 *
 * The overlay card stays until the user closes it (× button, swipe down), opens the panel, or the
 * earbuds disconnect — there is no auto-dismiss timer. Duplicate connect events for the same
 * address within 5 s are still debounced.
 */
@SuppressLint("StaticFieldLeak")
object PopupPresenter {
    const val CHANNEL_POPUP = "popup_card"
    const val NOTIFICATION_ID = 2001
    private const val NOTIFICATION_TIMEOUT_MS = 8000L
    private const val DEBOUNCE_MS = 5000L
    private const val EXIT_ANIM_MS = 270L

    private val handler = Handler(Looper.getMainLooper())
    private var overlayView: View? = null
    private var overlayOwner: PopupViewOwner? = null
    private var overlayVisible: MutableStateFlow<Boolean>? = null
    private var pendingRemoval: Runnable? = null
    private var lastShownAddress: String? = null
    private var lastShownAt: Long = 0L
    private var overlayGenericAddress: String? = null

    /** Called from the ACL_CONNECTED receiver; duplicates for the same address within 5 s are ignored. */
    fun onDeviceConnected(
        context: Context,
        address: String,
    ) {
        val now = SystemClock.elapsedRealtime()
        if (address == lastShownAddress && now - lastShownAt < DEBOUNCE_MS) return
        lastShownAddress = address
        lastShownAt = now
        show(context.applicationContext)
    }

    fun show(context: Context) {
        val ctx = context.applicationContext
        handler.post { showInternal(ctx) }
    }

    /** Shows the simple popup card for a generic (non-FreeBuds) Bluetooth headphone. */
    fun showGeneric(
        context: Context,
        address: String,
    ) {
        val ctx = context.applicationContext
        handler.post { showGenericInternal(ctx, address) }
    }

    /** Hides the generic popup card when that headphone disconnects. */
    fun onGenericDisconnected(
        context: Context,
        address: String,
    ) {
        val ctx = context.applicationContext
        handler.post {
            if (overlayGenericAddress == address) dismissOverlayAnimated()
            runCatching { NotificationManagerCompat.from(ctx).cancel(NOTIFICATION_ID) }
        }
    }

    /** Dismisses the overlay (with its exit animation) and cancels the fallback notification. */
    fun dismiss(context: Context) {
        val ctx = context.applicationContext
        handler.post {
            dismissOverlayAnimated()
            runCatching { NotificationManagerCompat.from(ctx).cancel(NOTIFICATION_ID) }
        }
    }

    private fun showInternal(ctx: Context) {
        removeOverlayNow()
        val keyguard = ctx.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val locked = keyguard?.isKeyguardLocked == true
        val canOverlay = Settings.canDrawOverlays(ctx)
        if (canOverlay && !locked) {
            if (!showOverlay(ctx, null)) showNotification(ctx)
        } else {
            showNotification(ctx)
        }
    }

    private fun showGenericInternal(
        ctx: Context,
        address: String,
    ) {
        val device = GenericHeadphonesStore.devices.value.firstOrNull { it.address == address } ?: return
        removeOverlayNow()
        val keyguard = ctx.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val locked = keyguard?.isKeyguardLocked == true
        if (Settings.canDrawOverlays(ctx) && !locked) {
            if (!showOverlay(ctx, address)) showGenericNotification(ctx, device)
        } else {
            showGenericNotification(ctx, device)
        }
    }

    private fun showOverlay(
        ctx: Context,
        genericAddress: String? = null,
    ): Boolean {
        val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return false
        val owner = PopupViewOwner()
        owner.start()
        val visibleState = MutableStateFlow(true)
        val view =
            ComposeView(ctx).apply {
                setViewTreeLifecycleOwner(owner)
                setViewTreeViewModelStoreOwner(owner)
                setViewTreeSavedStateRegistryOwner(owner)
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindowOrReleasedFromPool)
                setContent {
                    EarpopTheme {
                        val state by BudsSessionManager.state.collectAsState()
                        val shown by visibleState.collectAsState()
                        val appearance by CardAppearanceStore.state.collectAsState()
                        val genericDevices by GenericHeadphonesStore.devices.collectAsState()
                        val genericDevice = genericAddress?.let { addr -> genericDevices.firstOrNull { it.address == addr } }
                        Box(modifier = Modifier.fillMaxSize()) {
                            // Invisible touch catcher over everything outside the card: the page behind
                            // keeps its exact original look (no dimming, no blur), a tap still closes the card.
                            AnimatedVisibility(
                                visible = shown,
                                enter = fadeIn(tween(160)),
                                exit = fadeOut(tween(220)),
                            ) {
                                Box(
                                    modifier =
                                        Modifier
                                            .fillMaxSize()
                                            .clickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null,
                                            ) { dismissOverlayAnimated() },
                                )
                            }
                            Box(
                                modifier =
                                    Modifier
                                        .align(Alignment.BottomCenter)
                                        .fillMaxWidth()
                                        .navigationBarsPadding()
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                            ) {
                                AnimatedVisibility(
                                    visible = shown,
                                    enter =
                                        slideInVertically(
                                            initialOffsetY = { it / 2 },
                                            animationSpec = spring(dampingRatio = 0.72f, stiffness = 380f),
                                        ) + fadeIn(tween(160)) +
                                            scaleIn(
                                                initialScale = 0.92f,
                                                animationSpec = spring(dampingRatio = 0.72f, stiffness = 380f),
                                            ),
                                    exit =
                                        slideOutVertically(
                                            targetOffsetY = { it / 2 },
                                            animationSpec = tween(EXIT_ANIM_MS.toInt()),
                                        ) + fadeOut(tween(200)) +
                                            scaleOut(targetScale = 0.94f, animationSpec = tween(EXIT_ANIM_MS.toInt())),
                                ) {
                                    if (genericAddress != null) {
                                        genericDevice?.let { dev ->
                                            GenericPopupCard(
                                                device = dev,
                                                onClose = { dismissOverlayAnimated() },
                                                appearance = appearance,
                                            )
                                        }
                                    } else {
                                        BudsPopupCard(
                                            state = state.toCardUi(),
                                            onNoiseModeClick = { mode -> BudsSessionManager.setNoiseMode(mode) },
                                            onNoiseLevelClick = { level -> BudsSessionManager.setNoiseLevel(level) },
                                            onLowLatencyToggle = { enabled -> BudsSessionManager.setLowLatency(enabled) },
                                            onTakeOver = { BudsSessionManager.takeOver() },
                                            onOpenPanel = { openPanel(ctx) },
                                            onDismiss = { dismissOverlayAnimated() },
                                            onClose = { dismissOverlayAnimated() },
                                            appearance = appearance,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        val params =
            WindowManager
                .LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT,
                ).apply {
                    gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                }
        // No FLAG_BLUR_BEHIND / blurBehindRadius: the window is full-screen, so blurring its backdrop
        // would blur the whole page outside the card. Keep everything outside the card untouched.
        return try {
            wm.addView(view, params)
            overlayView = view
            overlayOwner = owner
            overlayVisible = visibleState
            overlayGenericAddress = genericAddress
            true
        } catch (_: Exception) {
            owner.destroy()
            false
        }
    }

    /** Plays the exit transition of the overlay card, then removes the window. */
    private fun dismissOverlayAnimated() {
        if (overlayView == null) return
        pendingRemoval?.let { handler.removeCallbacks(it) }
        pendingRemoval = null
        val visibleState = overlayVisible
        if (visibleState == null) {
            removeOverlayNow()
            return
        }
        visibleState.value = false
        val removal = Runnable { removeOverlayNow() }
        pendingRemoval = removal
        handler.postDelayed(removal, EXIT_ANIM_MS)
    }

    private fun removeOverlayNow() {
        pendingRemoval?.let { handler.removeCallbacks(it) }
        pendingRemoval = null
        val view = overlayView
        overlayView = null
        overlayVisible = null
        overlayGenericAddress = null
        val owner = overlayOwner
        overlayOwner = null
        if (view != null) {
            val wm = view.context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
            runCatching { wm?.removeViewImmediate(view) }
        }
        owner?.destroy()
    }

    private fun openPanel(ctx: Context) {
        dismissOverlayAnimated()
        val intent =
            Intent(ctx, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(MainActivity.EXTRA_OPEN_PANEL, true)
        runCatching { ctx.startActivity(intent) }
    }

    private fun showNotification(ctx: Context) {
        val nm = NotificationManagerCompat.from(ctx)
        if (!nm.areNotificationsEnabled()) return
        ensurePopupChannel(ctx)
        val state = BudsSessionManager.state.value
        val batteryText =
            "左 ${fmt(state.left.percent)} · 右 ${fmt(state.right.percent)} · 充电盒 ${fmt(state.case.percent)}"
        val contentIntent =
            PendingIntent.getActivity(
                ctx,
                0,
                Intent(ctx, MainActivity::class.java).addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP,
                ),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        val notification =
            NotificationCompat
                .Builder(ctx, CHANNEL_POPUP)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(state.name)
                .setContentText(batteryText)
                .setContentIntent(contentIntent)
                .setAutoCancel(true)
                .setTimeoutAfter(NOTIFICATION_TIMEOUT_MS)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .addAction(modeAction(ctx, "关闭", NoiseMode.OFF, 0))
                .addAction(modeAction(ctx, "降噪", NoiseMode.CANCELLATION, 1))
                .addAction(modeAction(ctx, "透传", NoiseMode.TRANSPARENCY, 2))
                .build()
        try {
            nm.notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS not granted.
        }
    }

    private fun showGenericNotification(
        ctx: Context,
        device: GenericHeadphone,
    ) {
        val nm = NotificationManagerCompat.from(ctx)
        if (!nm.areNotificationsEnabled()) return
        ensurePopupChannel(ctx)
        val battery = device.battery?.let { "电量 $it%" } ?: "电量未知"
        val contentIntent =
            PendingIntent.getActivity(
                ctx,
                0,
                Intent(ctx, MainActivity::class.java).addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP,
                ),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        val notification =
            NotificationCompat
                .Builder(ctx, CHANNEL_POPUP)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(device.name)
                .setContentText("已连接 · $battery")
                .setContentIntent(contentIntent)
                .setAutoCancel(true)
                .setTimeoutAfter(NOTIFICATION_TIMEOUT_MS)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build()
        try {
            nm.notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS not granted.
        }
    }

    private fun modeAction(
        ctx: Context,
        label: String,
        mode: NoiseMode,
        requestCode: Int,
    ): NotificationCompat.Action {
        val intent =
            Intent(ctx, BudsActionReceiver::class.java)
                .setAction(BudsActionReceiver.ACTION_NOISE)
                .putExtra(BudsActionReceiver.EXTRA_MODE, mode.name)
        val pi =
            PendingIntent.getBroadcast(
                ctx,
                100 + requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        return NotificationCompat.Action(0, label, pi)
    }

    private fun ensurePopupChannel(ctx: Context) {
        val manager = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (manager.getNotificationChannel(CHANNEL_POPUP) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_POPUP, "耳机弹窗", NotificationManager.IMPORTANCE_DEFAULT),
            )
        }
    }

    private fun fmt(percent: Int?): String = if (percent == null) "—" else "$percent%"
}
