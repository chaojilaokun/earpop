package dev.earpop.protocol.command

import dev.earpop.protocol.frame.Tlv
import dev.earpop.protocol.packet.CommandId
import dev.earpop.protocol.packet.Packet

/** Wear detection (auto pause): read 2B/11, write 2B/10, TLV 01 = bool. */
object WearDetection6i {
    val READ = CommandId(0x2B, 0x11)
    val WRITE = CommandId(0x2B, 0x10)

    fun readRequest(): Packet = Packet.read(READ, 1)

    fun writeRequest(enabled: Boolean): Packet = Packet(WRITE, listOf(Tlv.of(1, if (enabled) 1 else 0)))

    fun parse(packet: Packet): Boolean? = parseBool(packet, READ)
}

/** Dual-device switch: read 2B/2F, write 2B/2E, TLV 01 = bool. */
object DualConnect6i {
    val READ = CommandId(0x2B, 0x2F)
    val WRITE = CommandId(0x2B, 0x2E)

    fun readRequest(): Packet = Packet.read(READ, 1)

    fun writeRequest(enabled: Boolean): Packet = Packet(WRITE, listOf(Tlv.of(1, if (enabled) 1 else 0)))

    fun parse(packet: Packet): Boolean? = parseBool(packet, READ)
}

/** Low-latency switch: write-only 2B/6C, TLV 01 = bool. There is no reliable status readback. */
object LowLatency6i {
    val WRITE = CommandId(0x2B, 0x6C)

    fun writeRequest(enabled: Boolean): Packet = Packet(WRITE, listOf(Tlv.of(1, if (enabled) 1 else 0)))
}

enum class FindSide(
    val code: Int,
) {
    LEFT(0x00),
    RIGHT(0x01),
}

data class FindStatus(
    val side: FindSide,
    val ringing: Boolean,
)

/** Find earbuds: write 2B/5D TLV 01 = [side 0/1, state 0 ring / 1 stop], status read 2B/5E. */
object FindEarbuds6i {
    val RING = CommandId(0x2B, 0x5D)
    val STATUS = CommandId(0x2B, 0x5E)

    fun ringRequest(
        side: FindSide,
        ringing: Boolean,
    ): Packet {
        val state = if (ringing) 0x00 else 0x01
        return Packet(
            RING,
            listOf(Tlv(1, byteArrayOf(side.code.toByte(), state.toByte()))),
        )
    }

    fun statusRequest(side: FindSide): Packet = Packet(STATUS, listOf(Tlv(1, byteArrayOf(side.code.toByte()))))

    fun parseStatus(packet: Packet): FindStatus? {
        if (packet.id != STATUS) return null
        val value = packet.tlv(2)?.takeIf { it.size == 2 } ?: return null
        val sideCode = value[0].toInt() and 0xFF
        val side = FindSide.entries.firstOrNull { it.code == sideCode } ?: return null
        val state = value[1].toInt() and 0xFF
        if (state !in 0..1) return null
        return FindStatus(side = side, ringing = state == 0)
    }
}

private fun parseBool(
    packet: Packet,
    id: CommandId,
): Boolean? {
    if (packet.id != id) return null
    return when (
        packet
            .tlv(1)
            ?.singleOrNull()
            ?.toInt()
            ?.and(0xFF)
    ) {
        0 -> false
        1 -> true
        else -> null
    }
}
