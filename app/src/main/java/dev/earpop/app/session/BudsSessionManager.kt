package dev.earpop.app.session

import android.bluetooth.BluetoothDevice
import android.content.Context
import dev.earpop.app.diagnostics.DiagnosticsLog
import dev.earpop.app.settings.AdaptedDevicesStore
import dev.earpop.app.settings.SettingsStore
import dev.earpop.app.transport.BluetoothRfcommTransport
import dev.earpop.app.ui.model.BudsConnection
import dev.earpop.protocol.command.EarSide
import dev.earpop.protocol.command.EqualizerState
import dev.earpop.protocol.command.FindSide
import dev.earpop.protocol.command.HostAction
import dev.earpop.protocol.command.NoiseLevel
import dev.earpop.protocol.command.NoiseMode
import dev.earpop.protocol.command.NoiseState
import dev.earpop.protocol.command.TapKind
import dev.earpop.protocol.command.TransparencySubMode
import dev.earpop.protocol.device.CommandResult
import dev.earpop.protocol.device.FreeBuds6iController
import dev.earpop.protocol.session.SppClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Owns the RFCOMM session for the connected 6i and exposes one StateFlow for the popup, the
 * notification, the control panel and (later) diagnostics. All protocol calls run on IO.
 */
object BudsSessionManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(BudsSessionState())
    val state: StateFlow<BudsSessionState> = _state.asStateFlow()

    private var device: BluetoothDevice? = null
    private var appContext: Context? = null

    @Volatile
    private var address: String? = null
    private var spp: SppClient? = null
    private var controller: FreeBuds6iController? = null
    private var connectJob: Job? = null

    /** Loads persisted local settings once; safe to call from Activity and Service. */
    fun init(context: Context) {
        val app = context.applicationContext
        if (appContext != null) return
        appContext = app
        scope.launch {
            runCatching { SettingsStore.alias(app) }.getOrNull()?.let { alias ->
                _state.update { it.copy(alias = alias) }
            }
            runCatching { SettingsStore.bleScanEnabled(app) }.getOrDefault(false).let { enabled ->
                _state.update { it.copy(bleScanEnabled = enabled) }
            }
        }
    }

    fun connect(target: BluetoothDevice) {
        connectJob?.cancel()
        connectJob =
            scope.launch {
                closeLink()
                DiagnosticsLog.log("connect start")
                val addr = target.address
                device = target
                address = addr
                val previousAlias = _state.value.alias
                val previousBleScan = _state.value.bleScanEnabled
                val name =
                    try {
                        target.name
                    } catch (_: SecurityException) {
                        null
                    } ?: "HUAWEI FreeBuds 6i"
                _state.value =
                    BudsSessionState(
                        name = name,
                        connection = BudsConnection.CONNECTING,
                        address = addr,
                        hasDevice = true,
                        alias = previousAlias,
                        bleScanEnabled = previousBleScan,
                    )
                // The earbuds were paired/connected here: the home page may now show the 6i tile.
                appContext?.let { AdaptedDevicesStore.markFreeBudsAdapted(it) }
                val client = SppClient(BluetoothRfcommTransport(target))
                try {
                    client.connect()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    DiagnosticsLog.log("connect failed")
                    _state.update {
                        it.copy(
                            connection = BudsConnection.DISCONNECTED,
                            controlledByOther = true,
                            message = "连接失败：可能被其他设备占用，请点「接管」重试或关闭智慧音频",
                        )
                    }
                    return@launch
                }
                spp = client
                controller = FreeBuds6iController(client)
                DiagnosticsLog.log("connected")
                refreshInternal()
            }
    }

    fun takeOver() {
        val target = device ?: return
        connect(target)
    }

    fun isCurrent(addr: String): Boolean = address == addr

    fun onDisconnected(addr: String) {
        if (address != addr) return
        scope.launch {
            closeLink()
            DiagnosticsLog.log("disconnected")
            device = null
            address = null
            _state.update {
                BudsSessionState(
                    name = it.name,
                    connection = BudsConnection.DISCONNECTED,
                    alias = it.alias,
                    bleScanEnabled = it.bleScanEnabled,
                )
            }
        }
    }

    fun setAlias(value: String) {
        val clean = value.trim().takeIf { it.isNotEmpty() }
        _state.update { it.copy(alias = clean) }
        appContext?.let { ctx ->
            scope.launch { runCatching { SettingsStore.setAlias(ctx, clean) } }
        }
    }

    fun setBleScanEnabled(enabled: Boolean) {
        _state.update { it.copy(bleScanEnabled = enabled) }
        appContext?.let { ctx ->
            scope.launch { runCatching { SettingsStore.setBleScanEnabled(ctx, enabled) } }
        }
    }

    fun refresh() {
        scope.launch { refreshInternal() }
    }

    // ---------------------------------------------------------------- noise control

    fun setNoiseMode(mode: NoiseMode) {
        val current = _state.value.noise
        val target =
            when (mode) {
                NoiseMode.OFF -> NoiseState(NoiseMode.OFF, 0)
                NoiseMode.CANCELLATION ->
                    if (current.mode == NoiseMode.CANCELLATION) {
                        current
                    } else {
                        NoiseState(NoiseMode.CANCELLATION, NoiseLevel.BALANCED.code)
                    }
                NoiseMode.TRANSPARENCY ->
                    if (current.mode == NoiseMode.TRANSPARENCY) {
                        current
                    } else {
                        NoiseState(NoiseMode.TRANSPARENCY, TransparencySubMode.STANDARD.code)
                    }
            }
        setNoiseTarget(target)
    }

    fun setNoiseLevel(level: NoiseLevel) {
        setNoiseTarget(NoiseState(NoiseMode.CANCELLATION, level.code))
    }

    fun setTransparencyVoice(enabled: Boolean) {
        val sub = if (enabled) TransparencySubMode.VOICE else TransparencySubMode.STANDARD
        setNoiseTarget(NoiseState(NoiseMode.TRANSPARENCY, sub.code))
    }

    private fun setNoiseTarget(target: NoiseState) {
        scope.launch {
            val c = controller
            if (c == null) {
                _state.update { it.copy(message = "请先连接耳机") }
                return@launch
            }
            _state.update { it.copy(busy = true, message = null) }
            val result = c.setNoiseState(target)
            applyNoiseResult(c, result)
        }
    }

    private suspend fun applyNoiseResult(
        c: FreeBuds6iController,
        result: CommandResult<NoiseState>,
    ) {
        val value = result.okOrNull()
        if (value != null) {
            _state.update { it.copy(busy = false, noise = value, message = null) }
            return
        }
        val actual = c.readNoiseState().okOrNull()
        val message =
            when (result) {
                is CommandResult.Rejected -> "耳机拒绝该操作，已恢复"
                CommandResult.NoReply -> "耳机未响应，已恢复"
                else -> "切换失败，已回滚"
            }
        _state.update {
            it.copy(busy = false, noise = actual ?: it.noise, message = message)
        }
    }

    // ---------------------------------------------------------------- equalizer

    fun selectBuiltInPreset(presetId: Int) {
        scope.launch {
            val c = controller ?: return@launch
            _state.update { it.copy(busy = true, message = null) }
            applyEqResult(c, c.selectBuiltInPreset(presetId))
        }
    }

    fun selectCustomPreset(slot: Int) {
        scope.launch {
            val c = controller ?: return@launch
            _state.update { it.copy(busy = true, message = null) }
            applyEqResult(c, c.selectCustomPreset(slot))
        }
    }

    fun saveCustomPreset(
        slot: Int,
        name: String,
        gains: List<Int>,
    ) {
        scope.launch {
            val c = controller ?: return@launch
            _state.update { it.copy(busy = true, message = null) }
            applyEqResult(c, c.saveCustomPreset(slot, name, gains))
        }
    }

    fun applyCurvePreset(
        name: String,
        gains: List<Int>,
    ) {
        scope.launch {
            val c = controller ?: return@launch
            _state.update { it.copy(busy = true, message = null) }
            applyEqResult(c, c.applyCurvePreset(name, gains))
        }
    }

    private suspend fun applyEqResult(
        c: FreeBuds6iController,
        result: CommandResult<EqualizerState>,
    ) {
        val value = result.okOrNull()
        if (value != null) {
            _state.update { it.copy(busy = false, equalizer = value, message = null) }
            return
        }
        val actual = c.readEqualizerState().okOrNull()
        _state.update {
            it.copy(
                busy = false,
                equalizer = actual ?: it.equalizer,
                message = "音效切换失败，已恢复",
            )
        }
    }

    // ---------------------------------------------------------------- gestures

    fun setTapAction(
        kind: TapKind,
        side: EarSide,
        action: Int,
    ) {
        scope.launch {
            val c = controller ?: return@launch
            _state.update { it.copy(busy = true, message = null) }
            val result = c.writeTapAction(kind, side, action)
            val value = result.okOrNull()
            if (value != null) {
                _state.update { s ->
                    s.copy(
                        busy = false,
                        message = null,
                        doubleTap = if (kind == TapKind.DOUBLE) value else s.doubleTap,
                        tripleTap = if (kind == TapKind.TRIPLE) value else s.tripleTap,
                    )
                }
            } else {
                _state.update { it.copy(busy = false, message = "手势写入失败，已恢复") }
            }
        }
    }

    fun setLongPressAction(
        slotType: Int,
        action: Int,
    ) {
        scope.launch {
            val c = controller ?: return@launch
            _state.update { it.copy(busy = true, message = null) }
            val result = c.writeLongPressAction(slotType, action)
            val value = result.okOrNull()
            if (value != null) {
                _state.update { it.copy(busy = false, message = null, longPress = value) }
            } else {
                _state.update { it.copy(busy = false, message = "手势写入失败，已恢复") }
            }
        }
    }

    // ---------------------------------------------------------------- switches

    fun setWearDetection(enabled: Boolean) {
        scope.launch {
            val c = controller ?: return@launch
            _state.update { it.copy(busy = true, message = null) }
            val result = c.setWearDetection(enabled)
            val value = result.okOrNull()
            _state.update { s ->
                if (value != null) {
                    s.copy(busy = false, wearDetection = value)
                } else {
                    s.copy(busy = false, message = "佩戴检测写入失败")
                }
            }
        }
    }

    fun setDualConnect(enabled: Boolean) {
        scope.launch {
            val c = controller ?: return@launch
            _state.update { it.copy(busy = true, message = null) }
            val result = c.setDualConnect(enabled)
            val value = result.okOrNull()
            if (value != null) {
                _state.update { it.copy(busy = false, dualConnect = value) }
                if (value) refreshHostsInternal(c)
            } else {
                _state.update { it.copy(busy = false, message = "双设备写入失败") }
            }
        }
    }

    fun refreshHosts() {
        scope.launch { controller?.let { refreshHostsInternal(it) } }
    }

    private suspend fun refreshHostsInternal(c: FreeBuds6iController) {
        val rows = c.listMultipointHosts().okOrNull() ?: return
        _state.update { it.copy(hosts = rows) }
    }

    fun setPreferredHost(mac: String) {
        scope.launch {
            val c = controller ?: return@launch
            _state.update { it.copy(busy = true, message = null) }
            val rows = c.setPreferredHost(mac).okOrNull()
            _state.update { s ->
                if (rows != null) {
                    s.copy(busy = false, hosts = rows)
                } else {
                    s.copy(busy = false, message = "首选主机未确认")
                }
            }
        }
    }

    fun executeHostAction(
        action: HostAction,
        mac: String,
    ) {
        scope.launch {
            val c = controller ?: return@launch
            _state.update { it.copy(busy = true, message = null) }
            val rows = c.executeHostAction(action, mac).okOrNull()
            _state.update { s ->
                if (rows != null) {
                    s.copy(busy = false, hosts = rows)
                } else {
                    s.copy(busy = false, message = "主机操作未确认")
                }
            }
        }
    }

    fun setLowLatency(enabled: Boolean) {
        scope.launch {
            val c = controller ?: return@launch
            _state.update { it.copy(busy = true, message = null) }
            val result = c.setLowLatency(enabled)
            val value = result.okOrNull()
            _state.update { s ->
                when {
                    value != null -> s.copy(busy = false, lowLatencyOn = value)
                    result is CommandResult.Rejected -> s.copy(busy = false, message = "耳机拒绝该操作")
                    else -> s.copy(busy = false, message = "命令未确认")
                }
            }
        }
    }

    // ---------------------------------------------------------------- find earbuds

    fun toggleRing(side: FindSide) {
        scope.launch {
            val c = controller ?: return@launch
            val current = _state.value
            val ringing = if (side == FindSide.LEFT) current.ringingLeft else current.ringingRight
            _state.update { it.copy(busy = true, message = null) }
            val result = c.setFindRinging(side, !ringing)
            val status = result.okOrNull()
            if (status != null) {
                _state.update { s ->
                    if (side == FindSide.LEFT) {
                        s.copy(busy = false, ringingLeft = status.ringing)
                    } else {
                        s.copy(busy = false, ringingRight = status.ringing)
                    }
                }
            } else {
                _state.update {
                    it.copy(
                        busy = false,
                        message = if (result is CommandResult.Rejected) "耳机拒绝该操作" else "响铃未确认",
                    )
                }
            }
        }
    }

    // ---------------------------------------------------------------- refresh

    private suspend fun refreshInternal() {
        val c = controller ?: return
        c.readDeviceInfo().okOrNull()?.let { info ->
            _state.update {
                it.copy(
                    firmwareVersion = info.firmware,
                    serialNumber = info.serial,
                    modelId = info.modelId,
                    sku = info.sku,
                    subModelId = info.subModelId,
                )
            }
        }
        val battery = c.readBattery()
        _state.update { s ->
            var next = s.copy(connection = BudsConnection.CONNECTED, controlledByOther = false, message = null)
            val b = battery.okOrNull()
            if (b != null) {
                next =
                    next.copy(
                        left = b.left.toBatteryUi(),
                        right = b.right.toBatteryUi(),
                        case = b.case.toBatteryUi(),
                    )
            } else if (battery is CommandResult.NoReply) {
                next = next.copy(message = "读取电量超时")
            }
            next
        }
        c.readNoiseState().okOrNull()?.let { noise -> _state.update { it.copy(noise = noise) } }
        c.readEqualizerState().okOrNull()?.let { eq -> _state.update { it.copy(equalizer = eq) } }
        c.readTapState(TapKind.DOUBLE).okOrNull()?.let { tap -> _state.update { it.copy(doubleTap = tap) } }
        c.readTapState(TapKind.TRIPLE).okOrNull()?.let { tap -> _state.update { it.copy(tripleTap = tap) } }
        c.readLongPressState().okOrNull()?.let { lp -> _state.update { it.copy(longPress = lp) } }
        c.readWearDetection().okOrNull()?.let { wear -> _state.update { it.copy(wearDetection = wear) } }
        val dual = c.readDualConnect().okOrNull()
        if (dual != null) {
            _state.update { it.copy(dualConnect = dual) }
            if (dual) refreshHostsInternal(c)
        }
        c.lowLatencyDesired?.let { desired -> _state.update { it.copy(lowLatencyOn = desired) } }
    }

    private suspend fun closeLink() {
        val client = spp
        spp = null
        controller = null
        if (client != null) {
            runCatching { client.close() }
        }
    }
}
