package dev.earpop.protocol.packet

import dev.earpop.protocol.frame.Frame
import dev.earpop.protocol.frame.LinkFrame
import dev.earpop.protocol.frame.MalformedFrameException
import dev.earpop.protocol.frame.Tlv
import dev.earpop.protocol.frame.TlvCodec
import dev.earpop.protocol.frame.u8

data class CommandId(
    val service: Int,
    val command: Int,
) {
    init {
        require(service in 0..255) { "service out of range: $service" }
        require(command in 0..255) { "command out of range: $command" }
    }

    override fun toString(): String = "%02X/%02X".format(service, command)
}

/**
 * Application packet: service:u8 + command:u8 + TLVs. This is exactly the link-frame body.
 */
class Packet(
    val id: CommandId,
    val tlvs: List<Tlv>,
) {
    fun tlv(type: Int): ByteArray? = tlvs.firstOrNull { it.type == type }?.value

    fun payload(): ByteArray {
        val encoded = TlvCodec.encode(tlvs)
        val out = ByteArray(2 + encoded.size)
        out[0] = id.service.toByte()
        out[1] = id.command.toByte()
        encoded.copyInto(out, 2)
        return out
    }

    fun toFrame(): ByteArray = LinkFrame.encode(id.service, id.command, tlvs)

    override fun equals(other: Any?): Boolean = other is Packet && id == other.id && tlvs == other.tlvs

    override fun hashCode(): Int = 31 * id.hashCode() + tlvs.hashCode()

    override fun toString(): String = "Packet($id, $tlvs)"

    companion object {
        fun read(
            id: CommandId,
            vararg types: Int,
        ): Packet = Packet(id, types.map { Tlv.empty(it) })

        fun parse(payload: ByteArray): Packet {
            if (payload.size < 2) throw MalformedFrameException("payload too short: ${payload.size}")
            val id = CommandId(payload[0].u8(), payload[1].u8())
            val tlvs = TlvCodec.parse(payload, 2, payload.size)
            return Packet(id, tlvs)
        }

        fun fromFrame(frame: Frame): Packet = Packet(CommandId(frame.service, frame.command), frame.tlvs)
    }
}

/** Vendor status record (TLV 0x7F, 4-byte big-endian). */
object HuaweiStatus {
    const val SUCCESS: Long = 100000
    const val UNSUPPORTED: Long = 100003

    fun parse(packet: Packet): Long? {
        val value = packet.tlv(0x7F)?.takeIf { it.size == 4 } ?: return null
        return ((value[0].toLong() and 0xFF) shl 24) or
            ((value[1].toLong() and 0xFF) shl 16) or
            ((value[2].toLong() and 0xFF) shl 8) or
            (value[3].toLong() and 0xFF)
    }
}
