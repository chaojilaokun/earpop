package dev.earpop.protocol.command

import dev.earpop.protocol.frame.u8
import dev.earpop.protocol.packet.CommandId
import dev.earpop.protocol.packet.Packet

data class BatterySlot(
    val percent: Int,
    val charging: Boolean,
)

/**
 * FreeBuds 6i battery report. A null slot means the earbud is not connected/not reported;
 * the case is null only when the report does not carry a case level.
 */
data class BatteryState(
    val left: BatterySlot?,
    val right: BatterySlot?,
    val case: BatterySlot?,
)

object Battery {
    val READ = CommandId(0x01, 0x08)
    val NOTIFY = CommandId(0x01, 0x27)

    fun readRequest(): Packet = Packet.read(READ, 1, 2, 3)

    /**
     * 6i semantics: TLV 02 = [left, right, case] percent; TLV 03 = charging flags in the same
     * order. TLV 05 (reported availability on newer models) is ignored for 6i and a 0% earbud
     * level is the "not connected" sentinel.
     */
    fun parse6i(packet: Packet): BatteryState? {
        if (packet.id != READ && packet.id != NOTIFY) return null
        val levels = packet.tlv(2) ?: return null
        if (levels.size < 2) return null
        val charging = packet.tlv(3) ?: ByteArray(0)
        return BatteryState(
            left = earbudSlot(levels, charging, 0),
            right = earbudSlot(levels, charging, 1),
            case = caseSlot(levels, charging),
        )
    }

    private fun earbudSlot(
        levels: ByteArray,
        charging: ByteArray,
        index: Int,
    ): BatterySlot? {
        val level = levels.getOrNull(index)?.u8() ?: return null
        if (level !in 1..100) return null
        return BatterySlot(percent = level, charging = chargingValue(charging, index) != 0)
    }

    private fun caseSlot(
        levels: ByteArray,
        charging: ByteArray,
    ): BatterySlot? {
        val level = levels.getOrNull(2)?.u8() ?: return null
        if (level !in 0..100) return null
        return BatterySlot(percent = level, charging = chargingValue(charging, 2) != 0)
    }

    private fun chargingValue(
        charging: ByteArray,
        index: Int,
    ): Int = charging.getOrNull(index)?.u8() ?: 0
}
