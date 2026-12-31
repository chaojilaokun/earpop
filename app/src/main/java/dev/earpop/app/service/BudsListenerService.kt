package dev.earpop.app.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dev.earpop.app.MainActivity
import dev.earpop.app.diagnostics.DiagnosticsLog
import dev.earpop.app.generic.GenericHeadphonesStore
import dev.earpop.app.session.BudsSessionManager
import dev.earpop.app.settings.AdaptedDevicesStore
import dev.earpop.app.settings.CardAppearanceStore
import dev.earpop.app.settings.SettingsStore
import dev.earpop.app.ui.model.BudsConnection
import dev.earpop.protocol.beacon.Beacon
import dev.earpop.protocol.beacon.BeaconFormat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Foreground listener for the default trigger path: ACL_CONNECTED / ACL_DISCONNECTED of an
 * already paired "HUAWEI FreeBuds 6i". BLE scanning is not enabled here (default off).
 */
class BudsListenerService : Service() {
    private var receiver: BroadcastReceiver? = null
    private var hfpBatteryReceiver: BroadcastReceiver? = null
    private var lastGenericAddress: String? = null
    private var headsetProxy: BluetoothHeadset? = null
    private val batteryHandler = Handler(Looper.getMainLooper())
    private val batteryPoll =
        object : Runnable {
            override fun run() {
                pollGenericBatteries()
                batteryHandler.postDelayed(this, BATTERY_POLL_MS)
            }
        }
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var beaconScanner: BeaconScanner? = null
    private val lastBeaconAt = HashMap<String, Long>()
    private var lastAclDisconnectedAt = 0L

    override fun onCreate() {
        super.onCreate()
        BudsSessionManager.init(applicationContext)
        CardAppearanceStore.init(applicationContext)
        GenericHeadphonesStore.init(applicationContext)
        AdaptedDevicesStore.init(applicationContext)
        createListenerChannel()
        try {
            val notification =
                NotificationCompat
                    .Builder(this, CHANNEL_LISTENER)
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle("跨生态耳机弹窗")
                    .setContentText("正在监听耳机连接")
                    .setOngoing(true)
                    .setContentIntent(
                        PendingIntent.getActivity(
                            this,
                            0,
                            Intent(this, MainActivity::class.java),
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                        ),
                    ).build()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    SERVICE_NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
                )
            } else {
                startForeground(SERVICE_NOTIFICATION_ID, notification)
            }
        } catch (_: SecurityException) {
            stopSelf()
            return
        }
        registerAclReceiver()
        registerHfpBatteryReceiver()
        startBeaconObserver()
        resumeConnectedDevice()
        requestHeadsetProxy()
        batteryHandler.postDelayed(batteryPoll, 1500)
        serviceScope.launch { SettingsStore.setListeningEnabled(applicationContext, true) }
        ListenerControl.setRunning(true)
        Log.i(TAG, "listener created")
    }

    /**
     * Users often enable listening after the earbuds are already connected, so no fresh
     * ACL_CONNECTED arrives. Resume the session and popup for an already-connected 6i.
     */
    @SuppressLint("MissingPermission")
    private fun resumeConnectedDevice() {
        if (!hasBluetoothConnect()) return
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter ?: return
        for (profile in intArrayOf(BluetoothProfile.A2DP, BluetoothProfile.HEADSET)) {
            try {
                adapter.getProfileProxy(
                    applicationContext,
                    object : BluetoothProfile.ServiceListener {
                        override fun onServiceConnected(
                            type: Int,
                            proxy: BluetoothProfile,
                        ) {
                            try {
                                proxy.connectedDevices.firstOrNull(::isFreeBuds6i)?.let(::resumeFor)
                                proxy.connectedDevices
                                    .firstOrNull { isGenericHeadphone(it) }
                                    ?.let { d ->
                                        GenericHeadphonesStore.onConnected(
                                            this@BudsListenerService,
                                            d.address,
                                            safeName(d) ?: "蓝牙耳机",
                                        )
                                    }
                            } catch (_: SecurityException) {
                                // Permission revoked between check and query.
                            } finally {
                                runCatching { adapter.closeProfileProxy(type, proxy) }
                            }
                        }

                        override fun onServiceDisconnected(type: Int) = Unit
                    },
                    profile,
                )
            } catch (_: SecurityException) {
                // BLUETOOTH_CONNECT missing; nothing to resume.
            }
        }
    }

    private fun resumeFor(target: BluetoothDevice) {
        val current = BudsSessionManager.state.value
        val alreadyActive =
            BudsSessionManager.isCurrent(target.address) &&
                (current.connection == BudsConnection.CONNECTED || current.connection == BudsConnection.CONNECTING)
        if (alreadyActive) return
        DiagnosticsLog.log("resume connected device")
        PopupPresenter.onDeviceConnected(this, target.address)
        BudsSessionManager.connect(target)
    }

    private fun hasBluetoothConnect(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED

    /** The experimental BLE scan follows the persisted switch and stops when the service ends. */
    private fun startBeaconObserver() {
        val scanner = BeaconScanner(applicationContext)
        scanner.onBeacon = { beacon, device, _ -> handleBeacon(beacon, device) }
        beaconScanner = scanner
        serviceScope.launch {
            BudsSessionManager.state
                .map { it.bleScanEnabled }
                .distinctUntilChanged()
                .collect { enabled ->
                    if (enabled) {
                        if (!scanner.start()) DiagnosticsLog.log("ble scan not started")
                    } else {
                        scanner.stop()
                    }
                }
        }
    }

    private fun handleBeacon(
        beacon: Beacon,
        device: BluetoothDevice,
    ) {
        if (beacon.modelId != dev.earpop.protocol.beacon.FdeeBeacon.MODEL_ID_FREEBUDS_6I) return
        val now = SystemClock.elapsedRealtime()
        val lidHint =
            beacon.caseOpen ||
                (beacon.format == BeaconFormat.CLOSE_RANGE && beacon.closeRangeEnabled)
        if (!lidHint) {
            // Lid closed: take the card down (only reachable while the experimental BLE scan is on).
            Log.i(TAG, "beacon lid closed -> dismiss")
            PopupPresenter.dismiss(this)
            return
        }
        // A beacon seen while the session is connected, or right after a disconnect, is a
        // disconnect/close artefact (the earbuds start advertising when they drop off) and must
        // never re-open the card.
        if (BudsSessionManager.state.value.connection == BudsConnection.CONNECTED) return
        if (now - lastAclDisconnectedAt < DISCONNECT_SUPPRESS_MS) return
        val last = lastBeaconAt[device.address] ?: 0L
        if (now - last < BEACON_COOLDOWN_MS) return
        lastBeaconAt[device.address] = now
        Log.i(TAG, "beacon trigger format=${beacon.format} open=${beacon.caseOpen}")
        DiagnosticsLog.log("beacon trigger format=${beacon.format} open=${beacon.caseOpen}")
        PopupPresenter.onDeviceConnected(this, device.address)
        BudsSessionManager.connect(device)
    }

    private fun registerAclReceiver() {
        val r =
            object : BroadcastReceiver() {
                override fun onReceive(
                    context: Context,
                    intent: Intent,
                ) {
                    val device = intent.bluetoothDevice() ?: return
                    when (intent.action) {
                        BluetoothDevice.ACTION_ACL_CONNECTED -> {
                            Log.i(TAG, "ACL_CONNECTED name=${safeName(device)}")
                            if (isFreeBuds6i(device)) {
                                PopupPresenter.onDeviceConnected(this@BudsListenerService, device.address)
                                BudsSessionManager.connect(device)
                            } else if (isGenericHeadphone(device)) {
                                val name = safeName(device) ?: "蓝牙耳机"
                                Log.i(TAG, "ACL_CONNECTED generic headphone: $name")
                                GenericHeadphonesStore.onConnected(this@BudsListenerService, device.address, name)
                                lastGenericAddress = device.address
                                readGenericBattery(device)?.let {
                                    GenericHeadphonesStore.onBattery(this@BudsListenerService, device.address, it)
                                }
                                PopupPresenter.showGeneric(this@BudsListenerService, device.address)
                                batteryHandler.postDelayed({ pollGenericBatteries() }, 2500)
                            }
                        }
                        BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                            Log.i(TAG, "ACL_DISCONNECTED")
                            lastAclDisconnectedAt = SystemClock.elapsedRealtime()
                            // Closing the lid / putting the buds back in the case drops the ACL link:
                            // always take the card down for our earbuds, even if the session state is
                            // already cleared (otherwise a manually shown card would stay forever).
                            if (isFreeBuds6i(device)) {
                                PopupPresenter.dismiss(this@BudsListenerService)
                            }
                            if (BudsSessionManager.isCurrent(device.address)) {
                                BudsSessionManager.onDisconnected(device.address)
                            }
                            if (isGenericHeadphone(device)) {
                                GenericHeadphonesStore.onDisconnected(this@BudsListenerService, device.address)
                                PopupPresenter.onGenericDisconnected(this@BudsListenerService, device.address)
                            }
                        }
                    }
                }
            }
        receiver = r
        val filter =
            IntentFilter().apply {
                addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
                addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            }
        // ACL_CONNECTED/DISCONNECTED are protected system broadcasts; an exported filter is
        // required on Android 13+ to keep receiving them from the system.
        ContextCompat.registerReceiver(this, r, filter, ContextCompat.RECEIVER_EXPORTED)
    }

    private fun isFreeBuds6i(device: BluetoothDevice): Boolean {
        val name = safeName(device) ?: return false
        return name.contains("FreeBuds 6i", ignoreCase = true)
    }

    /**
     * Any paired headphone/headset (audio major class, headphone-ish device class). Speakers and
     * car kits are not treated as headphones.
     */
    @SuppressLint("MissingPermission")
    private fun isGenericHeadphone(device: BluetoothDevice): Boolean {
        if (isFreeBuds6i(device)) return false
        val cls = runCatching { device.bluetoothClass }.getOrNull() ?: return false
        if (cls.majorDeviceClass != BluetoothClass.Device.Major.AUDIO_VIDEO) return false
        val dc = cls.deviceClass
        return dc == BluetoothClass.Device.AUDIO_VIDEO_HEADPHONES ||
            dc == BluetoothClass.Device.AUDIO_VIDEO_WEARABLE_HEADSET ||
            dc == BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE ||
            dc == 0x428 ||
            // HIFI_AUDIO (constant not available on all compile SDKs)
            dc == 0
    }

    /** Some headsets expose their battery through a hidden framework getter; best effort only. */
    private fun readGenericBattery(device: BluetoothDevice): Int? =
        runCatching {
            val value = device.javaClass.getMethod("getBatteryLevel").invoke(device) as? Int ?: return@runCatching null
            value.takeIf { it in 0..100 }
        }.getOrNull()

    /** Keeps a headset profile proxy so its hidden battery getter can be polled as a fallback. */
    @SuppressLint("MissingPermission")
    private fun requestHeadsetProxy() {
        if (!hasBluetoothConnect()) return
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter ?: return
        runCatching {
            adapter.getProfileProxy(
                applicationContext,
                object : BluetoothProfile.ServiceListener {
                    override fun onServiceConnected(
                        type: Int,
                        proxy: BluetoothProfile,
                    ) {
                        headsetProxy = proxy as? BluetoothHeadset
                    }

                    override fun onServiceDisconnected(type: Int) {
                        headsetProxy = null
                    }
                },
                BluetoothProfile.HEADSET,
            )
        }
    }

    private fun readHeadsetBattery(device: BluetoothDevice): Int? =
        runCatching {
            val proxy = headsetProxy ?: return@runCatching null
            val value =
                proxy.javaClass
                    .getMethod("getBatteryLevel", BluetoothDevice::class.java)
                    .invoke(proxy, device) as? Int ?: return@runCatching null
            value.takeIf { it in 0..100 }
        }.getOrNull()

    /**
     * Reads the same battery figures the system Bluetooth UI shows (hidden getters on
     * BluetoothDevice / BluetoothHeadset) for every connected generic headphone, and updates the
     * store so an open popup refreshes live. The HFP +IPHONEACCEV receiver remains the other path.
     */
    @SuppressLint("MissingPermission")
    private fun pollGenericBatteries() {
        if (!hasBluetoothConnect()) return
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter ?: return
        GenericHeadphonesStore.devices.value.filter { it.connected }.forEach { d ->
            val device = runCatching { adapter.getRemoteDevice(d.address) }.getOrNull() ?: return@forEach
            val pct = readGenericBattery(device) ?: readHeadsetBattery(device)
            if (pct != null && pct != d.battery) {
                Log.i(TAG, "system battery $pct% for ${d.address}")
                GenericHeadphonesStore.onBattery(this, d.address, pct)
            }
        }
    }

    /**
     * HFP Apple battery extension: +IPHONEACCEV: <count>,<key>,<value>,... with key 1 = battery
     * level 0..9 (10% steps). Many headsets / earbuds send this automatically after connecting.
     */
    private fun registerHfpBatteryReceiver() {
        val r =
            object : BroadcastReceiver() {
                override fun onReceive(
                    context: Context,
                    intent: Intent,
                ) {
                    if (intent.action != BluetoothHeadset.ACTION_VENDOR_SPECIFIC_HEADSET_EVENT) return
                    val cmd = intent.getStringExtra(BluetoothHeadset.EXTRA_VENDOR_SPECIFIC_HEADSET_EVENT_CMD)
                    if (cmd?.contains("IPHONEACCEV", ignoreCase = true) != true) return
                    val raw =
                        @Suppress("DEPRECATION")
                        intent.getSerializableExtra(BluetoothHeadset.EXTRA_VENDOR_SPECIFIC_HEADSET_EVENT_ARGS)
                            as? Array<*>
                            ?: return
                    val nums = raw.mapNotNull { it?.toString()?.trim()?.toIntOrNull() }
                    if (nums.size < 3) return
                    val count = nums[0]
                    var percent: Int? = null
                    for (i in 0 until count) {
                        val key = nums.getOrNull(1 + 2 * i) ?: break
                        val value = nums.getOrNull(2 + 2 * i) ?: break
                        if (key == 1) percent = (value * 10).coerceIn(0, 100)
                    }
                    val address = lastGenericAddress ?: return
                    if (percent != null) {
                        Log.i(TAG, "HFP battery $percent% for $address")
                        GenericHeadphonesStore.onBattery(this@BudsListenerService, address, percent)
                    }
                }
            }
        hfpBatteryReceiver = r
        runCatching {
            ContextCompat.registerReceiver(
                this,
                r,
                IntentFilter(BluetoothHeadset.ACTION_VENDOR_SPECIFIC_HEADSET_EVENT),
                ContextCompat.RECEIVER_EXPORTED,
            )
        }
    }

    private fun safeName(device: BluetoothDevice): String? =
        try {
            device.name
        } catch (_: SecurityException) {
            null
        }

    private fun Intent.bluetoothDevice(): BluetoothDevice? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        }
        @Suppress("DEPRECATION")
        return getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
    }

    private fun createListenerChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (manager.getNotificationChannel(CHANNEL_LISTENER) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_LISTENER, "耳机监听", NotificationManager.IMPORTANCE_LOW),
            )
        }
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        Log.i(TAG, "listener onStartCommand")
        resumeConnectedDevice()
        return START_STICKY
    }

    /**
     * HyperOS kills the whole process when the task is swiped from recents. Schedule a short
     * inexact alarm so the receiver can bring the foreground listener back when allowed.
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        DiagnosticsLog.log("task removed; schedule listener restart")
        val intent = Intent(applicationContext, ListenerRestartReceiver::class.java).setAction(ListenerRestartReceiver.ACTION_RESTART)
        val pending =
            PendingIntent.getBroadcast(
                applicationContext,
                1002,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        runCatching {
            getSystemService(AlarmManager::class.java)?.setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + 3000L,
                pending,
            )
        }.onFailure {
            Log.w(TAG, "restart alarm failed", it)
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        ListenerControl.setRunning(false)
        batteryHandler.removeCallbacks(batteryPoll)
        headsetProxy?.let { proxy ->
            runCatching { getSystemService(BluetoothManager::class.java)?.adapter?.closeProfileProxy(BluetoothProfile.HEADSET, proxy) }
        }
        headsetProxy = null
        beaconScanner?.stop()
        beaconScanner = null
        serviceScope.cancel()
        receiver?.let { runCatching { unregisterReceiver(it) } }
        receiver = null
        hfpBatteryReceiver?.let { runCatching { unregisterReceiver(it) } }
        hfpBatteryReceiver = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val TAG = "EarPopListener"
        const val CHANNEL_LISTENER = "buds_listener"
        const val SERVICE_NOTIFICATION_ID = 1001
        private const val BEACON_COOLDOWN_MS = 8000L
        private const val DISCONNECT_SUPPRESS_MS = 12000L
        private const val BATTERY_POLL_MS = 15000L
    }
}
