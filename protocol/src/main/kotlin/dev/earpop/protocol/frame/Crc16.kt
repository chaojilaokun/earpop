package dev.earpop.protocol.frame

/**
 * CRC-16/XMODEM: poly 0x1021, init 0x0000, no reflection, no final xor.
 * The wire order of the 16-bit value is big-endian.
 */
object Crc16 {
    fun xmodem(
        data: ByteArray,
        fromIndex: Int = 0,
        toIndex: Int = data.size,
    ): Int {
        require(fromIndex in 0..data.size && toIndex in fromIndex..data.size) {
            "invalid range [$fromIndex, $toIndex) for ${data.size} bytes"
        }
        var crc = 0
        for (i in fromIndex until toIndex) {
            crc = crc xor ((data[i].toInt() and 0xFF) shl 8)
            repeat(8) {
                crc =
                    if (crc and 0x8000 != 0) {
                        (crc shl 1) xor 0x1021
                    } else {
                        crc shl 1
                    }
                crc = crc and 0xFFFF
            }
        }
        return crc
    }
}
