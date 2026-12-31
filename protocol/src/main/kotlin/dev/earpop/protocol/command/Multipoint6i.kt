package dev.earpop.protocol.command

import dev.earpop.protocol.frame.Tlv
import dev.earpop.protocol.packet.CommandId
import dev.earpop.protocol.packet.Packet

/**
 * One host row from a 2B/31 enumeration reply. [mac] is upper-case `AA:BB:CC:DD:EE:FF` in
 * display order; the wire carries the bytes least-significant first. [connection] is the raw
 * state: 0 not connected, any positive value connected, 9 actively playing audio.
 */
data class HostRow(
    val index: Int,
    val count: Int,
    val mac: String,
    val name: String?,
    val connection: Int,
    val preferred: Boolean,
    val autoConnect: Boolean?,
) {
    val connected: Boolean get() = connection > 0
    val playing: Boolean get() = connection == 9
}

/** Action TLV type for 2B/33; unpair (3) is intentionally not offered. */
enum class HostAction(
    val code: Int,
) {
    CONNECT(1),
    DISCONNECT(2),
    ENABLE_AUTO_CONNECT(4),
    DISABLE_AUTO_CONNECT(5),
}

/**
 * Dual-device host list, from the librebuds FreeBuds 6 vectors (not yet verified on 6i):
 * enumerate 2B/31 (one reply packet per host), preferred host 2B/32 TLV 1 = MAC (no ack),
 * host action 2B/33 TLV type = action code, value = MAC (no ack), change push 2B/36.
 */
object Multipoint6i {
    val ENUMERATE = CommandId(0x2B, 0x31)
    val PREFERRED = CommandId(0x2B, 0x32)
    val EXECUTE = CommandId(0x2B, 0x33)
    val CHANGED = CommandId(0x2B, 0x36)

    fun enumerateRequest(): Packet = Packet.read(ENUMERATE, 1)

    fun parseRow(packet: Packet): HostRow? {
        if (packet.id != ENUMERATE) return null
        val count = packet.tlv(2)?.toSignedInt() ?: return null
        val index = packet.tlv(3)?.toSignedInt() ?: return null
        val macBytes = packet.tlv(4)?.takeIf { it.size == 6 } ?: return null
        return HostRow(
            index = index,
            count = count,
            mac = macBytes.toMacText(),
            name = packet.tlv(9)?.let { decodeName(it) },
            connection = packet.tlv(5)?.toSignedInt() ?: 0,
            preferred = packet.tlv(7)?.toSignedInt() == 1,
            autoConnect = packet.tlv(8)?.toSignedInt()?.let { it == 1 },
        )
    }

    fun preferredRequest(mac: String): Packet = Packet(PREFERRED, listOf(Tlv(1, macBytes(mac).reversedArray())))

    fun actionRequest(
        action: HostAction,
        mac: String,
    ): Packet = Packet(EXECUTE, listOf(Tlv(action.code, macBytes(mac).reversedArray())))

    fun isChange(packet: Packet): Boolean = packet.id == CHANGED

    private fun decodeName(value: ByteArray): String? =
        value
            .toString(Charsets.UTF_8)
            .trimEnd('\u0000')
            .trim()
            .takeIf { it.isNotEmpty() }

    /** Big-endian signed value of a 1- or 2-byte TLV; null for any other length. */
    private fun ByteArray.toSignedInt(): Int? =
        when (size) {
            1 -> this[0].toInt()
            2 -> (this[0].toInt() shl 8) or (this[1].toInt() and 0xFF)
            else -> null
        }

    /** Wire order is least-significant byte first, so it is reversed for display. */
    private fun ByteArray.toMacText(): String = reversedArray().joinToString(":") { "%02X".format(it.toInt() and 0xFF) }

    private fun macBytes(mac: String): ByteArray {
        val parts = mac.split(":")
        require(parts.size == 6 && parts.all { it.length == 2 && it.all(::isHexDigit) }) {
            "not a MAC address: $mac"
        }
        return parts.map { it.toInt(16).toByte() }.toByteArray()
    }

    private fun isHexDigit(c: Char): Boolean = c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F'
}

/**
 * Accumulates 2B/31 enumeration replies (one packet per host) into an index-sorted list once as
 * many distinct indexes have arrived as the row's count. Duplicate indexes overwrite, a row with
 * a different count starts a new burst, and rows outside 0 until count are ignored.
 */
class HostCollector {
    private val rows = LinkedHashMap<Int, HostRow>()

    fun add(row: HostRow): List<HostRow>? {
        if (row.count <= 0 || row.index !in 0 until row.count) return null
        if (rows.values.any { it.count != row.count }) rows.clear()
        rows[row.index] = row
        if (rows.size < row.count) return null
        return partial().also { rows.clear() }
    }

    fun partial(): List<HostRow> = rows.values.sortedBy { it.index }

    fun reset() = rows.clear()
}
