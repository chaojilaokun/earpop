package dev.earpop.protocol.frame

import dev.earpop.protocol.hex
import org.junit.Assert.assertEquals
import org.junit.Test

class Crc16Test {
    @Test
    fun `xmodem standard check value`() {
        assertEquals(0x31C3, Crc16.xmodem("123456789".toByteArray()))
    }

    @Test
    fun `xmodem matches harness test vector`() {
        assertEquals(0x7800, Crc16.xmodem(hex("5A0006002B04010101")))
    }

    @Test
    fun `empty input yields init value`() {
        assertEquals(0, Crc16.xmodem(ByteArray(0)))
    }

    @Test
    fun `valid frame including crc has zero residue`() {
        assertEquals(0, Crc16.xmodem(hex("5A0009000108010002000300FBB9")))
    }
}
