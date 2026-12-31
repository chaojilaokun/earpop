package dev.earpop.protocol.frame

/** Thrown when a frame or TLV stream cannot be decoded strictly. */
class MalformedFrameException(
    message: String,
) : Exception(message)

internal fun Byte.u8(): Int = toInt() and 0xFF

/**
 * One Huawei TLV: type: u8, length: u8, value[length].
 */
class Tlv(
    val type: Int,
    val value: ByteArray,
) {
    val length: Int get() = value.size

    init {
        require(type in 0..255) { "TLV type out of range: $type" }
        require(value.size <= 255) { "TLV value too long: ${value.size}" }
    }

    fun copyValue(): ByteArray = value.copyOf()

    override fun equals(other: Any?): Boolean = other is Tlv && type == other.type && value.contentEquals(other.value)

    override fun hashCode(): Int = 31 * type + value.contentHashCode()

    override fun toString(): String = "Tlv(type=$type, value=${value.joinToString("") { "%02X".format(it) }})"

    companion object {
        fun of(
            type: Int,
            vararg bytes: Int,
        ): Tlv = Tlv(type, ByteArray(bytes.size) { bytes[it].toByte() })

        fun empty(type: Int): Tlv = Tlv(type, ByteArray(0))
    }
}

object TlvCodec {
    /** Strictly parses [from, to) as a sequence of TLVs. */
    fun parse(
        data: ByteArray,
        from: Int = 0,
        to: Int = data.size,
    ): List<Tlv> {
        require(from in 0..data.size && to in from..data.size) {
            "invalid range [$from, $to) for ${data.size} bytes"
        }
        val out = ArrayList<Tlv>()
        var pos = from
        while (pos < to) {
            if (pos + 2 > to) {
                throw MalformedFrameException("truncated TLV header at $pos")
            }
            val type = data[pos].u8()
            val length = data[pos + 1].u8()
            val valueStart = pos + 2
            val valueEnd = valueStart + length
            if (valueEnd > to) {
                throw MalformedFrameException(
                    "TLV type $type length $length exceeds remaining ${to - valueStart} bytes",
                )
            }
            out += Tlv(type, data.copyOfRange(valueStart, valueEnd))
            pos = valueEnd
        }
        return out
    }

    fun encode(tlvs: List<Tlv>): ByteArray {
        val out = ByteArray(tlvs.sumOf { 2 + it.length })
        var pos = 0
        for (tlv in tlvs) {
            out[pos++] = tlv.type.toByte()
            out[pos++] = tlv.length.toByte()
            tlv.value.copyInto(out, pos)
            pos += tlv.length
        }
        return out
    }
}
