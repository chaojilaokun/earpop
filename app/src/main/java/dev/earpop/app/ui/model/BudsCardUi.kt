package dev.earpop.app.ui.model

import dev.earpop.protocol.command.NoiseLevel
import dev.earpop.protocol.command.NoiseMode
import dev.earpop.protocol.command.NoiseState
import dev.earpop.protocol.command.TransparencySubMode

enum class BudsColor(
    val displayName: String,
) {
    SKY_WHITE("天际白"),
    STREAM_PURPLE("流光紫"),
    NIGHT_BLACK("幻夜黑"),
}

enum class BudsConnection(
    val label: String,
) {
    CONNECTED("已连接"),
    CONNECTING("正在连接"),
    DISCONNECTED("已断开"),
}

data class BatteryUi(
    val percent: Int?,
    val charging: Boolean = false,
)

/**
 * Everything the popup card needs. percent == null renders as an em dash ("not connected /
 * not in case"). lowLatencyOn is the last acknowledged write, not a device-reported state.
 */
data class BudsCardUi(
    val name: String = "HUAWEI FreeBuds 6i",
    val connection: BudsConnection = BudsConnection.CONNECTED,
    val color: BudsColor = BudsColor.SKY_WHITE,
    val caseOpen: Boolean = true,
    val left: BatteryUi = BatteryUi(100),
    val right: BatteryUi = BatteryUi(100),
    val case: BatteryUi = BatteryUi(100),
    val noise: NoiseState = NoiseState(NoiseMode.OFF, 0),
    val lowLatencySupported: Boolean = false,
    val lowLatencyOn: Boolean = false,
    val controlledByOther: Boolean = false,
    val busy: Boolean = false,
    val ringingLeft: Boolean = false,
    val ringingRight: Boolean = false,
    val message: String? = null,
) {
    val cancellationLevel: NoiseLevel?
        get() = noise.cancellationLevel

    val transparencySubMode: TransparencySubMode?
        get() = noise.transparencySubMode
}
