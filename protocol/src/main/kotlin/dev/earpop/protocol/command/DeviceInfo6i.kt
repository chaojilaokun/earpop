package dev.earpop.protocol.command

import dev.earpop.protocol.packet.CommandId
import dev.earpop.protocol.packet.Packet

/**
 * Device information from 01/07. Field meanings follow librebuds DeviceInfo (confirmed on
 * FreeBuds models): TLV 3 platform, 7 firmware, 9 serial, 10 "<SKU>-<model id>", 15 SKU,
 * 25 colour sub-model id (one byte), 27 classic MAC (six bytes, least-significant first).
 */
data class DeviceInfo(
    val platform: String?,
    val firmware: String?,
    val serial: String?,
    val sku: String?,
    val modelId: String?,
    val macAddress: String?,
    val subModelId: Int?,
    val fields: Map<Int, ByteArray>,
)

object DeviceInfo6i {
    val GET = CommandId(0x01, 0x07)
    private val REQUESTED_TYPES = intArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 15, 24, 25, 27)

    fun request(): Packet = Packet.read(GET, *REQUESTED_TYPES)

    fun parse(packet: Packet): DeviceInfo? {
        if (packet.id != GET) return null
        val fields = packet.tlvs.associate { it.type to it.value }
        val tlv10 = text(fields[10])
        return DeviceInfo(
            platform = text(fields[3]),
            firmware = text(fields[7]),
            serial = text(fields[9]),
            sku = tlv10?.substringBefore('-')?.takeIf { it.isNotEmpty() } ?: text(fields[15]),
            modelId = tlv10?.takeIf { '-' in it }?.substringAfter('-')?.takeIf { it.isNotEmpty() },
            macAddress =
                fields[27]?.takeIf { it.size == 6 }?.reversedArray()?.joinToString(":") {
                    "%02X".format(it.toInt() and 0xFF)
                },
            subModelId = fields[25]?.singleOrNull()?.let { it.toInt() and 0xFF },
            fields = fields,
        )
    }

    private fun text(value: ByteArray?): String? =
        value
            ?.toString(Charsets.UTF_8)
            ?.trimEnd('\u0000')
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
}
