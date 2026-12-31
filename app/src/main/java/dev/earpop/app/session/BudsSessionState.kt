package dev.earpop.app.session

import dev.earpop.app.ui.model.BatteryUi
import dev.earpop.app.ui.model.BudsCardUi
import dev.earpop.app.ui.model.BudsColor
import dev.earpop.app.ui.model.BudsConnection
import dev.earpop.protocol.command.BatterySlot
import dev.earpop.protocol.command.EqualizerState
import dev.earpop.protocol.command.HostRow
import dev.earpop.protocol.command.LongPressState
import dev.earpop.protocol.command.NoiseMode
import dev.earpop.protocol.command.NoiseState
import dev.earpop.protocol.command.TapState
import dev.earpop.protocol.device.CommandResult

/**
 * Process-wide session snapshot. Battery percent == null renders as an em dash. Connection
 * defaults to DISCONNECTED, and the colour shown is the fallback sky white until a colour
 * byte is confirmed by capture (no verified colour mapping for 6i yet).
 */
data class BudsSessionState(
    val name: String = "HUAWEI FreeBuds 6i",
    val connection: BudsConnection = BudsConnection.DISCONNECTED,
    val left: BatteryUi = BatteryUi(null),
    val right: BatteryUi = BatteryUi(null),
    val case: BatteryUi = BatteryUi(null),
    val noise: NoiseState = NoiseState(NoiseMode.OFF, 0),
    val lowLatencySupported: Boolean = true,
    val lowLatencyOn: Boolean = false,
    val ringingLeft: Boolean = false,
    val ringingRight: Boolean = false,
    val controlledByOther: Boolean = false,
    val busy: Boolean = false,
    val message: String? = null,
    val address: String? = null,
    val hasDevice: Boolean = false,
    val alias: String? = null,
    val equalizer: EqualizerState? = null,
    val doubleTap: TapState? = null,
    val tripleTap: TapState? = null,
    val longPress: LongPressState? = null,
    val wearDetection: Boolean? = null,
    val dualConnect: Boolean? = null,
    val hosts: List<HostRow> = emptyList(),
    val firmwareVersion: String? = null,
    val serialNumber: String? = null,
    val modelId: String? = null,
    val sku: String? = null,
    val subModelId: Int? = null,
    val bleScanEnabled: Boolean = false,
) {
    fun toCardUi(): BudsCardUi =
        BudsCardUi(
            name = alias?.takeIf { it.isNotBlank() } ?: name,
            connection = connection,
            color = BudsColor.SKY_WHITE,
            caseOpen = true,
            left = left,
            right = right,
            case = case,
            noise = noise,
            lowLatencySupported = lowLatencySupported,
            lowLatencyOn = lowLatencyOn,
            controlledByOther = controlledByOther,
            busy = busy,
            ringingLeft = ringingLeft,
            ringingRight = ringingRight,
            message = message,
        )
}

fun BatterySlot?.toBatteryUi(): BatteryUi = if (this == null) BatteryUi(null, false) else BatteryUi(percent, charging)

@Suppress("UNCHECKED_CAST")
fun <T> CommandResult<T>.okOrNull(): T? = (this as? CommandResult.Ok<T>)?.value
