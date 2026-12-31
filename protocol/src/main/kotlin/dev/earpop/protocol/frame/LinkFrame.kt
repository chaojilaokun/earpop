package dev.earpop.protocol.frame

/**
 * Decoded flag=0 (single) Huawei link frame:
 * 5A <len:u16 BE> 00 <service> <command> <TLV...> <crc:u16 BE>.
 */
class Frame(
    val service: Int,
    val command: Int,
    val tlvs: List<Tlv>,
    val raw: ByteArray,
) {
    fun tlv(type: Int): ByteArray? = tlvs.firstOrNull { it.type == type }?.value
}

object LinkFrame {
    const val MAGIC = 0x5A
    const val FLAG_SINGLE = 0
    const val MIN_FRAME_SIZE = 6
    const val DEFAULT_MAX_FRAME_SIZE = 4096

    /**
     * Encodes a single (flag 0) frame. len = 1 (flag) + 2 (service/command) + TLVs;
     * total size = len + 5.
     */
    fun encode(
        service: Int,
        command: Int,
        tlvs: List<Tlv>,
        flag: Int = FLAG_SINGLE,
    ): ByteArray {
        require(service in 0..255) { "service out of range: $service" }
        require(command in 0..255) { "command out of range: $command" }
        require(flag == FLAG_SINGLE) { "use encodeFragment for flag $flag" }
        val bodySize = 2 + tlvs.sumOf { 2 + it.length }
        val total = 4 + bodySize + 2
        require(total <= DEFAULT_MAX_FRAME_SIZE) { "frame too large: $total" }
        val out = ByteArray(total)
        out[0] = MAGIC.toByte()
        writeU16(out, 1, total - 5)
        out[3] = flag.toByte()
        out[4] = service.toByte()
        out[5] = command.toByte()
        val encodedTlvs = TlvCodec.encode(tlvs)
        encodedTlvs.copyInto(out, 6)
        appendCrc(out)
        return out
    }

    /** Builds a fragment frame (flag 1 first / 2 middle / 3 last) with its sequence index. */
    fun encodeFragment(
        flag: Int,
        index: Int,
        data: ByteArray,
    ): ByteArray {
        require(flag in 1..3) { "not a fragment flag: $flag" }
        require(index in 0..255) { "fragment index out of range: $index" }
        val total = 4 + 1 + data.size + 2
        require(total <= DEFAULT_MAX_FRAME_SIZE) { "fragment too large: $total" }
        val out = ByteArray(total)
        out[0] = MAGIC.toByte()
        writeU16(out, 1, total - 5)
        out[3] = flag.toByte()
        out[4] = index.toByte()
        data.copyInto(out, 5)
        appendCrc(out)
        return out
    }

    /** Strictly decodes one complete single frame. */
    fun decode(raw: ByteArray): Frame {
        if (raw.size < MIN_FRAME_SIZE) {
            throw MalformedFrameException("frame too short: ${raw.size}")
        }
        if (raw[0].u8() != MAGIC) {
            throw MalformedFrameException("bad magic: ${"%02X".format(raw[0])}")
        }
        val total = ((raw[1].u8() shl 8) or raw[2].u8()) + 5
        if (total != raw.size) {
            throw MalformedFrameException("length field says $total, got ${raw.size}")
        }
        if (raw[3].u8() != FLAG_SINGLE) {
            throw MalformedFrameException("not a single frame: flag=${raw[3].u8()}")
        }
        if (Crc16.xmodem(raw) != 0) {
            throw MalformedFrameException("bad crc16/xmodem")
        }
        if (raw.size < 8) {
            throw MalformedFrameException("body too short: ${raw.size}")
        }
        val service = raw[4].u8()
        val command = raw[5].u8()
        val tlvs = TlvCodec.parse(raw, 6, raw.size - 2)
        return Frame(service, command, tlvs, raw.copyOf())
    }

    private fun appendCrc(out: ByteArray) {
        val crc = Crc16.xmodem(out, 0, out.size - 2)
        out[out.size - 2] = ((crc ushr 8) and 0xFF).toByte()
        out[out.size - 1] = (crc and 0xFF).toByte()
    }

    private fun writeU16(
        out: ByteArray,
        offset: Int,
        value: Int,
    ) {
        out[offset] = ((value ushr 8) and 0xFF).toByte()
        out[offset + 1] = (value and 0xFF).toByte()
    }
}
